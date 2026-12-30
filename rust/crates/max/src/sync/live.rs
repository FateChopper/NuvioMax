//! The viewer's Live TV logins and playlist links, which all profiles of the Nuvio account share. The phone app reads
//! and writes the same list. It lies in settings of our own there, so Nuvio's own apps never see or change it.
//!
//! The shared list is the first profile's. Beta.13 kept one for each profile. Those stay as they are for it, and what
//! they have goes into the shared one once, with a note in that profile's settings. Each login is in the list once.
//! The same login with another password is a spare, for when the provider refuses the first.
//!
//! Playlists opened from a file, favourites and reminders stay on the device.

use std::collections::{BTreeMap, BTreeSet};

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value, json};

use super::Common;
use super::keys::mark;
use crate::live::{Playlist, is_web, name_of};
use crate::portal::{self, Login};
use crate::store::Data;

/// The name of these settings in the account.
pub const PLATFORM: &str = "nuvio-max";
/// The profile that has the shared list.
pub const FIRST: i64 = 1;
const LIST: &str = "live_tv";
const SPARES: &str = "live_tv_spares";
const MOVED: &str = "live_tv_moved";
/// Beta.13 on another device may still add to a profile's own list, so those are looked through this often, in seconds.
const LOOKS: u64 = 24 * 3600;

type Rows = Map<String, Value>;

/// What the shared list and this device had in common after the last sync.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Shared {
    /// Whose account it is.
    pub account: String,
    /// A mark of what each row says, by a mark of which one it is.
    pub marks: BTreeMap<String, String>,
    /// When the lists of all profiles were last read, in seconds. 0 before the first time.
    pub looked: u64,
}

/// Which playlists here came from the account. It is noted right away, not only once the account has everything too, so
/// that signing out takes them along even when nothing could be sent.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Came {
    /// Whose account it is.
    pub account: String,
    /// Marks of which ones they are.
    pub marks: BTreeSet<String>,
}

/// What the account has.
#[derive(Debug, Default)]
pub struct Remote {
    /// The first profile's settings. Empty when the account has none yet.
    pub first: Rows,
    /// Those of other profiles. None for one that couldn't be read.
    pub own: BTreeMap<i64, Option<Rows>>,
    /// Whether these are all profiles.
    pub all: bool,
}

/// What to send to the account.
#[derive(Debug, Default, PartialEq)]
pub struct Send {
    /// The first profile's settings as they were read. Only when they still are like this may `first` replace them.
    pub read: Rows,
    pub first: Option<Value>,
    /// For the settings of other profiles. They are sent after that, so that nothing gets lost.
    pub notes: BTreeMap<i64, Note>,
    /// What both sides have once it arrived.
    pub agreed: Shared,
}

/// Which rows of a profile's own list are in the shared one now, and which earlier ones left the own list.
#[derive(Debug, Default, PartialEq)]
pub struct Note {
    pub moved: BTreeSet<String>,
    pub left: BTreeSet<String>,
}

/// Which profiles' own lists to read, and whether these are all. None when it is too early to tell.
pub fn wanted(shared: Option<&Shared>, profile: i64, all: &[i64], now: u64) -> Option<(Vec<i64>, bool)> {
    let looked = shared.map_or(0, |shared| shared.looked);
    let due = now.checked_sub(looked).is_none_or(|passed| passed > LOOKS);
    if looked == 0 && all.is_empty() {
        return None;
    }
    let all = if due { all } else { &[] };
    let others: BTreeSet<i64> = all.iter().copied().chain([profile]).filter(|profile| *profile != FIRST).collect();
    Some((others.into_iter().collect(), !all.is_empty()))
}

fn word<'a>(row: &'a Value, name: &str) -> &'a str {
    row.get(name).and_then(Value::as_str).unwrap_or_default().trim()
}

/// Which login or link a row is, without giving away what it says. None for a kind this version doesn't know.
/// However the address is written, such as with the usual port, it is the same one.
fn identity(row: &Value) -> Option<String> {
    let address = link(row);
    match word(row, "kind") {
        "link" => {
            let address = address.and_then(|link| reqwest::Url::parse(&link).ok());
            address.map(|address| mark(&format!("link|{address}"))).or_else(|| written(row))
        }
        _ => address.and_then(|link| portal::login(&link)).map(|login| mark(&login.who())).or_else(|| written(row)),
    }
}

