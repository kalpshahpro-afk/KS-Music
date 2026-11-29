# KS Music - Google Play branch (`playstore`)

`main` is the sideloaded build: the APK on GitHub Releases that your website links to, with the in-app updater.
`playstore` builds the **Google Play** version: same app, but it never updates itself (Google Play does that).

## What is different from `main`
- `AppUpdateConfig.IN_APP_UPDATES_ENABLED = false`: no GitHub update check, no APK download, no "Download latest" button, no auto-check toggle.
- Removed the `REQUEST_INSTALL_PACKAGES` permission and the APK-install `FileProvider` (Google Play restricts both).
- Settings shows "Updates are delivered through Google Play".

Everything else is shared. To pick up new features: `git checkout playstore && git merge main`
(conflicts can only happen in `AndroidManifest.xml`, `AppUpdateManager.kt`, `AppUpdateViewModel.kt` and `SettingsScreen.kt`).

## Workflow: "Build Play Store AAB"
File: `.github/workflows/build-playstore.yml` (lives on `main` because GitHub only runs schedules from the default branch; it always builds `playstore`).

| Trigger | What happens |
|---|---|
| Push to `playstore` | Builds a signed `.aab` (artifact). Uploads to Play only if `PLAY_UPLOAD_ENABLED=true` and a first release exists. |
| Nightly 03:47 UTC | If a new NewPipeExtractor release exists: build with it and upload (only when `PLAY_UPLOAD_ENABLED=true`). |
| Manual run | Options: version, `upload`, `record`, `track`. |

Versioning mirrors the APK workflow: patch bump each build, `versionCode = MAJOR*1000000 + MINOR*1000 + PATCH`.
State is kept in git tags `play-X.Y.Z` (these never touch GitHub Releases or the in-app updater).

### One-time setup
1. Play Console: create the app (package `com.aistudio.ksmusic.vqrkmp`) and finish the store listing / App content forms.
2. Run the workflow manually (upload off), download the `.aab` artifact and upload it **by hand** to the Internal testing track. Enrol in Play App Signing.
3. Manual run with `record` on and the same version: this saves `play-X.Y.Z` as the baseline.
4. Google Cloud: enable *Google Play Android Developer API*, create a service account + JSON key.
5. Play Console > Users and permissions > invite the service account email, with release permissions for this app.
6. GitHub > Settings > Secrets: add `PLAY_SERVICE_ACCOUNT_JSON` (the JSON key). The signing secrets are the same ones the APK workflow uses.
7. GitHub > Settings > Variables: `PLAY_UPLOAD_ENABLED=true`, `PLAY_TRACK=internal` (switch to `production` when ready).

## Store listing (copy/paste)
**App name (30 max):** KS Music - Player & Equalizer

**Short description (80 max):** Offline music player with 12-band EQ, synced lyrics, crossfade and home widget.

**Full description (4000 max):**

KS Music is a fast, good-looking music player for the songs you already own. Pick your files or folders and listen - no account, no ads, no subscription.

PLAYS YOUR OWN MUSIC
- Add songs or whole folders (MP3, FLAC, WAV, AAC, OGG) with the Android file picker - no broad storage access needed
- Browse by albums, artists, genres and folders
- Smart artist splitting for tags like "feat." and "&", and a minimum-length filter to hide short clips
- Queue, shuffle, repeat, and resume exactly where you stopped

STUDIO-GRADE SOUND
- 12-band equalizer with presets and your own saved profiles
- Import AutoEq headphone correction profiles
- Crossfade between tracks, ReplayGain loudness matching, playback speed and pitch, skip silence

LYRICS
- Shows lyrics embedded in your files and synced (LRC) lyrics
- Optional online lookup of synced lyrics (off until you turn it on)
- Lyrics overlay while you listen

MADE TO BE USED
- Now Playing screen that adapts its colours to the album art
- Home-screen widget and lock-screen / notification controls
- Backup and restore of your library data and settings
- Reduced-effects mode that keeps things smooth on low-memory phones

PRIVACY FIRST
- No account, no ads, no tracking
- Your music stays on your device
- Optional online features only talk to the network when you enable them

KS Music is open source. Source code: https://github.com/kalpshahpro-afk/KS-Music

**Category:** Music & Audio | **Tags:** music player, equalizer, offline music | **Ads:** No | **In-app purchases:** No

## Privacy policy (host this on your website and paste the URL in Play Console)
KS Music does not create accounts and does not collect, sell or share personal data. Music files you add stay on your device.
When you turn on online lyrics, the song title, artist, album and duration are sent to LRCLIB (lrclib.net) to find lyrics.
KS Music contains no advertising or analytics. You can delete all app data from Android Settings > Apps > KS Music > Storage.
Contact: <your email>.
