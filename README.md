<img src="site/logo-glass.webp" width="96" alt="">

# NUVIO MAX

One app for the films and series you watch, on mobile (Android), Android TV and PC (Linux, Windows and Mac). Foldable phones get a few extras. [Website](https://fatechopper.github.io/NuvioMax/)

NUVIO MAX is being tested with friends. There is nothing to download yet. When a version is ready it will appear on the [website](https://fatechopper.github.io/NuvioMax/#devices), with its source code next to it.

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

`index.html` has a `noindex` line that asks search engines to skip the site. Remove it for the public launch.

## Credits and licence

NUVIO MAX grew out of [Nuvio Fold](https://github.com/FateChopper/NuvioFold), a fork of [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile) by NuvioMedia and its contributors. It is an independent project, not made or endorsed by NuvioMedia.

Licensed under [GPL-3.0](LICENSE). The website's fonts are Geologica, M PLUS Rounded 1c, M PLUS 1p, Inter, Roboto Condensed, Source Sans 3 and Commissioner, each under the licence next to it in [site/fonts](site/fonts). The artwork and titles in the pictures are invented for this project.
