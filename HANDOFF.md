# Chhuti · ছুটি — product and engineering handoff

**Start here.** Continue the Android app in `zarifceo/cchuti`. The last application commit is `4f7fedb` on local branch `work`, version **3.2.0**, version code **5**, package **app.chhuti**. This is a tested beta. No Play Store release or production deployment has been verified. The original repository reference was `main`. Check branch history before switching or assuming these changes are on the remote. If the next workspace lacks the commits, use the accompanying source archive in a clean directory.

**First deliverable for the next agent:** make the existing signed-in build reliable on two devices. Start by verifying the hosted schema and account lifecycle below. Protect existing trips during upgrades. Then build one complete group-planning journey with real routing, itinerary changes and cost settlement. Keep a record of what was actually tested and update this file when that changes.

## 1. Product and user expectations

The owner wants an ambitious, polished planner for real travellers, with online discovery, required account authentication, and useful access to saved information in poor connectivity. They prefer autonomous progress and few routine questions. The aim is to compete with Wanderlog and Stippl while serving travellers from Bangladesh especially well. The proposed advantage is answering **“Where can our group go with these passports, dates and budget?”** and carrying that decision through booking, travel and memories.

The owner shared **39 screenshots** in `tour apps.zip`. Use the images for product reference. The main patterns were a scenic whole-trip overview, city and night editing, day plans, saved ideas, maps, invitations, hotel and reservation flows, expense balances, documents, packing, PDF export and travel memories. Create original UI and assets. The original images were outside Git in `/workspace/refs` with contact sheets `/workspace/comp-0.jpg` and `comp-1.jpg` in the earlier workspace. The handoff is usable without them.

The expansion targets and release numbers below are recommendations from the design conversation. They are neither completed functionality nor commitments to a launch date. Do not claim parity based on feature count.

## 2. Ship checklist in priority order

| Priority | Work to complete | Evidence required to close |
|---|---|---|
| P0 | Verify the intended Supabase project, apply missing migrations and test Auth | Real signup, email confirmation, login, recovery, session renewal, cold start, logout and deletion with disposable staging accounts |
| P0 | Prove trip isolation and durable storage | Two users cannot read each other's trips. Restore creates a separate copy. Test upgrades, device-profile import, failed writes, interrupted sync and expiry without losing local edits. |
| P0 | Decide how to handle the commercial listing integration | Deploy and verify an attributed Google listing with billing limits, or explicitly hide the unavailable native lookup while retaining Maps links and Commons photos. |
| P0 | Verify real trips on physical Android devices | Test poor connectivity, app restart, time zones, navigation, calendar, transfers, PDFs, accessibility and provider failures. Record device, build, network and outcomes. |
| P0 | Verify content and launch obligations | Refresh official visa and fee sources. Review provider licenses, commercial capacity, privacy, account deletion, retention, data disclosures, support contacts and Play requirements. |
| P0 | Produce a release candidate | Resolve material lint and QA findings, bump version code, sign with the publisher's upload key, test internal distribution and upgrades, and prepare staged rollout and rollback. Get owner authorization before publishing or incurring new paid commitments. |
| P1 | Prove the competitive group flow | Two people plan together, resolve a conflicting edit, vote on a stop, see route timing and split a foreign-currency bill with an excluded traveller. |

### Backend status and exact next actions

