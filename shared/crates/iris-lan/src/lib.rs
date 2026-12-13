pub mod dlna;
pub mod search_input;
pub mod server;
mod service_description;
pub mod ssdp;
pub mod sync;
mod xml;

use std::net::IpAddr;

use iris_model::{ErrorCode, IrisError};

fn check_bind_address(ip: IpAddr) -> Result<(), IrisError> {
    if ip.is_unspecified() || ip.is_multicast() {
        return Err(IrisError::invalid_input(
            "A specific unicast LAN address is required",
        ));
    }
    Ok(())
}

fn network_error(message: &'static str) -> IrisError {
    IrisError::new(ErrorCode::Network, message)
}
