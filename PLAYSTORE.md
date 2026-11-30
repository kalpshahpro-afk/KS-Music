# KS Music - Google Play branch (`playstore`)

`main` is the sideloaded build: the APK on GitHub Releases that your website links to (in-app updater + YouTube Music).
`playstore` builds the **Google Play** edition. It is a different product on purpose:

## What is different from `main`
- **No YouTube features.** No NewPipeExtractor dependency, no stream extraction, no downloading, no playlist import,
  no YouTube share target. Google Play's Intellectual Property policy does not allow apps that download copyrighted content
  without authorization. `ytmusic/*`, `YouTubeMusicViewModel` and the two YouTube UI files are empty, API-compatible placeholders.
- **No in-app updater** (`AppUpdateConfig.IN_APP_UPDATES_ENABLED = false`), no install-APK permission or FileProvider.
- A CI check fails the build if NewPipe/Rhino classes or YouTube endpoints ever appear in the bundle.

Merging `main` into `playstore` (`git merge main`): when Git reports conflicts in the files above, keep the `playstore` version.
Never merge `playstore` into `main`.

## Releasing for the Play Store publisher (no Google API needed)
1. GitHub > Actions > **Build Play Store AAB** > Run workflow (leave "publish" on).
2. It creates a pre-release `play-X.Y.Z` with `KS-Music-playstore.aab` attached (pre-releases never affect the website link
   or the in-app updater). Versions bump the patch number each time, like the APK workflow.
3. Send your friend the release link. They upload the `.aab` in Play Console > Test and release > Create new release.
Pushes to `playstore` only build and verify the bundle (artifact kept 30 days); they do not publish.

Signing: the bundle is signed with your existing upload key (the same repository secrets as the APK workflow). Nobody needs the key:
Play App Signing re-signs the app for users. Keep the same upload key for every future release.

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

## Privacy policy (host on a website; paste the URL in Play Console)
KS Music does not create accounts and does not collect, sell or share personal data. Music files you add stay on your device.
When you turn on online lyrics, the song title, artist, album and duration are sent to LRCLIB (lrclib.net) to find lyrics.
KS Music contains no advertising or analytics. You can delete all app data from Android Settings > Apps > KS Music > Storage.
Contact: <your email>.
