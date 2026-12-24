# 🚀 Release steps

[← Play Store paperwork](README.md)

From a finished build to Cruise on Google Play, in order.

| Step | | Time |
|:-:|---|---|
| 1 | [Before the first upload](#1-before-the-first-upload) | An afternoon |
| 2 | [Build the app bundle](#2-build-the-app-bundle) | Minutes |
| 3 | [Play App Signing](#3-play-app-signing) | Once |
| 4 | [Internal testing](#4-internal-testing-optional) | Optional, same day |
| 5 | [Closed testing](#5-closed-testing) | **14 days or more** |
| 6 | [Apply for production](#6-apply-for-production-access) | A few days for review |
| 7 | [Production release](#7-production-release) | Staged over days |

---

## 1. Before the first upload

- [x] **Version.** In `app/build.gradle.kts`, `versionName` is `1.0` and `versionCode` is 10.
      Every upload needs a higher `versionCode` than any before it, even on a test track.
- [ ] **Target API.** `targetSdk = 36` meets Play's requirement for new apps as of late 2026. Play
      raises the floor each August; check before each release.
- [ ] **Back up the release key** in `~/.cruise-release/` (see the [README](../../README.md#before-sharing-it)).
      From the first upload on, every update must be signed with it.
- [ ] **Test the release build** on a real phone, not the debug one, and record a drive. It
      installs as a separate app from the test build, so the test build's drives are untouched.

```sh
./gradlew assembleRelease
adb install app/build/outputs/apk/release/Cruise-<version>-release.apk
```

## 2. Build the app bundle

Play takes an Android App Bundle, not an APK:

```sh
./gradlew bundleRelease
```

The file is `app/build/outputs/bundle/release/app-release.aab` — about 20 MB, and each phone
downloads only the parts it needs. It's signed with the upload key. To check:

```sh
keytool -printcert -jarfile app/build/outputs/bundle/release/app-release.aab
```

It should show `Owner: CN=Cruise` and a SHA-256 fingerprint starting `B8:D7:75:BA`.

> [!TIP]
> The R8 mapping file, for readable crash reports, is packed into the bundle and Play picks it up
> by itself. Keep a copy of `app/build/outputs/mapping/release/mapping.txt` for each release anyway.

## 3. Play App Signing

On the first upload, Play Console offers **Play App Signing**: accept it. Google then signs what
phones install with its own app signing key, and the key in `~/.cruise-release/` becomes the
*upload key*.

> [!NOTE]
> If the upload key is ever lost, Google can reset it after a support request. The app signing key
> itself never leaves Google.

## 4. Internal testing (optional)

*Test and release › Testing › Internal testing.* Up to 100 testers by email, with no review wait.
Useful for checking that the Play-installed app records a drive before the closed test starts.

## 5. Closed testing

> [!IMPORTANT]
> Personal developer accounts created after 13 November 2023 must run a closed test before
> production: **at least 12 testers opted in for at least 14 days in a row.** Organisation
> accounts are exempt. Play Console's dashboard shows the current requirement and your progress.

- Create a closed testing track, upload the bundle, and add testers by email list or Google Group.
- Testers opt in through the link Play gives, then install from Play.
- Ask them to really use it: record drives, open History, export something. Play later asks how
  the test went and what changed because of it.
- Release notes for testers can be short: what to try, and how to send feedback.

## 6. Apply for production access

After the 14 days, the dashboard offers **Apply for production**. It asks about the closed test:
how testers were found, how engaged they were, what feedback came in and what was changed.
Honest, specific answers ("fixed X after a tester reported Y") help.

## 7. Production release

- Create the production release with the same bundle, or a newer one.
- Choose countries — start with India (see [store-listing.md](store-listing.md#category-and-details)).
- Use a **staged rollout**, for example 20 % first, and watch **Android vitals** (crashes and
  freezes) for a few days before going to 100 %. Vitals needs nothing added to the app.
- The first review can take several days; updates are usually faster.

---

## Every later update

- [ ] Raise `versionCode` (and `versionName`).
- [ ] Run the checks: `./gradlew testDebugUnitTest assembleDebug lintDebug`.
- [ ] Install the release build on a real phone and record a drive.
- [ ] **If the database changed:** raise `Schema.VERSION`, add the step to `Schema.upgrade`, and
      extend `SchemaTest` with the new version. Then install the previous release with drives in
      it, update to the new build, and check nothing is lost (as done for 0.5 → 0.6).
- [ ] **If anything Cruise sends, stores or asks permission for has changed,** update
      [privacy-policy.md](privacy-policy.md), [data-safety.md](data-safety.md) and the Play
      Console forms first.
- [ ] `./gradlew bundleRelease`, upload, and write release notes.
