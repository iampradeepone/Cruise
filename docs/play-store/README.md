<div align="center">

# 📋 Play Store paperwork

Everything Google Play asks for before Cruise can be published,<br>
written from what the app actually does (version 1.0, December 2026).

</div>

> [!IMPORTANT]
> Play Console's forms and policies change. Check each answer against the form on the day you
> fill it in.

---

## The documents

| | Document | What it's for | Where it goes in Play Console |
|:-:|---|---|---|
| 🔒 | [**Privacy policy**](privacy-policy.md) | Where the policy lives and how it is published | *Policy › App content › Privacy policy* (a public URL) |
| 🛡️ | [**Data safety**](data-safety.md) | Answers for the Data safety form | *Policy › App content › Data safety* |
| 📍 | [**Permissions**](permissions.md) | Location, the foreground service and the battery exemption, with a video script | *Policy › App content › Foreground service permissions*; notes for review |
| ✅ | [**App content**](app-content.md) | Ads, audience, content rating, and the news, government, financial and health questions | *Policy › App content* |
| 🏪 | [**Store listing**](store-listing.md) | Name, descriptions, category, the pictures needed | *Grow › Store presence › Main store listing* |
| 🚀 | [**Release steps**](release-steps.md) | Building, signing, closed testing and the first release, in order | *Test and release* |

## Order of work

```mermaid
flowchart LR
    A[Publish the<br>privacy policy] --> B[Create the app<br>in Play Console]
    B --> C[Fill in<br>App content]
    C --> D[Store listing<br>and pictures]
    D --> E[Closed test<br>12 testers · 14 days]
    E --> F[Apply for<br>production]
    F --> G[Staged<br>rollout]
```

1. **Publish the privacy policy** at a public address (see the note in [privacy-policy.md](privacy-policy.md)).
2. **Create the app** in Play Console: name *Cruise*, app (not game), free.
3. **Fill in App content:** privacy policy, ads, app access, content rating, target audience,
   data safety, foreground service permissions, and the rest in [app-content.md](app-content.md).
4. **Write the store listing** and upload the pictures.
5. **Build the app bundle** and start a closed test ([release-steps.md](release-steps.md)).
6. **After the closed test,** apply for production access and release.

## What only you can supply

- [ ] A **contact email** for the store listing (a separate address is fine; the privacy policy points to GitHub issues)
- [ ] The **developer name** shown on the store, and identity verification for the account
- [ ] Turn on GitHub Pages for the privacy policy (see [privacy-policy.md](privacy-policy.md))
- [ ] The **phone, the drives and the screen recording** for the foreground service video
- [ ] At least **12 testers** for the closed test, if the account is a personal one made after November 2023
