# 🏪 Store listing

[← Play Store paperwork](README.md)

*Play Console › Grow › Store presence › Main store listing.*

| Field | Length | Limit |
|---|--:|--:|
| App name | 27 | 30 |
| Short description | 77 | 80 |
| Full description | 1,929 | 4,000 |

> [!WARNING]
> Play rejects listings with words like "best", "#1" or "free", prices, or other apps' names.

---

## App name

```text
Cruise: Drive Log & Mileage
```

Plain *Cruise* also works, and is what shows under the icon either way. The longer name helps
people find it by searching "drive log" or "mileage".

## Short description

```text
Record every drive: route, distance and fuel. On your phone only, no account.
```

## Full description

<details>
<summary><b>Show the full text</b> (1,960 characters)</summary>

```text
Cruise records your drives: the route, the distance, the time and the speed. Tap Start drive, put the phone away, and Cruise keeps recording with the screen off. When you finish, the drive is saved with its route on the map.

Your drives stay on your phone. There is no account, no advertising and no tracking. Nothing you record is uploaded anywhere.

RECORD
• Live speed, distance and time, on a map that turns with you
• Keeps going with the screen off; pause and resume from the notification
• Ignores GPS jumps and the wander of a parked car, so the distance stays honest
• Pauses itself at long stops, if you like

LOOK BACK
• History with a calendar of the days you drove
• Every drive on the map, with a speed chart to find any moment
• Replay a drive, with the car moving along the route
• Tag drives as Work, Personal or Trip, or make your own tags
• Places: name Home, Office or the gym once, and drives name themselves
• Roads driven: every road you have taken, on one map
• Stats by week, month and year: when you drive, and what for

GARAGE
• Your car, bike or scooter, with their odometers
• Fill-ups and real mileage, worked out between full tanks
• Reminders for service, insurance, PUC and FASTag, by date or by distance
• Remembers where you parked

SHARE ON YOUR TERMS
• A picture of a drive for posting
• GPX for map and fitness apps, CSV for spreadsheets
• A PDF report of your drives for a mileage or expense claim, with a rate per km and lines to sign
• Password-locked backups to a folder you pick, nightly if you like, and restore on a new phone

PRIVATE BY DESIGN
• No account, no ads, no analytics
• The only internet use is downloading street map pictures from OpenFreeMap, and you can turn the map off
• Android's cloud backup is off; your backups go only to the folder you pick

Light and dark themes, kilometres or miles, and large text sizes are all supported.

Map data © OpenStreetMap contributors, OpenMapTiles, OpenFreeMap.
```

</details>

## Category and details

| Field | Suggested value |
|---|---|
| App or game | App |
| Category | **Auto & Vehicles** (alternative: Maps & Navigation) |
| Tags | Up to five that Play offers and that fit: car, mileage tracker, trip log, GPS, logbook |
| Contact email | Required, and shown publicly. A dedicated address is fine |
| Website | Optional: https://iampradeepone.github.io/Cruise |
| Price | Free |
| Countries | Start with India (₹ is the default currency; PUC and FASTag reminders), add others when ready |

## Graphics

| Asset | Size and format | Notes |
|---|---|---|
| **App icon** | 512 × 512 PNG, 32-bit, up to 1 MB | [`graphics/common/icon-512.png`](graphics/common/icon-512.png). Full square; Play rounds the corners |
| **Feature graphic** | 1024 × 500 PNG or JPEG, no transparency | [`graphics/common/feature-1024x500.png`](graphics/common/feature-1024x500.png) |
| **Phone screenshots** | 2–8, PNG or JPEG; each side 320–3840 px; **long side at most twice the short side** | [`graphics/phone/`](graphics/phone/): seven, 1080 × 1920, upload in file order |
| **7-inch tablet screenshots** | Up to 8; each side 320–3840 px | [`graphics/tablet-7/`](graphics/tablet-7/): four, 1200 × 1920 |
| **10-inch tablet screenshots** | Up to 8; each side 1080–7680 px | [`graphics/tablet-10/`](graphics/tablet-10/): four, 1600 × 2560 |

> [!NOTE]
> **How these were made.** Captured from a separate copy of the debug build (`.shots` instead of
> `.test`) filled with the sample data, never real drives; status bar in Android's demo mode; the
> tablets are the emulator at 1200 × 1920 and 1600 × 2560, 320 dpi. Each capture sits in a
> captioned 9 : 16 frame (tablets: their own shape) in Highway yellow, with Barlow Condensed and
> Overpass. Retake them when a pictured screen changes.

> [!CAUTION]
> **Screenshot shape.** Most modern phones are taller than Play's 2 : 1 limit — the emulator at
> 1280 × 2856 is 2.23 : 1, and 1080 × 2340 is 2.17 : 1 — so plain captures are refused. Either
> capture at 1080 × 2160 (`adb shell wm size 1080x2160`, then `adb shell wm size reset`), or
> crop or frame them to at most 2 : 1.

### Suggested screenshots

In order, light theme, with **sample data only — never real drives**:

| # | Screen |
|:-:|---|
| 1 | The live drive screen, moving, with the map |
| 2 | The after-drive summary |
| 3 | History with the calendar |
| 4 | A drive's details with the speed chart |
| 5 | The Garage with fill-ups and reminders |
| 6 | Stats: *When you drive*, *What for* |
| 7 | Roads driven |
| 8 | The PDF report or the export picture |

A short line above each screenshot ("Records with the screen off", "Every drive on the map")
helps, but is optional.

## Before each update

Keep the description true: if a feature changes, change the listing in the same release.
