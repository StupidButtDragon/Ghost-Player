# What's new

The section for a version becomes its release notes, which the app shows after updating.

## 1.15.2

- **ExoPlayer plays everything by default:** movies and series now start with ExoPlayer, as Live TV already did. If it can't play something, libmpv tries by itself. To start with libmpv instead: Settings, Picture & Sound, Playback Engine, **libmpv First**

## 1.15.1

- Fixed: games were missing from SportsHub in North America, or showed on the next day. This hit evening games of the AHL, OHL, WHL, QMJHL, World Juniors and CFL, and WWE, AEW and boxing nights
- **More games without following anything:** pick one sport and SportsHub now also shows college football and basketball, college hockey, the NBA G League, Australia's NBL, pro and college lacrosse, Super Rugby, rugby internationals and ONE Championship
- **Missing a game?** A button at the end of the games opens the list of competitions, to add any that don't show by themselves
- Starring a team now follows its competition too where that is needed, so its games also show under All

## 1.15.0

- **Subtitle Timing:** make subtitles come earlier or later when they don't match the speech, for films, series and live TV. In the player's Subtitles menu, or the clock button beside it on a TV
- **Your sound and subtitles are remembered:** pick a language once and the next episode of that series, that film or that live channel starts with it
- **One Poster per Film:** a film your playlist has in HD, 4K and more shows once in the lists, and the app asks which one when you play it. Settings › Movies & Series turns it off
- **Recordings with sound:** channels that send their sound separately are now recorded with picture and sound together
- **Longer recordings on USB drives:** many drives can't hold a file over 4 GB. The recording now goes on in a second file instead of stopping
- **Download folder check:** a folder or drive the app can't save to is refused when you pick it, not when the first download fails
- Fixed: a short connection problem in a recording's first minute could end it
- Fixed: a recording cut off by a power cut showed the wrong end time
- Fixed: the TV guide went empty when its server answered with an empty guide. The last good one now stays
- Fixed: a film left paused here could overwrite the place you had reached on another device
- Fixed: slow, garbled Dolby 5.1 sound on some TVs with a Realtek chip, and 4K channels that went on stuttering after returning to the full screen

## 1.14.0

- **Background Sound (phones):** the sound goes on when you lock the phone or open another app, with pause, stop and next channel on the lock screen. **Play in Background** in the player does it straight away. Settings › Playback turns it off
- **Multi-Watch on phones:** up to four live channels at once, upright or sideways. Tap a picture for its sound, tap it twice for the full screen. Open it from Home, from the player, or by holding a channel
- **Kids categories:** choose which categories of Live TV, Movies and Series a kids profile can see. Everything else is gone from its lists, search and downloads, and new categories stay hidden until you tick them. Settings › Profiles, then the kids profile, **Choose Categories**
- **Save Downloads To:** put new downloads on this device, a USB drive, a memory card or a folder you choose. On the Downloads page and in Settings
- Fixed on phones: the player's buttons could disappear while you were still scrolling through them

## 1.13.0

- **Downloads:** save a film, an episode or a whole season and watch it without the internet. Press **Download** on its page, or hold OK on an episode. The new Downloads page pauses, resumes and deletes them. Downloads wait for Wi-Fi unless you change that, and wait while you watch if your playlist allows only one stream at a time
- **My Lists:** make your own lists, such as "For the weekend", with **+ Add to a List** on any film or series. Each list gets its own row on Home and in Movies and Series, and each profile has its own lists
- **Shuffle:** a button on a series' page plays its episodes in a random order, and doesn't repeat one until all have played
- **Trailers:** a button on every film and series opens the trailer in YouTube, or searches YouTube for it
- **Cast:** with a TMDB key, see who is in a film or series. Pick an actor to read about them and see what else in your playlists they are in
- **Kids Profiles:** Settings › Profiles can make a profile a kids one. The parental lock stays on in it, and leaving it or opening Settings needs the parental PIN. Turn on Parental Controls first
- Fixed: the app could close by itself in the first moment after opening, when its settings file was just being made
- Fixed: on a phone, Home could open scrolled down a little, with its first row cut off

## 1.12.0

- **Watchlist:** put films and series by for later with the new **+ Watchlist** button on their page. They get a row of their own on Home and in Movies and Series, and each profile has its own list
- **New Episode Alerts:** when a series in your Watchlist or Favourites gets a new episode, the app tells you, with a line at the top or a notification on phones, and the series shows in a **New Episodes** row until you open it. Settings › Movies & Series turns it off
- **Automatic Backup Channel:** when a channel won't play, the app tries other copies of it by itself, from the same playlist first and then your others. Settings › Channels turns it off
- **This Game:** while a match is on, a button in the player lists the other channels showing it
- Fixed: a film's or series' page opened from Home could show it as not a favourite when it was

## 1.11.1
- Fixed: the pop-up that asks which quality to play stopped appearing for a movie or series once one of its copies had been watched
- The pop-up waits longer for a series on a slow provider, and notices copies added by a playlist update

## 1.11.0
- Voice search: a microphone button beside the search box, on devices that can turn speech into text. Say a channel, film or programme. On many Fire TVs the remote's microphone only works with Alexa, so the button doesn't show there
- On Soon: a new page of what just started or starts in the next two hours on every channel, in rows for sport, movies, entertainment, kids, news and more. Open it from Home, the button above the TV guide, or by holding OK on any channel. On a phone, tap the clock at the top of Home or the TV guide
- On Soon: pick a programme that hasn't started to set a reminder, or a recording if recording is turned on
- Screen Off: the picture goes black and the sound plays on, for music channels. Press OK while watching, then Settings, Screen Off. Any button brings the picture back
- Still Watching?: after 3 episodes in a row with nothing pressed, the app asks before playing the next one. Change the number or turn it off in Settings, beside Auto-Play Next Episode
- Settings, Remote Control: On Soon and Screen Off can be given a button of their own

