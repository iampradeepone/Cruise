# ✅ App content questions

[← Play Store paperwork](README.md)

*Play Console › Policy › App content.* Suggested answers for each item.

---

## The items

| Item | Answer | Notes |
|---|---|---|
| Privacy policy | https://iampradeepone.github.io/Cruise/privacy | Must be reachable without signing in |
| Ads | **No, my app does not contain ads** | |
| App access | **All functionality is available without special access** | No accounts; see [permissions.md](permissions.md#app-access-notes-for-reviewers) for an optional reviewer note |
| Content rating | Complete the [IARC questionnaire](#content-rating-questionnaire-iarc) | Expect *Everyone* · *PEGI 3* · *IARC 3+* |
| Target audience | **18 and over** | Cruise is for drivers. Adult ages only keeps it out of the Families programme. Don't tick younger groups |
| Appeals to children? | **No** | |
| News app | **No** | |
| COVID-19 contact tracing or status | **No** | |
| Data safety | See [data-safety.md](data-safety.md) | |
| Government app | **No** | |
| Financial features | **None** | Fuel costs and the per-km rate in reports are the user's own notes; no payments, loans or banking |
| Health apps | **No health features** | |
| Foreground service permissions | **Location** | See [permissions.md](permissions.md#foreground-service-location) |
| Advertising ID | **No**, the app doesn't use an advertising ID | No ads or analytics libraries. If Play warns about `AD_ID`, confirm no library adds it to the merged manifest (`app/build/intermediates/merged_manifests/release/`) |
| Account deletion | **Not applicable** | The app has no accounts |

## Content rating questionnaire (IARC)

**Category:** Utility, Productivity, Communication, or Other — not a game, not social.

| Question | Answer |
|---|---|
| Violence, blood, sexual content, nudity, crude humour, fear | No to all |
| Controlled substances (drugs, alcohol, tobacco) | No |
| Gambling, simulated gambling | No |
| Does the app let users interact or exchange content with each other? | **No.** Sharing an export opens another app chosen by the user; Cruise has no chat or user content of its own |
| Does the app share the user's current physical location with other users? | **No.** Location is never sent to other users. A drive picture or GPX is a file the user sends deliberately, after the drive |
| Does the app allow purchases of digital goods? | No |
| Unrestricted internet access (a browser)? | No — only map tiles |
| Is it a web browser or search engine? | No |

## Other declarations Play may ask about

| Declaration | Status |
|---|---|
| **Families policy** | Not applicable with an 18+ audience |
| **Sensitive permissions** | None: no SMS, call log, contacts, background location, accessibility, all-files access, exact alarms or full-screen intents |
| **Photo and video permissions** | None (no `READ_MEDIA_*`). Exports are saved to Downloads through the system, which needs no permission |
