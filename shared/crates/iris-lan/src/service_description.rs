type Arguments = &'static [(&'static str, &'static str)];

const ACTIONS: &[(&str, Arguments, Arguments)] = &[
    (
        "SetAVTransportURI",
        &[
            ("CurrentURI", "AVTransportURI"),
            ("CurrentURIMetaData", "AVTransportURIMetaData"),
        ],
        &[],
    ),
    ("Play", &[("Speed", "TransportPlaySpeed")], &[]),
    ("Pause", &[], &[]),
    ("Stop", &[], &[]),
    (
        "Seek",
        &[
            ("Unit", "A_ARG_TYPE_SeekMode"),
            ("Target", "A_ARG_TYPE_SeekTarget"),
        ],
        &[],
    ),
    (
        "GetTransportInfo",
        &[],
        &[
            ("CurrentTransportState", "TransportState"),
            ("CurrentTransportStatus", "TransportStatus"),
            ("CurrentSpeed", "TransportPlaySpeed"),
        ],
    ),
    (
        "GetPositionInfo",
        &[],
        &[
            ("Track", "CurrentTrack"),
            ("TrackDuration", "CurrentTrackDuration"),
            ("TrackMetaData", "CurrentTrackMetaData"),
            ("TrackURI", "CurrentTrackURI"),
            ("RelTime", "RelativeTimePosition"),
            ("AbsTime", "AbsoluteTimePosition"),
            ("RelCount", "RelativeCounterPosition"),
            ("AbsCount", "AbsoluteCounterPosition"),
        ],
    ),
    (
        "GetCurrentTransportActions",
        &[],
        &[("Actions", "CurrentTransportActions")],
    ),
];

const VARIABLES: &[(&str, &str)] = &[
    ("A_ARG_TYPE_InstanceID", "ui4"),
    ("A_ARG_TYPE_SeekMode", "string"),
    ("A_ARG_TYPE_SeekTarget", "string"),
    ("AVTransportURI", "string"),
    ("AVTransportURIMetaData", "string"),
    ("TransportState", "string"),
    ("TransportStatus", "string"),
    ("TransportPlaySpeed", "string"),
    ("CurrentTrack", "ui4"),
    ("CurrentTrackDuration", "string"),
    ("CurrentTrackMetaData", "string"),
    ("CurrentTrackURI", "string"),
    ("RelativeTimePosition", "string"),
    ("AbsoluteTimePosition", "string"),
    ("RelativeCounterPosition", "i4"),
    ("AbsoluteCounterPosition", "i4"),
    ("CurrentTransportActions", "string"),
];

pub(crate) fn document() -> String {
    use std::fmt::Write as _;
    let mut xml = String::from(
        r#"<?xml version="1.0"?><scpd xmlns="urn:schemas-upnp-org:service-1-0"><specVersion><major>1</major><minor>0</minor></specVersion><actionList>"#,
    );
    for (action, input, output) in ACTIONS {
        write!(xml, "<action><name>{action}</name><argumentList>").expect("string write");
        argument(&mut xml, "in", "InstanceID", "A_ARG_TYPE_InstanceID");
        for (direction, entries) in [("in", input), ("out", output)] {
            for (name, variable) in *entries {
                argument(&mut xml, direction, name, variable);
            }
        }
        xml.push_str("</argumentList></action>");
    }
    xml.push_str("</actionList><serviceStateTable>");
    for (variable, kind) in VARIABLES {
        write!(
            xml,
            "<stateVariable sendEvents=\"no\"><name>{variable}</name><dataType>{kind}</dataType>"
        )
        .expect("string write");
        if *variable == "A_ARG_TYPE_SeekMode" {
            xml.push_str(
                "<allowedValueList><allowedValue>REL_TIME</allowedValue></allowedValueList>",
            );
        }
        xml.push_str("</stateVariable>");
    }
    xml.push_str("</serviceStateTable></scpd>");
    xml
}

fn argument(xml: &mut String, direction: &str, name: &str, variable: &str) {
    use std::fmt::Write as _;
    write!(xml, "<argument><name>{name}</name><direction>{direction}</direction><relatedStateVariable>{variable}</relatedStateVariable></argument>")
        .expect("string write");
}
