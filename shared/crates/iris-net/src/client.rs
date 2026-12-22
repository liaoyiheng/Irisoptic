use std::{net::SocketAddr, sync::Arc, time::Duration};

use async_trait::async_trait;
use iris_model::{
    CancellationToken, ErrorCode, HttpFetcher, HttpHeaders, HttpMethod, HttpRequest, HttpResponse,
    IrisError,
};
use reqwest::{
    Client, StatusCode,
    dns::{Addrs, Name, Resolve, Resolving},
    header,
};
use url::Url;

use crate::headers::{filter_headers_for_redirect, sensitive_name};

pub const DEFAULT_HTTP_TIMEOUT: Duration = Duration::from_secs(30);
const MAX_REDIRECTS: usize = 10;

fn order_ipv4_first(addrs: impl IntoIterator<Item = SocketAddr>) -> Vec<SocketAddr> {
    let (mut ipv4, ipv6): (Vec<_>, Vec<_>) = addrs.into_iter().partition(SocketAddr::is_ipv4);
    ipv4.extend(ipv6);
    ipv4
}

struct Ipv4FirstResolver;

impl Resolve for Ipv4FirstResolver {
    fn resolve(&self, name: Name) -> Resolving {
        Box::pin(async move {
            let addrs = tokio::net::lookup_host((name.as_str(), 0)).await?;
            let ordered = order_ipv4_first(addrs);
            Ok(Box::new(ordered.into_iter()) as Addrs)
        })
    }
}

pub fn build_http_client() -> Result<Client, IrisError> {
    Client::builder()
        .use_rustls_tls()
        .dns_resolver(Arc::new(Ipv4FirstResolver))
        .tcp_nodelay(true)
        .connect_timeout(Duration::from_secs(15))
        .read_timeout(Duration::from_secs(60))
        .pool_idle_timeout(Duration::from_secs(90))
        .pool_max_idle_per_host(8)
        .http2_adaptive_window(true)
        .http2_keep_alive_interval(Some(Duration::from_secs(30)))
        .http2_keep_alive_timeout(Duration::from_secs(15))
        .http2_keep_alive_while_idle(true)
        .redirect(reqwest::redirect::Policy::none())
        .referer(false)
        .build()
        .map_err(|_| IrisError::new(ErrorCode::Internal, "Could not initialize HTTP client"))
}

#[derive(Clone)]
pub struct ReqwestHttpFetcher {
    client: Client,
}

impl ReqwestHttpFetcher {
    pub fn new() -> Result<Self, IrisError> {
        Ok(Self {
            client: build_http_client()?,
        })
    }

    async fn send_inner(&self, mut request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let mut url = request.resolved_url()?;
        for hop in 0..=MAX_REDIRECTS {
            let response = self.send_once(&request, &url).await?;
            let status = response.status();
            if request.follow_redirects
                && is_redirect(status)
                && let Some(location) = response.headers().get(header::LOCATION)
            {
                if hop == MAX_REDIRECTS {
                    return Err(protocol_error("HTTP redirect limit exceeded"));
                }
                let next = redirect_target(&url, location)?;
                rewrite_redirect_request(&mut request, status, &url, &next)?;
                url = next;
                continue;
            }
            let mut headers = response.headers().clone();
            for (name, value) in &mut headers {
                value.set_sensitive(sensitive_name(name.as_str()));
            }
            let (body, truncated) = match request.max_body_bytes {
                Some(limit) => {
                    let (body, truncated) = read_body(response, limit).await?;
                    (body.into(), truncated)
                }
                None => (response.bytes().await.map_err(request_error)?, false),
            };
            return Ok(HttpResponse {
                status: status.as_u16(),
                headers,
                body,
                final_url: Some(url.into()),
                truncated,
            });
        }
        unreachable!("last redirect returns an error")
    }

