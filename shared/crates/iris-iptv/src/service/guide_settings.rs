use super::{IptvService, unknown_source};
use iris_model::{IptvChannelMapping, IrisError, validate_epg_offset};

impl IptvService {
    pub fn set_epg_offset(&self, source_id: &str, offset_hours: i32) -> Result<(), IrisError> {
        validate_epg_offset(offset_hours)?;
        let mut state = self.state.lock();
        let config = state
            .configs
            .get_mut(source_id)
            .ok_or_else(unknown_source)?;
        self.persistence.set_epg_offset(source_id, offset_hours)?;
        config.epg_offset_hours = offset_hours;
        if let Some(saved) = state.sources.get_mut(source_id) {
            saved.config.epg_offset_hours = offset_hours;
        }
        Ok(())
    }

    pub fn list_channel_mappings(
        &self,
        source_id: &str,
    ) -> Result<Vec<IptvChannelMapping>, IrisError> {
        self.require_source(source_id)?;
        self.persistence.list_channel_mappings(source_id)
    }

    pub fn set_channel_mapping(
        &self,
        source_id: &str,
        channel_id: &str,
        epg_channel_id: &str,
    ) -> Result<(), IrisError> {
        self.require_source(source_id)?;
        if channel_id.trim().is_empty() || epg_channel_id.trim().is_empty() {
            return Err(IrisError::invalid_input("Channel IDs are required"));
        }
        self.persistence
            .set_channel_mapping(source_id, channel_id, epg_channel_id)
    }

    pub fn delete_channel_mapping(
        &self,
        source_id: &str,
        channel_id: &str,
    ) -> Result<bool, IrisError> {
        self.require_source(source_id)?;
        if channel_id.trim().is_empty() {
            return Err(IrisError::invalid_input("Channel ID is required"));
        }
        self.persistence
            .delete_channel_mapping(source_id, channel_id)
    }

    fn require_source(&self, id: &str) -> Result<(), IrisError> {
        if self.state.lock().configs.contains_key(id) {
            Ok(())
        } else {
            Err(unknown_source())
        }
    }
}
