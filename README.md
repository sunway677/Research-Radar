# Research Radar

An Android app that tracks papers from ICLR, ICML, NeurIPS, CVPR and other venues on OpenReview: submissions, review ratings and decisions. It ranks them by relevance to your research interests and notifies you about high-value papers.

The interface is available in English and Chinese.

## Screenshots

<p>
  <img src="docs/screenshots/list.png" width="260" alt="Paper list ranked by relevance" />
  <img src="docs/screenshots/detail.png" width="260" alt="Paper detail with ratings, keywords and abstract" />
  <img src="docs/screenshots/settings.png" width="260" alt="Settings: rating range per venue and storage" />
</p>

From left to right: the paper list ranked by relevance; a paper's detail page with its review ratings, matched keywords and abstract; the settings for per-venue rating ranges and storage.

## Features

- **Paper tracking**: syncs the paper list, review ratings and status (oral, poster, under review, rejected, withdrawn) of the venues you choose.
- **Relevance ranking**: scores papers locally against your keywords. A hit in the title counts most, then keywords, then the abstract. No language model is involved and nothing costs money.
- **Rating conversion**: venues rate on different scales, so averages are compared as a share of each venue's scale. You can enter the scale yourself; left blank, it is inferred from the ratings seen.
- **Notifications**: during a sync, papers that are relevant and either well rated or accepted trigger a notification.
- **Also**: starring, search, filters by venue and status, English and Chinese interface, cache clearing, and shortcuts to your own OpenReview and Google Scholar profiles.

## What each venue exposes

This depends on what the venue makes public on OpenReview:

| Venue | Available |
|---|---|
| Venues with public submissions, such as ICLR | All submissions, review ratings, decisions |
| Venues with private submissions, such as NeurIPS, ICML, CVPR | Accepted papers only; ratings if the venue publishes them |

The tracked venues are set in Settings, one OpenReview venue id per line, for example `ICLR.cc/2027/Conference`.

## Install

Download the APK from the [Releases](https://github.com/sunway677/Research-Radar/releases) page and open it on your phone. Android 8.0 or later is required.

The APK is a debug build that is not signed for an app store, so Android asks you to allow installing unknown apps and may warn about an unknown developer.

## Account and privacy

OpenReview no longer serves paper data anonymously, so you sign in with your own OpenReview account.

- The password and session token are encrypted with the Android Keystore and stored on the device.
- The app talks only to `openreview.net`. There is no server of its own and it collects no data.
- Paper data is kept in a local database that you can clear in Settings.

## Build

You need Android Studio, or JDK 17 or later with the Android SDK.

```
git clone https://github.com/sunway677/Research-Radar.git
cd Research-Radar
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. You can also open the project in Android Studio and press Run.

- Minimum Android version: 8.0 (API 26).
- Unit tests: `./gradlew testDebugUnitTest`

## Usage

1. Sign in to OpenReview in Settings.
2. Enter your research interests, one keyword or phrase per line. Add `*2` to raise a weight.
3. Tap Sync now. The first sync of a large venue takes a few minutes.
4. Go back to the Radar tab to see papers ranked by relevance.

Syncing is manual by default. A 12-hour background sync can be turned on in Settings.

## Code layout

| Directory | Contents |
|---|---|
| `data/` | OpenReview client, response parsing, keyword scorer, local database, settings |
| `sync/` | Sync flow, notifications, optional background sync |
| `ui/` | Compose screens and view model |

## Notes

- This project is not affiliated with OpenReview or any conference. Use it considerately, do not sync more often than you need, and follow OpenReview's terms of use.
- Requests are spaced out and rate limits are waited for. When OpenReview asks for a human check, the app stops; it does not try to get around it.
- Relevance is plain keyword matching with no understanding of meaning. Treat it as a filter, not a judgement.

## License

[MIT](LICENSE)