- **Previous live evidence.** The 3.2 build received `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` from Codex Cloud. Both were verified in the APK. Auth health and settings returned HTTP 200, email signup was enabled and confirmation was required. The backups endpoint returned **HTTP 404 / PGRST205**. This is consistent with a missing table or schema cache issue. Recheck the project and current migration state first. No hosted database administrator or deployment access was available in that run.
- **Credentials.** The HTTPS project URL and `sb_publishable_` client key belong in the build environment. Never commit values, print secrets or ship a service-role key, database password, Google server key or signing key. A publishable key cannot install SQL or deploy functions. Use the authorized project dashboard, a linked CLI or a management connection. Do not ask for secret values in chat.
- **SQL.** For a fresh project run the supplied `Chhuti-3.2-setup.sql` once **or** apply the three migrations in order. For existing projects compare migration history and apply only missing changes. The combined installer is a transaction for a fresh database. Do not rerun it over existing objects. The files in `supabase/tests` belong only in a disposable test database.
  1. `supabase/migrations/202612250001_private_trips.sql` creates private immutable snapshots with owner-based row-level security and a 1 MiB payload cap.
  2. `202612250002_delete_account.sql` deletes the authenticated user and cascades their backups. Test cancellation and confirmation with a disposable account.
  3. `202612250003_place_quota.sql` adds an authenticated quota of 20 attempts per account per UTC day. Check a second account and counter cleanup after deletion.
- **Auth.** Set the confirmation landing page, sender, rate limits and recovery email template with the one-time code. Verify with two staging accounts following [Supabase setup](docs/supabase.md). Back up as A, restore and edit a copy, sign out, check isolation as B, delete A and verify that B is unaffected. Confirm what remains on other devices and in exported files.
- **Commercial places.** The client and Edge Function exist. Hosted operation is unverified. Enable Places API (New) with approved billing, API restrictions, project quotas and alerts. Set `GOOGLE_PLACES_API_KEY` only as a Supabase Function secret. Deploy `supabase/functions/place-details` with `supabase functions deploy place-details` in a linked project. Verify JWT handling, the Auth user check, quota, attribution, rejection of remote matches, missing images, expired sessions, timeouts and 429 handling. The service can suggest a different business within 300 m. Show the matched name and address. A daily per-user cap cannot bound total spend.
- **Distribution.** An unconfigured build offers a separate Android screen-lock profile. Production must bundle both client settings and require Supabase sign-in. The 3.2 APK is debug-certificate signed and the AAB is unsigned. Neither is a publisher-signed production release. Preserve the package and signing lineage. Export or back up before any uninstall.

## 3. What already exists

| Area | Implemented in 3.2 | Important limits |
|---|---|---|
| Accounts and data | Email/password, confirmation flow, recovery code, encrypted refresh token, separate project/user stores, local sign-out, authenticated device and legacy import, backup/list/restore/delete UI | Manual snapshots list the latest 100. No live co-editing or automatic sync. Sign-out keeps local trips. Cold session restoration needs connectivity. Hosted checks remain open. |
| Discover | Explore, My trips, Sources, Account, worldwide Photon search, custom coordinates, ten guides, food and seasonal tips, generated cover artwork | Unknown cities have a generic cover. Worldwide search does not confer visa or editorial coverage. |
| Multi-city trips | Overview, dates, countdown, editable city ranges, arrival mode, notes, ideas and links, day navigation, hotel searches populated with city and dates | Japan by rail is a six-day, 12-stop starter through Tokyo, Kyoto and Osaka. Visa guidance follows the main destination. |
| Itinerary and maps | Saved places, times, duration, notes, overlap warnings, manual reorder, route optimization, map pins, long-press pinning, day, saved and all-days views | osmdroid uses OpenStreetMap tiles. Optimization preserves the first stop and time slots and estimates straight-line distance. External Maps directions accept two to five stops. |
| Nearby | Attractions, activities, cafés, restaurants, outdoors, shopping, stays and essentials. Choose a city or stop and 500 m, 1.5 km or 3 km. See distance, hours and cuisine when supplied. | Overpass samples up to 100 mapped features and shows up to 25 by distance. No GPS is required. Google Maps fallback covers errors and empty results. Activities are venues, with no live ticket inventory. |
| Photos and reviews | Attributed Wikimedia Commons area gallery within 300 m, Google Maps links, optional authenticated Google listing with photo, rating, reviews, hours and contacts | Area images may show nearby landmarks. Google listing requires the deployment above. Private journal ratings are personal. |
| Travel tools | Seven-day Open-Meteo forecast, local clock from returned time zone, manual converter, reference rates, Google Translate link, transit, walking and driving links | Forecast covers the next week only. Reference rates are indicative. Translation and route guidance open other apps or websites. |
| Safety and bookings | Share a chosen meeting point, search Maps for hospitals, pharmacies, police and Bangladeshi consular help, Booking.com stay links, GetYourGuide tours and ticket links | A selected pin is not live tracking. Reservations, prices, cancellations and checkout happen with the provider. |
| Organisation and memories | Manual flight, stay, train, bus, activity and other reservations, packing essentials, tasks, visa checklists, Android all-day calendar drafts, private star ratings and journal reflections | The user confirms calendar events and sets reminders. Personal journal entries are in backups and excluded from text/PDF itineraries. |
| Budget | Category breakdown, group and daily estimates, BDT budget, 31 currencies, original amount, editable rate, payer, participants, expense editing and deletion, settlement instructions | Round each bill to whole taka. Exclude unassigned costs and visa estimates from transfers. No actual money movement. |
| Sharing | Text and multi-page PDF exports through Android sharing | Names, notes, bookings and costs can leave the app. Avoid confidential codes and review the contents before sharing. |

