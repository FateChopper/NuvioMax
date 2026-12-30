//! Downloads large files that are known beforehand, such as AI models.

use std::path::Path;
use std::time::{Duration, Instant};

use anyhow::{Context, Result, bail, ensure};
use reqwest::{Client, StatusCode, header};
use sha2::{Digest, Sha256};
use tokio::io::{AsyncReadExt, AsyncWriteExt};

/// What has to stay free on the disk besides.
const SPARE: u64 = 500_000_000;
pub const BROKE_OFF: &str = "The download didn't finish. Check your connection and try again.";

/// Loads `url` into `file`, which has to be `size` bytes and to have this SHA-256 `sum`. It goes on where an earlier
/// download stopped, and `tell` gets the part that is here in percent. `no_room` is the problem when the disk is full.
pub async fn get(
    client: &Client,
    url: &str,
    file: &Path,
    known: (u64, &str),
    no_room: &'static str,
    tell: impl Fn(u64),
) -> Result<()> {
    get_at_pace(client, url, file, known, u64::MAX, no_room, tell).await
}

/// The same with at most `pace` bytes a second, for something that nobody waits for while a video plays.
pub async fn get_at_pace(
    client: &Client,
    url: &str,
    file: &Path,
    (size, sum): (u64, &str),
    pace: u64,
    no_room: &'static str,
    tell: impl Fn(u64),
) -> Result<()> {
    let folder = file.parent().context("The file has a folder")?;
    tokio::fs::create_dir_all(folder).await.context(no_room)?;
    let part = file.with_extension("part");
    let mut out =
        tokio::fs::OpenOptions::new().create(true).read(true).append(true).open(&part).await.context(no_room)?;
    let (mut hash, mut have) = (Sha256::new(), 0u64);
    let mut buffer = vec![0; 1 << 20];
    loop {
        let count = out.read(&mut buffer).await?;
        if count == 0 {
            break;
        }
        hash.update(&buffer[..count]);
        have += count as u64;
    }
    if have > size {
        (hash, have) = (Sha256::new(), 0);
        out.set_len(0).await?;
    }
    if fs4::available_space(folder).is_ok_and(|free| free < size - have + SPARE.min(size)) {
        bail!(no_room);
    }
    if have < size {
        // The client's own limit is for short answers.
        let ask =
            client.get(url).timeout(Duration::from_secs(24 * 3600)).header(header::RANGE, format!("bytes={have}-"));
        let mut answer = ask.send().await.ok().context(BROKE_OFF)?;
        ensure!(answer.status().is_success(), BROKE_OFF);
        if have > 0 && answer.status() != StatusCode::PARTIAL_CONTENT {
            (hash, have) = (Sha256::new(), 0);
            out.set_len(0).await?;
        }
        let mut told = Instant::now() - Duration::from_secs(1);
        let (began, mut came) = (Instant::now(), 0);
        while let Some(chunk) = tokio::time::timeout(Duration::from_secs(60), answer.chunk())
            .await
            .ok()
            .and_then(Result::ok)
            .context(BROKE_OFF)?
        {
            have += chunk.len() as u64;
            ensure!(have <= size, BROKE_OFF);
            hash.update(&chunk);
            out.write_all(&chunk).await.context(no_room)?;
            if told.elapsed() > Duration::from_millis(400) {
                told = Instant::now();
                tell(have * 100 / size);
            }
            came += chunk.len() as u64;
            let due = Duration::from_secs_f64(came as f64 / pace as f64);
            let early = due.saturating_sub(began.elapsed());
            // Even a sleep of nothing takes a millisecond.
            if !early.is_zero() {
                tokio::time::sleep(early).await;
            }
        }
    }
    out.flush().await.context(no_room)?;
    out.sync_all().await.context(no_room)?;
    drop(out);
    ensure!(have == size, BROKE_OFF);
    let found: String = hash.finalize().iter().map(|byte| format!("{byte:02x}")).collect();
    if found != sum {
        // Not the file that was promised, so there is nothing to go on with.
        let _ = tokio::fs::remove_file(&part).await;
        bail!(BROKE_OFF);
    }
    tokio::fs::rename(&part, file).await.context(no_room)?;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{Read, Write};

    /// Answers one request, with everything or with the part that was asked for.
    fn server(contents: &'static [u8], whole: bool) -> (String, std::thread::JoinHandle<String>) {
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let address = format!("http://{}/file", listener.local_addr().unwrap());
        let served = std::thread::spawn(move || {
            let mut stream = listener.accept().unwrap().0;
            let mut request = [0; 4096];
            let count = stream.read(&mut request).unwrap();
            let request = String::from_utf8_lossy(&request[..count]).to_lowercase();
            let range = request.lines().find_map(|line| line.strip_prefix("range: ")).unwrap().to_owned();
            let from = range.trim_start_matches("bytes=").trim_end_matches('-').parse::<usize>().unwrap();
            let (status, body) = if whole { ("200 OK", contents) } else { ("206 Partial Content", &contents[from..]) };
            write!(stream, "HTTP/1.1 {status}\r\ncontent-length: {}\r\nconnection: close\r\n\r\n", body.len()).unwrap();
            stream.write_all(body).unwrap();
            range
        });
        (address, served)
    }

    #[tokio::test]
    async fn a_download_goes_on_where_it_stopped() {
        const CONTENTS: &[u8] = b"a very large model";
        let sum: String = Sha256::digest(CONTENTS).iter().map(|byte| format!("{byte:02x}")).collect();
        let folder = tempfile::tempdir().unwrap();
        let file = folder.path().join("ask").join("model.gguf");
        let client = Client::builder().no_proxy().build().unwrap();
        for (before, whole) in [(&CONTENTS[..6], false), (&CONTENTS[..6], true), (b"", true)] {
            std::fs::create_dir_all(file.parent().unwrap()).unwrap();
            std::fs::write(file.with_extension("part"), before).unwrap();
            let (address, served) = server(CONTENTS, whole);
            get(&client, &address, &file, (CONTENTS.len() as u64, &sum), "", |_| {}).await.unwrap();
            assert_eq!(served.join().unwrap(), format!("bytes={}-", before.len()));
            assert_eq!(std::fs::read(&file).unwrap(), CONTENTS);
            assert!(!file.with_extension("part").exists());
        }
        // As slowly as it has to be.
        let (address, _served) = server(CONTENTS, true);
        let began = Instant::now();
        let file = folder.path().join("slow.gguf");
        get_at_pace(&client, &address, &file, (CONTENTS.len() as u64, &sum), 60, "", |_| {}).await.unwrap();
        assert!(began.elapsed() >= Duration::from_millis(290));
        // Something else than the promised file is not kept.
        let (address, _served) = server(b"another large thing", true);
        assert!(get(&client, &address, &folder.path().join("other.gguf"), (19, &sum), "", |_| {}).await.is_err());
        assert!(!folder.path().join("other.gguf").exists() && !folder.path().join("other.part").exists());
    }
}