    async fn send_once(
        &self,
        request: &HttpRequest,
        url: &Url,
    ) -> Result<reqwest::Response, IrisError> {
        let mut headers = header::HeaderMap::new();
        for (name, value) in &request.headers {
            let field = header::HeaderName::from_bytes(name.as_bytes())
                .map_err(|_| IrisError::invalid_input("Invalid HTTP header name"))?;
            let mut value = header::HeaderValue::from_str(value)
                .map_err(|_| IrisError::invalid_input("Invalid HTTP header value"))?;
            value.set_sensitive(sensitive_name(name));
            headers.insert(field, value);
        }
        let method = reqwest::Method::from_bytes(request.method.as_str().as_bytes())
            .expect("HttpMethod wire names are valid");
        let mut outgoing = self.client.request(method, url.clone()).headers(headers);
        if let Some(body) = &request.body {
            outgoing = outgoing.body(body.clone());
        }
        outgoing.send().await.map_err(request_error)
    }
}

async fn read_body(
    mut response: reqwest::Response,
    limit: usize,
) -> Result<(Vec<u8>, bool), IrisError> {
    let content_type = response
        .headers()
        .get(header::CONTENT_TYPE)
        .and_then(|value| value.to_str().ok())
        .unwrap_or_default()
        .split(';')
        .next()
        .unwrap_or_default()
        .trim()
        .to_ascii_lowercase();
    let is_av_media = content_type.starts_with("video/") || content_type.starts_with("audio/");
    let is_binary_media = is_av_media || content_type == "application/octet-stream";
    let content_length = response.content_length();
    if content_length.is_some_and(|length| {
        length > limit as u64 && (is_binary_media || length > 32 * 1024 * 1024)
    }) {
        return Ok((Vec::new(), true));
    }

    let effective_limit = if is_av_media && content_length.is_none() {
        limit.min(64 * 1024)
    } else {
        limit
    };
    let mut body = Vec::new();
    if effective_limit == 0 && content_length.is_some_and(|length| length > 0) {
        return Ok((body, true));
    }
    while let Some(chunk) = response.chunk().await.map_err(request_error)? {
        let remaining = effective_limit - body.len();
        body.extend_from_slice(&chunk[..chunk.len().min(remaining)]);
        if chunk.len() > remaining
            || (body.len() == effective_limit
                && content_length.is_some_and(|length| length > effective_limit as u64))
        {
            return Ok((body, true));
        }
    }
    Ok((body, false))
}

#[async_trait]
impl HttpFetcher for ReqwestHttpFetcher {
    async fn send(&self, req: HttpRequest) -> Result<HttpResponse, IrisError> {
        let cancel = req.cancel.clone();
        let timeout = req.timeout.unwrap_or(DEFAULT_HTTP_TIMEOUT);
        cancellable(&cancel, timeout, self.send_inner(req)).await
    }
}

pub(crate) async fn cancellable<T>(
    cancel: &CancellationToken,
    timeout: Duration,
    operation: impl Future<Output = Result<T, IrisError>>,
) -> Result<T, IrisError> {
    tokio::select! {
        biased;
        _ = cancel.cancelled() => Err(IrisError::new(ErrorCode::Cancelled, "HTTP request cancelled")),
        _ = tokio::time::sleep(timeout) => Err(timeout_error()),
        result = operation => result,
    }
}

fn is_redirect(status: StatusCode) -> bool {
    matches!(
        status,
        StatusCode::MOVED_PERMANENTLY
            | StatusCode::FOUND
            | StatusCode::SEE_OTHER
            | StatusCode::TEMPORARY_REDIRECT
            | StatusCode::PERMANENT_REDIRECT
    )
}

fn redirect_target(from: &Url, location: &header::HeaderValue) -> Result<Url, IrisError> {
    let location = location
        .to_str()
        .map_err(|_| protocol_error("Invalid HTTP redirect location"))?;
    let mut target = from
        .join(location)
        .map_err(|_| protocol_error("Invalid HTTP redirect location"))?;
    if !matches!(target.scheme(), "http" | "https")
        || target.host().is_none()
        || !target.username().is_empty()
        || target.password().is_some()
    {
        return Err(protocol_error("Invalid HTTP redirect destination"));
    }
    target.set_fragment(None);
    Ok(target)
}

