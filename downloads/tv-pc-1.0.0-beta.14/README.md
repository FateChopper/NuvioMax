# NUVIO MAX 1.0.0-beta.14

**Fifteenth test version for TV and computers.** Please read these known problems first:

- **If the update stops halfway in the app,** download the new version from the website and install it over the old one. Your settings stay. The app gives the download only 25 seconds, which is too short for slower connections. The next beta mends that.
- **Windows will warn you** that it doesn't know the app, because the file isn't signed by Microsoft.
- **It hasn't been tried on a real TV or Windows PC yet.** It has run on test machines and a TV emulator only.
- **Watching together** has been tried between two computers and with a test friend, but not yet through Nuvio's real servers or with the phone app.
- **Friends** has only been tried against a test service, not with real friends or the phone app.
- **Nuvio accounts:** the real server gives the apps a sign-in code, but nobody has finished signing in with these apps yet.
- **Debrid services, ratings, Jellyfin and Plex** have only been tried against test servers. Emby hasn't been tried at all.
- **Android TV:** the app is signed with a test key. It should install over versions 0.3.0 to 1.0.0-beta.13.
- **How smooth it is on a real TV isn't known yet.** It was measured on a computer without a graphics chip, with the numbers below. The app asks for the quickest rate that a TV offers at its size, 120 pictures a second where there is such a mode, but nobody has seen that on a real TV. A device that can't keep up gets lighter effects and then 60.
- **The TV can turn black for a moment** when a film starts or ends, because it changes to the film's own rate. "Even pace" in Settings turns that off. It is now on for everybody on Android TV.
- **After a film on Android TV,** the first page took about 5 seconds to answer on a TV emulator, and a live channel sometimes stood still for up to a minute there. Beta.12 did the same. Whether real TVs do it isn't known.
- **Linux:** needs a recent system, such as Ubuntu 24.04 or newer (glibc 2.39).
- **Mac:** needs macOS 11 or newer, on Apple silicon or Intel. The app isn't signed by Apple, so the first time macOS refuses to open it. Then go to System Settings, Privacy & Security, and choose Open Anyway. It has shown video on test Macs only in a small window, because those have no graphics chip, and it hasn't been tried on a real Mac.
- **The Cloud tab** has only been tried with pretend TorBox, Premiumize and Real-Debrid accounts, not with real ones.
- **Moving wallpapers** have been seen on Linux and on a TV emulator, not yet on a Mac, a Windows PC or a real TV.
- **Trakt and Simkl** have only been tried against test services, not with real accounts.
- **Voice search** hasn't been tried, because the TV emulator can't listen.
- **Touchscreens** have only been tried with a mouse standing in for the finger.
- **Silent trailers** behind Home come from YouTube and haven't been tried with a real trailer.
- **Fire TV:** the new wide logo hasn't been seen on a real Fire TV. Fire TV keeps the old logo until the old app is removed. Fire OS 7 or newer is needed.
- **Translated subtitles** and moved subtitle files have been tried on Linux and on a TV emulator, not yet on Windows or a Mac.
- **Lyrics** come from the free service LRCLIB and have been tried on Linux with a pretend service, not yet on Android TV.
- **Maximum upscaling and smooth motion** need a fast graphics chip. They have only been tried on test machines without one, where they were far too slow to judge. Start with a lower setting if a film stutters.
- **Surround sound sent to a receiver** hasn't been tried with a real receiver.
- **Live TV logins** in your Nuvio account have only been tried against a test server, not with a real account.
- **Plugins** have only been tried on Linux with pretend ones. Only add plugins from people you trust.
- **Usenet** has only been tried on Linux with a pretend provider. You need your own news server and indexer. On a Mac it needs macOS 12 or newer.
- **AI search:** a small AI helps with every search. The full AI is for computers only and needs a download of 3.3 GB. It takes up to a minute to answer without a graphics chip, and its answers can be wrong.
- **Who is on screen** misses people who are turned away or in the dark. Then you see the cast instead. It downloads a 10 MB file once and compares faces on your device only.
- **AI upscaling for HDR films** hasn't been tried on a real TV, Windows PC or Mac.
- **Smoother motion with AI** needs a download and a fast graphics chip.
- **Google Cast** has only been tried with a pretend TV, not with a real one. It is for computers only.
- **YouTube, Twitch and Kick** open as the real sites inside the app, with their own sign-in and adverts.
- **The other languages** were translated by a computer and not checked by native speakers.
- **The second player on Android TV**, for formats the TV can't play, has only been tried on an emulator.

NUVIO MAX comes without films, series, channels or add-ons. You add your own.

New in 1.0.0-beta.14: a smoother app, on Android TV above all. It holds that and two small repairs. The new pages follow in the next betas, one finished part at a time.

- **Even movement:** every picture now costs the same work. Before, some took much longer than others, and that is what you see as stutter. Measured on Home, drawn in software: the time changed by 1.0 instead of 5.2 milliseconds from one picture to the next at 720p, and by 2.7 instead of 8.7 at 1080p.
- **No stop when the background changes,** and none when Home opens for the first time.
- **No ghosting:** the light around posters leaves together with them.
- **Android TV:** the menus follow the beat of the screen and ask for its quickest rate. Films get a rate that suits them, also MKV files.
- **The right film's picture on Home** in themes that show it in a card.
- **The background comes back after a film.**
- **Downloads:** "Press again to delete" no longer deletes another download when a new one arrives in between.

Everything from 1.0.0-beta.13 is in it too: a new Home, one search for everything, live TV that reconnects by itself, live TV collections, the actors on screen at pause, and AI upscaling for HDR films.

| Device | File |
|---|---|
| Android TV 8 and newer | NUVIO-MAX-android-tv.apk |
| Windows, installer | NUVIO-MAX-windows-setup.exe |
| Windows, without installing | NUVIO-MAX-windows-portable.zip |
| Linux | NUVIO-MAX-x86_64.AppImage |
| Mac | NUVIO-MAX-macos.dmg |

This is free software under the GPL-3.0. The matching source code is NUVIO-MAX-tv-pc-1.0.0-beta.14-source.zip, from commit 2627142 of [NuvioFold](https://github.com/FateChopper/NuvioFold/commit/26271428fbaa816684503fe8b523f9fc248a7879). It builds on [Nuvio](https://github.com/NuvioMedia/NuvioMobile), and plays video with [mpv](https://github.com/mpv-player/mpv) on computers.