/// The same for the notes in the account, where every app marks a row by its address as it is written there.
fn written(row: &Value) -> Option<String> {
    let text = match word(row, "kind") {
        "link" => format!("link|{}", word(row, "url")),
        kind @ ("xtream" | "stalker") => {
            portal::who(kind, word(row, "server"), word(row, "username"), word(row, "mac"))
        }
        _ => return None,
    };
    Some(mark(&text))
}

/// Tells whether the parts that can change are the same.
fn content(row: &Value) -> String {
    mark(&format!("{}\n{}", word(row, "name"), word(row, "password")))
}

fn login_row(login: &Login, name: &str) -> Value {
    json!({
        "kind": login.kind,
        "name": name,
        "server": login.server,
        "username": login.user,
        "password": login.password,
        "mac": login.mac,
    })
}

/// How the account keeps a playlist. None for a file on this device.
fn row(playlist: &Playlist) -> Option<Value> {
    if let Some(login) = portal::login(&playlist.link) {
        return Some(login_row(&login, &playlist.name));
    }
    is_web(&playlist.link).then(|| json!({ "kind": "link", "name": playlist.name, "url": playlist.link.trim() }))
}

fn key(playlist: &Playlist) -> Option<String> {
    row(playlist).as_ref().and_then(identity)
}

fn link(row: &Value) -> Option<String> {
    match word(row, "kind") {
        "link" => Some(word(row, "url").to_owned()).filter(|link| is_web(link)),
        kind => portal::link(&Login {
            kind: kind.to_owned(),
            server: word(row, "server").to_owned(),
            user: word(row, "username").to_owned(),
            password: word(row, "password").to_owned(),
            mac: word(row, "mac").to_owned(),
        }),
    }
}

fn playlist(row: &Value) -> Option<Playlist> {
    let link = link(row)?;
    let name = Some(word(row, "name")).filter(|name| !name.is_empty()).map_or_else(|| name_of(&link), str::to_owned);
    Some(Playlist { link, name, enabled: true })
}

fn list<'a>(settings: &'a Rows, name: &str) -> &'a [Value] {
    settings.get(name).and_then(Value::as_array).map_or(&[], Vec::as_slice)
}

fn moved(settings: &Rows) -> BTreeSet<String> {
    list(settings, MOVED).iter().filter_map(Value::as_str).map(str::to_owned).collect()
}

/// Puts a note into the profile's settings.
pub fn note(settings: &mut Rows, note: &Note) {
    let mut all = &moved(settings) - &note.left;
    all.extend(note.moved.iter().cloned());
    settings.insert(MOVED.into(), all.into_iter().collect());
}

/// Whether two logins are the same but for the password. False for links.
pub fn same_login(one: &str, other: &str) -> bool {
    matches!((portal::login(one), portal::login(other)), (Some(one), Some(other)) if one.who() == other.who())
}

