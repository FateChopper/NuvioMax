//! Stands between a live channel and the player. When the server hangs up or falls silent, it connects again and goes on
//! where the channel was, so the player only sees one connection that never ends.

use std::collections::HashSet;
use std::net::Ipv4Addr;
use std::sync::{Arc, LazyLock, Mutex, PoisonError};
use std::time::Duration;

use anyhow::Result;
use axum::Router;
use axum::body::{Body, Bytes};
use axum::extract::{Request, State};
use axum::http::{HeaderMap, HeaderValue, StatusCode, header};
use axum::response::Response;
use futures_util::stream;
use reqwest::{Client, Url};
use tokio::sync::oneshot;
use tokio::time::{Instant, sleep, timeout};

use super::splice::{Elsewhere, PACKET, Splice};

/// A channel that sends nothing for this long has fallen silent.
const SILENT: Duration = Duration::from_secs(4);
/// The first answer can take longer: some servers only then start to fetch the channel.
const FIRST: Duration = Duration::from_secs(20);
/// How long it tries to connect again.
const TRIES_FOR: Duration = Duration::from_secs(40);
/// What was there already comes in one go. A server that takes longer over it has begun its clock again.
const REPEATS_FOR: Duration = Duration::from_secs(2);
/// The link is no longer good, so asking again doesn't help. Others, such as 403, also come while the old connection
/// still counts.
const OVER: [u16; 3] = [401, 404, 410];
const PAUSES: [u64; 5] = [0, 500, 1000, 2000, 3000];

/// Android's player.
const ONE_CLOCK: bool = cfg!(target_os = "android");

/// Servers and endings of addresses that turned out to be something else than one long stream, such as HLS.
static OTHERS: LazyLock<Mutex<HashSet<String>>> = LazyLock::new(Mutex::default);

pub struct Line {
    pub address: String,
    _end: oneshot::Sender<()>,
}

struct Channel {
    client: Client,
    url: Url,
    path: String,
    /// The player can't go on with another clock, so the line ends there and the player opens a new one.
    one_clock: bool,
}

/// Whether a channel at this address may be one long stream.
fn is_long(url: &Url) -> bool {
    let path = url.path().to_ascii_lowercase();
    matches!(url.scheme(), "http" | "https")
        && ![".m3u8", ".m3u", ".mpd"].iter().any(|end| path.ends_with(end))
        && !OTHERS.lock().unwrap_or_else(PoisonError::into_inner).contains(&kind(url))
}

fn kind(url: &Url) -> String {
    let ending = url.path().rsplit('/').next().and_then(|name| name.rsplit_once('.')).map_or("", |(_, ending)| ending);
    format!("{}|{ending}", url.host_str().unwrap_or_default())
}

impl Line {
    /// A line to a channel, unless the player does better alone. It ends when it is dropped.
    pub fn to(url: &str) -> Option<Self> {
        let url = Url::parse(url).ok().filter(is_long)?;
        Self::open(url).inspect_err(|error| eprintln!("Playing without a line: {error}")).ok()
    }

    fn open(url: Url) -> Result<Self> {
        let listener = std::net::TcpListener::bind((Ipv4Addr::LOCALHOST, 0))?;
        listener.set_nonblocking(true)?;
        let path = format!("/{:032x}", rand::random::<u128>());
        let address = format!("http://{}{path}", listener.local_addr()?);
        let client = Client::builder()
            .connect_timeout(Duration::from_secs(5))
            .tcp_nodelay(true)
            // Many of these servers have no valid certificate, and mpv doesn't ask for one either. Android's player does.
            .danger_accept_invalid_certs(!ONE_CLOCK)
            .build()?;
        let router =
            Router::new().fallback(serve).with_state(Arc::new(Channel { client, url, path, one_clock: ONE_CLOCK }));
        let runtime = tokio::runtime::Builder::new_current_thread().enable_all().build()?;
        let (end, ended) = oneshot::channel::<()>();
        std::thread::Builder::new().name("live line".into()).spawn(move || {
            runtime.block_on(async {
                let Ok(listener) = tokio::net::TcpListener::from_std(listener) else { return };
                tokio::select! {
                    _ = axum::serve(listener, router) => {}
                    _ = ended => {}
                }
            });
            // Without waiting for a server that is slow to answer.
            runtime.shutdown_background();
        })?;
        Ok(Self { address, _end: end })
    }
}

