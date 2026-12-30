//! Everything read from the user's add-ons, and how the other services read a response.

use std::collections::BTreeSet;
use std::time::Duration;

use anyhow::{Context, Result, bail};
use futures_util::StreamExt;
use futures_util::stream::FuturesUnordered;
use nuvio_core::addons::{AddonManifest, normalize_manifest_url, resource_url};
use nuvio_core::catalog::{CatalogPage, MetaPreview, catalog_url};
use nuvio_core::streams::{Stream, StreamSubtitle, parse_streams};
use reqwest::{Client, Response};
use serde_json::Value;
use tokio::time::Instant;

use crate::store::Addon;
use crate::titles::{Details, Title};

const MAX_RESPONSE: usize = 24 * 1024 * 1024;
/// How long an add-on may think about a title before the next one is asked too.
const HEAD_START: Duration = Duration::from_secs(1);
/// How long an answer is kept back for an add-on that stands before it in the list and still thinks.
const PATIENCE: Duration = Duration::from_secs(2);

/// An enabled add-on with its manifest read.
#[derive(Debug, Clone)]
pub struct Source {
    pub manifest: AddonManifest,
}

#[derive(Debug, Clone, PartialEq)]
pub struct CatalogRequest {
    pub addon: String,
    pub kind: String,
    pub id: String,
    pub name: String,
    pub genre: Option<String>,
}

impl CatalogRequest {
    /// What stays the same for this catalog between runs.
    pub fn key(&self) -> String {
        format!("{}|{}|{}", self.addon, self.kind, self.id)
    }

    /// What stands behind the name: what the list holds, or the media server it is on. Nothing, if the name says it.
    pub fn of(&self) -> String {
        let of = crate::servers::name_of(&self.addon).unwrap_or_else(|| crate::home::kind_name(&self.kind).to_owned());
        let (name, end) = (self.name.to_lowercase(), of.to_lowercase());
        let said = name.strip_suffix(&end).is_some_and(|before| before.is_empty() || before.ends_with(' '));
        if said { String::new() } else { of }
    }

    pub fn whole_name(&self) -> String {
        format!("{} {}", self.name, self.of()).trim_end().to_owned()
    }
}

/// The public poster of the title with this IMDb id.
pub fn imdb_poster(id: &str) -> String {
    format!("https://images.metahub.space/poster/medium/{id}/img")
}

pub fn client() -> Client {
    client_as(concat!("NuvioMax/", env!("CARGO_PKG_VERSION")))
}

pub fn client_as(name: &str) -> Client {
    Client::builder()
        .user_agent(name)
        .connect_timeout(Duration::from_secs(8))
        .timeout(Duration::from_secs(25))
        .build()
        .expect("the network client has a fixed, valid setup")
}

/// Reads what is at an address, refusing an answer that is too large to be what was asked for.
pub async fn fetch(client: &Client, url: &str, limit: usize) -> Result<Vec<u8>> {
    let response = client.get(url).send().await.map_err(|_| Unreached)?;
    if !response.status().is_success() {
        bail!("The server answered {}", response.status().as_u16());
    }
    Ok(body(response, limit).await?)
}

/// Nothing answers there, or there is no network.
#[derive(Debug)]
pub struct Unreached;

impl std::fmt::Display for Unreached {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("The server can't be reached")
    }
}

impl std::error::Error for Unreached {}

pub fn is_unreached(error: &anyhow::Error) -> bool {
    error.is::<Unreached>()
}

/// Why the body of a response couldn't be read.
#[derive(Debug)]
pub enum Unread {
    /// The connection broke off. Without the address, which can hold a key.
    Broken(reqwest::Error),
    TooLarge,
}

impl std::fmt::Display for Unread {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            Self::Broken(error) => error.fmt(f),
            Self::TooLarge => f.write_str("The response is too large"),
        }
    }
}

impl std::error::Error for Unread {}

/// The body of a response, unless it is larger than `limit`.
pub async fn body(mut response: Response, limit: usize) -> Result<Vec<u8>, Unread> {
    let mut body = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(|error| Unread::Broken(error.without_url()))? {
        if body.len() + chunk.len() > limit {
            return Err(Unread::TooLarge);
        }
        body.extend_from_slice(&chunk);
    }
    Ok(body)
}