## 1.10.0
- Two playback engines. ExoPlayer starts Live TV fast, as before; libmpv (FFmpeg), new, plays movies and series in almost any format
- If one engine can't play a channel or a title, the other one tries by itself, from the same place
- 4K and HDR films use ExoPlayer, which gives the TV the full picture
- Settings, Picture & Sound, Playback Engine: Automatic, ExoPlayer Only or libmpv First
- libmpv needs Android 8 or newer; on Android 7.1 ExoPlayer plays everything. Protected channels, network shares, live pause, recordings and Multi-Watch stay with ExoPlayer
- Black is black again in films: Android laid a faint white over the player
- The app is a larger download, because of the second engine

## 1.9.1
- Smoother: opening or sorting a category with thousands of channels no longer holds up the screen, and A–Z sorting is several times faster
- Smoother: channel lists with logos scroll more lightly. Logos stay saved instead of downloading again, and a link that no longer exists is only tried once
- Movies, series and the TV guide do their heavy work in the background
- Android can prepare more of the app ahead of time, for quicker opening and first scrolls

## 1.9.0
- SportsHub: team lists for every league with teams. CFL, Super League, AFL Women's, handball, Gaelic games, netball and more had none
- Ice hockey: PWHL, the CHL (OHL, WHL, QMJHL and the Memorial Cup), AHL, ECHL, USHL, World Juniors and Europe's main leagues
- Over 200 more leagues and cups, in almost every sport: U Sports football, NBA G League, EuroLeague, Canadian Elite Basketball League, Japanese and Korean baseball, Major League Rugby, NRL Women's, Canadian Premier League, Northern Super League, 3. Liga, Ekstraklasa, Moto2, Diamond League and many others
- Two new sports: Field Hockey and Esports
- Phones: a star at the top of Sports opens a page to pick your competitions and teams
- Team badges now show on more games, and a team's page shows its last and next game in these leagues too
- Smaller leagues load only once you follow them, under Favourite Competitions, so SportsHub stays quick
- League of Ireland works again: its old source stopped

## 1.8.0
- A phone and tablet version, in the same app. The first time it opens, the app asks TV, or Phone or Tablet. Change it any time under Settings, App, Device Type. A TV that already has the app stays as it is
- Phones: upright pages with a bar at the bottom for Home, Live, TV Guide, Movies & Series and Sports
- Phones: Live TV plays above the channel list, with categories, a search box and a star for favourites. Hold a channel for more
- Phones: a TV guide to move with a finger, by day and category
- Phones: in the full-screen player, swipe up or down on the left for brightness and on the right for volume, swipe sideways to skip in films, and double-tap the sides
- Phones: the picture carries on in a small window when you leave the app while watching
- Support chat: a QR code beside the add-playlist form and in Settings, About. On a phone, a button opens it

## 1.7.0
- TV guide: buttons above the channels to pick the category, jump to another day, go back to Now, and sort. Press Up from the first channel, or Down from the top menu
- TV guide: jump up to two weeks ahead, as far as your guide goes
- Settings, TV Guide (EPG) is much shorter: one line for each guide, saying if it works and how many channels use it
- OK on a guide opens one small window: turn it off or on, shift its time, rename or remove it
- Less-used options moved to More Guide Settings. Nothing was removed, and your choices stay as they were
- Long lists, such as time offsets, open on the current choice

## 1.6.1
- New app icon, logo and TV banner: the ghost watching TV
- Profiles: up to 8 people, each with their own favourites, watch history, last channel and SportsHub teams. Add them under Settings, Profiles
- Who's Watching? asks for a profile when the app opens (it can be turned off), and a profile can have a 4-digit PIN
- Skip Intro, Skip Recap and Skip Credits buttons for movies and episodes, where viewers have filled in the times at theintrodb.org
- Settings, Movies & Series, Skip Intro: show a button, skip intros and recaps automatically, or off
- Backups include every profile

## 1.5.0
- SportsHub: a month Calendar of your teams' and competitions' games
- SportsHub: On Now lists the sport on your own channels, from the TV guide
- SportsHub: hold OK on a team for its fixtures and results
- SportsHub: Score Alerts show a line on screen when a favourite team's game starts, someone scores, and at the end (SportsHub Settings, off at first)
- SportsHub: when the guide doesn't name a game, its page suggests likely channels
- SportsHub: tennis rankings, NASCAR and IndyCar standings, and 19 more competitions

## 1.4.0
- SportsHub: netball, badminton, athletics, figure skating, curling, water polo, WRC, WEC, World Superbikes, BTCC, DTM, Formula 2, Premier Lacrosse League and AFL Women's
- SportsHub: use your own paid TheSportsDB key for full days of events (Settings, SportsHub, Override the Default Key)

## 1.3.0
- Movies & Series: when the playlist has a title in several qualities (SD, HD, 4K, 4K Dolby Vision), a pop-up asks which to play
- Your place carries over between qualities
- Turn it on or off under Settings, Movies & Series, Ask for Quality

## 1.2.0
- SportsHub: WNBA, UFL, CFL, IndyCar, LIV Golf, AEW, snooker, cycling and volleyball
- College volleyball: follow it under Favourite Competitions

## 1.1.0
- Series: a pop-up in the last 10 seconds of an episode says what's next, with a Play Now button
- Turn it on or off under Settings, Movies & Series, Up Next Pop-Up

## 1.0.3
- The add playlist screen shows where to find playlists and services: GhostCable.vip

## 1.0.2
- Updates are found in files named with their version number

## 1.0.1
- The app tells you when a new version is ready

## 1.0.0
- First version of Ghost Cable TV