Supported currency codes are BDT, JPY, USD, THB, MYR, NPR, SGD, EUR, GBP, TRY, MVR, INR, AED, IDR, VND, LKR, CNY, KRW, AUD, CAD, SAR, HKD, CHF, PHP, EGP, QAR, NZD, PKR, BHD, OMR and KWD.

## 4. Country coverage and expansion

**Current inventory:** 10 guides in eight countries. Five visa files cover ordinary Bangladeshi passports. Each records `checkedOn` as 2026-12-25 and has unresolved points. Treat that as file metadata. Recheck official sources before relying on any rule, especially the Thai embassy and Nepal Immigration gaps.

| Country | Built-in guide | Visa file and hub |
|---|---|---|
| Thailand | Krabi | `thailand.json` · Bangkok |
| Nepal | Kathmandu | `nepal.json` · Kathmandu |
| Malaysia | Kuala Lumpur | `malaysia.json` · Kuala Lumpur |
| Maldives | Malé | `maldives.json` · Malé |
| Singapore | Singapore | `singapore.json` · Singapore |
| Japan | Tokyo, Kyoto, Osaka | None |
| France | Paris | None |
| Türkiye | Istanbul | None |

**All 31 proposed additions**, grouped as discussed. These are opportunities for curated coverage. Search can already find many places there.

| Region | Countries and territories |
|---|---|
| South Asia | Bangladesh, India, Bhutan, Sri Lanka, Pakistan |
| Southeast Asia | Indonesia, Vietnam, Cambodia, Philippines, Laos |
| East Asia | China, South Korea, Taiwan |
| Middle East | United Arab Emirates, Saudi Arabia, Qatar, Oman |
| Europe | Switzerland, Italy, Germany, Spain, Greece, Netherlands, United Kingdom |
| Other destinations | United States, Australia, Canada, Egypt, Morocco, Georgia, Azerbaijan |

The longer-term goal discussed was **50 countries and 200+ destinations**. The eight existing plus 31 named additions cover 39 markets. The remaining 11 were never selected. Prioritize domestic Bangladesh and common outbound routes from Dhaka. Dubai and Bali were examples of searchable destinations. Colombo is a documentation example. None of these is a bundled guide yet.

**Before scaling content**, replace guide list positions and exact Place equality with stable destination IDs. Japan uses indices 4, 8 and 9 in multiple files, and cover art and tips rely on ordering or names. Test existing saved trips, search-result matching, missing covers and Japan after reordering. Keep guides separate from visa eligibility. For visas follow [adding a country](docs/adding-a-country.md), update country-code mapping and check fees, processing weekdays, passport type, sources and freshness. Record unknowns in `unconfirmed`. Never infer eligibility from a guide, a travel blog or a model response.

