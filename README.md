<p align="center"><img src="art/ghost_watching_tv.svg" width="420" alt="The ghost watching TV"></p>
<h1 align="center">Ghost Cable TV</h1>

An IPTV player for Android TV, Google TV and Fire TV. Bring your own playlist: the app contains no channels.

- **Playlists:** Xtream Codes logins, M3U links and Stalker portals, several at once
- **Guide (EPG):** the playlist's own XMLTV guide plus any guide links you add, `.xml` or `.xml.gz`, matched to channels automatically
- **Watching:** live TV, movies and series, catch-up, live pause, recording (to USB drives too), Multi-Watch, favourites, watchlist, new episode alerts, automatic backup channels, profiles, skip intro, trailers, downloads to watch offline (on the device, a USB drive or a folder you choose), your own lists, kids profiles with only the categories you pick, search (by voice too), what's on soon, sound with the screen off or the phone locked, parental locks
- **SportsHub:** scores, calendar, standings and team pages for football, American football, basketball, ice hockey, baseball, rugby, cricket, motorsport and more, with the channels likely to show each game. Pick one sport to see its college and smaller leagues too, and use **Missing a game?** to add more competitions. Your own TheSportsDB key, if you have one, fills in leagues the free source cuts short
- **Films in several qualities:** HD, 4K and other copies of a film share one poster, and the app asks which one to play
- **Sound and subtitles:** make subtitles earlier or later when they don't match the speech. The languages you pick are remembered for each series, film and channel
- **Also:** Plex, Jellyfin, Emby, Stremio and network shares, nine themes (Ghost Glass is the default), 14 languages

Android 7.1 or newer. The first time it opens, it asks how you will use it: **TV**, for a remote control, or **Phone or Tablet**, for a touchscreen. Change it later in Settings.

### New in 1.15

- **Subtitle Timing**, in the player's Subtitles menu
- **Your sound and subtitle choices are remembered**
- **One Poster per Film**, however many qualities your playlist has
- **Better recordings:** sound is kept on channels that send it separately, and long recordings carry on past the 4 GB limit of many USB drives
- **ExoPlayer plays everything by default**, and libmpv steps in for what it can't play
- **More games in SportsHub:** North American evening games show on the right day, more leagues show without following them, and **Missing a game?** adds others