async fn fetch_text(client: &Client, url: &str) -> Result<String> {
    if crate::servers::is_server(url) {
        return Ok(crate::servers::answer(client, url).await?.to_string());
    }
    if crate::plugins::is_plugin(url) {
        return Ok(crate::plugins::answer(client, url).await?.to_string());
    }
    if crate::usenet::is_usenet(url) {
        return Ok(crate::usenet::answer(client, url).await?.to_string());
    }
    Ok(String::from_utf8_lossy(&fetch(client, url, MAX_RESPONSE).await?).into_owned())
}

pub async fn install(client: &Client, typed: &str) -> Result<Addon> {
    let url = normalize_manifest_url(typed).context("Enter an add-on link first")?;
    let manifest = fetch_text(client, &url).await?;
    AddonManifest::parse(&url, &manifest).map_err(|_| anyhow::anyhow!("That link isn't an add-on"))?;
    Ok(Addon { url, manifest, enabled: true })
}

pub fn enabled(addons: &[Addon]) -> Vec<Source> {
    addons
        .iter()
        .filter(|addon| addon.enabled)
        .filter_map(|addon| Some(Source { manifest: AddonManifest::parse(&addon.url, &addon.manifest).ok()? }))
        .collect()
}

pub fn home_catalogs(sources: &[Source]) -> Vec<CatalogRequest> {
    catalogs(sources, |catalog| catalog.shows_on_home())
}

pub fn search_catalogs(sources: &[Source]) -> Vec<CatalogRequest> {
    catalogs(sources, |catalog| {
        catalog.extra.iter().map(|extra| &extra.name).chain(&catalog.extra_required).any(|name| name == "search")
    })
}

fn catalogs(sources: &[Source], wanted: impl Fn(&nuvio_core::addons::AddonCatalog) -> bool) -> Vec<CatalogRequest> {
    sources
        .iter()
        .flat_map(|source| source.manifest.catalogs.iter().map(move |catalog| (source, catalog)))
        .filter(|(_, catalog)| wanted(catalog))
        .map(|(source, catalog)| CatalogRequest {
            addon: source.manifest.transport_url.clone(),
            kind: catalog.r#type.clone(),
            id: catalog.id.clone(),
            name: catalog.name.clone(),
            genre: catalog.required_genre_default().map(str::to_owned),
        })
        .collect()
}

/// The start of a catalog, or what it finds.
pub async fn catalog(client: &Client, request: &CatalogRequest, search: Option<&str>) -> Result<Vec<Title>> {
    Ok(page(client, request, search, 0, Some(60)).await?.0)
}

/// A catalog from its `skip`th entry on, and how many entries the add-on sent.
pub async fn page(
    client: &Client,
    request: &CatalogRequest,
    search: Option<&str>,
    skip: u32,
    limit: Option<u32>,
) -> Result<(Vec<Title>, u32)> {
    let genre = request.genre.as_deref().filter(|_| search.is_none());
    let url = catalog_url(&request.addon, &request.kind, &request.id, genre, search, Some(skip));
    let page = CatalogPage::parse(&fetch_text(client, &url).await?, limit)
        .map_err(|_| anyhow::anyhow!("The add-on's list can't be read"))?;
    Ok((page.items.into_iter().map(Title::from).collect(), page.raw_item_count as u32))
}

/// The start of a list, without what isn't out by `today`.
pub async fn released(client: &Client, request: &CatalogRequest, today: &str) -> Result<Vec<Title>> {
    let url = catalog_url(&request.addon, &request.kind, &request.id, request.genre.as_deref(), None, Some(0));
    let payload = fetch_text(client, &url).await?;
    let page = CatalogPage::parse(&payload, Some(100))?;
    let mut casts = crate::titles::casts(&payload);
    // Days are written as year-month-day, so they sort by their letters.
    let out = |day: &String| day.get(..10).is_none_or(|day| day <= today);
    let items = page.items.into_iter().filter(|item| item.raw_release_date.as_ref().is_none_or(out));
    let with_cast = |item: MetaPreview| {
        let cast = casts.remove(&item.id).unwrap_or_default();
        Title { cast, ..Title::from(item) }
    };
    Ok(items.map(with_cast).collect())
}

