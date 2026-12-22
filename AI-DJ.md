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
- The DJ picks the next track from the queue: unheard first, then closest tempo. It
  auditions up to three silently and mixes the best one.
- When three or fewer unheard tracks remain, it switches Qobuz autoplay on.
- A playlist starts over only after all of it has played. Autoplay extras do not repeat.
- Quiet reverb tails (26 dB under the song's loud parts) and silence are cut.
- Beat-aligned fade when tempos are within 8%, otherwise a 6 s crossfade.
- Left alone: one-album queues with shuffle off, repeat-one, tracks under 90 s, USB DACs,
  casting.
- The DJ overrides "play next" choices, and Qobuz's "up next" list will not match.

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