/// Brings the playlists here up to date, and tells what the account has to change.
///
/// None when a profile couldn't be read that may know more about a playlist here. Then nothing changes.
pub fn merge(data: &mut Data, common: &Common, remote: &Remote, now: u64) -> Option<Send> {
    let nothing = BTreeMap::new();
    let before = data.shared_playlists.clone().unwrap_or_default();
    let first_look = before.looked == 0;
    // What beta.13 agreed on for the open profile tells something until its list was joined. The first profile's list
    // was the shared one all along.
    let old = common.live.as_ref().filter(|_| first_look).map(|old| recognised(old, data, remote)).unwrap_or_default();
    let agreed = if common.profile == FIRST && before.marks.is_empty() { &old } else { &before.marks };
    let old = if common.profile == FIRST { &nothing } else { &old };

    let here: BTreeSet<String> = data.playlists.iter().filter_map(key).collect();
    let mut rows = list(&remote.first, LIST).to_vec();
    let mut there: BTreeSet<String> = rows.iter().filter_map(identity).collect();
    let mut was = agreed.clone();
    let mut logins: Vec<String> = list(&remote.first, SPARES).iter().filter_map(link).collect();
    let spares_there = logins.clone();
    logins.extend(data.spare_logins.iter().cloned());
    // Another app may keep a login twice, with its address written in two ways.
    let mut known = BTreeSet::new();
    logins.extend(rows.iter().filter(|row| identity(row).is_some_and(|id| !known.insert(id))).filter_map(link));
    let mut came = there.clone();
    let mut notes = BTreeMap::new();
    for (profile, settings) in &remote.own {
        let Some(settings) = settings else { continue };
        let old = if *profile == common.profile { old } else { &nothing };
        let moved = moved(settings);
        let own: Vec<(String, String, &Value)> =
            list(settings, LIST).iter().filter_map(|row| Some((identity(row)?, written(row)?, row))).collect();
        // Removed on another device, before this one knew that the lists are shared.
        for (id, content) in old.iter().filter(|(id, _)| here.contains(*id)) {
            let is_gone = settings.contains_key(LIST) && !own.iter().any(|(known, ..)| known == id);
            let has_moved = own.iter().any(|(known, written, _)| known == id && moved.contains(written));
            if moved.contains(id) || has_moved || is_gone {
                was.entry(id.clone()).or_insert_with(|| content.clone());
            }
        }
        // One that beta.13 removes and then adds again is new again.
        let mut left = moved.clone();
        left.retain(|id| settings.contains_key(LIST) && !own.iter().any(|(_, written, _)| written == id));
        let new: Vec<_> = own.into_iter().filter(|(_, written, _)| !moved.contains(written)).collect();
        came.extend(new.iter().map(|(id, ..)| id.clone()));
        for (id, _, row) in &new {
            let removed_here = old.contains_key(id) && !here.contains(id);
            if removed_here {
                continue;
            }
            if there.insert(id.clone()) {
                rows.push((*row).clone());
            }
            logins.extend(link(row));
        }
        if !new.is_empty() || !left.is_empty() {
            notes.insert(*profile, Note { moved: new.into_iter().map(|(_, written, _)| written).collect(), left });
        }
    }
    if !remote.first.contains_key(LIST) {
        // It was lost rather than emptied.
        was.clear();
    }
    let new_here = data.playlists.iter().filter(|playlist| key(playlist).is_some_and(|key| !agreed.contains_key(&key)));
    logins.extend(new_here.map(|playlist| playlist.link.clone()));

    let mut playlists = data.playlists.clone();
    meet(&mut playlists, &was, &mut rows);
    let unread = remote.own.values().any(Option::is_none);
    if first_look && unread {
        let removes = here.iter().any(|id| !playlists.iter().any(|playlist| key(playlist).as_ref() == Some(id)));
        let unclear =
            remote.own.get(&common.profile).is_some_and(Option::is_none) && old.keys().any(|id| here.contains(id));
        if removes || unclear {
            return None;
        }
    }

    let mut spares: Vec<String> = Vec::new();
    for login in logins {
        let has_password = portal::login(&login).is_some_and(|login| !login.password.is_empty());
        let other = playlists.iter().any(|list| list.link != login && same_login(&list.link, &login));
        if has_password && other && !spares.contains(&login) {
            spares.push(login);
        }
    }
    let mut settings = remote.first.clone();
    if rows != list(&remote.first, LIST) || !remote.first.contains_key(LIST) && !rows.is_empty() {
        settings.insert(LIST.into(), rows.into());
    }
    if spares != spares_there {
        settings.remove(SPARES);
        let rows: Vec<Value> =
            spares.iter().filter_map(|link| portal::login(link)).map(|login| login_row(&login, "")).collect();
        if !rows.is_empty() {
            settings.insert(SPARES.into(), rows.into());
        }
    }
    for playlist in &data.playlists {
        if playlists.iter().any(|now| now.link != playlist.link && same_login(&now.link, &playlist.link)) {
            data.former_logins.push(playlist.link.clone());
        }
    }
    data.playlists = playlists;
    data.spare_logins = spares;
    // What came earlier and wasn't agreed on yet is still here, even if the account lost it since.
    came.extend(data.came_playlists.take().filter(|before| before.account == common.account).unwrap_or_default().marks);
    let here: BTreeSet<String> = data.playlists.iter().filter_map(key).collect();
    data.came_playlists = Some(Came { account: common.account.clone(), marks: &came & &here });
    // Not those of the list here, whose password the account may not have yet.
    let marks = marks(list(&settings, LIST));
    let looked = if remote.all && !unread { now } else { before.looked };
    Some(Send {
        read: remote.first.clone(),
        first: (settings != remote.first).then(|| settings.into()),
        notes,
        agreed: Shared { account: common.account.clone(), marks, looked },
    })
}

