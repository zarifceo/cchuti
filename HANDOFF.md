# Chhuti · ছুটি: product and engineering handoff

**Start here.** Version **5.0.0**, version code **7**, package **app.chhuti**, on branch `claude/jolly-newton-v5bpw2`. `main` still holds 3.2.0. 5.0 is a release candidate: nothing is on the Play Store, and the points in section 2 need the owner.

Read this file, then [Supabase setup](docs/supabase.md), [Astra](docs/astra.md), [booking links](docs/booking.md), [release checks](docs/release.md) and, for content, [adding a country](docs/adding-a-country.md). Keep section 4 honest: it lists what was tested and what was not.

## 1. Product and what the owner expects

The travel app for groups from Bangladesh: one place that answers **"Where can our group go with these passports, dates and budget?"**, plans the days with an AI guide, leads to every booking, keeps the group together on the way and turns the trip into a story afterwards. The owner found 4.0 too plain and asked for guidance by AI, everything in one app, pictures everywhere, more social life and a premium look. They prefer autonomous progress and few routine questions. Write original interface and assets. Never claim parity by counting features.

Rules that stay in force:

- Never commit, print or ship the model key, a service-role key, database password, Google server key or signing key. Do not ask for secrets in chat.
- Never take entry rules from a guide, a blog or a model. Official pages only, and unknowns stay visible.
- Do not download public map tiles in bulk.
- Get the owner's agreement before publishing or taking on paid services.
- Keep the package name and signing lineage. Export or back up before any uninstall.
- Decided by the owner: the suggested 45 days for Türkiye's visa are fine, and Srinagar stays visible with its warning.

## 2. What only the owner can do

| Needed | Why | Without it |
|---|---|---|
| **A custom SMTP sender** in Supabase Auth | Supabase's own sender only reaches members of the project's organisation | **Nobody else can create an account.** They can use the app without one, but not Astra, sharing, chat or Community. |
| Auth settings and email templates: `supabase config push`, or copy `supabase/config.jsonc` and `supabase/templates/` in the dashboard | The app asks for a six-digit code, so the emails must contain it | Sign-up and recovery cannot be finished |
| Two physical Android phones for the list in [release checks](docs/release.md). The owner has them. | Only an emulator was available | See "Not tested" in section 4 |
| Publisher's upload key, Play Console account | Signing and distribution | The builds here carry a debug certificate made on this machine. **It cannot update a 3.2 test APK signed elsewhere**, and uninstalling that one deletes its trips. Upload a backup first. |
| Operator's name, address and contact email, a reviewed privacy page and a page about deleting accounts, both online | Play requires them | No store listing |
| **Somebody who looks at reports** in Community, and rules for it | Play asks for this where people post. The AI check blocks and hides, but a person must decide disputes. There is no operator screen yet, only SQL ([Astra](docs/astra.md)). | Hidden and overlong posts wait forever |
| Partner accounts with flight and hotel sellers | Live prices, checkout and commission | Booking opens the seller's page with the search filled in |
| A Firebase project | Push messages | News about shared trips and chat arrives while the app is open or through the background check |
| A spending limit at the model's provider | A second lock beside our $3 a day | Only our own limit |
| Agreements or own servers for map tiles, routing and search, and an address in `CHHUTI_USER_AGENT` | The public ones are for light use and ask how to reach the operator | Outages or a block as use grows |
| Leaked-password protection in Supabase, if the plan has it | Weak passwords | A standing security notice |

No pull request was opened. Merge the branch into `main` when 5.0 is accepted.

## 3. What exists

