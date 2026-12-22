# AI DJ for Qobuz 10.3.0.2 (Morphe patch)

Beat matches and crossfades each track into the next. "AI" here means on-device
tempo and beat detection; nothing is sent to a model or server.

## Build
1. On GitHub, "Use this template" on MorpheApp/morphe-patches-template and clone it.
2. Delete the template's example patches and extension sources. Keep its Gradle files.
3. Copy this `patches/` and `extensions/` content into the clone.
4. Add `gpr.user` and `gpr.key` (a GitHub token with read:packages) to
   `~/.gradle/gradle.properties`, then run `./gradlew buildAndroid`.
5. Apply `patches/build/libs/*.mpp` to the Qobuz 10.3.0.2 APK with Morphe.

Morphe re-signs the app, so uninstall the store version first (downloads are lost).

## Behaviour
- Picks the next track and moves it to the top of Qobuz's queue.
- "Play next" and tracks you drag stay where you put them. Tracks you add outrank
  autoplay's suggestions.
- Scores: tempo, loudness (as a stand-in for mood), genre, recent artists, your skips.
- Turns Qobuz autoplay on when three or fewer unheard tracks remain.
- Crossfades, beat matched when tempos are within 8%. Trims silence and reverb tails.
- Turns loud tracks down to a common level (never boosts). This is not bit perfect.
- Keeps an album running when shuffle is off.
- Swaps the bass partway through each fade, using Android's equalizer.
- Prefers harmonically compatible keys, and shortens fades when keys clash.
- Starts beat-matched fades on a 16-beat phrase when one can be found.

## Not included
Era matching (queue items carry no release year), true mood or song-section detection,
and searching the catalogue. Recommendations come from Qobuz autoplay.

## Status and limits
- Not built with Gradle and not run on a device. The Java compiles against stub
  Android classes; the beat detector was tested on synthetic click tracks only.
- It uses the older `bytecodePatch` API, which newer Morphe accepts with a warning.
- Untested: whether Qobuz's servers allow the second stream, and whether tempo
  change works on every hi-res output path.
- It uses extra data, and Qobuz's play statistics will see the outgoing track as
  skipped a few seconds early.
- No on/off switch: patch without "AI DJ" to remove it.

## If something fails
`adb logcat -s QobuzDJ` shows runtime errors. Obfuscated names are all in
`Qobuz.java` and the fingerprints in `AiDjPatch.kt`.
