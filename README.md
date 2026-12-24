# Burner + Claude Patches

Patches for **Qobuz 10.3.0.2** (`com.qobuz.music`), made by Burner + Claude.

**Experimental.** Expect bugs, and keep an unpatched APK to go back to.

## Patches

| Patch | What it does |
| --- | --- |
| AI DJ | Crossfades, 8 or 16 bar beat-matched blends, phrase alignment, volume levelling, silence trimming and skipping songs already played. Leaves your queue alone. |
| Remove telemetry | Turns off Braze, Firebase and Facebook tracking. Qobuz's own play reporting stays on. |
| Last.fm scrobbling | Sends what you play to your Last.fm profile. |

## Install

1. In Morphe, add `https://github.com/burner0980/morphe-patches-template` as a source.
2. Select the Qobuz 10.3.0.2 APK and choose your patches.
3. Uninstall the store version first, because the patched app has a different signature.

## Settings

Patches with settings add their own app icon: **Qobuz DJ** (including the DJ log) and
**Qobuz Last.fm** (needs your own Last.fm API key and secret).

## Reporting a bug

Open an issue with the steps and the log from **Qobuz DJ**. The log contains song names.

## Credits and licence

Built from the [Morphe patches template](https://github.com/MorpheApp/morphe-patches-template).
See `LICENSE` and `NOTICE`. Not affiliated with Qobuz, Last.fm or the Morphe project.