fn rewrite_redirect_request(
    request: &mut HttpRequest,
    status: StatusCode,
    from: &Url,
    to: &Url,
) -> Result<(), IrisError> {
    let switch_to_get = (status == StatusCode::SEE_OTHER && request.method != HttpMethod::Head)
        || (matches!(status, StatusCode::MOVED_PERMANENTLY | StatusCode::FOUND)
            && request.method == HttpMethod::Post);
    if switch_to_get {
        request.method = HttpMethod::Get;
        request.body = None;
        remove_body_headers(&mut request.headers);
    }
    if request.body.is_some() && from.origin() != to.origin() {
        return Err(protocol_error(
            "HTTP redirect attempted to forward a request body to another origin",
        ));
    }
    request.headers = filter_headers_for_redirect(
        from,
        to,
        &request.headers,
        &request.redirect_allowed_domains,
    );
    Ok(())
}

fn remove_body_headers(headers: &mut HttpHeaders) {
    headers.retain(|name, _| {
        !matches!(
            name.to_ascii_lowercase().as_str(),
            "content-length" | "content-type" | "content-encoding" | "transfer-encoding"
        )
    });
}

fn request_error(error: reqwest::Error) -> IrisError {
    if error.is_timeout() {
        return timeout_error();
    }
    if error.is_builder() {
        return IrisError::invalid_input("Invalid HTTP request");
    }
    if error.is_decode() {
        return protocol_error("Invalid HTTP response encoding");
    }
    IrisError::new(ErrorCode::Network, "HTTP transport failed").retryable(true)
}

