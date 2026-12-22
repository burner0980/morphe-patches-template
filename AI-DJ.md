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
- About 110 s before the end, a silent second player listens to the start of the next
  track, then to the last 30 s of the current one.
- Silence (below about -50 dBFS) at the end of one track and start of the next is skipped.
- With shuffle on, tracks already heard are passed over until the queue has had a turn.
- Tempos within 8% (including half/double time): beat-aligned fade of 16 beats (6-12 s),
  then the new track eases back to its own tempo.
- Otherwise: a plain 6 s equal-power crossfade.
- Left alone: same-album playback with shuffle off, repeat-one, tracks under 90 s,
  USB DACs, casting.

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
