<img src="site/logo-glass.webp" width="96" alt="">

# NUVIO MAX

One app for the films and series you watch, on mobile (Android), Android TV and PC (Linux, Windows and Mac). Foldable phones get a few extras. [Website](https://fatechopper.github.io/NuvioMax/)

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

Open **Media → Music** on a phone or **Music** on TV and desktop. Connect your own cloud account in the app, or add an Eclipse-compatible music manifest from a provider you trust. A music add-on can see requests you send it. Use the TorBox account settings for TorBox credentials. The app does not supply a music subscription or any recordings.

Tap a song for playback. **Sources** lets you switch between matching copies. Available quality information depends on the provider. Open the full player to see timed lyrics when available.

The imported source snapshots are phone beta.28 and the TV and desktop development revision `1c7cce7`. The download links above still point to the existing public releases.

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