fn timeout_error() -> IrisError {
    IrisError::new(ErrorCode::Timeout, "HTTP request timed out").retryable(true)
}
fn protocol_error(message: &str) -> IrisError {
    IrisError::new(ErrorCode::Protocol, message)
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::{
        io::{AsyncReadExt, AsyncWriteExt},
        net::{TcpListener, TcpStream},
    };

    #[test]
    fn order_ipv4_first_preserves_order_within_each_address_family() {
        let first_ipv4 = SocketAddr::from(([192, 0, 2, 2], 0));
        let second_ipv4 = SocketAddr::from(([192, 0, 2, 1], 0));
        let first_ipv6 = SocketAddr::from(([0x2001, 0xdb8, 0, 0, 0, 0, 0, 2], 0));
        let second_ipv6 = SocketAddr::from(([0x2001, 0xdb8, 0, 0, 0, 0, 0, 1], 0));

        assert_eq!(
            order_ipv4_first([first_ipv6, first_ipv4, second_ipv6, second_ipv4]),
            [first_ipv4, second_ipv4, first_ipv6, second_ipv6],
        );
        assert_eq!(
            order_ipv4_first([first_ipv6, second_ipv6]),
            [first_ipv6, second_ipv6],
        );
    }

    #[test]
    fn build_http_client_accepts_transport_configuration() {
        assert!(build_http_client().is_ok());
    }

    async fn receive(stream: &mut TcpStream) -> String {
        let mut request = Vec::new();
        while !request.ends_with(b"\r\n\r\n") {
            request.push(stream.read_u8().await.unwrap());
        }
        String::from_utf8(request).unwrap().to_ascii_lowercase()
    }

    #[tokio::test]
    async fn loopback_request_checks_redirect_before_forwarding_headers() {
        let first = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let second = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let first_url = format!("http://{}/start", first.local_addr().unwrap());
        let second_url = format!("http://{}/media", second.local_addr().unwrap());
        let location = second_url.clone();
        let server = tokio::spawn(async move {
            let (mut stream, _) = first.accept().await.unwrap();
            let first_request = receive(&mut stream).await;
            assert!(first_request.starts_with("get /start?q=one+two http/1.1"));
            assert!(first_request.contains("authorization: bearer dummy"));
            stream.write_all(format!("HTTP/1.1 302 Found\r\nLocation: {location}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").as_bytes()).await.unwrap();
            let (mut redirected, _) = second.accept().await.unwrap();
            let second_request = receive(&mut redirected).await;
            assert!(second_request.starts_with("get /media http/1.1"));
            assert!(!second_request.contains("authorization:"));
            assert!(second_request.contains("range: bytes=0-1"));
            redirected.write_all(b"HTTP/1.1 206 Partial Content\r\nContent-Length: 2\r\nSet-Cookie: a=1\r\nSet-Cookie: b=2\r\nConnection: close\r\n\r\nOK").await.unwrap();
        });
        let mut request = HttpRequest::get(first_url);
        request.timeout = Some(Duration::from_secs(3));
        request.query.push(("q".into(), "one two".into()));
        request
            .headers
            .insert("Authorization".into(), "Bearer dummy".into());
        request.headers.insert("Range".into(), "bytes=0-1".into());
        let response = ReqwestHttpFetcher::new()
            .unwrap()
            .send(request)
            .await
            .unwrap();
        assert_eq!(response.status, 206);
        assert_eq!(response.body.as_ref(), b"OK");
        let cookies = response.headers.get_all(header::SET_COOKIE);
        assert_eq!(cookies.iter().count(), 2);
        assert!(cookies.iter().all(header::HeaderValue::is_sensitive));
        assert_eq!(response.final_url.as_deref(), Some(second_url.as_str()));
        server.await.unwrap();
    }

    #[tokio::test]
    async fn redirect_to_large_media_stops_without_draining_body() {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let origin = format!("http://{}", listener.local_addr().unwrap());
        let final_url = format!("{origin}/media");
        let location = final_url.clone();
        let server = tokio::spawn(async move {
            let (mut first, _) = listener.accept().await.unwrap();
            assert!(receive(&mut first).await.starts_with("get /start http/1.1"));
            let redirect = format!("HTTP/1.1 302 Found\r\nLocation: {location}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
            first.write_all(redirect.as_bytes()).await.unwrap();
            drop(first);

            let (mut media, _) = listener.accept().await.unwrap();
            assert!(receive(&mut media).await.starts_with("get /media http/1.1"));
            media.write_all(concat!(
                "HTTP/1.1 200 OK\r\n",
                "Content-Length: 1073741824\r\n",
                "Content-Type: Application/Octet-Stream; name=media\r\n",
                "Connection: close\r\n\r\n",
            ).as_bytes()).await.unwrap();
            assert!(media.read_u8().await.is_err());
        });

        let mut request = HttpRequest::get(format!("{origin}/start"));
        request.timeout = Some(Duration::from_secs(2));
        request.max_body_bytes = Some(1024);
        let response = ReqwestHttpFetcher::new()
            .unwrap()
            .send(request)
            .await
            .unwrap();
        assert_eq!(response.status, 200);
        assert_eq!(response.final_url.as_deref(), Some(final_url.as_str()));
        assert_eq!(response.headers[header::CONTENT_LENGTH], "1073741824");
        assert!(response.body.is_empty());
        assert!(response.truncated);
        tokio::time::timeout(Duration::from_secs(2), server)
            .await
            .unwrap()
            .unwrap();
    }

    #[tokio::test]
    async fn max_body_bytes_truncates_streaming_response() {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let url = format!("http://{}/text", listener.local_addr().unwrap());
        let server = tokio::spawn(async move {
            let oversized = b"4\r\nabcd\r\n3\r\nefg\r\n0\r\n\r\n".as_slice();
            let exact = b"4\r\nabcd\r\n0\r\n\r\n";
            for wire_body in [oversized, oversized, exact] {
                let (mut stream, _) = listener.accept().await.unwrap();
                receive(&mut stream).await;
                stream.write_all(b"HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n").await.unwrap();
                stream.write_all(wire_body).await.unwrap();
            }
        });

        let fetcher = ReqwestHttpFetcher::new().unwrap();
        for (limit, expected, truncated) in [
            (5, b"abcde".as_slice(), true),
            (4, b"abcd", true),
            (4, b"abcd", false),
        ] {
            let mut request = HttpRequest::get(&url);
            request.timeout = Some(Duration::from_secs(2));
            request.max_body_bytes = Some(limit);
            let response = fetcher.send(request).await.unwrap();
            assert_eq!(response.body.as_ref(), expected);
            assert_eq!(response.truncated, truncated);
        }
        server.await.unwrap();
    }
}