/// The first add-on that knows the title answers for it. One that is slow is no longer waited for alone.
pub async fn details(client: &Client, sources: &[Source], title: &Title) -> Option<Details> {
    let knows = |source: &&Source| source.manifest.supports_resource("meta", &title.kind, &title.id);
    let asks = sources.iter().filter(knows).map(|source| async move {
        let url = resource_url(&source.manifest.transport_url, "meta", &title.kind, &title.id, None);
        Details::parse(&fetch_text(client, &url).await.ok()?, title)
    });
    first_answer(asks, HEAD_START, PATIENCE).await
}

/// The answer of the first one that has any, in their order. The next one is asked as soon as those before it have
/// none, or after `head_start`. Its answer is kept back for up to `patience` while one before it still thinks.
async fn first_answer<T>(
    asks: impl Iterator<Item = impl Future<Output = Option<T>>>,
    head_start: Duration,
    patience: Duration,
) -> Option<T> {
    let mut asks = asks.enumerate();
    let mut running = FuturesUnordered::new();
    // Those that were asked and haven't answered, and the best answer so far with when it is good enough.
    let mut thinking = BTreeSet::new();
    let mut kept: Option<(usize, T, Instant)> = None;
    let mut next = Instant::now();
    let mut more = true;
    loop {
        if kept.as_ref().is_some_and(|(place, ..)| thinking.first().is_none_or(|first| first > place)) {
            return kept.map(|(_, answer, _)| answer);
        }
        // After an answer nobody else has to be asked.
        if kept.is_none() && more && (thinking.is_empty() || next <= Instant::now()) {
            match asks.next() {
                Some((place, ask)) => {
                    thinking.insert(place);
                    running.push(async move { (place, ask.await) });
                    next = Instant::now() + head_start;
                }
                None => more = false,
            }
            continue;
        }
        let until = match &kept {
            Some((.., until)) => Some(*until),
            None => more.then_some(next),
        };
        let answer = match until {
            Some(until) => tokio::time::timeout_at(until, running.next()).await,
            None => Ok(running.next().await),
        };
        match answer {
            Ok(Some((place, answer))) => {
                thinking.remove(&place);
                if let Some(answer) = answer
                    && kept.as_ref().is_none_or(|(known, ..)| place < *known)
                {
                    let until = kept.as_ref().map_or_else(|| Instant::now() + patience, |(.., until)| *until);
                    kept = Some((place, answer, until));
                }
            }
            Ok(None) => return None,
            Err(_) if kept.is_some() => return kept.map(|(_, answer, _)| answer),
            Err(_) => {}
        }
    }
}

pub async fn streams(client: &Client, source: &Source, kind: &str, video: &str) -> Result<Vec<Stream>> {
    let manifest = &source.manifest;
    let url = resource_url(&manifest.transport_url, "stream", kind, video, None);
    parse_streams(&fetch_text(client, &url).await?, &manifest.name, &manifest.id, manifest.logo_url.as_deref())
        .map_err(|_| anyhow::anyhow!("The add-on's streams can't be read"))
}

/// The subtitles of one add-on.
pub async fn subtitles(client: &Client, source: &Source, kind: &str, video: &str) -> Result<Vec<StreamSubtitle>> {
    let url = resource_url(&source.manifest.transport_url, "subtitles", kind, video, None);
    Ok(parse_subtitles(&fetch_text(client, &url).await?, &source.manifest.name))
}