## 5. Proposed roadmap and acceptance scenarios

These are planning milestones. Start production hardening now and ship smaller validated releases when ready.

### 4.0 · Discovery, design and wider destination coverage

- **Navigation.** Proposed top-level tabs are Explore, My Trips, Astra, Saved and Profile. Keep existing trip tabs accessible. Preserve access to visa sources, account controls and exports. Group upcoming, active, shared and past trips. Add personal collections, travel statistics, preferences and customizable covers.
- **Design.** Original destination photography with rights and attribution, immersive headers, expandable map panels, a date-range picker, city and night editing, consistent typography and icons, smooth transitions, traveller avatars, dark mode, Bengali and English localization, skeletons, helpful empty states and retry actions. Test large text, screen readers, contrast, reduced motion and small screens.
- **Place pages.** Galleries, real reviews, open-now status, admission fees, recommended duration and time to visit, nearby suggestions, menu highlights, popular dishes, dietary and halal-friendly filters, family suitability and accessibility information. Distinguish verified features from unknowns. Offer save, share and add-to-day actions.
- **Acceptance.** A traveller can compare two destinations, save a café and attraction, inspect source and freshness, place both on a day and recover gracefully if search fails. A Bengali-speaking traveller can complete the same flow.

### 4.1 · Group workspaces, synchronization and notifications

- Add expiring invitations, owner/editor/viewer permissions, live itinerary updates, group voting, comments, shared packing assignments, expense sync, individual contributions, change history, undo and notification preferences.
- Design memberships and row-level policies before exposing shared data. Keep private journals, personal documents and account backups separate. Give edits stable IDs, revisions, conflict handling, offline retries and deduplication. Migrate existing JSON with a rollback path.
- **Acceptance.** Two devices edit the same trip, one goes offline and returns, and no change silently disappears. A viewer cannot write. A revoked member loses access. A retry never duplicates an expense.

### 4.2 · Astra AI companion and “Where can I go?”

- Ask for passport nationality, departure airport, budget, travel dates, party size and ages, visa constraints, flight duration, weather, season, interests and pace. Show an interactive world map of candidate destinations, comparison cards and reasons for each recommendation.
- Generate editable day plans with visa feasibility and deadlines, flights, lodging, restaurants, activities, transfers, route maps, cost breakdowns and rainy-day alternatives. Support requests such as “Make it cheaper”, “Remove museums” and “Add a beach day”. Show the proposed edits and allow undo.
- Ground prices, availability, visa rules and hours in attributable data. Mark estimates and stale data, distinguish per-person from group totals and surface missing information. Keep provider keys on the server. Explain what personal information is sent to any model.
- **Demo brief.** Four friends leave Dhaka in December with **৳250,000 total** for six days of beaches, nightlife and good food. Compare feasible options, show the assumptions, build a route, revise it without breaking confirmed reservations and explain any budget shortfall.

### 4.3 · Routing, reservations and travel finances

- **Routing.** Drag-and-drop across days, driving, walking and transit times, ferries and last departures, opening-hour and connection checks, lunch and rest breaks, multi-day optimization, walking limits, accessible routes, weather changes, sunrise and sunset, and indoor alternatives. Preserve locked stops and local times across time zones.
- **Booking hub.** Flight search, comparison, price alerts and tracking. Hotels, hostels, villas and room comparisons. Experiences and tickets. Trains, buses, ferries and airport transfers. Restaurant menus, reviews, dietary filters and reservations. eSIM and insurance comparisons. Start with supported partner links, confirm commercial rights for inventory or checkout, and label external payment clearly.
- **Money.** Receipt scanning with review, auto-categorization, unequal splits, personal and group budgets, cash and card tracking, daily spending guidance, forecasts, estimated versus actual costs, contributions, settlement reminders, reports and spreadsheets. Explore bKash and Nagad links only where officially supported. Retain the booked exchange rate and handle currencies with different minor units.
- **Acceptance.** A delayed arrival triggers a feasible alternative. A mixed-currency bill can exclude one person, use uneven shares and reconcile to the exact paid amount. Imported and manual bookings remain distinguishable.

