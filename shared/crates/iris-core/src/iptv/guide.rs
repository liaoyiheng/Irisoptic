use super::*;

pub(super) fn guide_call(service: &IptvService, method: &str, params: &Value) -> Result<Value, IrisError> {
    let id: String = field(params, "sourceId")?;
    match method {
        "iptv.get_snapshot" => {
            let mut snapshot = json!(service.select_source(&id));
            if snapshot.is_object()
                && let Some(source) = service.sources().iter().find(|s| s.source_id == id)
            {
                snapshot["epgOffsetHours"] = json!(source.epg_offset_hours);
            }
            Ok(json!({"snapshot":snapshot}))
        }
        "iptv.set_epg_offset" => {
            let hours = field(params, "offsetHours")?;
            service.set_epg_offset(&id, hours)?;
            Ok(json!({"sourceId":id,"epgOffsetHours":hours}))
        }
        "iptv.list_channel_mappings" => Ok(json!({"sourceId":id,"mappings":service.list_channel_mappings(&id)?})),
        "iptv.set_channel_mapping" => {
            let channel: String = field(params, "channelId")?;
            let epg: String = field(params, "epgChannelId")?;
            service.set_channel_mapping(&id, &channel, &epg)?;
            Ok(json!({"sourceId":id,"channelId":channel,"epgChannelId":epg,"saved":true}))
        }
        "iptv.delete_channel_mapping" => {
            let channel: String = field(params, "channelId")?;
            let deleted = service.delete_channel_mapping(&id, &channel)?;
            Ok(json!({"sourceId":id,"channelId":channel,"deleted":deleted}))
        }
        _ => Err(unknown_method()),
    }
}
