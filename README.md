# Burner + Claude Patches

Patches for **Qobuz 10.3.0.2** (`com.qobuz.music`) for Morphe, made by Burner + Claude.
Other Qobuz versions, including the beta, are not supported.

**Experimental.** Expect bugs, and keep an unpatched APK to go back to.

## Patches

| Patch | What it does |
| --- | --- |
| AI DJ | Crossfades and beat-matched blends, without editing your queue. |
| Playlist builder | Builds playlists by genre and decade, or from a file. |
| Listening statistics | Your listening, charted on your phone. |
| Uniform app icon | A matching single-symbol Qobuz icon. |
| Remove telemetry | Turns off Braze, Firebase and Facebook tracking. |

## Install

1. In Morphe, open **Sources**, tap **+** and add
   `https://github.com/burner0980/morphe-patches-template`.
2. Select the original Qobuz 10.3.0.2 APK and choose your patches.
3. Uninstall the store version first, as the patched app is signed differently.
   Offline downloads are lost when you uninstall.
4. Install and sign in.

**Updating:** refresh the source in Morphe, then patch the original APK again.

The DJ, Playlists and Stats screens each have their own icon, share Qobuz's dark style,
and have a bottom bar for moving between them and Qobuz.

## AI DJ

Open **Qobuz DJ**. Changes apply without restarting.

| Setting | Effect |
| --- | --- |
| Crossfade | Turns mixing on or off. |
| Beat matching | Nudges tempo by up to 8% to line up beats. |
| Beat-matched blends of 8 or 16 bars | Chosen by song length and outro. |
| Crossfade without bars | Seconds used when songs cannot be beat matched. |
| Start blends on a phrase | Begins matched blends on a 16-beat phrase when found. |
| Bass swap | Hands the bass to the new song mid-blend. |
| Volume levelling | Turns loud songs down. Not bit perfect. |
| Trim silence and reverb tails | Cuts quiet starts and endings. |
| Skip songs already played this session | Presses Next when a repeat comes up. |
| Add similar songs when a single-song queue ends | Uses Qobuz autoplay. |

**Forget played songs** lets repeats play again. Queue order and shuffle stay with Qobuz.

The session and the DJ log reset each time the app starts, so copy the log before restarting.

## Playlist builder

Open Qobuz and load a page, then open **Qobuz Playlists**.

1. Tick decades (none means all). Ticked decades are shared evenly.
2. Tick Qobuz or MusicBrainz genres, or type **Extra styles** such as
   `uk garage 60%, bassline 40%`. Genres without a percentage share the rest equally.
3. Choose one playlist, or a split by decade, genre or both.
4. Tap **Find 1000 songs**, check the summary, then **Save to my playlists**.

Songs come from Qobuz's catalogue, not your library. Narrow choices may find fewer than 1000,
and large builds can take many minutes.

Radio edits, album-version labels, intros, outros, interludes, skits and tracks under a
minute are left out.

**English only** is a best guess from titles, genres and, for Discogs, release country.

**Discogs (optional):** create a token at <https://www.discogs.com/settings/developers> and
paste it into the app. Never commit it to a repository.

**Import a file:** export a playlist to CSV (for example with Exportify), then tap
**Choose CSV file**. Songs are matched by recording code, or exact artist and title, and
anything not found is listed. Up to 2000 songs.

**If it stops:** found songs are kept. Use **Resume last search**, or **Save** what there is.

**Progress:** shown in a notification. For a pill over other apps, tap
**Show progress over other apps**. If the switch is greyed out, open **App info**, tap the
menu and choose **Allow restricted settings**.

## Listening statistics

Open **Qobuz Stats** and pick a period. Counting starts when installed; a play counts after
30 seconds, or half of a shorter song.

- **Overview:** totals, streak, comparison with the period before, insights and top artists,
  songs, albums and genres.
- **Charts**, **Calendar** and **History**.
- **Audio:** sample rates, bit depths and outputs.
- **Discover** and **For you:** new music, listening personality, songs to rediscover.

Plays can be exported as CSV or deleted.

**For you** can create a share card with artist pictures and covers.

## Remove telemetry

Nothing to set up. Braze messages stop too. Qobuz's own play reporting stays on, so plays
still count for artists. This does not guarantee zero tracking.

## Outside services and permissions

- Playlist searches go to Qobuz, MusicBrainz and, with a token, Discogs.
- Statistics stay on the phone. Picture lookups ask Qobuz.
- Permissions that may be requested: notifications, and display over other apps.

## Troubleshooting

| Problem | Try |
| --- | --- |
| Source will not download | Check the latest build under **Actions** is green. |
| Changes missing | Refresh the source and patch the original APK again. |
| DJ misbehaves | Turn **Crossfade** off, then copy the log from **Qobuz DJ**. |
| Playlists or pictures say not signed in | Open Qobuz, load a page, then return. |
| Background build stalls | Set Qobuz's battery use to **Unrestricted**. |
| Old icons remain | Restart the phone. |

Report bugs in **Issues** with your Android version and the steps. The DJ log contains song names.

## Building

Every push to `main` runs **Build patch** in GitHub Actions and publishes a release and
`patches-bundle.json`.

## Credits and licence

Built from the [Morphe patches template](https://github.com/MorpheApp/morphe-patches-template).
See `LICENSE` and `NOTICE`. Not affiliated with Qobuz, MusicBrainz, Discogs or the Morphe
project.