/// Makes the playlists here and the rows there the same. A playlist renamed or signed in to again here since the last
/// sync stays so. What wasn't there last time never goes away.
fn meet(playlists: &mut Vec<Playlist>, was: &BTreeMap<String, String>, list: &mut Vec<Value>) {
    let there: Vec<String> = list.iter().filter_map(identity).collect();
    playlists.retain(|playlist| key(playlist).is_none_or(|key| there.contains(&key) || !was.contains_key(&key)));

    // Whether the first row of each stays.
    let mut stays: BTreeMap<String, bool> = BTreeMap::new();
    list.retain_mut(|row_there| {
        // What this version can't read stays as it is.
        let (Some(id), Some(theirs)) = (identity(row_there), playlist(row_there)) else { return true };
        if let Some(stays) = stays.get(&id) {
            // The same one once more. It goes with the first and changes nothing here.
            return *stays;
        }
        let Some(mine) = playlists.iter_mut().find(|playlist| key(playlist).as_ref() == Some(&id)) else {
            let removed_here = was.contains_key(&id);
            if !removed_here {
                playlists.push(theirs);
            }
            stays.insert(id, !removed_here);
            return !removed_here;
        };
        stays.insert(id.clone(), true);
        let Some(row_here) = row(mine) else { return true };
        if content(&row_here) == content(row_there) {
            return true;
        }
        if was.get(&id).is_some_and(|was| *was != content(&row_here)) {
            for name in ["name", "password"] {
                if let Some(value) = row_here.get(name) {
                    row_there[name] = value.clone();
                }
            }
        } else {
            (mine.link, mine.name) = (theirs.link, theirs.name);
        }
        true
    });
    for row in playlists.iter().filter_map(row) {
        if identity(&row).is_some_and(|key| !there.contains(&key)) {
            list.push(row);
        }
    }
}

/// The first row of each counts.
fn marks(rows: &[Value]) -> BTreeMap<String, String> {
    rows.iter().rev().filter_map(|row| Some((identity(row)?, content(row)))).collect()
}

/// What beta.13 agreed on, which it knew by the address as written.
fn recognised(old: &BTreeMap<String, String>, data: &Data, remote: &Remote) -> BTreeMap<String, String> {
    let here: Vec<Value> = data.playlists.iter().filter_map(row).collect();
    let own = remote.own.values().flatten().flat_map(|settings| list(settings, LIST));
    let rows = here.iter().chain(list(&remote.first, LIST)).chain(own);
    let ids: BTreeMap<String, String> = rows.filter_map(|row| Some((written(row)?, identity(row)?))).collect();
    old.iter().map(|(id, content)| (ids.get(id).unwrap_or(id).clone(), content.clone())).collect()
}

/// `known` may come from beta.13, which knew them by the address as written.
fn forget_known(playlists: &mut Vec<Playlist>, known: &BTreeMap<String, String>) {
    playlists.retain(|playlist| {
        let Some(row) = row(playlist) else { return true };
        let is_known = |id: Option<String>| id.and_then(|id| known.get(&id)) == Some(&content(&row));
        !is_known(identity(&row)) && !is_known(written(&row))
    });
}

/// Another profile opens. The playlists stay, but until the lists are joined, one that is safe in the account goes. It
/// comes back with that profile's list.
pub fn leave_profile(data: &mut Data, common: &Common) {
    if let (None, Some(known)) = (&data.shared_playlists, &common.live) {
        forget_known(&mut data.playlists, known);
    }
}

impl Shared {
    /// For when a note to another profile didn't arrive. All of them are looked through again at the next sync.
    pub fn look_again(mut self, before: Option<&Self>) -> Self {
        // Not 0, because the first look is over.
        self.looked = before.map_or(0, |before| before.looked).max(1);
        self
    }
}

/// Whether playlists of another account are here.
pub fn is_of_other(data: &Data, account: &str) -> bool {
    data.shared_playlists.as_ref().is_some_and(|shared| shared.account != account)
        || data.came_playlists.as_ref().is_some_and(|came| came.account != account)
}

/// Takes away what is safe in the account, before another person uses the app. What came from there goes even when it
/// was changed here since.
pub fn leave_account(data: &mut Data) {
    if let Some(came) = data.came_playlists.take() {
        data.playlists.retain(|playlist| key(playlist).is_none_or(|key| !came.marks.contains(&key)));
    }
    if let Some(shared) = data.shared_playlists.take() {
        forget_known(&mut data.playlists, &shared.marks);
    }
    data.spare_logins.clear();
    data.former_logins.clear();
}

#[cfg(test)]
mod tests {
    use std::slice::from_ref;

    use super::*;

    const NOW: u64 = 1_800_000_000;

    fn login(user: &str, password: &str) -> String {
        portal::xtream("tv.example:8080", user, password).unwrap()
    }

    fn xtream(password: &str, name: &str) -> Playlist {
        Playlist { link: login("alex", password), name: name.into(), enabled: true }
    }

    fn web(link: &str) -> Playlist {
        Playlist { link: link.into(), name: "Web".into(), enabled: true }
    }

