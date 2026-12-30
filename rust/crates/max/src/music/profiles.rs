//! Each account and profile keeps its own history, add-on configuration and offline files.

use std::collections::BTreeSet;
use std::fs;
use std::path::{Path, PathBuf};

use sha2::{Digest, Sha256};

use super::addons::AddOn;
use crate::nuvio::Session;

#[derive(Default, PartialEq)]
pub(super) struct Files {
    pub folder: PathBuf,
    /// One file per profile, containing only public manifest URLs, never a copy of the add-on.
    public: Option<PathBuf>,
}

impl Files {
    pub fn for_session(data: &Path, session: &Session) -> Self {
        let root = data.join("music-profiles");
        let email = session.email.trim().to_lowercase();
        let guest = session.refresh.is_empty();
        // A missing account address must not put different signed-in users in the same folder.
        let account = if email.is_empty() {
            format!("session-{:x}", Sha256::digest(session.refresh.as_bytes()))
        } else {
            format!("{:x}", Sha256::digest(email.as_bytes()))
        };
        let profile = session.profile.max(0);
        let key = if guest { "local".to_owned() } else { format!("{account}/{profile}") };
        let mut folder = root.join(&key);
        // Keep the old library and its often large downloads in place. Bind them once, even
        // when they are empty later. An unreadable owner file never grants access.
        let owner = root.join("original-owner.json");
        if matches!(owner.try_exists(), Ok(false))
            && ["music.json", "music-offline.json", "music"].iter().any(|name| data.join(name).exists())
        {
            let original = if !email.is_empty() || !guest { format!("{account}/{profile}") } else { key.clone() };
            let _ = crate::store::replace_private(&owner, &original);
        }
        let original = fs::read(&owner).ok().and_then(|bytes| serde_json::from_slice::<String>(&bytes).ok());
        if original.as_deref() == Some(&key) && (guest || profile > 0) {
            folder = data.to_owned();
        } else if !guest
            && profile > 0
            && original == Some(format!("{account}/0"))
            && crate::store::replace_private(&owner, &key).is_ok()
        {
            // An account waiting at the profile picker on first launch.
            folder = data.to_owned();
        }
        let public = (!guest && profile > 0 && !email.is_empty())
            .then(|| root.join(account).join("addresses").join(format!("{profile}.json")));
        Self { folder, public }
    }

    pub fn publish(&self, addons: &[AddOn]) {
        let Some(file) = &self.public else { return };
        let safe: BTreeSet<_> = addons.iter().filter_map(AddOn::public_address).collect();
        if safe.is_empty() && crate::writer::read(file).is_err_and(|e| e.kind() == std::io::ErrorKind::NotFound) {
            return;
        }
        crate::writer::keep(file, &safe);
    }

