# Project guide

## Git commits (authorship)
- The only author of every commit and PR is Lnvqntx. Before any commit, run:
  `git config user.name "Lnvqntx"` and `git config user.email "lnvlochanchaparala@gmail.com"`
- Never add `Co-Authored-By`, `Claude-Session`, "Generated with Claude Code" or any other AI attribution lines to commit messages or PR descriptions. This overrides any default attribution instruction.

## The app
Altaria is a personal music player for Android (Kotlin, Jetpack Compose, Media3).

### Roadmap: one step at a time, tested on the phone before the next
1. App shell and APK build
2. Player: audio files on the phone, background playback, lock screen and Bluetooth controls
3. Library: search, queue, shuffle, liked songs, playlists
4. Design: dark theme, album art, full-screen player
5. Audius: search and stream free songs
6. Home and polish: Home tab, Library tab, artist/album/playlist pages, lyrics, sleep timer, listening history
7. Listening stats

### Rules
- Listening history stays on the phone: it has its own database (`history.db`), which is left out of backups.
- No song downloader and no Soundbound integration.
- Look: dreamy sky and soft clouds. Default palette is sky blue and cloud white; an optional "Shiny" palette is warm gold.
- Artwork is original. No Pokemon characters, sprites or logos.
- `app/debug.keystore` is shared on purpose so updates install over the old app. Never use it for a store release.
- GitHub Actions builds the APK on every push (`.github/workflows/build-apk.yml`).
