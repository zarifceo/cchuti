# Chhuti · ছুটি: product and engineering handoff

**Start here.** Version **4.0.0**, version code **6**, package **app.chhuti**, on branch `claude/jolly-newton-v5bpw2`. `main` still holds 3.2.0. 4.0 is a release candidate, not a release: nothing is on the Play Store, and the points in section 2 need the owner.

Read this file, then [Supabase setup](docs/supabase.md), [release checks](docs/release.md) and, for content, [adding a country](docs/adding-a-country.md). Keep section 4 honest: it lists what was tested and what was not.

## 1. Product and what the owner expects

An ambitious, polished planner for real travellers from Bangladesh that competes with Wanderlog and Stippl by answering **"Where can our group go with these passports, dates and budget?"** and carrying the answer through booking, travel and memories. Accounts are required in production. Saved trips must work with a poor connection. The owner prefers autonomous progress and few routine questions. Write original interface and assets. Never claim parity by counting features.

Rules that stay in force:

- Never commit, print or ship a service-role key, database password, Google server key or signing key. Do not ask for secrets in chat.
- Never take entry rules from a guide, a blog or a model. Official pages only, and unknowns stay visible.
- Do not download public map tiles in bulk.
- Get the owner's agreement before publishing or taking on paid services.
- Keep the package name and signing lineage. Export or back up before any uninstall.

## 2. What only the owner can do

| Needed | Why | Without it |
|---|---|---|
| **A custom SMTP sender** in Supabase Auth | Supabase's own sender only reaches members of the project's organisation | **Nobody else can create an account** |
| Auth settings and email templates: `supabase config push`, or copy `supabase/config.jsonc` and `supabase/templates/` in the dashboard | The app asks for a six-digit code, so the emails must contain it | Sign-up and recovery cannot be finished |
| Publisher's upload key, Play Console account | Signing and distribution | The builds here carry a debug certificate made on this machine. **It cannot update a 3.2 test APK signed elsewhere**, and uninstalling that one deletes its trips. Upload a backup first, or build with the original debug key. |
| Operator's name, address and contact email, a reviewed privacy page and a page about deleting accounts, both online | Play requires them | No store listing |
| A way to reach the operator in `CHHUTI_USER_AGENT` | FOSSGIS and Wikimedia ask for it | They may block the app |
| Agreements or own servers for map tiles, routing and search | The public ones are for light use | Outages as use grows |
| Two physical Android phones for the list in [release checks](docs/release.md) | Only an emulator was available | Touch, camera cut-outs, makers' battery rules and real networks are unproven |
| Leaked-password protection in Supabase, if the plan has it | Weak passwords | A standing security notice |
| Optional: Google Places key with billing, a model key for an AI companion | Paid features, both off | Free photos and Maps links, and the rule-based planner |

Decisions that need the owner's agreement:

- **Türkiye:** no official processing time exists. The 45 days we suggest are our judgement.
- **Srinagar:** the UK advises against all travel. The guide is readable, marked and never suggested. Hiding it is one line (`state`).
- **Merging:** merge the branch into `main`. No pull request was opened.

## 3. What exists

| Area | In 4.0 | Limits |
|---|---|---|
| Where to go | Ranks 39 countries for passports, dates, people, budget and interests. Uses entry rules, deadlines with office holidays, usual weather, price levels, distance, UK advice and known closures. Comparison and reasons on every card. Fares are typed in by the traveller and included. | Rules, not AI. No live fares or hotel prices. 21 countries show "not checked". |
| Entry rules | 18 countries, English and Bengali, evidence for each sentence in `docs/evidence/`: Bhutan, China, India, Indonesia, Japan, Malaysia, Maldives, Nepal, Philippines, Qatar, Saudi Arabia, Singapore, South Korea, Sri Lanka, Thailand, Türkiye, UAE, Vietnam | Ordinary Bangladeshi passport only. Cambodia and Oman are held in `docs/evidence/held/` because their official pages could not be read. |
| Guides | 84 guides, 620 places with OpenStreetMap ids, 15 routes, all in Bengali too. All 31 planned additions are done. | Tips avoid prices and hours on purpose. Halal lines and plug types are mostly from non-official sources. |
| Trips | Cities by date, days with stops, move by hand or let it find the best order, conflict warnings, ideas, notes, journal, history on the phone, 30-day bin | |
| Routing | Car and foot over OSRM, public transport as a marked estimate, times shown as "set" or "about" | No timetables, ferries or traffic |
| Sharing | Owner, editor, viewer. Codes with expiry and use limits. Three-way merge by item, clashes are shown for a choice. Votes, comments, activity, restoring a version, handing over, ending. | Updates arrive on opening, every 15 seconds while a trip is open and through a background check. No push messages. |
| Money | 31 currencies with their own minor units, rate kept per bill, equal, exact or weighted shares, excluded people, planned against paid, settlement, reminder text | No bKash or Nagad link and no receipt scanning |
| Prepare | Papers per country, packing by trip, bookings in local time, calendar drafts, reminders, PDF and text | |
| Accounts | Sign-up and recovery by code, encrypted session, opens offline, private backups, deletion | Backups are made by hand |
| Look | Light and dark, English and Bengali, large text, TalkBack labels, own covers with credits | 19 of 99 covers are credited photos so far. Six are artwork from 3.2, the rest a drawn landscape. Commons limits how fast anyone may download. |

