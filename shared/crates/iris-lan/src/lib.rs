//! Cross-platform LAN collaboration, browser remote control, credential-free record sync,
//! and DLNA casting/DMR receiver for Irisoptic.

pub mod dlna;
pub mod events;
pub mod remote_ui;
pub mod server;
pub mod sync;

#[cfg(test)]
mod tests;

pub use dlna::{
    AV_TRANSPORT_URN, DlnaDeviceInfo, DlnaSoapAction, MEDIA_RENDERER_URN,
    build_av_transport_action_args, build_av_transport_scpd_xml, build_device_description_xml,
    build_soap_fault_xml, build_soap_response_xml, cast_to_dlna_renderer, discover_dlna_renderers,
    inspect_dlna_renderer, parse_av_transport_soap,
};
pub use events::{LanEvent, PushPayload, RemoteControlCommand};
pub use server::{LanServer, LanServerHandle, SyncImportRequest};
pub use sync::{
    SYNC_SCHEMA_VERSION, SyncMergeReport, SyncMode, SyncSnapshot, export_sync_snapshot,
    merge_sync_snapshot, verify_snapshot_no_secrets,
};
