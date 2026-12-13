use std::time::Duration;

use async_trait::async_trait;
use iris_model::{
    ErrorCode, HttpFetcher, HttpHeaders, HttpMethod, HttpRequest, HttpResponse, IrisError,
};
use parking_lot::Mutex;

use crate::client::{DEFAULT_HTTP_TIMEOUT, cancellable};

#[derive(Clone)]
pub struct MockRoute {
    pub method: HttpMethod,
    pub path: String,
    pub headers: HttpHeaders,
    pub delay: Duration,
    pub response: Result<HttpResponse, IrisError>,
}

impl MockRoute {
    pub fn new(method: HttpMethod, path: impl Into<String>, response: HttpResponse) -> Self {
        Self {
            method,
            path: path.into(),
            headers: HttpHeaders::new(),
            delay: Duration::ZERO,
            response: Ok(response),
        }
    }
}

#[derive(Clone)]
pub struct RecordedRequest {
    pub method: HttpMethod,
    pub path: String,
    pub url: String,
    pub headers: HttpHeaders,
    pub body: Option<iris_model::HttpBody>,
}

#[derive(Default)]
pub struct MockHttpFetcher {
    routes: Mutex<Vec<MockRoute>>,
    requests: Mutex<Vec<RecordedRequest>>,
}

impl MockHttpFetcher {
    pub fn new() -> Self {
        Self::default()
    }
    pub fn add_route(&self, route: MockRoute) {
        self.routes.lock().push(route);
    }
    pub fn requests(&self) -> Vec<RecordedRequest> {
        self.requests.lock().clone()
    }

    pub fn assert_requested(&self, method: HttpMethod, path: &str, expected_count: usize) {
        let count = self
            .requests
            .lock()
            .iter()
            .filter(|request| request.method == method && request.path == path)
            .count();
        assert_eq!(count, expected_count, "mock request count did not match");
    }

    async fn respond(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let url = request.resolved_url()?;
        let record = RecordedRequest {
            method: request.method,
            path: url.path().to_owned(),
            url: url.as_str().to_owned(),
            headers: request.headers,
            body: request.body,
        };
        let route = self
            .routes
            .lock()
            .iter()
            .rev()
            .find(|route| matches_route(route, &record))
            .cloned();
        self.requests.lock().push(record);
        let route = route.ok_or_else(|| {
            IrisError::new(ErrorCode::Protocol, "No HTTP mock matched the request")
        })?;
        if !route.delay.is_zero() {
            tokio::time::sleep(route.delay).await;
        }
        route.response.map(|mut response| {
            response.final_url.get_or_insert(url.into());
            response
        })
    }
}

fn matches_route(route: &MockRoute, request: &RecordedRequest) -> bool {
    route.method == request.method
        && route.path == request.path
        && route.headers.iter().all(|(name, value)| {
            request.headers.iter().any(|(actual_name, actual_value)| {
                actual_name.eq_ignore_ascii_case(name) && actual_value == value
            })
        })
}

#[async_trait]
impl HttpFetcher for MockHttpFetcher {
    async fn send(&self, request: HttpRequest) -> Result<HttpResponse, IrisError> {
        let cancel = request.cancel.clone();
        let timeout = request.timeout.unwrap_or(DEFAULT_HTTP_TIMEOUT);
        cancellable(&cancel, timeout, self.respond(request)).await
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use iris_model::CancellationToken;

    #[tokio::test]
    async fn matches_method_path_and_headers_and_records_requests() {
        let mock = MockHttpFetcher::new();
        let mut route = MockRoute::new(
            HttpMethod::Post,
            "/lookup",
            HttpResponse::new(201, "fixture"),
        );
        route.headers.insert("X-Key".into(), "fixture".into());
        mock.add_route(route);
        let mut request = HttpRequest::new(HttpMethod::Post, "https://example.invalid/lookup");
        request.headers.insert("x-key".into(), "fixture".into());
        request.query.push(("text".into(), "字".into()));
        assert_eq!(mock.send(request.clone()).await.ok().unwrap().status, 201);
        request.method = HttpMethod::Get;
        assert_eq!(
            mock.send(request).await.err().unwrap().code,
            ErrorCode::Protocol
        );
        mock.assert_requested(HttpMethod::Post, "/lookup", 1);
        assert!(mock.requests()[0].url.ends_with("?text=%E5%AD%97"));
    }

    #[tokio::test]
    async fn delayed_response_respects_deadlines_and_cancellation() {
        let mock = MockHttpFetcher::new();
        let mut route = MockRoute::new(HttpMethod::Get, "/slow", HttpResponse::new(200, "fixture"));
        route.delay = Duration::from_secs(60);
        mock.add_route(route);
        let mut request = HttpRequest::get("https://example.invalid/slow");
        request.timeout = Some(Duration::from_millis(1));
        assert_eq!(
            mock.send(request.clone()).await.err().unwrap().code,
            ErrorCode::Timeout
        );
        let cancel = CancellationToken::new();
        request.cancel = cancel.clone();
        request.timeout = None;
        let (result, ()) = tokio::join!(mock.send(request), async {
            tokio::task::yield_now().await;
            cancel.cancel();
        });
        assert_eq!(result.err().unwrap().code, ErrorCode::Cancelled);
        mock.assert_requested(HttpMethod::Get, "/slow", 2);
    }
}
