# 📍 Permissions and declarations

[← Play Store paperwork](README.md)

What Cruise asks for, why, and the text for the forms Play Console asks about.

---

## At a glance

| Permission | Why Cruise needs it | Play Console form |
|---|---|---|
| `ACCESS_FINE_LOCATION`<br>`ACCESS_COARSE_LOCATION` | Recording the route of a drive | **None.** Foreground (while in use) only. Cruise never asks for `ACCESS_BACKGROUND_LOCATION`, so no background location declaration is needed |
| `FOREGROUND_SERVICE`<br>`FOREGROUND_SERVICE_LOCATION` | Keeps recording with the screen off, for a drive the user started | **Foreground service permissions** — [below](#foreground-service-location) |
| `POST_NOTIFICATIONS` | The recording notification, and maintenance reminders | None |
| `WAKE_LOCK` | Keeps the phone awake enough to record while the screen is off | None |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Stops Android from cutting off a long drive | No form, but a restricted permission checked at review — [below](#battery-optimisation-exemption) |
| `INTERNET` | Map tiles from OpenFreeMap only | None |

## Foreground service: location

*Play Console › Policy › App content › Foreground service permissions.* Choose the **Location** type.

**Describe the feature that uses this foreground service type**

> Cruise records car journeys. The user starts a drive by tapping Start drive in the app. While
> the drive is recording, a foreground service of type location receives GPS readings about once a
> second to measure the route, distance, time and speed. A notification is shown for the whole
> drive, showing the distance and time, and the drive can be paused, resumed or finished from it.
> The service starts only from the user's tap in the app and stops as soon as the drive ends.

**What is the impact if the task is deferred or interrupted?**

> The drive would be measured wrongly. Any gap in GPS readings is missing from the route and the
> distance, and drives are used for mileage records and expense claims. Recording must run
> continuously while the user drives, usually with the screen off and the phone in a holder, so it
> cannot be scheduled for later or run with WorkManager.

### 🎬 Video script

Play asks for a link, such as an unlisted YouTube video. 30–60 seconds, on a real phone:

| Step | Show |
|:-:|---|
| 1 | Cruise on the Drive tab; tap **Start drive** |
| 2 | The live screen with speed and distance counting, then the notification in the shade, with its Pause and Finish buttons |
| 3 | The screen off for a few seconds while moving — or the drive carrying on after the screen comes back, with the distance grown |
| 4 | Finish the drive; the summary, and the notification gone |

> [!TIP]
> Record it on a real drive (as a passenger) or on an emulator with a simulated route
> (`scripts/simulate-drive.sh`). Either works, as long as the start, the notification and the
> finish are clear.

## Battery optimisation exemption

`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` lets Setup open the system's *Allow in background* prompt.
Google Play allows it only where battery optimisation breaks the app's core function, and reviews
it. There's no declaration form: the reasoning goes in **App access › notes for the review team**,
or in a reply if the app is rejected.

**Suggested note**

> Cruise records drives that often last over an hour with the screen off. On many phones, battery
> optimisation stops the recording service or delays location updates partway through a drive,
> which leaves gaps in the route and the distance. The exemption is requested once, during setup,
> with an explanation, and the user can decline: Cruise still works, and shows "Battery saving is
> on: Android may stop a drive when the screen is off." Cruise does not use the exemption for
> anything else; it does no background work outside a drive the user started.

> [!NOTE]
> **If Play rejects it,** the fallback is small: remove the permission from the manifest and have
> `Setup.kt` open the battery settings list (`ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`,
> already the fallback there) instead of the direct prompt. The user then finds Cruise in the list.

## App access: notes for reviewers

Play asks whether parts of the app need a login. Answer: **All functionality is available without
special access.** Optionally add:

> No account is needed. To see a recorded drive without driving, start a drive, walk a short
> distance and finish it. To see routes drawn without a map, turn off Settings › Street map.
