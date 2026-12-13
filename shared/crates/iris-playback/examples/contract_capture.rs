use iris_playback::{
    LineSwitchRequest, PlaybackInput, PlaybackSessionReducer, capture_line_switch,
};
use serde::Deserialize;
use serde_json::json;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Fixture {
    steps: Vec<Step>,
    line_switch_cases: Vec<LineSwitchRequest>,
}

#[derive(Deserialize)]
struct Step {
    input: PlaybackInput,
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let fixture = std::env::args()
        .nth(1)
        .map(std::fs::read_to_string)
        .transpose()?;
    let fixture: Fixture = serde_json::from_str(fixture.as_deref().unwrap_or(include_str!(
        "../../../../docs/rebuild/fixtures/playback-contract.json"
    )))?;
    let mut reducer = PlaybackSessionReducer::initial();
    let initial = reducer.state().clone();
    let steps: Vec<_> = fixture
        .steps
        .into_iter()
        .map(|step| reducer.apply(step.input))
        .collect();
    let cases = fixture
        .line_switch_cases
        .into_iter()
        .map(capture_line_switch)
        .collect::<Result<Vec<_>, _>>()
        .map_err(|_| "fixture requires manual episode selection")?;
    println!(
        "{}",
        json!({"initial": initial, "steps": steps, "lineSwitchCases": cases})
    );
    Ok(())
}
