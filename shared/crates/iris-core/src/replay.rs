use iris_model::IrisError;
use iris_playback::{
    LineSwitchRequest, PlaybackInput, PlaybackSessionReducer, capture_line_switch,
};
use serde::Deserialize;
use serde_json::{Value, json};

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Fixture {
    steps: Vec<FixtureStep>,
    line_switch_cases: Vec<LineSwitchRequest>,
}

#[derive(Deserialize)]
struct FixtureStep {
    input: PlaybackInput,
}

pub fn playback_contract_replay(fixture_json: &str) -> Result<String, IrisError> {
    let fixture = serde_json::from_str(fixture_json)
        .map_err(|_| IrisError::invalid_input("Invalid playback contract fixture"))?;
    Ok(replay(fixture)?.to_string())
}

fn replay(fixture: Fixture) -> Result<Value, IrisError> {
    let mut player = PlaybackSessionReducer::initial();
    let initial = player.state().clone();
    let steps: Vec<_> = fixture
        .steps
        .into_iter()
        .map(|step| player.apply(step.input))
        .collect();
    let line_switches = fixture
        .line_switch_cases
        .into_iter()
        .map(|request| {
            capture_line_switch(request).map_err(|_| {
                IrisError::invalid_input("Fixture line switch requires an episode selection")
            })
        })
        .collect::<Result<Vec<_>, _>>()?;
    Ok(json!({"initial": initial, "steps": steps, "lineSwitchCases": line_switches}))
}
