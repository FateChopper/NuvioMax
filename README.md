<img src="site/logo-glass.webp" width="96" alt="">

# NUVIO MAX

One app for films, series, music, podcasts and audiobooks on Android phones and foldables, Android TV, Linux, Windows and Mac. [Website](https://fatechopper.github.io/NuvioMax/)

Every new build appears on the [website](https://fatechopper.github.io/NuvioMax/#devices) as soon as it is made, with its source code next to it. These are early test versions, so some will have problems. The newest are [1.0.0-beta.28 for phones](downloads/phone-1.0.0-beta.28) and [1.0.0-beta.26 for Android TV and PC](downloads/tv-pc-1.0.0-beta.26).

It comes without films, series, channels or add-ons. You connect your own.

## Where the code is

| Part | Today |
|---|---|
| Android phones and foldables | [Source](phone) and [build notes](phone/BUILD-MAX.md) |
| Android TV, Windows, macOS and Linux | [Shared Rust workspace](rust) and [app guide](rust/crates/max/README.md) |
| Friends server | [Server](server) |
| Website | `index.html`, `site/` and `friend/` in this repository |

## Music in this review branch

Open **Media → Music** on a phone, TV or computer. Podcasts and audiobooks have their own tabs.

1. Select **Discover** to explore Internet Archive music marked CC0 or Public Domain. You can listen without installing an add-on. Search by song, artist or album. The regular Music search also includes Discover.
2. Connect your own TorBox account in cloud settings and enable **Cloud library**. With automatic saving on, playing an eligible Discover track requests a copy in TorBox. On phones, use **Save plays to TorBox** in Discover to change that setting for your profile. You can also save an individual track or retry from **Sources**.
3. Search for a recording or choose one from a shelf. Playback prefers the highest available quality by default, including on mobile data. Quality information depends on the provider.
4. Choose **Sources** to switch copies. When a source fails, Nuvio tries a matching recording before asking you to choose.
5. Expand the player for timed lyrics. If timing is unavailable, the artwork stays visible and the queue is close by.

The player can use the original file while TorBox prepares your copy. Browsing does not submit transfers. A queued copy is still processing. Cloud saves use your TorBox allowance and are separate from offline downloads on the device. Some recordings can stream but lack a direct file that TorBox can import. The built-in catalog does not locate commercial releases on torrent indexes.

For other catalogs, select **Add source** on a phone or **Sources** on TV and desktop. Paste an Eclipse-compatible music manifest from a provider you trust. Add-ons receive search terms and may receive a recording ID. Enter TorBox credentials only in the account settings. Other profiles can see suggestions for public HTTPS add-on roots. Addresses with paths, query strings or add-on settings stay private to their profile. Nuvio supplies no music subscription or recordings.

On TV and desktop, existing music files stay in place. The profile open at the first upgrade owns the old music library and downloads. If the account is waiting at the profile picker, the first profile selected for that account takes ownership.

The imported source snapshots are phone beta.28 and the TV and desktop development revision `1c7cce7`. The download links above still point to the existing public releases.

## Themes and navigation

Select **Binge Night** for the cinematic Home, Search, Details and video player. Your existing theme selection carries over. **Apple TV** and **Liquid Glass** keep their own palettes, with a more prominent featured title and clearer playback actions. All three use a more compact video source list and shorter page transitions.

To check remote or keyboard navigation, scroll down a long source list, change the filter, and wait for another provider to finish. The focused result should remain visible. For a foldable, try the music player on the cover, open the device, then switch between lyrics, queue and sources while a track plays.

## Work on the website

It is plain HTML, CSS and JavaScript with no build step. Run `python3 -m http.server` in this folder and open http://localhost:8000.

What changes often is not in the page itself, and an open page reads it again every few minutes:

- **Themes, builds, progress and news** are in `site/site.json`. `tools/themes.py` adds themes from the app's list and pictures.
- **Downloads** are in `downloads/`, each with its source code. `tools/builds.py` adds a build with its known problems and removes the one before it. GitHub refuses files over 100 MB.

`index.html` has a `noindex` line that asks search engines to skip the site. Remove it for the public launch.

## Credits and licence

NUVIO MAX grew out of [Nuvio Fold](https://github.com/FateChopper/NuvioFold), a fork of [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile) by NuvioMedia and its contributors. It is an independent project, not made or endorsed by NuvioMedia.

Licensed under [GPL-3.0](LICENSE). The website's fonts are Geologica, M PLUS Rounded 1c, M PLUS 1p, Inter, Roboto Condensed, Source Sans 3 and Commissioner, each under the licence next to it in [site/fonts](site/fonts). Film and series posters, pictures and details come from [TMDB](https://www.themoviedb.org/) and belong to their owners. This product uses the TMDB API but is not endorsed or certified by TMDB. Film trailers play from the studios’ own YouTube channels. The NUVIO MAX trailer has moving scenes from Sintel and Tears of Steel by the [Blender Foundation](https://studio.blender.org/films/) (CC BY 4.0).

The apps look for newer upscaling models in [site/models.json](site/models.json), a signed list of the files in [site/models](site/models). Don't edit either by hand, or the apps will refuse them. The models are ArtCNN and Anime4K (MIT) and FSRCNNX (LGPL-3.0 or later), each with its licence at the top of the file. The smooth motion model, `motion-rife-4.6.bin`, is RIFE 4.6 ([MIT](site/models/LICENSE-RIFE.txt)). The model that finds the cast in a paused picture, `faces-sface.onnx`, is SFace ([Apache-2.0](site/models/faces-sface-LICENSE.txt)).
