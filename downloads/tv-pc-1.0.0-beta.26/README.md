# NUVIO MAX 1.0.0-beta.26

**Twenty-seventh test version for TV and computers.** Please read these known problems first:

- **Windows will warn you** that it doesn't know the app, because the file isn't signed by Microsoft.
- **It hasn't been tried on a real TV or Windows PC yet.** It has run on test machines and a TV emulator only.
- **Watching together** has been tried between two computers and with a test friend, but not yet through Nuvio's real servers or with the phone app.
- **Friends** has only been tried against a test service, not with real friends or the phone app.
- **Nuvio accounts:** the real server gives the apps a sign-in code, but nobody has finished signing in with these apps yet.
- **Debrid services, ratings, Jellyfin and Plex** have only been tried against test servers. Emby hasn't been tried at all.
- **Android TV:** the app is signed with a test key. It should install over versions 0.3.0 to 1.0.0-beta.25.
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
- **Your Live TV playlists now belong to all profiles of your Nuvio account,** also to those with a PIN. This has only been tried with made-up playlists and a test server, not with a real account. Please note the address or login of your playlists before you update.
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

New in 1.0.0-beta.26:

- The Spotify theme has its own Home on TV and computers: eight shortcuts at the top, rows of square covers, and a bar that goes on with the last title.
- On the Themes page, each theme's line now follows the language you chose.

New in 1.0.0-beta.25, which this version includes:

- The TikTok theme has its own Home on TV and computers: one title fills the page, with round buttons beside it, what comes next, and the next list.
- Up and down on the remote or keyboard, or the mouse wheel, turn to the next title.
- German and Dutch now use the right word where a film goes on.

New in 1.0.0-beta.24:

The Twitch theme now has a Home of its own: your own titles stand in a list at the left, a large preview with two smaller ones shows what you can start with, and rows of wide pictures follow below. In narrow windows the list shows only the pictures, and their names appear when you point at them.

New in 1.0.0-beta.23:

The YouTube theme now has a Home of its own: a grid of wide pictures, with the names of your lists above it and an "All" that mixes them. It works with a remote, a mouse, the wheel, touch and the keys alone.

New in 1.0.0-beta.22:

- **The Hulu theme has a Home of its own** on TVs and computers: the title you choose is the front card of a deck, with the next ones behind it.
- **The Material You theme has one too:** it greets whoever is watching, above a wall of four tiles and rounder posters.
- **In small windows on a computer** the line with a title's year, length and rating is no longer cut off.

New in 1.0.0-beta.21:

- **The Netflix theme has a Home of its own** on TVs and computers: a large picture of the title you choose with its story and buttons, and your rows below it. Lists that have an order show large numbers behind the posters.
- **The Disney+ theme has one too,** with a row of worlds below the picture. They are your first collections, or films, series and more when you have none.
- **The Xbox Home on computers** keeps its place when you come back from a page.

New in 1.0.0-beta.20:

- **Four more themes have a Home of their own** on TVs and computers. In Nuvio, Prime Video and Apple TV the picture of the title you choose fills the screen, with your rows below it. In Apple TV the words stand in the middle, with the buttons above the cards, and big numbers show the order of the popular titles.
- **Liquid Glass has two panes of glass:** the title you choose in the upper one, one row in the lower one, and the menu below them.
- **Nuvio's menu on computers** is now the same small floating bar as on a TV. Rest the mouse on a symbol to read its name.
- **On small Windows screens** the window no longer opens partly under the taskbar.

New in 1.0.0-beta.19:

- **The Xbox theme has a Home of its own** on TVs and computers, dark and light: a wall of large and small tiles. The last title you started is the largest, and Live TV and your library are among the others.
- **The Max theme has one too:** tall strips side by side. The one you choose opens with its picture, its story and its buttons.
- **More accurate Greek subtitles by AI:** a larger model on your device goes over the lines ahead while you watch. It is downloaded once (240 MB in all) and only used where the device is fast enough. No real TV has run it yet. Subtitles in every other language are now translated more than twice as fast.
- **Pages, tabs and lists fade into one another** instead of changing at once.
- **The welcome page** shows long headings in full, for example in Greek.