    fn settings(rows: Value) -> Rows {
        Map::from_iter([("other".to_owned(), json!(1)), (LIST.to_owned(), rows)])
    }

    fn rows(playlists: &[Playlist]) -> Rows {
        settings(playlists.iter().filter_map(row).collect())
    }

    fn data(playlists: &[Playlist]) -> Data {
        Data { playlists: playlists.to_vec(), ..Data::default() }
    }

    /// Everybody was looked at a moment ago.
    fn after(data: &mut Data) {
        let marks = marks(list(&rows(&data.playlists), LIST));
        data.shared_playlists = Some(Shared { marks, looked: NOW, ..Shared::default() });
    }

    fn of(profile: i64) -> Common {
        Common { profile, ..Common::default() }
    }

    fn old(profile: i64, playlists: &[Playlist]) -> Common {
        Common { live: Some(marks(list(&rows(playlists), LIST))), ..of(profile) }
    }

    fn there(first: &Rows) -> Remote {
        Remote { first: first.clone(), ..Remote::default() }
    }

    fn looked(first: &Rows, own: &[(i64, Option<Rows>)]) -> Remote {
        Remote { first: first.clone(), own: own.iter().cloned().collect(), all: true }
    }

    fn sent(send: &Send) -> Rows {
        send.first.as_ref().and_then(Value::as_object).cloned().expect("the shared list changed")
    }

    fn moved_one(playlist: &Playlist) -> Note {
        Note { moved: [key(playlist).unwrap()].into(), ..Note::default() }
    }

    fn names(playlists: &[Playlist]) -> Vec<&str> {
        playlists.iter().map(|playlist| playlist.name.as_str()).collect()
    }

    #[test]
    fn the_first_sync_keeps_both_sides_and_leaves_files_here() {
        let mut mine = data(&[xtream("pw", "Mine"), web("/home/alex/list.m3u")]);
        // As the phone app writes it.
        let phone = json!({ "kind": "stalker", "name": "Box", "server": "http://portal.example/c", "username": "",
            "password": "", "mac": "00:1A:79:12:34:56" });
        let newer = json!({ "kind": "satellite", "name": "Later" });
        let send = merge(&mut mine, &of(1), &looked(&settings(json!([phone, newer])), &[]), NOW).unwrap();
        assert_eq!(names(&mine.playlists), ["Mine", "Web", "Box"]);
        assert_eq!(mine.playlists[2].link, portal::stalker("http://portal.example/c", "001a79123456", "", "").unwrap());
        let first = sent(&send);
        let list = first[LIST].as_array().unwrap();
        assert_eq!((first["other"].clone(), list.len(), &list[0], &list[1]), (json!(1), 3, &phone, &newer));
        assert_eq!((&list[2]["server"], &list[2]["password"]), (&json!("http://tv.example:8080"), &json!("pw")));
        assert_eq!((send.agreed.looked, send.agreed.marks.len()), (NOW, 2));
        mine.shared_playlists = Some(send.agreed);
        let again = merge(&mut mine, &of(1), &there(&first), NOW + 60).unwrap();
        assert_eq!((again.first, again.agreed.looked), (None, NOW));
    }

    #[test]
    fn changes_and_removals_go_both_ways() {
        let mut mine = data(&[xtream("old", "TV"), web("http://list.example/a.m3u")]);
        after(&mut mine);
        // A new password there, and the link removed.
        assert_eq!(merge(&mut mine, &of(2), &there(&rows(&[xtream("new", "TV")])), NOW).unwrap().first, None);
        assert_eq!(mine.playlists, [xtream("new", "TV")]);
        assert_eq!((mine.former_logins.as_slice(), mine.spare_logins.len()), ([login("alex", "old")].as_slice(), 0));
        // Renamed here. What only the phone app knows about it stays.
        after(&mut mine);
        let mut first = rows(&mine.playlists);
        first[LIST][0]["guide_url"] = json!("http://guide.example");
        mine.playlists[0].name = "Home".into();
        let send = sent(&merge(&mut mine, &of(2), &there(&first), NOW).unwrap());
        let row = &send[LIST][0];
        assert_eq!((&row["name"], &row["guide_url"]), (&json!("Home"), &json!("http://guide.example")));
        // The account lost its list, which removes nothing here.
        after(&mut mine);
        assert_eq!(sent(&merge(&mut mine, &of(2), &there(&Map::new()), NOW).unwrap())[LIST][0]["name"], "Home");
        assert_eq!(mine.playlists.len(), 1);
        // Removed here.
        let first = rows(&mine.playlists);
        mine.playlists.clear();
        assert_eq!(sent(&merge(&mut mine, &of(2), &there(&first), NOW).unwrap())[LIST], json!([]));
    }