| Area | In 5.0 | Limits |
|---|---|---|
| **Astra, the AI guide** | Eight short questions lead to places that fit, then to a whole plan by day. Inside a trip: changes shown before and after, accepted or undone; a check of the whole trip with repairs; tips for a place; phrases. Reads menus, signs, receipts and booking papers. Writes the story of a trip. English and Bengali, typed or spoken. | Needs an account. No live prices or opening hours. 60 requests a person and day, 12 of them plans. Without Astra the ready plans and the planner still work. |
| **Booking** | Flights, stays, trains and buses, transfers, activities, eSIM and insurance. Each trip knows what is still missing and by when. Seller pages open with route, dates and people filled in as far as each seller allows. Hotels on the map. Tickets kept with the trip and in Money. | No prices or payment inside the app. Not every link could be watched to the end, see [booking links](docs/booking.md). |
| **Community** | Profiles, trips, moments and tips, likes, comments, follows, saving, taking over a plan, "travelling now", reporting and blocking. Everything is checked by AI before others see it. | Profile names and pictures are not checked beforehand. Empty at the start, so our own journeys fill the page. |
| **Group** | Shared trips with roles, codes, votes, clash choice and history from 4.0, now with chat and a shared album | No push messages |
| **Before, during and after** | Home shows the next step before a trip, today's plan and next stop during it, and the story, globe, stamps and figures afterwards. Cards to share as pictures. | |
| **Without an account** | Everything on the phone works. The trips can move into an account later. | |
| **Look** | New design, new logo, light, grey dark and true black, English and Bengali. Real photos with credits: 97 of 99 covers in the app, 680 of guides and places and 186 of 234 dishes from Wikimedia. | 2 covers come from the web and 63 places have only a symbol. Bengali was not read by a native speaker. |
| Where to go | Ranks 39 countries for passports, dates, people, budget and interests, with reasons on each card | No live fares. 21 countries show "not checked". |
| Entry rules | 18 countries, English and Bengali, with evidence for each sentence in `docs/evidence/` | Ordinary Bangladeshi passport only. Cambodia and Oman are held in `docs/evidence/held/`. |
| Guides | 84 guides, 620 places with OpenStreetMap ids, 15 routes, all in Bengali too | Tips avoid prices and hours on purpose |
| Trips, routing, money, papers | As in 4.0: order of stops, conflict warnings, street routes, 31 currencies, exact shares, settlement, papers by country, packing, reminders, PDF | Public transport is an estimate. No bKash or Nagad link. |

Limits on the server: 40 members, 60 shared trips an owner, 10 open codes, 20 uses a code, 20 attempts to join an hour, 40 kept versions. The limits for Astra stand in [its document](docs/astra.md), those for Community and chat in their migrations.

## 4. What was tested, and what was not

Last run on 26 December 2026.

| Check | Result |
|---|---|
| Unit and screen tests, with the local backend | 711 tests, 0 failed, 7 skipped (they need the internet or an extra switch) |
| Reviews of every area by separate readers | Their findings are fixed and have tests. What stayed open is in section 6. |
| Content checks, lint, database and backend tests, builds | Passed |
| **Update from 4.0 on an emulator**, release build | Still signed in, trip unchanged |
| **Release build on the emulator with the hosted project** | Without an account: eight questions, ready plan, saved trip, street route on the map, Book, Money. Signed in: Astra's answers, accepting a change, check of the whole trip, dark and true black. No crash. |
| **Astra with the real model** | 46 questions in both languages answered. Costs and times are in [Astra](docs/astra.md). |
| **Community on the hosted project** | Posting, comments, chat, album, removal and deletion. The real model let good posts through, also a harsh Bengali one and one with a photo, and stopped a scam, harassment and a post with instructions to the checker. |

**Not tested:**

- Any physical phone: camera, choosing pictures and PDFs, speech, sharing to other apps, reminders overnight, smoothness, TalkBack used by a person.
- Links to sellers, on a phone and with their real result pages. Google Flights, GoZayaan, ShareTrip, NOVOAIR and Booking.com first.
- Account creation and recovery through a real inbox, because no SMTP sender exists yet.
- A bundle signed with the publisher's key, or any update through Play.
- Many people at once, and slow or failing public servers over days.
- The Google listing against Google.

## 5. How it is built

Kotlin and Jetpack Compose. Logic without Android screens is in `app/src/main/java/app/chhuti/`, screens are in `ui/` below it.

