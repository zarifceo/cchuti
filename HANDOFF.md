# Handoff for the next coding session

This is the pickup note for Chhuti. Read this first, then `README.md` and `docs/adding-a-country.md`.

The previous session stopped before the original “done” bar. The app builds, unit tests pass, and the main screens exist. A full 4-person trip was not finished and rechecked on a device.

## What the app is

Chhuti is an offline Android trip planner for people travelling on an ordinary Bangladeshi passport. The first question is the visa: whether one is needed, how long it takes, what it costs, and the latest day to apply. After a destination is chosen, the trip can be planned day by day, with costs for everyone in taka.

Constraints from the original request:

- No login, no backend, no tracking.
- Trips stay on the phone and the app must work offline.
- Export a trip so it can be shared.
- Visa notes live in simple files, one per country, so anyone can fix one on GitHub.
- Start with 5 family destinations from Dhaka.
- Use official sources, show the link and the date checked, and say so in the app when something could not be confirmed.
- Look: red and white, lots of white, red where it matters. Inspired by City Bank Citytouch’s cleanliness only. Do not copy that bank’s logo or assets.

Name: Chhuti, ছুটি. Package: `app.chhuti`.

## Stack

- Kotlin 2.1, Jetpack Compose, Material 3
- Single activity, in-memory screen stack, Android back handling
- Local JSON at `filesDir/chhuti-state.json`
- Country JSON in `countries/`, copied into assets at build time
- minSdk 26, compileSdk 36, targetSdk 36
- No `INTERNET` permission in `AndroidManifest.xml`
- Export writes a text file and opens the Android share sheet

## What is built

Screens in `app/src/main/java/app/chhuti/ChhutiRoot.kt`:

- Home, with saved trips, delete, and Sources
- New trip / edit trip: dates, travellers, taka budget
- Destination list for the 5 countries, ranked by visa fit
- Country detail: stay, fee, latest apply day, documents, unconfirmed gaps, official sources
- Trip home: visa summary, document checklist, day list, costs entry point, export
- Day editor
- Costs, with visa fees included in the taka total when a taka figure is known
- Sources / about

Logic:

- `VisaEngine.kt`: fit ranking, latest apply date, working-day subtraction, taka grouping such as `৳2,50,000`
- Visa on arrival and visa-free entries do not get a fake apply-by date
- Nepal first tourist visa of the visa year can be marked gratis; otherwise the paid 30-day eTA fee is used
- Singapore stays in SGD until the traveller enters a rate
- Malaysia uses the Dhaka mission’s published taka approximations
- `TripStore.kt` writes state with a temp file and replace
- `ExportTrip.kt` renders a plain-text trip summary

Countries in `countries/`:

- Thailand, Malaysia, Singapore, Maldives, Nepal
- Each file has official source URLs and `checkedOn: 2026-12-25`
- Unconfirmed items are listed instead of guessed

Docs and project files:

- `README.md`
- `LICENSE` (MIT)
- `docs/adding-a-country.md`
- `docs/fonts-OFL.txt`
- Unit tests in `app/src/test/java/app/chhuti/VisaEngineTest.kt` (11 tests)

## What was verified

- `./gradlew testDebugUnitTest assembleDebug` succeeded. 11 unit tests passed.
- Debug APK builds at `app/build/outputs/apk/debug/app-debug.apk`. The APK is gitignored.
- On an emulator, these screens were opened and screenshotted: home, new trip, destination list, Nepal, Malaysia, trip home, Sources.
- A saved trip survived app relaunch: “Family trip”, 4 travellers, 8–14 Feb 2027, budget `৳2,50,000`, Malaysia, two documents checked.
- Manifest has no internet permission.

## What is not done

The original done bar was: install the APK, plan a full trip for 4 people from start to finish with no internet, close the app, open it again, and everything is still there.

That full pass was not completed.

- Day plans were only partly entered during emulator automation. Saved titles were truncated (`F`, `KLC`) because input was interrupted. Do not treat those saved day texts as real trip content.
- Costs were not added in the last device pass.
- Export / share sheet was not confirmed in the last device pass.
- Close-and-reopen after a complete planned trip was not confirmed.
- Day editor, costs, edit trip, empty home, delete dialog, and the share sheet still need a careful visual pass.
- No release build, no Play listing, no CI workflow.
- `androidx.navigation:navigation-compose` is declared and unused. Navigation is a manual screen stack.

Visa recheck notes from 25 December 2026, later the same day:

- Malaysia Immigration, MYVISA terms, MYVISA document list, and the Dhaka mission pages were re-read and still match the Malaysia file.
- Singapore High Commission Dhaka and ICA pages were re-read and still match the Singapore file.
- Maldives Immigration tourist-visa page and the Immigration Act PDF were re-read. The Act says a visiting foreign national may remain up to 30 days from entry without paying a fee.
- Nepal Embassy Dhaka visa page was re-read and still matches the Nepal file. Nepal Immigration timed out again.
- Royal Thai Embassy Dhaka and Thai MFA pages entered maintenance at 22:00 Thailand time on 25 December 2026. Thai e-Visa also redirected to maintenance. The 30-day exemption list dated 15 September 2026 was re-read and still does not include Bangladesh. Thailand fee, checklist, and processing pages could not be re-read after maintenance started. Recheck those official pages before treating the Thailand fee as freshly confirmed.

## Known device-test caveats

The emulator used here was software-rendered and slow. Fast automated taps caused ANRs. `adb exec-out screencap` sometimes returned a stale frame. Device-side `adb shell screencap` was more reliable. Those are test-environment problems, and they are also a reason the last QA pass is incomplete.

## Suggested plan

1. Re-read the Thailand official pages after maintenance, and update `countries/thailand.json` if any fee, checklist, or processing sentence changed. Keep gaps in `unconfirmed`.
2. Re-read Nepal Immigration if the site is up, and update stay / child-fee notes only from that official page.
3. Run the app on a real phone or a faster emulator. Walk this path with no network:
   - new trip, 4 people, dates, taka budget
   - compare all 5 countries
   - open each country page and check sources, dates, and unconfirmed boxes
   - choose one destination
   - tick documents
   - fill every day
   - add costs and confirm the taka total for everyone
   - export
   - force-stop, reopen, confirm the trip is unchanged
4. Fix anything that fails that walk, especially day saving, keyboard covering buttons, and export.
5. Screenshot every screen on a phone-sized display and fix layout issues.
6. Add a small CI workflow that runs `./gradlew testDebugUnitTest assembleDebug`.
7. Keep visa edits in `countries/*.json`. Do not hardcode fees in Kotlin.

## How to run

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Needs JDK 17+ and Android SDK platform 36.
