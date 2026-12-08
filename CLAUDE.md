# Basic Audio Player: notes for Claude

The README explains what the app does and how it is laid out. This file is what a new
session needs on top of that: who it's for, how the owner likes to work, how to build and
test, why things are the way they are, and what is still open.

## Goals

- A personal music player for one phone: Galaxy S22 Ultra (Exynos 2200), Android 16.
  `minSdk 36`, `targetSdk 36`, arm64 only.
- Priorities, in order: least RAM, then least CPU and battery while playing. APK size and
  the amount of code don't matter, as long as the code stays maintainable.
- Plain Android views with the Pixel / Material You look. No Compose, AppCompat or
  media3-session.
- Optional features must be easy to remove and add back: each has a switch in
  `app/src/main/java/.../Features.kt`, and its files are listed next to the switch.

## Working with the owner

- When they ask a question, answer it. Don't start building until they ask for a change.
- Plain explanations. They test on the phone and report back, often with screenshots.
- If a request can't be done as described (Android doesn't allow it), say so and offer
  what can be done, before building.
- Work on a feature branch, never directly on `master`. No pull requests and no GitHub
  releases unless they ask. The current branch is `ccr-26ae1b6d-enbhl5`; merging it into
  `master` is their call.
- Formats they care about: mp3, m4a, aac, opus, ogg (Vorbis, Opus, FLAC, Speex), spx, wav
  up to 64-bit / 768 kHz, flac up to 32-bit / 768 kHz, xm, mod.

## Build and test

- CI: `.github/workflows/build.yml` runs `./gradlew testReleaseUnitTest assembleRelease`
  on pushes to `master`, pull requests and manual runs. The APK is the run's
  `app-release.apk` artifact. Only a push to `master` replaces the `latest` release.
  Start a build of a branch with:
  `gh workflow run build.yml --ref <branch>`
- Local build: JDK 17, Android SDK with NDK, CMake 3.22.1 (Android Studio installs them).
  `./gradlew assembleRelease`, unit tests with `./gradlew testReleaseUnitTest`. The first
  build downloads libFLAC, libspeex, libogg and libopenmpt (SHA-256 checked).
- Signing: the owner has a release key (`release.jks` + its password, kept by the owner,
  never in the repository, which is public). The SIGNING_* repository secrets are not set
  (cloud sessions can't set them), so CI signs with a throwaway key; every APK handed to the
  owner must be re-signed first with `tools/SignApk.java` (see its header), and its printed
  fingerprint must be
  08:02:8B:A1:37:99:9B:28:8B:5B:99:34:C5:5B:B4:FA:DB:9C:80:EE:86:61:33:24:CC:00:9D:C1:3D:F4:23:15.
  If the key isn't at hand, ask the owner for it rather than sending an unsigned build:
  an APK with another key can't update the installed app, and uninstalling deletes its data.
- The phone over USB (Android platform-tools; USB debugging on):
  - install: `adb install -r app-release.apk`
  - app id: `com.ferhatozcelik.jetpackcomposetemplate` (left over from the template)
  - logs: `adb logcat --pid=$(adb shell pidof -s com.ferhatozcelik.jetpackcomposetemplate)`
  - screen recording: `adb shell screenrecord /sdcard/demo.mp4` (3 minutes at most),
    then `adb pull /sdcard/demo.mp4`
  - UI: `adb shell uiautomator dump` for element positions, `adb shell input tap x y`,
    `input swipe` (a swipe in place with a duration is a long-press)
- The app's info screen (the ⓘ button) shows the output device, what the audio chip can
  decode, Android's decoders, how recent songs were decoded, and the volume findings.
  Ask the owner for a screenshot of it when debugging audio.

## Decisions, and why

- **FLAC**: every FLAC file with a known length is decoded by libFLAC in the app. Samsung's
  `c2.sec.flac.decoder` garbles 24-bit files when asked for float output (too fast, pitched
  up, distorted). The few left over (Ogg FLAC, unknown length) prefer Android's stock
  `c2.android.flac.decoder` (`orderDecoders` in `playback/Players.kt`).
- **Native decoders** hand ExoPlayer an RF64 WAV stream (`DecodedWavDataSource`), so
  seeking, gapless playback, clipping and output are the same path for every format.
- **Offload** only with the screen off, and off before a seek: the chip can go silent after
  quick repeated seeks.
- **USB DACs**: the mixer runs at the track's rate (`UsbRateMatchingAudioSink`), not
  exclusive bit-perfect mode, which would mute every other sound.
- **Repeat**: everything that plays is a list of `Entry` (song or part, played `times` in a
  row). `times` becomes that many queue items in a row, so repeats are gapless. Counts live
  in `RepeatPolicy` (plain Kotlin, unit-tested): ALL with a count is passes through the
  queue, ONE with a count is plays of each entry. The A–B loop swaps the playing item for
  a clipped copy held on repeat-one through a policy override.
- **Volume**: apps can't read or set Bluetooth headphones' own volume. With absolute volume
  on (the default) Android's media volume is the headphones' volume; with it off they have
  two volumes and the phone only knows its own. The app offers Android's volume plus its own
  gain per output device (`player.volume`), shown below Android's lowest step. "Disable
  absolute volume" is the system property `persist.bluetooth.disableabsvol`, which Android
  may hide from apps.
- Left out on purpose: equalizer and bass boost, colors from album art.
- Media3 1.11.1, one audio renderer only, float output.

## Status (8 December 2026)

- Branch `ccr-26ae1b6d-enbhl5` has the rewrite and every feature since. Not merged into
  `master`.
- New since: tags read from files (`library/tags/`), sorting, song details, and a fix for
  the player card's artwork showing as a plain square (the placeholder's tint stayed on).
- New since: search, editing tags and labels (kept in the app, `SongEdits`), writing tags
  into MP3 and FLAC files (`library/tags/write/`, backup, read-back check and restore), and
  a repeat button in the notification. Writing now covers M4A, Ogg (Vorbis, Opus, Speex, FLAC) and WAV too.
- Built and unit-tested in CI but **not yet tried on the phone**: search, tag editing and
  writing, the notification repeat button, reading tags from files,
  sorting, song details, repeat with counts,
  parts, A–B loop, ordered selection and ranges, playlists, drag to reorder, the volume
  sliders, and the absolute-volume check (compare the info screen's Volume section with
  the developer option on and off).
- Seen on the phone: with CMF Buds 2 Plus over Bluetooth, the info screen reports no
  offload for any format. Worth checking MP3 and AAC on the speaker or wired.
- Waiting for a sample `.ogg` / `.opus` file (Serious Sam soundtrack) that misbehaved.
- The owner wants screen-recorded demo videos of every feature. Until then there is an
  animated guide on a mock of the app: https://claude.ai/artifact/5HzksgFiEBzdNFvinJLAQA
