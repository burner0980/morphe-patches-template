# Burner + Claude Patches

Patches for **Qobuz 10.3.0.2** (`com.qobuz.music`) for Morphe,
made by Burner + Claude. Other Qobuz versions, including the beta, are not supported.

**Experimental.** Expect bugs, and keep an unpatched APK to go back to.

## Patches

| Patch | What it does |
| --- | --- |
| AI DJ | Crossfades and beat-matched blends, without editing your queue. |
| Playlist builder | Makes playlists of up to 1000 songs by genre and decade. |
| Uniform app icon | A single-symbol Qobuz icon on black. |
| Remove telemetry | Turns off Braze, Firebase and Facebook tracking. |

## Install

1. In Morphe, open **Sources**, tap **+** and add
   `https://github.com/burner0980/morphe-patches-template`.
2. Select the original Qobuz 10.3.0.2 APK and choose your patches.
3. Uninstall the store version first: the patched app is signed differently.
   Offline downloads are lost when you uninstall.
4. Install the patched app and sign in.

**Updating:** refresh the source in Morphe, then patch the original APK again.

## AI DJ

Open the **Qobuz DJ** icon. Changes apply without restarting.

| Setting | Effect |
| --- | --- |
| Crossfade | Turns mixing on or off. |
| Beat matching | Nudges tempo by up to 8% to line up beats. |
| Beat-matched blends of 8 or 16 bars | Length depends on the song and its outro. |
| Crossfade without bars | Seconds used when songs cannot be beat matched. |
| Start blends on a phrase | Begins matched blends on a 16-beat phrase when one is found. |
| Bass swap | Hands the bass from one song to the next mid-blend. |
| Volume levelling | Turns loud songs down. Not bit perfect. |
| Trim silence and reverb tails | Removes quiet gaps at starts and ends. |
| Skip songs already played this session | A session ends after six idle hours. |
| Add similar songs when a single-song queue ends | Uses Qobuz autoplay. Albums and playlists are left alone. |

**Forget played songs** lets repeats play again. Shuffle and queue order are left to Qobuz.

## Playlist builder

Open Qobuz and load any page, then open the **Qobuz Playlists** icon.

1. Tick any decades (none means all).
2. Tick Qobuz or MusicBrainz genres, or type **Extra styles** such as
   `uk garage 60%, bassline 40%`. Genres without a percentage share the rest equally.
3. Optionally tick **English only**. It is a guess from titles and genres.
4. Choose one playlist, or a split by decade, genre or both.
5. Tap **Find 1000 songs**, check the summary, then **Save to my playlists**.

Songs come from Qobuz's catalogue, not your library. MusicBrainz finds must match the
artist and title on Qobuz. Large builds can take many minutes, and narrow choices may
find fewer than 1000.

**Discogs (optional):** create a token at <https://www.discogs.com/settings/developers> and
paste it into the app. It searches your MusicBrainz ticks and Extra styles. Never commit the
token to a repository.

**If it stops:** found songs are kept. Use **Resume last search**, or **Save** what there is.
An interrupted save continues into the same playlists. Saving everything clears the cache.

**Progress:** a notification shows a progress bar. For a pill over other apps, tap
**Show progress over other apps** and allow it. If Android greys the switch out, open the
app's **App info**, tap the menu and choose **Allow restricted settings**.

## Remove telemetry

Nothing to set up. Braze messages stop too. Qobuz's own play reporting stays on, so plays
still count for artists. It does not guarantee zero tracking.

## Outside services and permissions

- The playlist builder sends genre and decade searches to Qobuz, MusicBrainz and, with a
  token, Discogs.
- Permissions it can ask for: notifications, and display over other apps.

## Troubleshooting

| Problem | Try |
| --- | --- |
| Source will not download | Check the latest build under **Actions** is green. |
| Changes missing | Refresh the source and patch the original APK again. |
| DJ misbehaves | Turn **Crossfade** off, then copy the log from **Qobuz DJ**. |
| Playlist builder cannot sign in | Open Qobuz, load a page, then return. |
| Background build stalls | Set Qobuz's battery use to **Unrestricted**. |
| Old icons remain | Restart the phone. |

Report bugs in **Issues** with your Android version, the steps and the DJ log if relevant.
The log contains song names.

## Building

Every push to `main` runs **Build patch** in GitHub Actions and publishes a release and
`patches-bundle.json`.

## Credits and licence

Built from the [Morphe patches template](https://github.com/MorpheApp/morphe-patches-template).
See `LICENSE` and `NOTICE`. Not affiliated with Qobuz, MusicBrainz, Discogs or the Morphe
project.