| Concern | Files |
|---|---|
| Data on the phone | `Models.kt`, `TripStore.kt` (one file for each account, written atomically, damaged files kept), `Upgrade.kt`, `TripBook.kt` (every change goes through here), `OwnPhotos.kt` |
| Account and server | `Supabase.kt`, `SessionKeeper.kt`, `PhoneVault.kt`, `Home.kt` (accounts and guest), `Sharing.kt`, `Merge.kt` |
| Astra | `Astra.kt` (what is asked, sent and applied), `AstraDesk.kt`, `Shots.kt`; screens `AstraTab.kt`, `Dream.kt`, `AstraTrip.kt`, `AstraParts.kt`, `Reader.kt`, `Import.kt`, `Phrases.kt`; server `supabase/functions/astra/` |
| Booking | `Booking.kt` (needs, sellers, links), `StayFinder.kt`; screens `BookTab.kt`, `BookingPage.kt`, `TripBookings.kt` |
| Community and chat | `Community.kt`, `Chat.kt`; screens `CommunityTab.kt`, `PostPage.kt`, `PersonPage.kt`, `Compose.kt`, `Circle.kt`, `ChatPage.kt`, `Album.kt` |
| Pictures | `Pictures.kt`, `Photos.kt`, `ui/Cover.kt`, `destinations/covers`, `credits.json`, `photos.json`, `food.json` |
| Planner and trip logic | `WhereToGo.kt`, `VisaEngine.kt`, `Content.kt`, `Destinations.kt`, `Planning.kt`, `Ahead.kt`, `Routing.kt`, `Money.kt`, `Rates.kt`, `Packing.kt`, `Reminders.kt` |
| Memories | `World.kt`, `TripStats.kt`; screens `Globe.kt`, `Stamps.kt`, `RecapPage.kt`, `Stories.kt`, `ShareCards.kt` |
| Start and navigation | `Main.kt`, `Stage.kt`, `HomeTab.kt`, `Discover.kt`, `Guest.kt`, `SignIn.kt`, `Theme.kt`, `Look.kt` |
| Content | `countries/`, `countries/bn/`, `destinations/`, `data/`, `docs/evidence/` |
| Backend | `supabase/migrations/` (nine), `supabase/functions/` (`astra`, `tidy`, `place-details`), `supabase/tests/` |

Decisions worth knowing:

- **Saved data outlives the app version.** Files stay in `noBackupFilesDir/trips-<project>-<user>.json` and `device.json`. The original `filesDir/chhuti-state.json` is only imported after the screen lock. Unknown fields are ignored. New fields need defaults, and names of released fields never change.
- **The phone never talks to the model.** The server function sets the most a request can cost aside before it asks, checks every answer, and drops invented places, promises about visas and claims that nobody needs to ask about food.
- **Nothing Astra says changes a trip** until the person accepts it, and it can be undone.
- **A published trip is rebuilt from a short list of allowed fields.** Names, notes, costs and bookings are never in it. Places that sound private start left out.
- **Guides are matched when shown.** Trips store places, so a renamed or missing guide never breaks a trip.
- **The journal, star ratings and ticked papers never enter a shared trip.** `Sharing.kt` cuts them out, and the server refuses the fields.
- **An unknown fee is never shown as free.**
- **No location permission.** The map library asks for it, and the manifest removes it.
- **Climate** is measured: mean temperature 2016–2025 from ERA5 and ERA5-Land, the day and night range from CRU CL 2.0, rainy days as the average of ERA5 days with 3 mm or more and CRU wet days. The station record wins where they differ by more than 3 °C. Malé and Maafushi use NOAA station 43555099999.

**Hosted project.** `cchuti` in Singapore, on the free plan, has all nine migrations and the functions `astra` and `tidy`. The model key is in its Vault. The migrations were applied through the dashboard's interface, so its history shows other version numbers than the files: run `supabase migration repair` before the first `supabase db push`. `place-details` is not deployed. The other project in the account has nothing to do with Chhuti.

## 6. Known weaknesses

**In the app**

