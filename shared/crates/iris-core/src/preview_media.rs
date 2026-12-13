use iris_model::{CancellationToken, ErrorCode, IrisError};
use tokio::sync::OnceCell;

#[derive(Default)]
pub(crate) struct FixtureMedia {
    address: OnceCell<std::net::SocketAddr>,
    close: CancellationToken,
}

impl FixtureMedia {
    pub(crate) async fn url(&self, source: &str) -> Result<String, IrisError> {
        let source = url::Url::parse(source)
            .map_err(|_| IrisError::invalid_input("Invalid fixture media URL"))?;
        let address = self
            .address
            .get_or_try_init(|| async {
                let failed =
                    |_| IrisError::new(ErrorCode::Network, "Cannot bind fixture media server");
                let listener = tokio::net::TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0))
                    .await
                    .map_err(failed)?;
                let address = listener.local_addr().map_err(failed)?;
                let close = self.close.clone();
                let routes =
                    axum::Router::new().route("/{file}", axum::routing::get(fixture_bytes));
                tokio::spawn(async move {
                    let _ = axum::serve(listener, routes)
                        .with_graceful_shutdown(close.cancelled_owned())
                        .await;
                });
                Ok::<_, IrisError>(address)
            })
            .await?;
        Ok(format!("http://{address}{}", source.path()))
    }
}

impl Drop for FixtureMedia {
    fn drop(&mut self) {
        self.close.cancel();
    }
}

async fn fixture_bytes(
    axum::extract::Path(file): axum::extract::Path<String>,
) -> axum::response::Response {
    use axum::{http::StatusCode, response::IntoResponse};
    if let Some(episode) = file
        .strip_suffix(".m3u8")
        .filter(|name| fixture_episode(name))
    {
        return ([("content-type", "application/vnd.apple.mpegurl")], format!("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\n{episode}.ts\n#EXT-X-ENDLIST\n")).into_response();
    }
    if let Some(episode) = file
        .strip_suffix(".ts")
        .filter(|name| fixture_episode(name))
    {
        return (
            [("content-type", "video/mp2t")],
            format!("iris-fixture:{episode}\n"),
        )
            .into_response();
    }
    StatusCode::NOT_FOUND.into_response()
}

fn fixture_episode(value: &str) -> bool {
    matches!(value, "ep1" | "ep2" | "b1" | "b2" | "E01" | "E02")
}
