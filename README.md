# OverPlayer

A local-first Android music player built with Kotlin, Jetpack Compose and AndroidX Media3.

## Implemented in this source package

- Device audio library scan, recently-added sorting and song/artist search.
- Local playback with Media3/ExoPlayer and a `MediaLibraryService` for background playback, system media controls, external media browsing and Android Auto media-library integration.
- Play/pause, next/previous, seek, shuffle and repeat controls.
- Full-screen Now Playing with five selectable styles: Neon, Minimal, Vinyl, Wave and Aurora. The selected style is saved locally.
- Album-art lookup through Android MediaStore where artwork is available.
- Persistent favorites, recently-played history, play-count based most-played ranking and editable named playlists (add/remove individual tracks and long-press drag-and-drop ordering), stored locally on the device.
- Sleep timer that pauses playback while the playback service remains active.
- Two-level equalizer: simple presets and bass controls, plus a real 31-band advanced curve backed by Android `DynamicsProcessing` on Android 9+; Android 8 falls back to the device Equalizer band count. Per-output advanced curves are stored separately. Audio-effect availability still depends on the device audio implementation.
- Bluetooth output route detection, per-output-name EQ preset and bass persistence, and an in-app car mode with larger controls.
- Live waveform visualizer using Android audio effects (asks for microphone/audio-capture permission only when the Wave theme is selected).
- YouTube Data API v3 search with an API key entered and stored locally in the app; results open in the official YouTube app/browser.
- Adaptive UI for different screen sizes and Android versions from API 26 upward.

## Build

Open this directory in Android Studio with JDK 17 and Android SDK Platform 35, or run the GitHub Actions workflow **OverPlayer Android Build**. The workflow builds a debug APK and uploads it as `OverPlayer-debug-apk`.

## Important scope notes

This is a local music player. Online music providers are not bundled: each provider needs its own official API, authorization and licensing. YouTube audio extraction or bypassing YouTube playback restrictions is intentionally not implemented. Android Auto media integration is provided through a browsable MediaLibraryService with local tracks and search. Actual projection depends on a compatible head unit/phone, Android Auto availability, permissions, and applicable distribution/quality-review requirements; this source package does not itself constitute Google certification. Bluetooth profiles are keyed to the reported output device name; device routing behavior varies by manufacturer. The visualizer requires Android RECORD_AUDIO permission and may be unavailable on some device audio implementations. YouTube Data API search does not provide raw audio streams or authorize background playback; results open in YouTube. The 31-band curve uses Android DynamicsProcessing (API 28+) and falls back to the platform Equalizer on API 26–27. The player UI and code have not yet been compiled or device-tested in this environment.

### OverLyrics
OverPlayer includes an online-first lyrics tab powered by LRCLIB's public API. It searches by track title and artist, and supplies album and duration when available to improve matching. Successful results are cached locally for offline reading. LRC line timestamps drive karaoke line following. If the returned Lyricsfile includes word-level timestamps, the currently sung word is highlighted yellow using those timestamps; when only line timestamps are available, the app estimates word progress across the line and labels it as estimated. Users can switch between full-text and karaoke views and save an optional personal translation per track. Lyrics availability and timing quality depend on the provider's catalog.


## OverPlayer-Next source package

This repository package preserves the working Android build workflow adjustments:
- JDK 17 and Gradle 8.9.
- Android SDK `sdkmanager` is located dynamically under `cmdline-tools` and its directory is added to `PATH`.
- Explicit installation of `platform-tools`, `platforms;android-35`, and `build-tools;35.0.0`.
- `PlaybackService` uses `MediaMetadata.MEDIA_TYPE_FOLDER_MIXED` for both browsable library-root entries.

The Now Playing UI includes five selectable designs (Classic, Glass, Vinyl, Spectrum, Typography), an in-page design chooser, animated design transitions, and a swipe-accessible playback queue. These UI changes have been source-checked; run GitHub Actions and test on a device before treating the APK as verified.