    #[test]
    fn what_each_profile_had_goes_into_the_shared_list_once() {
        let (a, b) = (web("http://list.example/a.m3u"), web("http://list.example/b.m3u"));
        let first = rows(&[xtream("one", "First")]);
        let second = rows(&[xtream("two", "Second"), a.clone()]);
        let mut third = rows(&[a.clone(), b.clone()]);
        note(&mut third, &moved_one(&b));
        let mut mine = data(&[]);
        let remote = looked(&first, &[(2, Some(second)), (3, Some(third))]);
        let send = merge(&mut mine, &of(2), &remote, NOW).unwrap();
        // The first profile's name and password stay, the other password is a spare, and b was moved before.
        assert_eq!(mine.playlists, [xtream("one", "First"), a.clone()]);
        assert_eq!(mine.spare_logins, [login("alex", "two")]);
        let (first, a) = (sent(&send), key(&a).unwrap());
        assert_eq!(first[LIST].as_array().unwrap().len(), 2);
        assert_eq!((&first[SPARES][0]["password"], &first[SPARES][0]["name"]), (&json!("two"), &json!("")));
        let login = key(&xtream("x", "")).unwrap();
        assert_eq!(send.notes[&2].moved, [login, a.clone()].into());
        assert_eq!(send.notes[&3], Note { moved: [a].into(), left: BTreeSet::new() });
        // Removed later, with its spare. It doesn't come back.
        mine.shared_playlists = Some(send.agreed);
        mine.playlists.remove(0);
        let send = merge(&mut mine, &of(2), &there(&first), NOW + 60).unwrap();
        assert_eq!((sent(&send).get(SPARES), mine.spare_logins.len(), mine.playlists.len()), (None, 0, 1));
    }

    #[test]
    fn what_was_agreed_in_beta_13_still_tells_removals() {
        let (a, b, c) =
            (web("http://list.example/a.m3u"), web("http://list.example/b.m3u"), web("http://list.example/c.m3u"));
        let common = old(2, &[a.clone(), b.clone(), c.clone()]);
        // The phone moved b, and someone removed it from the shared list since. a was removed here, c there.
        let mut own = rows(&[a.clone(), b.clone()]);
        note(&mut own, &moved_one(&b));
        let mut mine = data(&[b.clone(), c.clone()]);
        let send = merge(&mut mine, &common, &looked(&rows(&[]), &[(2, Some(own.clone()))]), NOW).unwrap();
        assert_eq!((mine.playlists.len(), &send.first, send.notes[&2].moved.len()), (0, &None, 1));
        // The first profile's own list was the shared one all along.
        let mut mine = data(from_ref(&b));
        merge(&mut mine, &old(1, &[a.clone(), b.clone()]), &looked(&rows(&[a, b.clone()]), &[]), NOW).unwrap();
        assert_eq!(mine.playlists, from_ref(&b));
        // While that profile can't be read, nobody knows.
        let mut mine = data(from_ref(&b));
        assert_eq!(merge(&mut mine, &common, &looked(&rows(&[]), &[(2, None)]), NOW), None);
        assert_eq!(mine.playlists, [b]);
        // Another one that can't be read only means another look soon.
        let send = merge(&mut mine, &of(2), &looked(&rows(&[]), &[(2, Some(own)), (3, None)]), NOW).unwrap();
        assert_eq!(send.agreed.looked, 0);
    }

    #[test]
    fn what_beta_13_adds_again_comes_back() {
        let a = web("http://list.example/a.m3u");
        let mut own = rows(&[]);
        note(&mut own, &moved_one(&a));
        let mut mine = data(&[]);
        let send = merge(&mut mine, &of(2), &looked(&rows(&[]), &[(2, Some(own.clone()))]), NOW).unwrap();
        assert_eq!(send.notes[&2], Note { moved: BTreeSet::new(), left: [key(&a).unwrap()].into() });
        note(&mut own, &send.notes[&2]);
        own.insert(LIST.into(), rows(from_ref(&a))[LIST].clone());
        merge(&mut mine, &of(2), &looked(&rows(&[]), &[(2, Some(own.clone()))]), NOW).unwrap();
        assert_eq!(mine.playlists, from_ref(&a));
        // A list that isn't there says nothing about what left it.
        note(&mut own, &moved_one(&a));
        own.remove(LIST);
        assert!(merge(&mut mine, &of(2), &looked(&rows(&[]), &[(2, Some(own))]), NOW).unwrap().notes.is_empty());
    }

