use super::{Result, cache, cancelled, failure, ffi, source};
use std::{
    path::PathBuf,
    sync::{Arc, mpsc},
};
use tokio::sync::{oneshot, watch};

#[derive(Clone, Default)]
pub(super) struct Network(Arc<parking_lot::Mutex<Option<ffi::Parked>>>);

impl Network {
    pub async fn shutdown(&self, root: &std::path::Path) -> Result<()> {
        let lease = cache::lease(root).lock_owned().await;
        let owner = self.0.lock().take();
        tokio::task::spawn_blocking(move || {
            let _lease = lease;
            owner.map_or(Ok(()), ffi::Parked::close)
        })
        .await
        .map_err(|_| failure())?
    }
}

type Job = Box<dyn FnOnce(&ffi::Session) + Send>;
enum Command {
    Call(Job),
    Close,
}

// The owner thread drains the native session even if an async caller drops its
// future during open/close. Release the lease only after disk drain and PARK.
pub(super) struct Session {
    commands: mpsc::Sender<Command>,
    done: watch::Receiver<Option<Result<()>>>,
}

impl Session {
    pub async fn open(
        network: Network,
        root: PathBuf,
        input: source::Input,
        limit: u64,
        local: bool,
    ) -> Result<Arc<Self>> {
        let lease = cache::lease(&root).lock_owned().await;
        let (commands, inbox) = mpsc::channel();
        let (finished, done) = watch::channel(None);
        let (ready, opened) = oneshot::channel();
        #[cfg(feature = "qa-observe")]
        let trace = super::qa::Trace::current();
        std::thread::Builder::new()
            .name("iris-lt".into())
            .spawn(move || {
                let _lease = lease;
                let mut parked = network.0.lock().take();
                let session = match ffi::Session::open(
                    &mut parked,
                    &root,
                    &input,
                    limit,
                    local,
                    #[cfg(feature = "qa-observe")]
                    trace,
                ) {
                    Ok(session) => session,
                    Err(error) => {
                        *network.0.lock() = parked;
                        let _ = ready.send(Err(error));
                        return;
                    }
                };
                if ready.send(Ok(())).is_ok() {
                    while let Ok(Command::Call(run)) = inbox.recv() {
                        run(&session);
                    }
                }
                let result = session.park().map(|owner| {
                    *network.0.lock() = Some(owner);
                });
                drop(_lease);
                finished.send_replace(Some(result));
            })
            .map_err(|_| failure())?;
        opened.await.map_err(|_| failure())??;
        Ok(Arc::new(Self { commands, done }))
    }

    pub async fn call<T: Send + 'static>(
        &self,
        f: impl FnOnce(&ffi::Session) -> Result<T> + Send + 'static,
    ) -> Result<T> {
        let (tx, rx) = oneshot::channel();
        self.commands
            .send(Command::Call(Box::new(move |session| {
                if !tx.is_closed() {
                    let _ = tx.send(f(session));
                }
            })))
            .map_err(|_| cancelled())?;
        rx.await.map_err(|_| cancelled())?
    }

    pub async fn metadata(&self) -> Result<source::Metadata> {
        loop {
            if let Some(metadata) = self.call(ffi::Session::metadata).await? {
                return Ok(metadata);
            }
            tokio::time::sleep(std::time::Duration::from_millis(50)).await;
        }
    }

    pub fn cancel(&self) {
        let _ = self.commands.send(Command::Close);
    }

    pub async fn close(&self) -> Result<()> {
        self.cancel();
        let mut done = self.done.clone();
        let result = done
            .wait_for(Option::is_some)
            .await
            .map_err(|_| failure())?;
        result.clone().unwrap()
    }
}
