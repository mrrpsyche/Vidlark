# Vidlark

A light, simple, dark-themed YouTube client for Android.

## What makes Vidlark different

- **Calm by design.** No autoplay and no mini player. You watch one thing at a time.
- **Nightfall.** A home feed of suggestions, scored on your phone from your watch history and searches.
- **No account.** Subscriptions, history and Watch later are stored on your device.
- **Back that makes sense.** Press once for the previous video, twice quickly to return to where you started.
- **Small and uncluttered.** Compact rows, two home chips and a short icon-only bar.

## How Nightfall works

Nightfall runs on your phone, with no account and no AI server. It suggests videos using your recent searches, the channels you watch often and videos related to what you watched.

- A video shapes your feed only if you watched about 30% of it.
- Common words like "video" or "official" are ignored.
- Videos you keep skipping move lower.
- Shorts are left out.
- The feed is saved and changes only when you pull to refresh.

To find videos, Vidlark sends searches and video requests to YouTube. Your watch history is stored on your phone.

## Features

- Home with **Nightfall** and **Subs**, pull to refresh
- Search for videos, channels and playlists, with suggestions
- Player: swipe up for fullscreen, swipe down to close, double-tap to skip 10 seconds
- Choose audio language, resolution and speed
- Resume where you left off, with a progress line
- Video description panel
- Automatic retry when a video fails
- Channel pages: Videos, Shorts, Playlists, Live, Albums, About
- Library: History, Watch later and Channels, with multi-select delete
- Backup and restore; import subscriptions from NewPipe or Google Takeout (ZIP, CSV, JSON)
- Tappable links and timestamps in descriptions

## Planned

- More than one way to fetch videos
- Sponsor blocking (skip sponsored parts of videos)
- Video downloading

## Install

Download the latest APK from this repository's Releases or Actions page. Requires Android 6.0 or newer.

## Built with

Kotlin, Jetpack Compose, Media3 and [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor).

## Disclaimer

Vidlark is an unofficial app, not affiliated with YouTube or Google. It can stop working when YouTube changes.

## License

GPL-3.0