    #[test]
    fn another_password_here_becomes_a_spare() {
        let mut mine = data(&[xtream("mine", "TV")]);
        let first = rows(&[xtream("theirs", "TV")]);
        let send = merge(&mut mine, &of(1), &looked(&first, &[]), NOW).unwrap();
        assert_eq!(
            (mine.playlists[0].clone(), &mine.spare_logins),
            (xtream("theirs", "TV"), &vec![login("alex", "mine")])
        );
        let first = sent(&send);
        // The spare worked, so its password is the playlist's own now, and the refused one goes.
        mine.shared_playlists = Some(send.agreed);
        mine.playlists[0].link = login("alex", "mine");
        mine.spare_logins.clear();
        let first = sent(&merge(&mut mine, &of(1), &there(&first), NOW).unwrap());
        assert_eq!((&first[LIST][0]["password"], first.get(SPARES)), (&json!("mine"), None));
        assert!(
            !same_login(&login("alex", "a"), &login("sam", "a")) && !same_login("http://a.example", "http://a.example")
        );
    }

    #[test]
    fn all_profiles_are_looked_through_once_a_day() {
        let shared = |looked| Shared { looked, ..Shared::default() };
        assert_eq!(wanted(None, 1, &[], NOW), None);
        assert_eq!(wanted(None, 3, &[1, 2, 3], NOW), Some((vec![2, 3], true)));
        assert_eq!(wanted(Some(&shared(NOW - 60)), 3, &[1, 2, 3], NOW), Some((vec![3], false)));
        assert_eq!(wanted(Some(&shared(NOW - 60)), 1, &[1, 2, 3], NOW), Some((vec![], false)));
        assert_eq!(wanted(Some(&shared(NOW - LOOKS - 1)), 1, &[1, 2], NOW), Some((vec![2], true)));
        // The clock was wrong.
        assert_eq!(wanted(Some(&shared(NOW + 60)), 1, &[1, 2], NOW), Some((vec![2], true)));
    }

    #[test]
    fn signing_out_leaves_what_the_account_lacks() {
        let mut mine = data(&[xtream("pw", "TV")]);
        after(&mut mine);
        assert!(!format!("{:?}", mine.shared_playlists).contains("alex"));
        mine.playlists.extend([web("http://list.example/a.m3u"), web("/home/alex/list.m3u")]);
        mine.spare_logins.push(login("alex", "two"));
        // Another profile has the same ones.
        leave_profile(&mut mine, &old(2, &[xtream("pw", "TV")]));
        assert_eq!(mine.playlists.len(), 3);
        leave_account(&mut mine);
        assert_eq!((mine.playlists.len(), mine.spare_logins.len(), mine.shared_playlists), (2, 0, None));
    }

    #[test]
    fn signing_out_takes_along_what_came_even_if_nothing_could_be_sent() {
        let from = |account: &str| Common { account: account.into(), ..of(1) };
        for shared in [None, Some(Shared { account: "one@x".into(), looked: NOW, ..Shared::default() })] {
            let mine = web("http://list.example/mine.m3u");
            let mut data = Data { shared_playlists: shared, ..data(from_ref(&mine)) };
            let own =
                looked(&rows(&[xtream("secret", "TV")]), &[(2, Some(rows(&[web("http://list.example/two.m3u")])))]);
            assert!(merge(&mut data, &from("one@x"), &own, NOW).unwrap().first.is_some());
            // Nothing arrived. Then it is gone from the account, and has another name here.
            merge(&mut data, &from("one@x"), &there(&Map::new()), NOW + 60).unwrap();
            data.playlists.iter_mut().for_each(|playlist| playlist.name.push('!'));
            assert_eq!(data.playlists.len(), 3);
            assert!(is_of_other(&data, "two@x") && !is_of_other(&data, "one@x"));
            leave_account(&mut data);
            assert_eq!(names(&data.playlists), ["Web!"]);
            assert_eq!((data.playlists[0].link.as_str(), data.came_playlists), (mine.link.as_str(), None));
        }
    }

