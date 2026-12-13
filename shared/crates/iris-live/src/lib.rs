pub mod danmaku;
pub mod danmaku_client;
pub mod fixtures;
pub mod registry;
pub mod sites;

pub use danmaku_client::spawn_live_danmaku;
pub use registry::{LivePlatformAdapter, LiveService};
pub use sites::douyu::LiveDouyuPlayback;

#[cfg(test)]
mod tests;
