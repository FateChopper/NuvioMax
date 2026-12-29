//! Like `translate`, with a model of `tools/pack_large.py`: FOLDER has model, source.spm and target.spm.
use std::io::BufRead;

use nuvio_translate::Translator;

fn main() -> anyhow::Result<()> {
    let folder = std::path::PathBuf::from(std::env::args().nth(1).unwrap_or_default());
    let start = std::time::Instant::now();
    let model = std::io::BufReader::new(std::fs::File::open(folder.join("model"))?);
    let read = |name| std::fs::read(folder.join(name));
    let translator = Translator::read_large(model, &read("source.spm")?, &read("target.spm")?)?;
    eprintln!("Read in {:.0?}", start.elapsed());
    let start = std::time::Instant::now();
    let lines = std::io::stdin().lock().lines().collect::<Result<Vec<_>, _>>()?;
    let together = std::env::args().nth(2).and_then(|count| count.parse().ok()).unwrap_or(8);
    for lines in lines.chunks(together) {
        let lines: Vec<_> = lines.iter().map(String::as_str).collect();
        translator.translate(&lines).iter().for_each(|line| println!("{line}"));
    }
    eprintln!("Translated in {:.2?}", start.elapsed());
    Ok(())
}