async fn serve(State(channel): State<Arc<Channel>>, request: Request) -> Response {
    if request.uri().path() != channel.path {
        return empty(StatusCode::NOT_FOUND);
    }
    // The player sends what the playlist asks for, such as a name or a referrer.
    let mut headers = request.headers().clone();
    for own in [header::HOST, header::RANGE, header::CONNECTION] {
        headers.remove(own);
    }
    // It would put names of songs between the packets, which only someone who asked for them can take out again.
    headers.remove("icy-metadata");
    let (answer, first) = match timeout(FIRST, channel.begin(&headers)).await {
        Ok(Ok(found)) => found,
        Ok(Err(Some(status))) => return empty(status),
        _ => return empty(StatusCode::BAD_GATEWAY),
    };
    let long = answer.content_length().is_none() && first.len() > PACKET && (first[0], first[PACKET]) == (0x47, 0x47);
    if !long {
        // The player opens lists and files itself.
        if first.trim_ascii_start().starts_with(b"#EXTM3U") {
            OTHERS.lock().unwrap_or_else(PoisonError::into_inner).insert(kind(&channel.url));
        }
        let mut response = empty(StatusCode::FOUND);
        if let Ok(place) = HeaderValue::from_str(channel.url.as_str()) {
            response.headers_mut().insert(header::LOCATION, place);
        }
        return response;
    }
    let flow =
        Flow { channel, headers, answer: Some(answer), first: Some(first), splice: Splice::default(), held: None };
    let body = Body::from_stream(stream::unfold(flow, |mut flow| async move {
        let bytes = flow.next().await?;
        Some((Ok::<_, std::convert::Infallible>(bytes), flow))
    }));
    let mut response = Response::new(body);
    response.headers_mut().insert(header::CONTENT_TYPE, HeaderValue::from_static("video/mp2t"));
    response
}

fn empty(status: StatusCode) -> Response {
    let mut response = Response::new(Body::empty());
    *response.status_mut() = status;
    response
}

impl Channel {
    async fn ask(&self, headers: &HeaderMap) -> Result<reqwest::Response, Option<StatusCode>> {
        let answer = self.client.get(self.url.clone()).headers(headers.clone()).send().await.map_err(|_| None)?;
        if answer.status().is_success() { Ok(answer) } else { Err(Some(answer.status())) }
    }

    /// Connects, and reads enough to see what it is.
    async fn begin(&self, headers: &HeaderMap) -> Result<(reqwest::Response, Vec<u8>), Option<StatusCode>> {
        let mut answer = self.ask(headers).await?;
        let mut first = Vec::new();
        while first.len() <= PACKET {
            match answer.chunk().await {
                Ok(Some(bytes)) => first.extend_from_slice(&bytes),
                _ => break,
            }
        }
        Ok((answer, first))
    }
}

struct Flow {
    channel: Arc<Channel>,
    headers: HeaderMap,
    answer: Option<reqwest::Response>,
    first: Option<Vec<u8>>,
    splice: Splice,
    /// All of a new connection until something new comes, and when it began.
    held: Option<(Vec<u8>, Instant)>,
}

impl Flow {
    /// What the player gets next. `None` when the channel can't be reached any more.
    async fn next(&mut self) -> Option<Bytes> {
        let mut out = Vec::new();
        if let Some(first) = self.first.take() {
            let _ = self.splice.feed(&first, &mut out);
        }
        let mut lost: Option<Instant> = None;
        let mut tries = 0;
        while out.is_empty() {
            if let Some(answer) = &mut self.answer {
                match timeout(SILENT, answer.chunk()).await {
                    Ok(Ok(Some(bytes))) => {
                        self.take(&bytes, &mut out)?;
                        continue;
                    }
                    _ => self.answer = None,
                }
                self.splice.join();
            }
            // Counted from the last new bytes, so a server that only repeats itself is given up too.
            if lost.get_or_insert_with(Instant::now).elapsed() > TRIES_FOR {
                return None;
            }
            sleep(Duration::from_millis(PAUSES[tries.min(PAUSES.len() - 1)])).await;
            tries += 1;
            let answer = timeout(FIRST, self.channel.ask(&self.headers)).await;
            if matches!(&answer, Ok(Err(Some(status))) if OVER.contains(&status.as_u16())) {
                return None;
            }
            self.answer = answer.ok().and_then(Result::ok);
            self.held = Some((Vec::new(), Instant::now()));
        }
        Some(out.into())
    }

    /// `None` when the channel only goes on with another clock, and the player can't.
    fn take(&mut self, bytes: &[u8], out: &mut Vec<u8>) -> Option<()> {
        let same = self.splice.feed(bytes, out) != Err(Elsewhere);
        let Some((held, since)) = &mut self.held else { return Some(()) };
        held.extend_from_slice(bytes);
        if same && self.splice.is_behind() && since.elapsed() < REPEATS_FOR {
            return Some(());
        }
        if !same || self.splice.is_behind() {
            if self.channel.one_clock {
                return None;
            }
            // The player finds its way on another clock, when it gets all of it.
            self.splice = Splice::default();
            out.clear();
            let _ = self.splice.feed(held, out);
        }
        self.held = None;
        Some(())
    }
}

