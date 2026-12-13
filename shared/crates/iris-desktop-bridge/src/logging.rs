use std::{
    fmt::{self, Write as _},
    fs::{self, File, OpenOptions},
    io::{self, Seek, SeekFrom, Write as _},
    path::Path,
    sync::{
        Mutex, Once,
        atomic::{AtomicU64, Ordering},
    },
    time::{SystemTime, UNIX_EPOCH},
};

use tracing::{
    Event, Level, Metadata, Subscriber,
    field::{Field, Visit},
    span::{Attributes, Id, Record},
};

const MAX_LOG_BYTES: u64 = 2 * 1024 * 1024;
const MAX_FIELD_BYTES: usize = 4096;
static INIT: Once = Once::new();

pub(crate) fn init(cache_dir: &Path) {
    INIT.call_once(|| {
        let dir = cache_dir.parent().unwrap_or(cache_dir).join("logs");
        let file =
            fs::create_dir_all(&dir).and_then(|()| LogFile::open(&dir.join("desktop-core.log")));
        let stderr = std::env::var_os("IRIS_LOG_STDERR").is_some_and(|value| value == "1");
        let _ = tracing::subscriber::set_global_default(DesktopLog {
            file: Mutex::new(file.ok()),
            stderr,
            next_span: AtomicU64::new(1),
        });
    });
}

struct LogFile {
    file: File,
    len: u64,
}

impl LogFile {
    fn open(path: &Path) -> io::Result<Self> {
        let mut file = OpenOptions::new()
            .create(true)
            .truncate(false)
            .write(true)
            .open(path)?;
        let mut len = file.seek(SeekFrom::End(0))?;
        if len > MAX_LOG_BYTES {
            file.set_len(0)?;
            file.rewind()?;
            len = 0;
        }
        Ok(Self { file, len })
    }

    fn write(&mut self, line: &str) -> io::Result<()> {
        let bytes = line.len() as u64;
        if bytes > MAX_LOG_BYTES {
            return Ok(());
        }
        if self.len + bytes > MAX_LOG_BYTES {
            self.file.set_len(0)?;
            self.file.rewind()?;
            self.len = 0;
        }
        self.file.write_all(line.as_bytes())?;
        self.len += bytes;
        Ok(())
    }
}

struct DesktopLog {
    file: Mutex<Option<LogFile>>,
    stderr: bool,
    next_span: AtomicU64,
}

impl Subscriber for DesktopLog {
    fn enabled(&self, metadata: &Metadata<'_>) -> bool {
        let target = metadata.target();
        let noisy = ["hyper", "h2", "rustls", "reqwest::connect"];
        !noisy.iter().any(|prefix| target.starts_with(prefix))
            && match *metadata.level() {
                Level::ERROR | Level::WARN => true,
                Level::INFO => target.starts_with("iris_"),
                _ => false,
            }
    }

    fn new_span(&self, _: &Attributes<'_>) -> Id {
        Id::from_u64(self.next_span.fetch_add(1, Ordering::Relaxed))
    }

    fn record(&self, _: &Id, _: &Record<'_>) {}
    fn record_follows_from(&self, _: &Id, _: &Id) {}
    fn enter(&self, _: &Id) {}
    fn exit(&self, _: &Id) {}

    fn event(&self, event: &Event<'_>) {
        let metadata = event.metadata();
        if !self.enabled(metadata) {
            return;
        }
        let now = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default();
        let mut line = format!(
            "{}.{:03} {} {}",
            now.as_secs(),
            now.subsec_millis(),
            metadata.level(),
            metadata.target()
        );
        event.record(&mut RedactedFields(&mut line));
        line.push('\n');
        if let Ok(mut sink) = self.file.lock()
            && let Some(file) = sink.as_mut()
            && file.write(&line).is_err()
        {
            *sink = None;
        }
        if self.stderr {
            let _ = io::stderr().lock().write_all(line.as_bytes());
        }
    }
}

struct RedactedFields<'a>(&'a mut String);

impl Visit for RedactedFields<'_> {
    fn record_debug(&mut self, field: &Field, value: &dyn fmt::Debug) {
        if sensitive(field.name()) {
            self.0.push_str(" [redacted]");
            return;
        }
        let text = format!("{value:?}");
        let _ = write!(self.0, " {}={}", field.name(), redact(&text));
    }
}

fn sensitive(text: &str) -> bool {
    let text = text.to_ascii_lowercase();
    [
        "cookie",
        "sessdata",
        "token",
        "authorization",
        "password",
        "secret",
    ]
    .iter()
    .any(|keyword| text.contains(keyword))
}

fn redact(text: &str) -> String {
    if text.len() > MAX_FIELD_BYTES || sensitive(text) || text.contains("://") || text.contains('?')
    {
        return "[redacted]".into();
    }
    let mut escaped = String::with_capacity(text.len());
    for ch in text.chars() {
        if ch.is_control() {
            escaped.extend(ch.escape_default());
        } else {
            escaped.push(ch);
        }
    }
    escaped
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn subscriber_redacts_credentials_and_keeps_status_diagnostics() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("test.log");
        let subscriber = DesktopLog {
            file: Mutex::new(Some(LogFile::open(&path).unwrap())),
            stderr: false,
            next_span: AtomicU64::new(1),
        };
        tracing::subscriber::with_default(subscriber, || {
            tracing::info!(target: "iris_desktop_bridge", "bridge initialized");
            tracing::warn!(target: "iris_media_proxy", upstream_status = 403, mapped_status = 424, host = "example.test", path = "/media/stream", "upstream rejected request");
            tracing::warn!(
                Cookie = "sample-one",
                SessData = "sample-two",
                authorization = "sample-three",
                "pAsSwOrD=sample-four api_token=sample-five secret: sample-six"
            );
            tracing::warn!("request failed https://example.test/media?sig=sample-seven");
            tracing::warn!(target: "hyper::client", "noise marker");
        });
        let output = fs::read_to_string(path).unwrap();
        for safe in [
            "bridge initialized",
            "upstream_status=403",
            "mapped_status=424",
            "example.test",
            "/media/stream",
            "[redacted]",
        ] {
            assert!(output.contains(safe), "missing {safe}");
        }
        assert!(!output.contains("sample-"));
        assert!(!output.contains("noise marker"));
    }

    #[test]
    fn file_size_limit_at_open_and_during_writes() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("test.log");
        fs::write(&path, vec![b'x'; MAX_LOG_BYTES as usize + 1]).unwrap();
        let mut log = LogFile::open(&path).unwrap();
        assert_eq!(fs::metadata(&path).unwrap().len(), 0);
        log.write(&"a".repeat(MAX_LOG_BYTES as usize)).unwrap();
        log.write("next\n").unwrap();
        assert_eq!(fs::read_to_string(path).unwrap(), "next\n");
    }
}