### 4.4 · Travel mode, offline access, visas and documents

- **Travel mode.** Adapt the home screen before, during and after a trip. Show today's schedule, next stop, departure countdown, weather, hotel address, reservations, tickets, boarding passes, remaining daily budget and emergency help. Allow manual override.
- **Offline packs.** Download itineraries, contacts, translations, essential phrases, confirmed booking details and licensed maps with visible sync timestamps and expiry. Agree on secure access for authenticated users restarting offline. Do not bulk-download public map tiles.
- **Visa intelligence.** Expand beyond one passport and five destinations. Track visa-free entry, eVisa, visa on arrival, prior applications, transit visas, passport expiry, requirements by traveller and leg, deadlines, costs, embassy contacts, application links and progress. Keep official source dates, jurisdiction, uncertainty and re-verification prompts visible.
- **Organizer.** Consent-based reservation imports, QR codes and boarding passes, weather-based packing, medication reminders, plug and adapter guidance, local SIM options, emergency contacts, government travel advisories, vaccination and entry information. Design encryption, deletion, backups and access controls before accepting passport scans. Exclude sensitive records from public exports, AI prompts and collaboration by default.
- **Acceptance.** On arrival without data, the traveller can reopen the permitted offline pack, see the hotel address and next booking and identify when each item was updated.

### 4.5 · Memories and community

Build on private stop ratings and reflections. Add photos per stop, interactive journals, automatic recaps, visited-city and country statistics, a personal travel passport, opt-in itinerary publishing, follows, saving, remixing, local recommendations and personalized discovery. Provide reporting, blocking, moderation, deletion, image rights checks and location privacy. Verify a published copy excludes private notes, personal names, costs, confirmation details and precise sensitive locations unless deliberately shared.

### 5.0 · Public release

Close the P0 checklist. Exercise backups and recovery, run accessibility and performance checks, review crash monitoring and consent, validate billing ceilings and rate limits, publish privacy and deletion resources, complete store listing and disclosures, and stage rollout. Track the first completed trip, successful invites, routing failures, restore success and crash-free sessions with minimal personal data. These metrics and the release sequence are proposals.

## 6. Code map and history

The app is Kotlin with Jetpack Compose. Unless stated otherwise, files below live in `app/src/main/java/app/chhuti/`.

| Concern | Files and notes |
|---|---|
| Entry, navigation and appearance | `MainActivity.kt`, `ChhutiApp.kt`, `ChhutiRoot.kt`, `Theme.kt`. Root contains trip creation, visa comparison and expense forms. |
| Auth, storage and models | `Account.kt`, `Supabase.kt`, `TripStore.kt`, `Models.kt`, `Planning.kt`. Account-scoped local JSON, atomic replacement and backward-compatible fields. Keep original local data until confirmed import succeeds. |
| Guides and nearby | `Discover.kt`, `Guides.kt`, `Nearby.kt`, `NearbySheet.kt`. Photon, Overpass, coordinate entry and guide browsing. Cover assets live under `app/src/main/res/drawable-nodpi/`. |
| Itineraries and maps | `Overview.kt`, `Itinerary.kt`, `Planning.kt`, `RouteMap.kt`. Date ranges, saved stops, routes, place editor, journal and map. |
| Travel services | `TravelTools.kt`, `JourneyServices.kt`, `AreaGallery.kt`, `Listings.kt`. Weather, conversion, external links, calendar, Commons and commercial listings. |
| Budget, preparation and sharing | `Organizer.kt`, `VisaEngine.kt`, `ExportTrip.kt`, `countries/*.json`. Check BDT rounding and journal exclusion when changing exports. |
| Backend and CI | `supabase/migrations/`, `supabase/functions/place-details/`, `supabase/tests/`, `.github/workflows/android.yml`. Provider handler tests use Node and fixtures. SQL tests use a disposable database. |