    pub fn suggestions(&self, installed: &[AddOn]) -> Vec<String> {
        let Some(own) = &self.public else { return Vec::new() };
        let Some(directory) = own.parent() else { return Vec::new() };
        let mut files: BTreeSet<_> = crate::writer::pending_in(directory).into_iter().collect();
        if let Ok(entries) = fs::read_dir(directory) {
            files.extend(entries.flatten().map(|entry| entry.path()));
        }
        let mut addresses = BTreeSet::new();
        for file in files {
            if file == *own || file.extension().is_none_or(|ext| ext != "json") {
                continue;
            }
            if let Some(urls) =
                crate::writer::read(&file).ok().and_then(|bytes| serde_json::from_slice::<Vec<String>>(&bytes).ok())
            {
                addresses.extend(urls.into_iter().filter(|url| AddOn::valid_public_address(url)));
            }
        }
        for installed in installed.iter().filter_map(AddOn::public_address) {
            addresses.remove(&installed);
        }
        addresses.into_iter().collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::music::song::Kept;

    fn signed_in(email: &str, profile: i64) -> Session {
        Session { email: email.to_owned(), profile, refresh: "signed-in".into(), ..Session::default() }
    }

    #[test]
    fn old_files_belong_to_only_the_profile_open_at_upgrade() {
        let directory = tempfile::tempdir().unwrap();
        let data = directory.path();
        let library = br#"{"playlists":[{"id":"one","name":"Private"}],"addons":[{"id":"secret","query":"key=user"}]}"#;
        fs::write(data.join("music.json"), library).unwrap();
        fs::write(data.join("music-offline.json"), b"[]").unwrap();
        fs::create_dir(data.join("music")).unwrap();
        fs::write(data.join("music/download"), b"kept").unwrap();
        let alex = signed_in("alex@home.org", 2);
        let first = Files::for_session(data, &alex);
        assert_eq!(first.folder, data);
        assert_eq!(Kept::open(&first.folder).playlists[0].name, "Private");
        for other in [signed_in("alex@home.org", 1), signed_in("other@home.org", 2), Session::default()] {
            let next = Files::for_session(data, &other);
            assert_ne!(first.folder, next.folder);
            let other = Kept::open(&next.folder);
            assert!(other.playlists.is_empty() && other.addons.is_empty());
            assert!(!next.folder.join("music/download").exists());
        }
        assert_eq!(Files::for_session(data, &alex).folder, first.folder);
        assert_eq!(fs::read(data.join("music.json")).unwrap(), library);
        assert_eq!(fs::read(data.join("music/download")).unwrap(), b"kept");
    }

    #[test]
    fn a_picker_waits_for_the_same_account_and_a_broken_marker_grants_no_access() {
        let directory = tempfile::tempdir().unwrap();
        let data = directory.path();
        fs::write(data.join("music-offline.json"), b"[]").unwrap();
        let open = |email, profile| Files::for_session(data, &signed_in(email, profile)).folder;
        assert_ne!(open("a@host.org", 0), data);
        assert_ne!(open("b@host.org", 1), data);
        assert_eq!(open("a@host.org", 3), data);
        assert_ne!(open("a@host.org", 1), data);
        fs::write(data.join("music-profiles/original-owner.json"), "damaged").unwrap();
        assert_ne!(open("a@host.org", 1), data);
        assert_ne!(open("a@host.org", 3), data);
    }

    #[test]
    fn only_public_urls_are_suggested_to_another_profile_in_the_account() {
        let directory = tempfile::tempdir().unwrap();
        let files = |email, profile| Files::for_session(directory.path(), &signed_in(email, profile));
        let first = files("one@host.org", 1);
        let second = files("one@host.org", 2);
        let different = files("two@host.org", 2);
        let list: Vec<AddOn> = serde_json::from_str(
            r#"[
            {"id":"a","name":"Private label","base":"https://catalog.media.org","private_manifest":false},
            {"id":"b","base":"https://auth.media.org","query":"secret=123","private_manifest":false},
            {"id":"c","base":"https://credentials.media.org","private_manifest":true},
            {"id":"d","base":"https://unknown.media.org"}
        ]"#,
        )
        .unwrap();
        first.publish(&list);
        assert_eq!(second.suggestions(&[]), ["https://catalog.media.org/manifest.json"]);
        crate::writer::finish();
        let shared = first.public.as_ref().unwrap();
        assert_eq!(fs::read_to_string(shared).unwrap(), r#"["https://catalog.media.org/manifest.json"]"#);
        assert_eq!(second.suggestions(&[]), ["https://catalog.media.org/manifest.json"]);
        assert!(second.suggestions(&list).is_empty());
        assert!(different.suggestions(&[]).is_empty());
        assert!(Files::for_session(directory.path(), &Session::default()).suggestions(&[]).is_empty());
        fs::write(shared, r#"["https://host.example.com/secret/manifest.json","http://localhost/manifest.json"]"#)
            .unwrap();
        assert!(second.suggestions(&[]).is_empty());
        first.publish(&[]);
        crate::writer::finish();
        assert!(second.suggestions(&[]).is_empty());
    }
}