Limits on the server: 40 members, 60 shared trips an owner, 10 open codes, 20 uses a code, 20 attempts to join an hour, 40 kept versions.

## 4. What was tested, and what was not

Last run on 26 December 2026.

| Check | Result |
|---|---|
| Unit and screen tests, with the local backend | 167 tests, 0 failed, 6 skipped (they need the internet or an extra switch) |
| **The whole group journey** (`GroupTest`): two people on the app's real screens and a real local backend share, join by code, edit the same stop while one is offline, choose a version, vote, split a bill in baht without one person, settle to the taka. A removed member loses access. | Passed |
| Backend rules on a local stack (`local-stack.test.mjs`) | 32 passed |
| Hosted project: sharing, and accounts including deletion | 7 and 9 passed |
| Database suite on PostgreSQL 16, lint, builds | Passed in CI |
| Content checks | Every file passes |
| Screens in light, dark, Bengali and large text on a small display | Looked at, no cut-off text found |
| **Upgrade from 3.2 on an Android emulator**, release build | Trips and sign-in survived. Done before the last round of fixes, the storage tests ran again after it. |
| **Release build on the emulator with the hosted project** | Sign-in, planner, new trip, street route on the map, plan, money. No crash. |
| PDF on the emulator (`PdfTest`) | Passed |

**Not tested:**

- Any physical phone.
- Account creation and recovery through a real inbox. The local stack's mailbox was used, because no SMTP sender exists yet.
- A bundle signed with the publisher's key, or any update through Play.
- The Google listing against Google. Only its simulated tests ran.
- Reminders arriving on a real phone overnight, and TalkBack used by a person.
- Many people at once, and slow or failing public map servers over days.
- `tools/update-data.mjs` from start to finish in one run.

## 5. How it is built

Kotlin and Jetpack Compose. Logic without Android screens is in `app/src/main/java/app/chhuti/`, screens are in `ui/` below it.

| Concern | Files |
|---|---|
| Data on the phone | `Models.kt`, `TripStore.kt` (one file for each account, written atomically, damaged files kept), `Upgrade.kt` (1.0, 2.0, 3.2 → 4.0), `TripBook.kt` (every change goes through here) |
| Account and server | `Supabase.kt`, `SessionKeeper.kt`, `PhoneVault.kt`, `Sharing.kt`, `Merge.kt` |
| Planner | `WhereToGo.kt`, `VisaEngine.kt`, `Content.kt`, `Destinations.kt` |
| Trip logic | `Planning.kt`, `Routing.kt`, `Money.kt`, `Rates.kt`, `Packing.kt`, `Reminders.kt`, `Dates.kt` |
| Services | `Search.kt`, `Nearby.kt`, `Weather.kt`, `Photos.kt`, `Web.kt` |
| Screens | `Main.kt` and `Stage.kt` (start, navigation), `Explore.kt`, `Where.kt`, `Trips.kt`, `TripPage.kt`, `Plan.kt`, `Map.kt` and `StreetMap.kt`, `Money.kt`, `Prepare.kt`, `Together.kt`, `Tools.kt`, `Profile.kt`, `SignIn.kt`, `ExportTrip.kt` |
| Content | `countries/`, `countries/bn/`, `destinations/`, `data/`, `docs/evidence/` |
| Backend | `supabase/migrations/` (six), `supabase/functions/place-details/`, `supabase/tests/` |

Decisions worth knowing:

- **Saved data outlives the app version.** Files stay in `noBackupFilesDir/trips-<project>-<user>.json` and `device.json`. The original `filesDir/chhuti-state.json` is only imported after the screen lock. Unknown fields are ignored. New fields need defaults.
- **Guides are matched when shown.** Trips store places, so a renamed or missing guide never breaks a trip.
- **Ticked papers carry their country**, so one trip through two countries keeps both lists.
- **The journal, star ratings and ticked papers never enter a shared trip.** `Sharing.kt` cuts them out, and the server refuses the fields.
- **An unknown fee is never shown as free.** Totals say that not every fee is confirmed.
- **Deleting an account** also removes that person's comments and votes from other people's trips and their history.
- **Climate** is measured: mean temperature 2016–2025 from ERA5 and ERA5-Land, the day and night range from CRU CL 2.0, rainy days as the average of ERA5 days with 3 mm or more and CRU wet days. The station record wins where they differ by more than 3 °C. Malé and Maafushi use NOAA station 43555099999. Against WMO normals the error is about 0.8 °C by day, 0.9 °C by night and 1.7 rainy days.
- The old installer `docs/handoff/Chhuti-3.2-setup.sql` lacks the last three migrations. Use `supabase/migrations/`.

**Hosted project.** `cchuti` in Singapore, on the free plan, has all six migrations. The Edge Function for Google listings is not deployed. It holds no accounts: the two test accounts were deleted. The other project in the account has nothing to do with Chhuti.

## 6. Content that needs a second look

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

Do these first: the owner's list in section 2, the physical phones, and the browser checks in section 6.

### 4.1 · Close the gaps in 4.0

Push messages for shared trips. Automatic backups. Shared packing by person. Notification choices. Rules for more of the 21 unchecked countries. The long-term goal is 50 countries and 200 destinations. The 11 countries beyond the present 39 were never chosen.

### 4.2 · AI companion

Turn a wish into an editable plan ("make it cheaper", "add a beach day"), show each change and allow undo. Ground it in the data the planner already has, keep the model key on the server, and say what is sent. The demo brief works with rules today: four friends leave Dhaka in December with ৳250,000 for six days of beaches, nightlife and good food.

### 4.3 · Routing, bookings and money

Timetables and last departures, opening hours, several days at once, rain alternatives. Partner links before any checkout. Receipt scanning with review, contributions, spreadsheets, and bKash or Nagad only where officially supported. **Accept when** a late arrival leads to a workable alternative and imported bookings stay distinguishable from typed ones.

### 4.4 · Travel mode, offline access, visas and documents

- **Travel mode.** Adapt the home screen before, during and after a trip. Show today's schedule, next stop, departure countdown, weather, hotel address, reservations, tickets, boarding passes, remaining daily budget and emergency help. Allow manual override.
- **Offline packs.** Download itineraries, contacts, translations, essential phrases, confirmed booking details and licensed maps with visible sync timestamps and expiry. Agree on secure access for authenticated users restarting offline. Do not bulk-download public map tiles.
- **Visa intelligence.** Expand beyond one passport and five destinations. Track visa-free entry, eVisa, visa on arrival, prior applications, transit visas, passport expiry, requirements by traveller and leg, deadlines, costs, embassy contacts, application links and progress. Keep official source dates, jurisdiction, uncertainty and re-verification prompts visible.
- **Organizer.** Consent-based reservation imports, QR codes and boarding passes, weather-based packing, medication reminders, plug and adapter guidance, local SIM options, emergency contacts, government travel advisories, vaccination and entry information. Design encryption, deletion, backups and access controls before accepting passport scans. Exclude sensitive records from public exports, AI prompts and collaboration by default.
- **Acceptance.** On arrival without data, the traveller can reopen the permitted offline pack, see the hotel address and next booking and identify when each item was updated.

### 4.5 · Memories and community

Build on private stop ratings and reflections. Add photos per stop, interactive journals, automatic recaps, visited-city and country statistics, a personal travel passport, opt-in itinerary publishing, follows, saving, remixing, local recommendations and personalized discovery. Provide reporting, blocking, moderation, deletion, image rights checks and location privacy. Verify a published copy excludes private notes, personal names, costs, confirmation details and precise sensitive locations unless deliberately shared.

### 5.0 · Public release

Finish section 2, exercise recovery from a backup, test on phones, decide on crash reports and consent, set billing ceilings, complete the store listing and roll out in stages.

## 8. Build and check

```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
node tools/content.mjs countries/*.json countries/bn/*.json destinations/*.json
node --test supabase/tests/places.test.mjs
```

[Supabase setup](docs/supabase.md) explains the local stack and [release checks](docs/release.md) the signed build, the pictures of every screen and the list for real phones. CI runs the tests, lint, both builds and all database tests on every push.

| Version | Main change |
|---|---|
| 2.0 `b559388` | Maps, search, group budgets, accounts |
| 3.0 `413487e` | Multi-city trips, foreign expenses, PDF |
| 3.1 `5daaefc` | Nearby places |
| 3.2 `4f7fedb` | Travel tools, photos, journal |
| 4.0 | This version: planner, 39 countries, shared trips, routing, exact money, offline sign-in, Bengali, dark mode |