fn parse_subtitles(payload: &str, addon: &str) -> Vec<StreamSubtitle> {
    let root: Value = serde_json::from_str(payload).unwrap_or_default();
    let subtitles = root.get("subtitles").and_then(Value::as_array).cloned().unwrap_or_default();
    subtitles
        .iter()
        .filter_map(|subtitle| {
            let url = subtitle.get("url")?.as_str()?;
            (url.starts_with("https://") || url.starts_with("http://")).then(|| StreamSubtitle {
                url: url.to_owned(),
                language: subtitle.get("lang").and_then(Value::as_str).unwrap_or("und").to_owned(),
                name: Some(addon.to_owned()),
            })
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn subtitles_come_from_the_web_only() {
        let payload = r#"{"subtitles":[{"url":"file:///etc/passwd","lang":"en"},{"url":"https://a.test/1.srt","lang":"el"},{"lang":"en"}]}"#;
        let subtitles = parse_subtitles(payload, "Subs");
        assert_eq!(subtitles.len(), 1);
        assert_eq!(subtitles[0].language, "el");
    }

    #[test]
    fn a_list_says_only_once_what_it_holds() {
        let whole = |name: &str, kind: &str| {
            let (addon, id) = ("https://a.test/manifest.json".into(), "x".into());
            CatalogRequest { addon, kind: kind.into(), id, name: name.into(), genre: None }.whole_name()
        };
        assert_eq!(whole("Popular", "movie"), "Popular films");
        assert_eq!(whole("Popular Films", "movie"), "Popular Films");
        assert_eq!(whole("Films", "movie"), "Films");
        assert_eq!(whole("Miniseries", "series"), "Miniseries series");
    }

    async fn say(after: u64, answer: Option<&str>) -> Option<&str> {
        tokio::time::sleep(Duration::from_millis(after)).await;
        answer
    }

    #[tokio::test]
    async fn a_slow_add_on_holds_no_title_back() {
        let (start, patience) = (Duration::from_millis(100), Duration::from_millis(300));
        let began = Instant::now();
        // The first one is fast enough, so the second is never asked.
        let asked = std::cell::Cell::new(0);
        let asks = [(10, Some("a")), (0, Some("b"))].into_iter().map(|(after, answer)| {
            asked.set(asked.get() + 1);
            say(after, answer)
        });
        assert_eq!((first_answer(asks, start, patience).await, asked.get()), (Some("a"), 1));
        let first = async |answers: &[(u64, Option<&'static str>)]| {
            first_answer(answers.iter().map(|(after, answer)| say(*after, *answer)), start, patience).await
        };
        // One that knows nothing makes room at once, and one that hangs after a while.
        assert_eq!(first(&[(0, None), (5000, Some("a")), (0, Some("b"))]).await, Some("b"));
        assert!(began.elapsed() < Duration::from_millis(2000));
        // It still counts when nobody else knows the title.
        assert_eq!(first(&[(200, Some("a")), (0, None)]).await, Some("a"));
        assert_eq!(first(&[(0, None), (150, None)]).await, None);
        assert_eq!(first(&[]).await, None);
    }

    #[tokio::test]
    async fn the_order_of_the_add_ons_counts() {
        let (start, patience) = (Duration::from_millis(100), Duration::from_millis(1000));
        let first = async |answers: &[(u64, Option<&'static str>)]| {
            first_answer(answers.iter().map(|(after, answer)| say(*after, *answer)), start, patience).await
        };
        // The second is faster, but the first one's texts are what the viewer put on top.
        assert_eq!(first(&[(250, Some("a")), (10, Some("b"))]).await, Some("a"));
        // Its answer counts at once when the first turns out to know nothing.
        let began = Instant::now();
        assert_eq!(first(&[(250, None), (10, Some("b"))]).await, Some("b"));
        assert!(began.elapsed() < Duration::from_millis(900));
        // The first of three hangs, and the last answers before the second.
        assert_eq!(first(&[(9000, Some("a")), (400, Some("b")), (10, Some("c"))]).await, Some("b"));
    }

    #[test]
    fn home_and_search_use_different_catalogs() {
        let manifest = r#"{"id":"a","name":"A","version":"1","resources":["catalog"],"types":["movie"],"catalogs":[
            {"type":"movie","id":"top","name":"Popular","extra":[{"name":"search"}]},
            {"type":"movie","id":"find","name":"Find","extra":[{"name":"search","isRequired":true}]}]}"#;
        let addon = Addon { url: "https://a.test/manifest.json".into(), manifest: manifest.into(), enabled: true };
        let sources = enabled(std::slice::from_ref(&addon));
        assert_eq!(home_catalogs(&sources).len(), 1);
        assert_eq!(search_catalogs(&sources).len(), 2);
        assert!(enabled(&[Addon { enabled: false, ..addon }]).is_empty());
    }
}
