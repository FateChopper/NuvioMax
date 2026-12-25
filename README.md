<img src="site/logo-glass.webp" width="96" alt="">

# NUVIO MAX

One app for the films and series you watch, on mobile (Android), Android TV and PC (Linux, Windows and Mac). Foldable phones get a few extras. [Website](https://fatechopper.github.io/NuvioMax/)

Every new build appears on the [website](https://fatechopper.github.io/NuvioMax/#devices) and under [Releases](https://github.com/FateChopper/NuvioMax/releases) as soon as it is made, with its source code next to it. These are early test versions, so some will have problems.

It comes without films, series, channels or add-ons. You connect your own.

## Where the code is

| Part | Today |
|---|---|
| Mobile | [`phone/`](phone), how to build it is in [`phone/BUILD-MAX.md`](phone/BUILD-MAX.md) |
| Friends server | [`server/`](server) |
| Android TV and PC | [Pull request 40 on Nuvio Fold](https://github.com/FateChopper/NuvioFold/pull/40), moving here |
| Website | `index.html`, `site/` and `friend/` in this repository |

## Work on the website

It is plain HTML, CSS and JavaScript with no build step. Run `python3 -m http.server` in this folder and open http://localhost:8000.

What changes often is not in the page itself, and an open page reads it again every few minutes:

- **Themes, progress and news** are in `site/site.json`. `tools/themes.py` adds themes from the app's list and pictures.
- **Download buttons** come from this repository's [releases](https://github.com/FateChopper/NuvioMax/releases). Publish a release and its buttons appear. Name the files so they end in `.apk` (with `tv` in the name for Android TV), `.AppImage`, `.exe`, `windows….zip` or `.dmg`. Attach the matching source code to every release.

`index.html` has a `noindex` line that asks search engines to skip the site. Remove it for the public launch.

## Credits and licence

NUVIO MAX grew out of [Nuvio Fold](https://github.com/FateChopper/NuvioFold), a fork of [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile) by NuvioMedia and its contributors. It is an independent project, not made or endorsed by NuvioMedia.

Licensed under [GPL-3.0](LICENSE). The website's fonts are Geologica, M PLUS Rounded 1c, M PLUS 1p, Inter, Roboto Condensed, Source Sans 3 and Commissioner, each under the licence next to it in [site/fonts](site/fonts). The artwork and titles in the pictures are invented for this project. The trailer shows films by the [Blender Foundation](https://studio.blender.org/films/) (CC BY 4.0) and posters of older films that are in the public domain in the United States.
