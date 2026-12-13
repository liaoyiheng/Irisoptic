use std::{error::Error, path::PathBuf};

use iris_integration::{FIXTURE, bridge_capture, check_fixture};

fn main() -> Result<(), Box<dyn Error>> {
    let mut args = std::env::args_os().skip(1);
    let command = args
        .next()
        .ok_or("Usage: iris-integration capture <capture.json> [fixture.json]")?;
    if command != "capture" {
        return Err("Expected the capture command".into());
    }
    let path = PathBuf::from(args.next().ok_or("Expected capture output path")?);
    let fixture = match args.next() {
        Some(file) => std::fs::read_to_string(file)?,
        None => FIXTURE.into(),
    };
    if args.next().is_some() {
        return Err("Unexpected argument".into());
    }
    let cache = tempfile::tempdir()?;
    let capture = bridge_capture(cache.path(), &fixture)?;
    check_fixture(&capture, &fixture)?;
    std::fs::write(&path, serde_json::to_vec_pretty(&capture)?)?;
    println!(
        "Wrote matching Android and Windows playback projections to {}",
        path.display()
    );
    Ok(())
}