| Commit | Work completed |
|---|---|
| `bb43c72` | Prior offline trip edit safeguards and planner/export verification |
| `b559388` | 2.0 rebuild with maps, place search, itinerary, group budgets and Supabase accounts |
| `413487e` | 3.0 overview, multi-city routes, Japan guide, editable foreign expenses, PDF, account controls and device import |
| `5daaefc` | 3.1 nearby discovery and fallback links |
| `4f7fedb` | 3.2 travel tools, real area photos, personal journals, commercial lookup client, function and quota |

## 7. Build, verify and hand over

Use JDK 21, Android SDK platform 36, Build Tools 35.0.0, the checked-in Gradle wrapper and a modern Node runtime. Minimum Android API is 26. In the original Cloud workspace, if those directories still exist, the local toolchain was configured with the following shell settings.

```sh
cd /workspace/cchuti
export JAVA_HOME=/workspace/jdk/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME=/workspace/android-sdk
export ANDROID_USER_HOME=/workspace/android-user
export ANDROID_AVD_HOME=/workspace/avd
export GRADLE_USER_HOME=/workspace/gradle-home
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/build-tools/35.0.0:$PATH"
```

In a fresh checkout configure equivalent local paths. Use the project root for the following checks.

```sh
git status --short --branch
git log -6 --oneline
./gradlew --max-workers=2 testDebugUnitTest assembleDebug assembleDebugAndroidTest lintRelease assembleRelease bundleRelease
node --test supabase/tests/places.test.mjs
CHHUTI_ONLINE_TESTS=1 ./gradlew --max-workers=2 testDebugUnitTest
```

The last command makes real calls with public example coordinates. The five live tests are skipped by default. Network restrictions may vary by workspace. For SQL use the exact PostgreSQL 16 sequence in [Android CI](.github/workflows/android.yml) against a disposable instance. For device tests follow [release checks](docs/release.md). CI alone does not exercise the full sign-in lifecycle or a Play-signed upgrade.

**Recorded 3.2 evidence.** The previous build produced the APK and AAB. The test APK passed signing and alignment verification. Project tests reported **47 passed, 0 skipped** with network tests enabled. The five live checks were Kyoto via Photon, cafés near Shibuya via Overpass, Tokyo forecast, JPY/BDT quote and a Commons image download with attribution. The tile endpoint, GetYourGuide page and Supabase Auth endpoints also responded. Three simulated provider tests passed. Migrations and the combined installer passed isolated PGlite tests for ownership, deletion and quota. Lint reported **0 errors, 20 warnings**. An earlier 3.0 emulator run passed the Japan trip and multi-page PDF tests. The planning fixtures use isolated storage. Repeat device QA for the current release.

**Regression journeys.** Run the four-person Malaysia case with two checked documents and a total of ৳177,400 under the existing fixture. Run the six-day Japan case with 12 stops and JPY 15,000 at 0.82 BDT yielding ৳12,300. Edit a Krabi stop, save a reservation and packing list, verify the journal stays out of PDF/text, and test a custom city without artwork. Verify switching accounts, rate limits, no matches, expired credentials and unavailability of external apps.

**Files to carry forward.** The handoff archive contains the source tree, this document and the fresh-project SQL installer. The original workspace also held `Chhuti-3.2-test.apk`, `Chhuti-3.2-unsigned.aab`, `Chhuti-3.2-backend.zip`, `Chhuti-3.2-source.zip` and `Chhuti-3.2-setup.sql` in `/workspace/shared/downloads/`. The older 3.2 source ZIP predates this expanded handoff. Use the new handoff archive or updated repository. For additional context read [README](README.md), [privacy](docs/privacy.md), [release](docs/release.md) and [Supabase](docs/supabase.md).
