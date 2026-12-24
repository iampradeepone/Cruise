<div align="center">

<img src="docs/hero.png" alt="Cruise: a drive log that stays on your phone. A phone shows the Drive page with the month, the week, the last drive and a Start drive button." width="100%">

# Cruise

Records every drive — route, distance, time and speed — with the screen off, and keeps it all on the device.

`Android 10+` · `Kotlin` · `Jetpack Compose` · `MapLibre` · `SQLite` · `v1.0`

</div>

---

## Contents

- [What it does](#what-it-does)
- [Status](#status)
- [Privacy](#privacy)
- [Build the APK](#build-the-apk)
- [Test on real drives](#test-on-real-drives)
- [Working on it](#working-on-it)
- [Before sharing it](#before-sharing-it)
- [Where things are](#where-things-are)
- [The map service](#the-map-service)
- [Credits and licences](#credits-and-licences)

---

## What it does

| | |
|---|---|
| 🚗 **Drive** | One tap to start. Live speed, distance and time on a map that turns with you. Pause and finish are held, so a bump can't end a drive. |
| 🗓️ **History** | A calendar of the month tinted by distance, every drive on its map with a speed chart, replay, tags and saved places that name drives for you. |
| 📊 **Stats** | Week, month and year totals, when you drive, what for, in which vehicle, and every road you've driven. |
| 🔧 **Garage** | Cars, bikes and scooters with odometers, fill-ups and real mileage, reminders by date or distance (service, insurance, PUC, and FASTag for four-wheelers), and where you parked. |
| 📤 **Share** | A story-sized picture, GPX, CSV, a PDF report for mileage claims, and password-locked backups. |

### Version history

| Version | Highlights |
|---|---|
| **1.0** | Ready for release: scooters, FASTag only for four-wheelers, a Drive page that fits short screens with the vehicle beside Start, a new Settings footer, release signing, and tested updates from older versions |
| **0.6** | One design language, shorter words, Cruise's own map styles, a live map that turns with you, the road scene and bento tiles in the Garage, a checklist setup, movement between screens, an About screen with open-source notices |
| **0.5** | Saved places, tags, replay and the PDF report |
| **0.4** | The Garage |

## Status

> [!NOTE]
> Version 1.0 builds, its 123 unit tests pass, and it has been tested at length on an Android
> emulator — including an update from 0.5 with nothing lost. **It has not yet been on a real
> phone.**

## Privacy

- **Drives stay on the phone.** No account, no ads, no analytics, nothing uploaded.
- **The internet is used only for map pictures** from OpenFreeMap, which can therefore see
  roughly which area is being looked at. *Settings › Street map* turns it off; routes are then
  drawn without a map and nothing goes online.
- **No cloud backup.** Android's own backup is off (`allowBackup="false"`), so drives are never
  copied to a cloud — and a new phone starts empty. *Settings › Back up* saves everything to a
  folder you pick, as `.cruise` files locked with your password (AES-256-GCM, key from PBKDF2).
  It can run each night around 2 AM while charging; each backup is read back and checked, and the
  newest three good ones are kept. *Restore* on the new phone asks for the password and adds
  what's new. The password can't be reset: it is kept on the phone only so nightly backups can
  run, locked by a key in Android's key store.
- **Everything else stays local too:** fill-ups, reminders, parking spots and saved places.
  *Open in maps* hands a parking spot to your maps app. Cruise cannot read a FASTag balance;
  that reminder is only a nudge.

## Build the APK

<table>
<tr><th>Android Studio</th><th>GitHub, nothing to install</th></tr>
<tr valign="top"><td>

1. Open this folder and wait for the first sync (it takes a while).
2. Plug in the phone with USB debugging on.
3. Press **Run**.

For a file instead: *Build › Generate App Bundles or APKs › Generate APKs*.

</td><td>

1. Put this folder in a **private** repository.
2. The build starts by itself on every push.
3. Open **Actions**, then the finished run, and download **`Cruise-test-apk`**.

</td></tr>
</table>

APKs are named `Cruise-<version>-<build type>.apk`, for example `Cruise-1.0-debug.apk`.

## Test on real drives

| # | Drive | What to look for |
|:-:|---|---|
| 1 | A short drive, screen on | Distance matches the car's trip meter |
| 2 | The same drive, screen off the whole way | Same distance as drive 1 |
| 3 | Heavy traffic with long stops | Distance doesn't creep up while standing still |
| 4 | A tunnel or underpass | The gap is bridged sensibly |
| 5 | Over an hour, screen off, another navigation app running | Nothing is cut short |
| 6 | Pause, move the car, resume | The gap isn't counted |

After each one, open the drive, choose **Export drive** and tick **CSV**. The file lists every
reading, including the ones that were ignored, which is what's needed to tune accuracy.

> [!CAUTION]
> The CSV contains your real route. Share it only with people you trust.

> [!TIP]
> On a Samsung phone, also open *Settings › Battery › Background usage limits* and add Cruise to
> **Never auto sleeping apps**.

## Working on it

**Build and check** (JDK 21 or newer; Gradle picks a JDK 21 for itself):

```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
```

### Sample data

Debug builds (`app.cruise.drivelog.test`) can be filled with made-up data on an **emulator**,
one command each. None of this is in release builds.

```sh
adb -s emulator-5554 shell am broadcast -n app.cruise.drivelog.test/app.cruise.drivelog.SampleData --es do load
adb -s emulator-5554 shell am broadcast -n app.cruise.drivelog.test/app.cruise.drivelog.SampleData --es do clear
```

| Command | What it does |
|---|---|
| `load` | About 40 drives over three months on real Bengaluru roads, four places, tags, a car and a bike, fill-ups, and reminders that are fine, due soon and overdue |
| `clear` | Removes only what `load` added |
| `cutoff` | A drive that was cut off part way |
| `many` | 500 extra short drives |
| `names` | A drive and a place with 1-letter and 60-letter names |
| `wipe` | Everything in the app, sample or not |

### Hard-to-cause states

```sh
adb -s emulator-5554 shell am start -n app.cruise.drivelog.test/app.cruise.drivelog.StatesActivity --es state live-lost
```

The list of states is at the top of `app/src/debug/kotlin/app/cruise/drivelog/States.kt`.

### Scripts

| Script | What it does |
|---|---|
| `scripts/simulate-drive.sh home-office 45` | Drives the emulator along a sample route at 45 km/h and prints the route's length, to compare with what Cruise records |
| `scripts/make-map-styles.py` | Writes the two map styles in `app/src/main/assets/map` |

## Before sharing it

> [!IMPORTANT]
> **Back up the release key.** Release builds are signed with the private key in
> `~/.cruise-release/` (`cruise-upload.jks`, with its passwords in `keystore.properties`),
> outside the repository. Keep two backups of that folder: losing it means nobody can update
> the app.

- **Test builds** are signed with `test.keystore`, which is not secret.
- **Release builds** without the key still build, unsigned. Another location can be given with
  `-PcruiseKeystore=/path/to/keystore.properties`.
- **R8** shrinks release builds (`app/proguard-rules.pro`). Keep the mapping file from
  `app/build/outputs/mapping/release/` for each release (Play also takes it from the app bundle),
  so crash reports can be read.
- **Play Store paperwork** — privacy policy, Data safety, permission declarations, store listing
  and release steps — is in [`docs/play-store/`](docs/play-store/README.md).
- **Outside the Play Store**, register with Google's developer verification. A limited
  distribution account covers a small group of devices.

## Where things are

All app code is in `app/src/main/kotlin/app/cruise/drivelog/`.

<details open>
<summary><b>Recording and data</b></summary>

| File | What it does |
|---|---|
| `TrackFilter.kt` | Decides which GPS readings count, and adds up distance |
| `RecordingService.kt` | Records with the screen off |
| `Location.kt` | Where the phone is while the home screen is open |
| `DriveDb.kt`, `Schema.kt` | Drives, vehicles and places on the phone; the tables and how older databases are upgraded |
| `Prefs.kt` | Settings |
| `Backup.kt`, `Photos.kt` | What a backup holds; vehicle pictures kept from older versions, still carried in backups |
| `Vault.kt`, `Backups.kt`, `BackupScreens.kt` | The locked `.cruise` file; the backup folder, password, nightly run and three kept; the sheets |

</details>

<details open>
<summary><b>Features</b></summary>

| File | What it does |
|---|---|
| `Insights.kt`, `Drive.kt`, `Format.kt` | Stats, weekly groups, stops, the speed graph, and how figures are written |
| `Route.kt`, `Map.kt`, `MapService.kt` | The coloured route, the street maps, and whether OpenFreeMap is answering |
| `Heat.kt`, `Roads.kt` | Every road driven |
| `Garage.kt`, `GarageScreen.kt`, `GarageRoad.kt`, `GarageTiles.kt`, `GarageForms.kt`, `GarageStage.kt` | Mileage, odometer and reminder sums; the Garage, its road scene, tiles and forms |
| `Reminders.kt` | The daily check and its notifications |
| `Places.kt`, `PlacesScreen.kt` | Saved places, automatic names and tags |
| `Replay.kt`, `ReplayScreen.kt` | A drive played back on the map |
| `Logbook.kt`, `ReportPdf.kt`, `ReportScreen.kt` | The PDF report |
| `Export.kt`, `Share.kt`, `Poster.kt` | GPX, CSV and the picture to post |
| `AboutScreen.kt`, `Notices.kt` | About Cruise and the open-source notices |

</details>

<details open>
<summary><b>Design and screens</b></summary>

| File | What it does |
|---|---|
| `Design.kt` | The design language: spacing, type, corners, colours, icon sizes and motion |
| `Parts.kt`, `Ui.kt` | Shared parts: bars, cards, rows, buttons, chips, fields, sheets, dialogs, messages, states |
| `DrivePage.kt` | The Drive tab: before, during and after a drive, over one map |
| `Setup.kt`, `DriveScreens.kt`, `Tabs.kt`, `MainActivity.kt` | The other screens, and moving between them |
| `assets/map/` | Cruise's dark and light map styles |
| `assets/licenses/` | Licence texts shown in the app |
| `res/values/strings.xml` | Every word in the app |

</details>

## The map service

OpenFreeMap is free and promises no uptime.

- **If it stops answering**, the map goes blank, but routes, places, replays and export pictures
  still draw. A note on the map (*Map service not answering*) and on *Settings › Street map* says
  why. `MapService.kt` checks the tile index, only while a map is on screen.
- **To move to another tile service**, change the address in:
  - `assets/map/cruise-light.json` and `cruise-dark.json`
  - the two `HOSTED_` styles in `Map.kt`
  - the fallback in `Poster.kt`
  - the index in `MapService.kt`

  Then update the map credit, the privacy policy and the Data safety answers in
  [`docs/play-store/`](docs/play-store/README.md).

## Credits and licences

| | |
|---|---|
| **Map** | MapLibre, with map data © OpenStreetMap contributors, OpenMapTiles and OpenFreeMap |
| **Fonts** | Overpass and Barlow Condensed, both under the SIL Open Font License (see [`licenses/`](licenses)) |
| **In the app** | *About and licences*, at the foot of Settings |
| **Cruise itself** | © 2026 The Cruise authors. All rights reserved: not open source (see [`LICENSE`](LICENSE)) |

The licence texts shown in the app are in `app/src/main/assets/licenses/`, listed in `Notices.kt`.
When a library is added, add its licence there too: a test checks every file is listed.
