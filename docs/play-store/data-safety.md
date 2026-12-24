# 🛡️ Data safety form

[← Play Store paperwork](README.md)

> [!NOTE]
> **Google's rule.** Data counts as **collected** when the app sends it off the phone, including
> through libraries it uses. Data that stays on the phone, however personal, is not collected.
> Data is **shared** when it goes to a third party, except a service provider working for the app.

---

## The one judgement call: map tiles

Everything Cruise records stays on the phone, except that drawing the street map downloads tiles
from OpenFreeMap. The tiles requested reveal roughly which area is on screen — and on the live map,
that's where the phone is. There are two defensible answers:

| | Answer | Reasoning |
|:-:|---|---|
| ✅ | **Declare approximate location as collected** — processed ephemerally, optional, for app functionality, not shared | *Recommended (cautious).* Matches the privacy policy, so a reviewer can never find the app doing more than it says |
| ⚪ | **Declare no data collected** | *Minimal.* Arguable, since a request carries tile coordinates and an IP address rather than a location reading, but a reviewer may disagree |

The answers below follow the recommended choice.

## Section by section

### Data collection and security

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | **Yes** — approximate location, for map tiles |
| Is all of the user data collected by your app encrypted in transit? | **Yes.** Tiles are fetched over HTTPS (`https://tiles.openfreemap.org`) |
| Do you provide a way for users to request that their data is deleted? | Not applicable to collected data, which isn't kept. In the app every item can be deleted, and uninstalling removes everything. If the form insists, answer **No** and explain in the policy that nothing is stored off the phone |

### Data types

| Data type | Collected | Shared | Notes |
|---|:-:|:-:|---|
| Location › Approximate location | ✅ | — | See below |
| Location › Precise location | — | — | GPS readings never leave the phone |
| Personal info (name, email, IDs, address) | — | — | No accounts |
| Financial info | — | — | Fuel costs stay on the phone; no payments |
| Health and fitness | — | — | |
| Messages, contacts, calendar | — | — | |
| Photos and videos | — | — | |
| Audio, music | — | — | |
| Files and docs | — | — | Exports go only where the user sends them, by their own action |
| App activity, web browsing | — | — | |
| App info and performance (crash logs, diagnostics) | — | — | No crash-reporting library; Play's own Android vitals are Google's, not the app's |
| Device or other IDs | — | — | |

### Approximate location: follow-up questions

| Question | Answer |
|---|---|
| Is this data collected, shared, or both? | **Collected** |
| Is this data processed ephemerally? | **Yes.** Cruise keeps nothing; the request only fetches map pictures |
| Is this data required, or can users choose whether it's collected? | **Users can choose:** *Settings › Street map* turns the map, and every request, off |
| Why is this user data collected? | **App functionality** (drawing the map) |

## Notes

- **User-initiated sharing isn't sharing.** When the user taps *Share* or *Save* on a drive
  picture, GPX, CSV, PDF report or backup, Google's guidance treats it as the user's own transfer.
- **Backups stay on the device.** Backups, by hand or nightly, are written only to a folder the
  user picks through Android's folder picker, locked with the user's password. Nothing is sent
  off the phone, so there is nothing to declare.
- **Checking the map service.** While a map is on screen, Cruise occasionally asks OpenFreeMap for
  the same small tile index the map loads first, to tell whether the service is answering. It
  carries no location and nothing from the app, so it adds nothing to declare.
- **Google Play services location.** Cruise reads positions from the fused location provider,
  Google's system service on the phone. The app sends its readings nowhere, so it isn't
  collection by Cruise.
- **Security section badge.** Don't claim an independent security review unless one is done.

> [!WARNING]
> Keep this file, [privacy-policy.md](privacy-policy.md) and the app in step. Adding any network
> request, crash reporter or analytics library means changing all three before release.
