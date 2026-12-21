use std::{future::Future, pin::Pin, sync::Arc, time::Duration};

use axum::{extract::State, http::StatusCode, Json};
use serde_json::{json, Map, Value};

use crate::AppState;

const CHECK_TIMEOUT: Duration = Duration::from_secs(2);

pub type CheckFuture = Pin<Box<dyn Future<Output = Result<(), String>> + Send>>;

#[derive(Clone)]
pub struct ReadinessCheck {
    pub name: &'static str,
    check: Arc<dyn Fn() -> CheckFuture + Send + Sync>,
}

impl ReadinessCheck {
    pub fn new<F, Fut>(name: &'static str, check: F) -> Self
    where
        F: Fn() -> Fut + Send + Sync + 'static,
        Fut: Future<Output = Result<(), String>> + Send + 'static,
    {
        Self {
            name,
            check: Arc::new(move || Box::pin(check())),
        }
    }
}

pub async fn live() -> Json<Value> {
    Json(json!({ "status": "UP" }))
}

pub async fn ready(State(state): State<AppState>) -> (StatusCode, Json<Value>) {
    let mut dependencies = Map::new();
    let mut healthy = true;
    for dependency in &state.checks {
        let status = match tokio::time::timeout(CHECK_TIMEOUT, (dependency.check)()).await {
            Ok(Ok(())) => "UP".to_string(),
            Ok(Err(error)) => {
                healthy = false;
                error
            }
            Err(_) => {
                healthy = false;
                format!("timed out after {} s", CHECK_TIMEOUT.as_secs())
            }
        };
        dependencies.insert(dependency.name.to_string(), Value::String(status));
    }
    let code = if healthy {
        StatusCode::OK
    } else {
        StatusCode::SERVICE_UNAVAILABLE
    };
    let status = if healthy { "UP" } else { "DOWN" };
    (
        code,
        Json(json!({ "status": status, "dependencies": dependencies })),
    )
}
