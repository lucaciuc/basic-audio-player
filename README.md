# Basic Audio Player

A small, offline music player for Android, built for one phone: the Galaxy S22 Ultra
(Exynos 2200) on the latest Android. It lists the music stored on the phone and plays it in
the background, with the notification, lock screen and Bluetooth controls Android users
expect. The UI follows the Google Pixel look: Material You colors from the wallpaper, the
Pixel "squiggly" seek bar and a play button that changes shape.

Kotlin, plain Android views, AndroidX Media3 ExoPlayer, and a small C++ library with
libFLAC, libspeex and libopenmpt. Android 16 (API 36) and 64-bit ARM only.

The goal is the least RAM, CPU and battery use while playing, at the cost of APK size and
code. There is no Compose, AppCompat or media3-session: the UI is framework views and the
media controls are the framework `MediaSession`.

## Formats

| Format | Decoded by |
| --- | --- |
| MP3, AAC, M4A | Android, or the audio chip with the screen off (if it supports the format) |
| Opus (`.opus`, Ogg Opus) | Android |
| Ogg Vorbis, Ogg FLAC | Android (stock decoder for FLAC) |
| WAV: 8/16/24/32-bit integer, 32/64-bit float, RF64, any rate | ExoPlayer reads it directly |
| FLAC, any bit depth up to 32-bit and any rate (768 kHz and beyond) | libFLAC 1.5.0 |
| Speex (`.spx`, or `.ogg` carrying Speex) | libspeex 1.2.1 + libogg 1.3.6 |
| XM, MOD, S3M, IT, MPTM | libopenmpt 0.8.10, rendered at 48 kHz float stereo |

The first bytes of each file decide (`FormatSniffer`). Formats Android already decodes
well stay with Android. FLAC does not: Samsung's FLAC decoder garbles 24-bit files when
asked for float output (they play too fast, too high and distorted), and Android's FLAC
decoder is libFLAC in software anyway, so decoding it in the app costs nothing extra. Its
tags and cover art are read by the app (`FlacTags`). The native decoders present their output to ExoPlayer as a WAV
stream (`DecodedWavDataSource`), so buffering, seeking, gapless playback and the audio
output are the same code path for every format. 64-bit float WAV and 32-bit FLAC reach the
audio output as 32-bit float, which is what Android mixes in.

FLAC cannot be 64-bit: the format stops at 32 bits per sample.

Android does not index `.xm`, `.mod` or `.spx` as music. Add the folder that holds them
under **Folders** in the app; it is scanned along with the MediaStore library.

## Features

- **Library**: every music file MediaStore knows about plus the added folders, with title,
  artist and duration, sorted by title using the phone's language rules. Refreshed whenever
  the app comes back to the foreground.
- **Background playback** in a foreground service while playing: media notification,
  lock screen, Bluetooth and headset buttons. Tapping the notification reopens the app.
  When paused the service leaves the foreground and Android may reclaim it.
- **Well-behaved audio**: audio focus (pauses for calls and other apps), pauses when
  headphones are unplugged, gapless between tracks, and starts (or resumes after a seek)
  once a quarter second of audio is buffered.
- **Hardware offload with the screen off.** While the screen is off, MP3 and AAC (and
  whatever else the chip reports it can decode gaplessly) are decoded by the audio chip from a
  large buffer while the CPU sleeps. With the screen on, and before any seek from the lock
  screen or Bluetooth, offload is off, because the chip can go silent after quick repeated
  seeks.
- **USB DACs at the file's sample rate.** With a USB DAC attached, the app asks Android to
  run the USB output at the track's sample rate in float or the deepest integer format the
  DAC offers, instead of resampling everything to one rate. This is Android's mixer path,
  not exclusive bit-perfect mode: volume and other apps' sounds still work.
- **Audio info screen** (the ⓘ button): the current output device and what it accepts,
  which formats the audio chip can decode by itself (asked from Android the same way
  ExoPlayer asks), a USB DAC's formats, Android's decoders and their limits, and a log of how
  the last songs were actually decoded, including whether offload kicked in with the screen
  off. No adb needed.
- **Open with**: other apps and file managers can open audio files in the player.
- **Pixel look**: Material You colors from the wallpaper, light and dark mode following the
  system, a wavy seek bar that flows while playing and flattens when paused, a play button
  that morphs from a circle into a rounded square, and grouped rounded list rows as in
  Android 16 settings.

## Project layout

`app/src/main/java/com/ferhatozcelik/jetpackcomposetemplate/`:

| File | What it does |
| --- | --- |
| `playback/PlaybackService.kt` | Owns ExoPlayer; foreground only while playing. |
| `playback/Players.kt` | Builds ExoPlayer with only the audio renderer, float output and the routing data source. |
| `playback/SystemMediaControls.kt` | Framework `MediaSession` and media-style notification. |
| `playback/ScreenOffOffload.kt` | Turns offload on with the screen off, off with it on or before a seek. |
| `playback/UsbRateMatchingAudioSink.kt` | Sets the USB output's sample rate and format per track. |
| `playback/FormatSniffer.kt` | Picks Android or a native decoder from the file header. |
| `playback/RoutingDataSource.kt` | Sends each file to Android's reader or the native decoder. |
| `playback/DecodedWavDataSource.kt`, `WavHeader.kt`, `NativeDecoder.kt` | Native decoder output as an RF64 WAV stream. |
| `playback/FlacTags.kt` | Title, artist, album and cover art from FLAC files. |
| `library/Library.kt`, `FolderStore.kt` | MediaStore query, added folders, sorting. |
| `ui/MainActivity.kt` | The activity, permission flow, list, folders dialog and "Open with". |
| `ui/InfoActivity.kt`, `AudioReport.kt`, `playback/OutputLog.kt` | The audio info screen and the log behind it. |
| `ui/NowPlayingCard.kt`, `WaveSeekBar.kt`, `PlayPauseButton.kt`, `TrackAdapter.kt` | The views. |

`app/src/main/cpp/` holds the JNI bridge and one decoder class per library. CMake downloads
the libraries' release tarballs (checked by SHA-256) and links them statically into one
`libbapdecoders.so`.

```mermaid
graph TD
    F["File (MediaStore or added folder)"] --> R["RoutingDataSource"]
    R -->|"MP3, AAC, Opus, Vorbis, WAV"| X["ExoPlayer extractors"]
    R -->|"FLAC, Speex, modules"| N["libFLAC / libspeex / libopenmpt"]
    N -->|"PCM as RF64 WAV"| X
    X --> D["MediaCodec (Android or audio chip)"]
    D --> S["Audio sink: float, USB rate matching"]
    P["PlaybackService"] --> X
    P --> C["MediaSession + notification"]
```

## Where the efficiency comes from

**No UI toolkit in memory.** Plain views draw with what the system has already loaded in
every app's process; Compose, its runtime and its fonts are gone.

**The playing position redraws one view.** While music plays, only the seek bar redraws,
about 30 times a second, reading the position straight from the player. The elapsed-time
label changes once a second. When the window isn't shown the seek bar draws nothing and
schedules no frames.

**One renderer.** ExoPlayer is built with only the audio renderer, so the video, text and
metadata renderers and their decoders are never loaded.

**No session library.** The framework `MediaSession` and `Notification.MediaStyle` replace
media3-session, which ran a second player wrapper and a binder-backed controller.

**Native decoders only when needed.** The `.so` is loaded the first time a file needs it.
Decoders read with `pread` from the file descriptor and hand ExoPlayer 4096-frame blocks.

**Offload with the screen off, as above, and few wake-ups otherwise.** ExoPlayer's dynamic
scheduling runs the playback loop only when the audio buffer needs refilling. A local wake
lock keeps playback going with the screen off and is released when paused.

**Built for one CPU.** Native code is compiled for ARMv8.2-A (the Exynos 2200's cores) with
unused sections stripped; Kotlin targets API 36 with no compatibility shims. R8 runs with
optimizations and resource shrinking, and a baseline profile precompiles the app and Media3
at install time.

## Building

Requires JDK 17, the Android SDK with NDK, and CMake 3.22.1 (Gradle installs the last two
if missing). The first build downloads the decoder libraries.

```
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. Unit tests run
with `./gradlew testReleaseUnitTest`.

### CI and signing

GitHub Actions builds every push to `master`, every pull request and every manual run
(Actions > Build and Release Android APK > Run workflow, on any branch). Each run keeps the
APK as a downloadable artifact; only a push to `master` replaces the `latest` release.

By default CI signs with a throwaway debug key that changes on every run, so Android
refuses to install a new APK over the previous one. To sign every build with the same
key, create one once:

```
keytool -genkeypair -keystore release.jks -alias release -keyalg RSA -keysize 2048 -validity 10000
```

and add these repository secrets (Settings > Secrets and variables > Actions):

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | output of `base64 -w0 release.jks` |
| `SIGNING_STORE_PASSWORD` | the keystore password |
| `SIGNING_KEY_ALIAS` | `release` |
| `SIGNING_KEY_PASSWORD` | the key password |

Keep `release.jks` out of the repository. The first APK signed with the new key needs
the old app to be uninstalled once; after that, updates install normally.

## Left out on purpose

- **Equalizer and bass boost.** The earlier version attached both at a fixed setting
  with no way to change them, which colored the sound.
- **Colors from album art.** The app uses the wallpaper colors instead, like other Pixel
  apps. The artwork still shows in the player card.
- **Exclusive bit-perfect USB output.** Android 14+ can give one app a USB DAC to itself,
  but that mutes every other sound and needs its own volume handling. Matching the sample
  rate gets most of the benefit.

## License

MIT License