    #[test]
    fn an_address_is_the_same_however_it_is_written() {
        for server in ["http://tv.example:80", "http://TV.example/", "https://tv.example:443", "http://tv.example/a b"]
        {
            let phone = json!({ "kind": "xtream", "name": "P", "server": server, "username": "alex", "password": "pw",
                "mac": "", "guide_url": "g" });
            let first = settings(json!([phone]));
            let mut mine = data(&[]);
            for _ in 0..2 {
                let send = merge(&mut mine, &of(1), &there(&first), NOW).unwrap();
                assert_eq!((send.first, mine.playlists.len()), (None, 1), "{server}");
                mine.shared_playlists = Some(send.agreed);
            }
            // Other apps know a moved row by how it is written.
            let mut own = first.clone();
            let send = merge(&mut data(&[]), &of(1), &looked(&rows(&[]), &[(2, Some(own.clone()))]), NOW).unwrap();
            assert_eq!(send.notes[&2].moved, [written(&phone).unwrap()].into());
            note(&mut own, &send.notes[&2]);
            let send = merge(&mut data(&[]), &of(1), &looked(&rows(&[]), &[(2, Some(own))]), NOW).unwrap();
            assert_eq!((send.first, send.notes.len()), (None, 0));
        }
        let link = |url: &str| identity(&json!({ "kind": "link", "url": url }));
        assert_eq!(link("http://list.example:80/a b"), link("http://list.example/a%20b"));
        assert_ne!(link("http://list.example:8080/a"), link("http://list.example/a"));
    }

    #[test]
    fn a_note_that_didnt_arrive_is_sent_at_the_next_sync() {
        let two = web("http://list.example/two.m3u");
        let own = rows(from_ref(&two));
        let mut mine = data(&[]);
        let send = merge(&mut mine, &of(1), &looked(&rows(&[]), &[(2, Some(own.clone()))]), NOW).unwrap();
        let first = sent(&send);
        mine.shared_playlists = Some(send.agreed.look_again(None));
        assert_eq!(wanted(mine.shared_playlists.as_ref(), 1, &[1, 2], NOW + 60), Some((vec![2], true)));
        // Removed here in between.
        mine.playlists.clear();
        let send = merge(&mut mine, &of(1), &looked(&first, &[(2, Some(own))]), NOW + 60).unwrap();
        assert_eq!((mine.playlists.len(), &send.notes[&2]), (0, &moved_one(&two)));
        assert_eq!(sent(&send)[LIST], json!([]));
    }

    #[test]
    fn a_login_that_is_there_twice_keeps_both_passwords() {
        let row = |server: &str, password: &str| json!({ "kind": "xtream", "name": "P", "server": server, "username": "alex", "password": password, "mac": "" });
        let twice = [row("http://tv.example", "old"), row("http://tv.example:80", "new")];
        let mut first = settings(json!(twice));
        let mut mine = data(&[]);
        for _ in 0..3 {
            let send = merge(&mut mine, &of(1), &there(&first), NOW).unwrap();
            if let Some(Value::Object(changed)) = send.first {
                first = changed;
            }
            assert_eq!(first[LIST], json!(twice));
            let spare = portal::xtream("tv.example", "alex", "new").unwrap();
            assert_eq!((mine.playlists.len(), &mine.spare_logins), (1, &vec![spare]));
            mine.shared_playlists = Some(send.agreed);
        }
        // A new password for the one that counts is no change from here.
        first[LIST][0]["password"] = json!("newest");
        assert_eq!(merge(&mut mine, &of(1), &there(&first), NOW).unwrap().first, None);
        assert!(mine.playlists[0].link.ends_with("newest"));
        // Removed here, both go.
        mine.playlists.clear();
        assert_eq!(sent(&merge(&mut mine, &of(1), &there(&first), NOW).unwrap())[LIST], json!([]));
    }

    #[test]
    fn what_beta_13_agreed_on_is_recognised_however_it_is_written() {
        for link in ["http://list.example/a.m3u", "http://list.example:80/get.php?username=alex&password=pw"] {
            let playlist = web(link);
            let there_now = row(&playlist).unwrap();
            let known = BTreeMap::from([(written(&there_now).unwrap(), content(&there_now))]);
            for profile in [1, 2] {
                let common = Common { live: Some(known.clone()), ..of(profile) };
                let mut mine = data(from_ref(&playlist));
                leave_profile(&mut mine, &common);
                assert_eq!(mine.playlists.len(), 0, "signing out before the first sync");
                let account = |rows: Value| match profile {
                    1 => looked(&settings(rows), &[]),
                    _ => looked(&settings(json!([])), &[(2, Some(settings(rows)))]),
                };
                let mut mine = data(from_ref(&playlist));
                merge(&mut mine, &common, &account(json!([])), NOW).unwrap();
                assert_eq!(mine.playlists.len(), 0, "removed on another device");
                merge(&mut mine, &common, &account(json!([there_now])), NOW).unwrap();
                assert_eq!(mine.playlists.len(), 0, "removed here");
            }
        }
    }
}
