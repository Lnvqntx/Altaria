<p align="center">
  <img src="docs/banner.svg" alt="Altaria: your music, drifting through the clouds" width="100%">
</p>

# Altaria

A calm, cloud-themed music player for Android that plays the songs on your phone and streams free music from Audius.

[![Build APK](https://github.com/Lnvqntx/Altaria/actions/workflows/build-apk.yml/badge.svg?branch=main)](https://github.com/Lnvqntx/Altaria/actions/workflows/build-apk.yml?query=branch%3Amain)

[Screenshots](#screenshots) · [Features](#features) · [Install](#install) · [How it's built](#how-its-built) · [Privacy](#privacy) · [Roadmap](#roadmap)

## Screenshots

**Sky**: night blue, sky blue and cloud white

| Home | Player | Library | Artist |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/sky-home.jpg" alt="Home in the Sky theme" width="200"> | <img src="docs/screenshots/sky-player.jpg" alt="Full-screen player in the Sky theme" width="200"> | <img src="docs/screenshots/sky-library.jpg" alt="Library in the Sky theme" width="200"> | <img src="docs/screenshots/sky-artist.jpg" alt="Artist page in the Sky theme" width="200"> |

**Shiny**: deep warm night, soft gold and cream

| Home | Player | Library | Artist |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/shiny-home.jpg" alt="Home in the Shiny theme" width="200"> | <img src="docs/screenshots/shiny-player.jpg" alt="Full-screen player in the Shiny theme" width="200"> | <img src="docs/screenshots/shiny-library.jpg" alt="Library in the Shiny theme" width="200"> | <img src="docs/screenshots/shiny-artist.jpg" alt="Artist page in the Shiny theme" width="200"> |

The songs, artists and covers in these pictures are made up for the app's tests.

## Features

**Playing**
- Keeps playing in the background, with lock screen, notification and Bluetooth controls
- Pauses for calls and when headphones disconnect
- Queue you can rearrange, shuffle, and repeat all or one
- Picks up where you left off: same queue, song and position
- Sleep timer with a gentle fade out

**Your library**
- Songs, liked songs, playlists, artists and albums, with search and sorting
- Playlists with a cover collage or your own photo
- Swipe a song right to add it to the queue
- Hide folders you don't want to see
- Lyrics from the song file or a matching `.lrc` file; timed lyrics follow the song

**Audius**
- Trending songs, genres, and search for songs and artists
- Like Audius songs and mix them with your own in playlists and the queue
- Optional Wi-Fi only streaming

**Look**
- Slowly drifting clouds and two themes, Sky and Shiny
- Home screen with what you played recently and most
- A player that takes its colours from the album art

Audius songs are streamed only. Altaria has no download button.

## Install

You need a phone with **Android 8.0 or newer**.

1. On your phone, open the [Releases page](https://github.com/Lnvqntx/Altaria/releases) and download the newest `altaria-<version>.apk`.
2. Open the downloaded file.
3. The first time, Android says your browser or file app isn't allowed to install unknown apps. Tap **Settings**, turn on **Allow from this source**, and go back. The wording differs a little between phones.
4. Tap **Install**. Play Protect may ask about an app it doesn't know, because Altaria isn't on the Play Store.
5. Open Altaria and allow access to your music. Without it, you can still listen to Audius.

To update, install the newer APK over the old one. Your likes, playlists and settings stay. You can turn "Allow from this source" off again afterwards.

## How it's built

Altaria is written in Kotlin.

| Library | Used for |
| --- | --- |
| [Jetpack Compose](https://developer.android.com/compose) and Material 3 | All screens |
| [Media3](https://developer.android.com/media/media3) | Playback, notification, lock screen and Bluetooth controls |
| [Room](https://developer.android.com/training/data-storage/room) | Likes, playlists, queue and listening history |
| [Reorderable](https://github.com/Calvin-LL/Reorderable) | Dragging songs into order |
| [Robolectric](https://robolectric.org) | Tests on a simulated phone |

```mermaid
flowchart TD
    UI["Screens (Compose)"] --> VM["Library and Discover"]
    UI <--> Player["Playback service (Media3)"]
    VM --> Files["Songs on the phone (MediaStore)"]
    VM --> DB[("Likes, playlists, queue")]
    VM --> History[("Listening history")]
    VM --> Audius["Audius API"]
    Player --> Files
    Player --> DB
    Player --> History
    Player --> Audius
    Player <--> Controls["Lock screen, notification, Bluetooth"]
```

### Build and test

You need JDK 17 and the Android SDK (API 35). Android Studio brings both.

```bash
git clone https://github.com/Lnvqntx/Altaria.git
cd Altaria
```

Build the APK, which ends up in `app/build/outputs/apk/release/`:

```bash
./gradlew assembleRelease
```

Run the tests, which also save screenshots to `app/build/screenshots/`:

```bash
./gradlew testDebugUnitTest
```

GitHub Actions builds and tests every push. Pushing a version tag such as `v1.0.0` publishes a release, as long as the tag matches `versionName` in `app/build.gradle.kts`.

The signing key in this repo is public on purpose, so that every build installs over the last one. It only shows that an APK was signed with this shared key, not who made it, so get Altaria from this repo's Releases page.

## Privacy

Altaria has no account, ads, analytics or server of its own.

**Stays on your phone**
- Your song files and everything about them: titles, artists, covers and lyrics
- Likes, playlists, cover photos, hidden folders, the queue and settings
- Your listening history, which you can clear in Settings

If Android backup is on, your phone may include likes, playlists, cover photos and settings in its own backup. The listening history is left out.

**Goes to Audius, when you're online**
- The app's name, "Altaria", and your IP address, as with any internet request
- A request for trending songs when you open the app, because Home shows them
- What you search for on Discover, and the genres and artists you open there
- Which Audius songs you stream, and requests for their covers
- The ids of Audius songs in your likes, playlists, queue and history, once each time the app starts, to check they can still be played. They are sent without saying which list they come from.

Songs and covers come from servers in the Audius network. Nothing about the songs on your phone is sent. "View on Audius" opens the Audius website in your browser.

**Permissions**: access to audio files, internet and network state, and staying awake to play in the background.

## Roadmap

- [x] App shell and APK build
- [x] Player
- [x] Library
- [x] Design
- [x] Audius
- [x] Home and polish
- [ ] Listening stats (next)

## Credits

Streaming is made possible by [Audius](https://audius.co) and its [public API](https://docs.audius.org/api). Songs and covers from Audius belong to their artists.

Altaria is a personal project. It isn't affiliated with, endorsed by or sponsored by Audius.
