pub(crate) fn init() {
    #[cfg(any(target_os = "android", test))]
    {
        use std::sync::Once;

        static INIT: Once = Once::new();
        INIT.call_once(|| {
            let _ = tracing::subscriber::set_global_default(subscriber::AndroidLog);
        });
    }
}

#[cfg(any(target_os = "android", test))]
mod subscriber {
    use std::fmt::{self, Write as _};

    use tracing::{
        Event, Level, Metadata, Subscriber,
        field::{Field, Visit},
        span::{Attributes, Id, Record},
    };

    const MAX_LINE_BYTES: usize = 512;
    const MAX_FIELD_BYTES: usize = 4096;

    pub(super) struct AndroidLog;

    impl Subscriber for AndroidLog {
        fn enabled(&self, metadata: &Metadata<'_>) -> bool {
            metadata.is_event()
                && match *metadata.level() {
                    Level::ERROR | Level::WARN => true,
                    Level::INFO => metadata.target().starts_with("iris_"),
                    _ => false,
                }
        }

        fn new_span(&self, _: &Attributes<'_>) -> Id {
            Id::from_u64(1)
        }

        fn record(&self, _: &Id, _: &Record<'_>) {}
        fn record_follows_from(&self, _: &Id, _: &Id) {}
        fn enter(&self, _: &Id) {}
        fn exit(&self, _: &Id) {}

        fn event(&self, event: &Event<'_>) {
            let metadata = event.metadata();
            if self.enabled(metadata) {
                output(*metadata.level(), &render(event));
            }
        }
    }

    fn render(event: &Event<'_>) -> String {
        let mut line = redact(event.metadata().target());
        event.record(&mut RedactedFields(&mut line));
        line.truncate(line.floor_char_boundary(MAX_LINE_BYTES));
        line
    }

    struct RedactedFields<'a>(&'a mut String);

    impl Visit for RedactedFields<'_> {
        fn record_debug(&mut self, field: &Field, value: &dyn fmt::Debug) {
            if self.0.len() >= MAX_LINE_BYTES {
                return;
            }
            if sensitive(field.name()) {
                self.0.push_str(" [redacted]");
                return;
            }
            let _ = write!(
                self.0,
                " {}={}",
                redact(field.name()),
                redact(&format!("{value:?}"))
            );
        }
    }

    fn sensitive(text: &str) -> bool {
        let lower = text.to_ascii_lowercase();
        [
            "cookie",
            "sessdata",
            "token",
            "authorization",
            "password",
            "secret",
        ]
        .iter()
        .any(|keyword| lower.contains(keyword))
    }

    fn redact(text: &str) -> String {
        if text.len() > MAX_FIELD_BYTES
            || sensitive(text)
            || text.contains("://")
            || text.contains('?')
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

    #[cfg(target_os = "android")]
    fn output(level: Level, line: &str) {
        use std::ffi::{CString, c_char, c_int};

        #[link(name = "log")]
        unsafe extern "C" {
            fn __android_log_write(prio: c_int, tag: *const c_char, text: *const c_char) -> c_int;
        }

        let priority = match level {
            Level::ERROR => 6,
            Level::WARN => 5,
            _ => 4,
        };
        if let Ok(text) = CString::new(line.replace('\0', "")) {
            unsafe { __android_log_write(priority, c"IrisRust".as_ptr(), text.as_ptr()) };
        }
    }

    #[cfg(not(target_os = "android"))]
    fn output(_: Level, _: &str) {}

    #[cfg(test)]
    mod tests {
        use super::*;

        #[test]
        fn removes_urls_and_sensitive_values() {
            for text in [
                "https://example.test/media?sig=private",
                "http://example.test/media?key=private",
                "Cookie=private",
                "SeSsDaTa=private",
                "api_token=private",
                "Authorization: private",
                "password=private",
                "secret: private",
            ] {
                assert_eq!(redact(text), "[redacted]");
            }
            assert_eq!(redact("upstream_status=403"), "upstream_status=403");
            assert_eq!(redact("status\n403\0"), "status\\n403\\u{0}");
        }
    }
}