- Private places with unusual names are only caught by the person who posts. Bios and profile pictures are only checked after a report.
- Discarding a post while offline does not repeat the deletion later. Unsent chat messages are lost when the app is closed.
- In a new plan Astra does not know the group's names yet, so a name typed into the wish is sent.
- Astra sees at most the first 31 days of a trip. Its own weaknesses are listed in [its document](docs/astra.md).
- Two people editing the same booking or day note at the same moment: the later form wins.
- At twice the text size a few lines end in "…".

**Content that needs a second look**

- **Cover photos:** somebody who knows Saint Martin's should confirm its picture. The place is known only from the photo's own title. Interlaken and Phuket have no cover in the app yet and load one from the web.


Rules change. The app warns after 60 days. These are known to be open:

- **Needs a person with a browser**, because the pages refused automatic reading: the Japan embassy page `https://www.bd.emb-japan.go.jp/itpr_en/visa.html`, Cambodia's e-visa list, the Philippine embassy in Dhaka (`philembassydhaka.org` is now a gambling site), Oman's embassy.
- **Early January 2027:** China's fees, South Korea's e-Arrival (down 14 December to 6 January), Indonesia, Malaysia's MyNIISe from 1 January, Thailand's e-Visa after its closure on 25 and 26 December.
- **Bhutan:** the US$15 nightly fee is not proven for these travellers. It could be US$100.
- **India:** few appointment slots. **Nepal:** children under 10 pay nothing for later visas, while the app counts children up to 12.
- **Makkah** is closed to visit visas from 8 April to 21 May 2027.
- **Bangladesh:** Sajek has been closed since 21 October 2026, so the hill tracts route is hidden. Check the Bandarban orders of 10 and 19 December 2026. No official page was found for Saint Martin's season rules.
- **Borders and tension:** the Cambodia–Thailand land border is suspended. Several Gulf countries carry warnings. Ankara said on 27 February 2026 that Bangladeshi holders of its visa were being refused entry to Georgia.
- **Places:** Jagalchi Market, Gurney Drive and Zaanse Schans change in 2027. The closing day of the Met in New York is unverified.
- **Missions:** the pages for London, Kathmandu and Malé looked old. The numbers for Canada and Australia are for WhatsApp.

## 7. Roadmap

First the owner's list in section 2, the two phones, and the browser checks in section 6.

- **5.1 · From the test phones.** What the two phones show, push messages, an operator screen for reports, automatic backups, checks of profiles, the last photos, Bengali read by a native speaker.
- **5.2 · Real prices.** One flight and one hotel partner with an official interface, commission stated openly, then checkout. Fare alerts. bKash or Nagad only where officially supported. **Accept when** a price shown in the app is the price on the seller's page.
- **5.3 · On the way.** Timetables and last departures, opening hours, rain alternatives, offline packs with licensed maps and visible age, flight status. **Accept when** somebody who lands without data can open the hotel address, the next booking and the phrases.
- **5.4 · Papers.** Rules for the 21 unchecked countries and for a second passport, transit visas, progress of an application, an encrypted place for documents. Design encryption, deletion and access before accepting passport scans, and keep them out of Astra and sharing.
- **6.0 · Public release and growth.** Billing ceilings, crash reports with consent, store listing, staged rollout. The long-term goal is 50 countries and 200 destinations.

## 8. Build and check

```sh
./gradlew testDebugUnitTest assembleDebug lintRelease
node tools/content.mjs countries/*.json countries/bn/*.json destinations/*.json
node --test supabase/tests/places.test.mjs supabase/tests/astra.test.mjs
```

[Supabase setup](docs/supabase.md) explains the local stack and [release checks](docs/release.md) the signed build, the pictures of every screen and the list for real phones. CI runs the tests, lint, both builds and all database tests on every push.

| Version | Main change |
|---|---|
| 2.0 `b559388` | Maps, search, group budgets, accounts |
| 3.0 `413487e` | Multi-city trips, foreign expenses, PDF |
| 3.1 `5daaefc` | Nearby places |
| 3.2 `4f7fedb` | Travel tools, photos, journal |
| 4.0 | Planner, 39 countries, shared trips, routing, exact money, offline sign-in, Bengali, dark mode |
| 5.0 | This version: Astra, booking, Community, chat and album, real photos, new design, use without an account |