Every version is described in [What's new](CHANGELOG.md).

## Screenshots

### On the TV

<img src="docs/screenshots/tv-guide.webp" width="100%" alt="The TV guide, with the channel playing behind it">

| Movies | Choose the quality |
|:---:|:---:|
| <img src="docs/screenshots/tv-movies.webp" width="100%" alt="Movies in rows by category"> | <img src="docs/screenshots/tv-quality.webp" width="100%" alt="A pop-up asking which quality to play"> |
| **Series** | **On Soon** |
| <img src="docs/screenshots/tv-series.webp" width="100%" alt="A series page with seasons and episodes, and buttons for Shuffle, Trailer and Download"> | <img src="docs/screenshots/tv-on-soon.webp" width="100%" alt="What just started or starts soon, by kind"> |
| **Save an episode or a season** | **Downloads** |
| <img src="docs/screenshots/tv-download.webp" width="100%" alt="A menu to download one episode or the whole season"> | <img src="docs/screenshots/tv-downloads.webp" width="100%" alt="The Downloads page, with one episode downloading and others waiting"> |
| **Your own lists** | **Profiles, with one for kids** |
| <img src="docs/screenshots/tv-lists.webp" width="100%" alt="A list called For the weekend at the top of Movies"> | <img src="docs/screenshots/tv-profiles.webp" width="100%" alt="Choosing who is watching: Main or Kids"> |
| **SportsHub** | **Subtitle Timing** |
| <img src="docs/screenshots/tv-sportshub.webp" width="100%" alt="SportsHub with the day's games and scores by league, and a live game playing on the channel that shows it"> | <img src="docs/screenshots/tv-subtitle-timing.webp" width="100%" alt="A menu over a film to show its subtitles earlier or later"> |

### On a phone

| Live TV | TV guide | Movies and series |
|:---:|:---:|:---:|
| <img src="docs/screenshots/phone-live.webp" width="100%" alt="Live TV on a phone"> | <img src="docs/screenshots/phone-guide.webp" width="100%" alt="The TV guide on a phone"> | <img src="docs/screenshots/phone-movies.webp" width="100%" alt="Movies on a phone"> |
| **Home** | **Film page** | **Downloads** |
| <img src="docs/screenshots/phone-home.webp" width="100%" alt="Home on a phone, with the watchlist, a list and downloads"> | <img src="docs/screenshots/phone-film.webp" width="100%" alt="A film page on a phone, with Play and Download"> | <img src="docs/screenshots/phone-downloads.webp" width="100%" alt="Downloads on a phone"> |

The channels, films, teams and artwork shown are made up for these pictures. The app comes with no content.

## Install

### Downloader code: `8877900`

1. On the Fire TV or Android TV, install the **Downloader** app by AFTVnews.
2. Type **8877900** in its address box and press **Go**.
3. Open the download, and allow installs from Downloader if asked.

The code always gets the newest version. After that, the app tells you about updates itself.

**Other ways:** open [aftv.news/8877900](http://aftv.news/8877900), or get the APK from the
[latest release](https://github.com/StupidButtDragon/Ghost-Player/releases/latest). From a computer:

```sh
adb connect <TV address>
adb install ghost-cable-tv.apk
```

### First start

Choose **Xtream Codes** or **M3U**, enter your details (or scan the QR code and type them on your phone), and wait
for the first load. Extra guides are under **Settings**, in the guide section.

## Build the APK

**On GitHub, nothing to install:** push this project to a repository. The *APK* workflow builds it; download the APK from
the run's **Artifacts**. Once your signing key is in the repository's secrets, pushing a new version to `main` also publishes a
release, which installed apps offer as an update.

**On a computer** with JDK 17 or newer and the Android SDK (platform 35):

```sh
./gradlew assembleRelease     # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest   # unit tests
```

### Signing

Android installs an update only if it is signed with the same key as the installed app, so make one key and keep it safe:

```sh
keytool -genkeypair -v -keystore release.keystore -alias ghostcable -keyalg RSA -keysize 4096 -validity 10000
```

- **On a computer:** describe it in `~/.config/ghost-cable-tv/keystore.properties`:
  `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.
- **On GitHub:** add the secrets `KEYSTORE_BASE64` (from `base64 -w0 release.keystore`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`
  and `KEY_PASSWORD`.
- **TMDB for everyone (optional):** add your TMDB API key as the secret `TMDB_KEY`. It is built into released apps, and users can
  override it in Settings. Without it, each user needs their own. Anything built into an app can be read out of it: use only a free key.

Never commit the key.

### Every update

`tools/check-upstream.sh` shows what is new in the original app, `tools/check-others.sh` what is new in the other open-source
players we compare with, and `tools/bump-version.sh` gives this one its next version
number. The version is shown in Settings › About.

## Changing the look

`python3 art/make_mark.py && python3 art/make_logo.py && python3 art/make_scene.py && sh art/render.sh` redraws the logo, icons and TV banner. The name is `app_name` in
`app/src/main/res/values/strings.xml`.

## Credit and licence

Ghost Cable TV is a modified version of [IMD TV](https://github.com/majorleeevil/imd-tv) by majorleeevil,
Copyright (C) 2026 Jonathan Whittall. Licensed under [GPL-3.0](LICENSE); see [NOTICE](NOTICE). You may use, change and
share it, even for money, but anyone you give the APK to must be able to get its source code under the same licence.

Parts of SportsHub (calendar, team pages, On Now, likely channels, score alerts), Skip Intro and the layout of the TV guide's buttons and settings come from [OwnTV](https://github.com/ahXN00/OwnTV); the phone version's layout follows OwnTV Mobile. Both are by ahXN00, also GPL-3.0.

The idea for the automatic backup channel comes from [VesperTV](https://github.com/NoXqc/VesperTV) by NoXqc, also GPL-3.0; no code was copied.

The ideas for sound with the phone locked, Multi-Watch on a phone and choosing the download folder come from OwnTV Mobile; no code was copied for them.

The ideas for downloads, named lists, kids profiles, trailers with a cast, and Shuffle come from [IPTVnator](https://github.com/4gray/iptvnator) by 4gray, under the MIT License; no code was copied.

Playback: [ExoPlayer (Media3)](https://github.com/androidx/media) and [mpv](https://mpv.io) with [FFmpeg](https://ffmpeg.org), in the build [libmpv-android](https://github.com/jarnedemeulemeester/libmpv-android).
