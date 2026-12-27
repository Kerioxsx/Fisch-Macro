# OSTify

An Android app that starts your Spotify soundtrack for the game you're playing, built with
dual-screen handhelds such as the AYN Thor in mind (not yet tested on one).

**OSTify does not remove a game's own music.** You turn that off in the game's settings, and OSTify
records that you did. It plays no audio and captures none.

## Before you rely on it: Spotify's rules

[Spotify's Developer Policy](https://developer.spotify.com/policy/) (the version effective 7 January
2027) says:

> Do not synchronize any sound recordings with any visual media […]
>
> Do not permit any device or system to segue, mix, re-mix, or overlap any Spotify Content with any
> other audio content

Starting music for a game and playing it over the game's effects may fall under either rule. Spotify
could refuse wider access or revoke the app's Client ID. Keep this in mind before sharing or
publishing OSTify. See also [PRIVACY.md](PRIVACY.md).

## What is implemented

- Sign-in with Authorization Code + PKCE (no client secret), disconnect, token refresh and re-sign-in
- A new sign-in every 180 days, when Spotify expires the refresh token
- Tokens encrypted with an Android Keystore key; app backup disabled
- Current track, artist, artwork, device and playing state
- Play, pause, previous, next and seek
- Your playlists, or any pasted track, album or playlist link, as a game's soundtrack
- Game profiles remembered between launches
- **Launch** button: selects the profile, starts its soundtrack and opens the app
- Optional detection of a profile's app coming to the front
- With detection on: one automatic resume if Spotify pauses within 20 seconds of a game starting
  (can be switched off). Returning to a game also resumes its soundtrack, unless you paused in OSTify.
- Messages for sign-in failure, non-Premium, no device, refused account, rate limit, used-up quota and network loss

## What you need

- **Spotify Premium.** Playback control requires it, and so does owning a Web API app.
- **Your own Spotify app** from the [developer dashboard](https://developer.spotify.com/dashboard).
  A personal app can have up to five allowlisted users.
- **The Spotify app** (or another Spotify Connect device) running and recently used.
- Android 10 or newer.
- For detection only: **Usage access**, granted in Android settings. No root.

## Setup

1. In the dashboard, create an app, select the Web API, and add the redirect URI
   `ostify://spotify-callback`. Under user management, add your own account.
2. Install OSTify, open the Spotify tab, paste the Client ID and tap **Connect Spotify**.

If the dashboard or sign-in rejects the redirect URI, see *Limitations*.

## Build and install

With JDK 17 or newer and the Android SDK (platform 35):

```sh
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

Set `ANDROID_HOME`, or put `sdk.dir=/path/to/sdk` in `local.properties`. The GitHub Actions
workflow runs the same build and uploads the APK as the `ostify-debug-apk` artifact.

## Layout

| Path | Contents |
| --- | --- |
| `core/` | Plain Kotlin: PKCE and tokens, Web API, profiles, session logic, tests |
| `app/` | Android: Keystore storage, game detection service, Compose UI |

## Why the Web API

The Web API covers playlists, playback state and control with one sign-in and no binary SDK in the
repository. Its weakness is that it needs an active Spotify device and a network connection. Spotify's
[App Remote SDK](https://github.com/spotify/android-sdk) (beta, downloaded as an AAR) controls the
local Spotify app and can be added behind the `PlayerControl` interface if that proves a problem.

## Limitations

- No muting of game music, and no source separation.
- Android sees only the app in front. All GameNative games, and all games in one emulator, look the
  same, so select the profile (or use **Launch**) for the game you're about to play.
- With two screens, the most recently resumed app counts as the game.
- Whether Spotify and a game play together depends on the game's audio-focus behaviour.
- Spotify documents custom-scheme redirect URIs as allowed for mobile apps. If yours is rejected,
  an HTTPS App Link on a domain you control is needed; change `SpotifyAuth.REDIRECT_URI` and the
  manifest intent filter.
- Local files and podcasts have limited metadata.
- Spotify requires its logo for attribution and a link back wherever its metadata appears. The logo is
  not bundled and the playlist picker has no links, so fix both before distributing.
- No offline control.

## Testing

Unit tests in `core/` use made-up responses, and Robolectric tests in `app/` open the screens on a
simulated Android. They do **not** test live Spotify behaviour, Keystore storage or game detection.
Nothing here has yet been run against a real account or device.

### Manual checks

| # | Do this | Expect |
| --- | --- | --- |
| 1 | Connect with your Client ID | "Connected as …" and your playlists in the profile editor |
| 2 | Add a game, pick a playlist, save, close and reopen OSTify | Profile and selection are still there |
| 3 | Play something in Spotify, then tap **Launch** on the profile | The playlist starts and the app opens |
| 4 | Launch a GameNative game | Note whether Spotify keeps playing, ducks or pauses |
| 5 | Repeat with an emulator, e.g. PPSSPP or Dolphin | Same note; behaviour may differ |
| 6 | Start detection, then open the game from the home screen | The soundtrack starts within a few seconds |
| 7 | Play another media app to interrupt Spotify | Outside the 20 s launch window it stays paused |
| 8 | Pause from OSTify right after a launch | It stays paused |
| 9 | Remove OSTify in your Spotify account's apps page, then wait for the token to expire (up to 1 h) | Asks you to connect again |
| 10 | Turn on airplane mode, then off | Network message, then recovery |
| 11 | Force-stop Spotify and tap **Launch** | "No Spotify device is available" |
| 12 | In a game, set Music to 0 and keep SFX up | Effects stay audible over Spotify; record it in the profile |

## Towards real OST replacement

1. **Per-game settings guide.** Test popular games and record which have separate music sliders.
2. **Container and emulator options.** Check GameNative and each emulator for anything that separates
   music from effects. Most receive an already mixed stream.
3. **Game-specific mods or patches** that silence the music tracks, per title.
4. **Shareable profiles** recording the method that worked for each game.
5. **Source separation research.** Android playback capture needs a consent prompt and
   `RECORD_AUDIO`, and the source app can opt out. It also gives a copy of the audio without muting
   the original, so the original would have to be silenced while still being captured, which is
   unproven. Latency, battery use and quality on the Thor would need measuring first.

---

Copyright (c) 2026 Kerioxsx. All rights reserved.
