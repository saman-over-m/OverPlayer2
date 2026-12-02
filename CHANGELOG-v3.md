# OverPlayer v3 – Advanced audio and Android Auto

## Added
- Advanced 31-band equalizer using Android `DynamicsProcessing` on API 28+ (31 independently adjustable frequency bands, -12 dB to +12 dB). API 26–27 use the platform Equalizer fallback.
- Simple/advanced equalizer mode selection is persisted per reported audio output. Custom 31-band curves are saved separately for each output name.
- Simple presets and BassBoost remain available. Bass can be adjusted without resetting the advanced curve.
- Android Auto media-browsing integration: service now exposes a Media3 `MediaLibraryService` session, local audio children and media search. Includes the automotive media descriptor and legacy MediaBrowserService action.
- Playlist editor now displays the saved playlist order and supports long-press drag-and-drop reordering. Order is persisted locally; each track can still be removed and more tracks can be added.
- Playlist playback follows the saved order.

## Still subject to device / distribution validation
- Android Auto projection depends on a compatible Android Auto phone/head unit, user permissions, and applicable Google distribution/quality-review requirements. This code integration is not a Google certification.
- Audio effects depend on Android vendor audio-effect support. API 26–27 cannot guarantee 31 actual processing bands; those devices fall back to their platform Equalizer.
- The APK was not built or device-tested in this environment. Run the included GitHub Actions workflow and test on a real phone and Android Auto head unit before release.
- YouTube audio playback/extraction is not implemented. YouTube Data API search only opens results in the official YouTube app/browser.

## OverLyrics update (v1.2.0)
- Added a dedicated OverLyrics screen in the player navigation.
- Added online-first lyrics lookup through LRCLIB's public API (no API key required), using title, artist, album and duration when available.
- Added local persistence for fetched lyrics so previously fetched tracks remain readable offline.
- Added LRC line timing and Lyricsfile word-level timing parsing where the provider supplies word timestamps.
- Added yellow per-word karaoke highlighting. When only line-level LRC timing exists, word highlighting is estimated across the line and explicitly labeled as estimated.
- Added both full-text and karaoke views, plus optional user-entered translations saved per local track.