#[cfg(test)]
mod tests {
    use std::io::{Read, Write};

    use super::super::splice::tests::channel;
    use super::*;

    /// Answers one request after the other and then hangs up.
    fn server(answers: Vec<Vec<u8>>) -> String {
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let address = listener.local_addr().unwrap();
        std::thread::spawn(move || {
            for answer in answers {
                let (mut line, _) = listener.accept().unwrap();
                let _ = line.read(&mut [0; 4096]);
                let _ = line.write_all(&answer);
            }
        });
        format!("http://{address}/live/1")
    }

    fn answer(body: &[u8]) -> Vec<u8> {
        [&b"HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n"[..], body].concat()
    }

    #[tokio::test(flavor = "multi_thread")]
    async fn goes_on_after_the_server_hung_up() {
        let refused = b"HTTP/1.1 503 Busy\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_vec();
        let url = server(vec![answer(&channel(0, 100, 0)), refused, answer(&channel(60, 200, 0))]);
        let line = Line::to(&url).unwrap();
        let (mut got, mut whole) = (Vec::new(), Vec::new());
        Splice::default().feed(&channel(0, 199, 0), &mut whole).unwrap();
        let client = Client::builder().no_proxy().build().unwrap();
        let mut stream = client.get(&line.address).send().await.unwrap();
        // The list of what the channel has comes with each connection.
        let tracks = |bytes: &[u8]| {
            bytes
                .as_chunks::<PACKET>()
                .0
                .iter()
                .filter(|packet| packet[1..3] != [0, 0])
                .copied()
                .collect::<Vec<_>>()
                .concat()
        };
        while tracks(&got).len() < whole.len() {
            got.extend(timeout(Duration::from_secs(10), stream.chunk()).await.unwrap().unwrap().unwrap());
        }
        assert!(tracks(&got).starts_with(&tracks(&whole)));
    }

    #[tokio::test(flavor = "multi_thread")]
    async fn ends_when_the_server_turns_it_down() {
        let refused =
            |status: &str| format!("HTTP/1.1 {status}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").into_bytes();
        // It may be busy with the old connection first.
        let line =
            Line::to(&server(vec![answer(&channel(0, 100, 0)), refused("403 Busy"), refused("404 Gone")])).unwrap();
        let client = Client::builder().no_proxy().build().unwrap();
        let mut stream = client.get(&line.address).send().await.unwrap();
        while timeout(Duration::from_secs(18), stream.chunk()).await.unwrap().unwrap().is_some() {}
    }

    #[test]
    fn another_clock_is_passed_on_whole() {
        let url = Url::parse("http://127.0.0.1/1").unwrap();
        let channel_at = Channel { client: Client::new(), url, path: String::new(), one_clock: false };
        let mut flow = Flow {
            channel: Arc::new(channel_at),
            headers: HeaderMap::new(),
            answer: None,
            first: None,
            splice: Splice::default(),
            held: None,
        };
        let mut out = Vec::new();
        flow.take(&channel(0, 100, 0), &mut out);
        flow.splice.join();
        flow.held = Some((Vec::new(), Instant::now()));
        out.clear();
        // The clock begins again, and the pictures come as fast as they play.
        flow.take(&channel(0, 10, 0), &mut out);
        assert!(out.iter().all(|byte| [0x47, 0, 0x10, 0xFF].contains(byte)));
        flow.held.as_mut().unwrap().1 -= REPEATS_FOR;
        flow.take(&channel(10, 60, 0), &mut out);
        assert!(out.len() > 150 * PACKET && flow.held.is_none());
    }

    #[tokio::test(flavor = "multi_thread")]
    async fn leaves_lists_to_the_player() {
        // With an ending of its own, because what this teaches the app also counts in the other tests.
        let url = server(vec![answer(b"#EXTM3U\n#EXTINF:4,\na.ts\n")]) + ".php";
        let line = Line::to(&url).unwrap();
        let client = Client::builder().no_proxy().redirect(reqwest::redirect::Policy::none()).build().unwrap();
        let told = client.get(&line.address).send().await.unwrap();
        assert_eq!(told.status(), 302);
        assert_eq!(told.headers()["location"], url.as_str());
        // The next time it isn't asked.
        assert!(Line::to(&url).is_none());
        assert!(Line::to("https://example.org/a/list.m3u8?token=1").is_none());
        assert!(Line::to("udp://239.0.0.1:1234").is_none());
    }
}