New in 1.0.0-beta.18:

- **The PlayStation theme has a Home of its own** on TVs and computers: the title you choose fills the screen, with small squares above it, its buttons below and the start of the next row at the foot.
- **Sports that are live come first** in Live TV, with the games that are on inside, and channels of your own country come before others.
- **Films start sooner.** The app already asks for streams while you read about a film, a slow add-on no longer holds the others back, and on computers a film no longer waits for subtitles. They are added when they come.
- **Home and large Live TV playlists** load beside the page, so it can be used while they come.
- **Letters beside the channels:** a click on one now goes to that letter. In beta.16 and beta.17 it went back a page.

New in 1.0.0-beta.17:

- **The Switch theme has a Home of its own** on TVs and computers, in white and in black: one row of large squares, the names of the rows above it and round buttons below. Left and right go along the titles, up leads to the rows, down to the buttons.
- **On a computer** the wheel or a swipe turns to the next row, and resting the mouse on a title chooses it.
- **The light comes only from the title you chose** there, so the page stays calm.
- The pictures on the Themes page have round corners.

The other themes get a Home of their own one after another in the next versions.

New in 1.0.0-beta.16:

- **Live TV is one calm page.** Your channels stand at the top, then a few ways in, then what is on now. The guide and everything that is rarely needed is behind the three dots.
- **Find a channel** while you type, by its name, its number or its group, in all your playlists. Capitals and accents don't matter.
- **Jump to a letter** in long lists of channels.
- **Your own country first:** Live TV starts with the channels of the country your device is set to. You can choose another country in Settings.
- **Back leads to where you were:** to the channel you chose, also when the playlist has changed since then.

New in 1.0.0-beta.15:

- **Updates on slow connections:** an update loads for as long as it keeps moving. Before, the app gave up after 25 seconds. If you come from beta.14 or older, the step to this version is still made by your old app. If it stops halfway, download this version here and install it over the old one. Everything you saved stays.
- **Report a problem:** in Settings. It opens a page on GitHub with the form filled in, and everybody can read what you send there. The app sends nothing by itself.
- **30 languages** besides English, for every page and menu.
- **Who's watching?** A new page for your profiles, in the style of each theme.
- **A new opening page:** the app opens out of its logo.
- **Search:** one telling word, an actor or the first letters are enough to find something.
- **Music and audiobooks:** one search asks all free sources at the same time, and shows a song that several have only once.
- **Series can keep themselves ready:** the next episodes download by themselves if you turn that on for a series.
- **Fewer dead links:** a stream that just didn't open goes behind the others for a few hours. The next episode starts in the language you last chose.
- **Home is yours first:** rows from add-ons are off at first. "Catalogs from add-ons" in Settings, Home, brings them back.
- **Long lists of posters** move as easily as short ones, and their pictures stay when you change the size of the window.

Everything from 1.0.0-beta.14 is in it too: even movement, above all on Android TV, no stop when the background changes, and the background that comes back after a film.

| Device | File |
|---|---|
| Android TV 8 and newer | NUVIO-MAX-android-tv.apk |
| Windows, installer | NUVIO-MAX-windows-setup.exe |
| Windows, without installing | NUVIO-MAX-windows-portable.zip |
| Linux | NUVIO-MAX-x86_64.AppImage |
| Mac | NUVIO-MAX-macos.dmg |

This is free software under the GPL-3.0. The matching source code is NUVIO-MAX-tv-pc-1.0.0-beta.26-source.zip, from commit 0b4cda4 of [NuvioFold](https://github.com/FateChopper/NuvioFold/commit/0b4cda45d63946242b22ea12065e08adc8cdcc69). It builds on [Nuvio](https://github.com/NuvioMedia/NuvioMobile), and plays video with [mpv](https://github.com/mpv-player/mpv) on computers.
