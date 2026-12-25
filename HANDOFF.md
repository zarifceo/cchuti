# Handoff for the next coding session

This is the pickup note for Chhuti. Read this first, then `README.md` and `docs/adding-a-country.md`.

The offline four-person acceptance trip passed on an Android 10 emulator. See [release instructions](docs/release.md) for packaging, device checks and remaining publication work.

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
- 11 visa tests, three storage/export tests, and one Compose flow shared by Robolectric and Android instrumentation
- GitHub Actions in `.github/workflows/android.yml`
- [Privacy notice](docs/privacy.md) and [release checklist](docs/release.md)

## What was verified

- Gradle built debug, instrumentation and release APKs and a release bundle. All 15 local tests passed. Release lint reported zero errors.
- A software-rendered Android 10 emulator had Wi-Fi and mobile data disabled and no default network. The instrumentation test opened all five country pages, checked source sections and selected Malaysia.
- Kuala Lumpur week, 8–14 February 2027, has four travellers, a ৳2,50,000 budget, two checked documents, seven complete titles and notes, flights for ৳1,20,000 and a hotel for ৳45,000. The first day survived activity recreation. The total including estimated visa fees was ৳1,77,400.
- The exported text included the plans, notes and costs. Android displayed the file in its share sheet. No message was sent.
- After force-stop and relaunch, the trip appeared on the home screen and the saved JSON was byte-for-byte identical.
- The test-signed release APK installed over the debug build and showed the saved trip. The unaccelerated emulator had slow launches and content provider timeouts during forced restarts with an active chooser. A subsequent cold launch succeeded. Check cold starts and sharing on a physical phone.
- The APK requests no internet permission. Keep signing keys and APKs outside version control.

## Remaining work

Recheck the Thai embassy and Nepal Immigration pages before publication. The development network denied access, so the existing source dates and uncertainty notes remain. Verify on physical hardware, sign the bundle with the publisher’s key, and complete store disclosures.

Visa recheck notes from 25 December 2026, later the same day:

- Malaysia Immigration, MYVISA terms, MYVISA document list, and the Dhaka mission pages were re-read and still match the Malaysia file.
- Singapore High Commission Dhaka and ICA pages were re-read and still match the Singapore file.
- Maldives Immigration tourist-visa page and the Immigration Act PDF were re-read. The Act says a visiting foreign national may remain up to 30 days from entry without paying a fee.
- Nepal Embassy Dhaka visa page was re-read and still matches the Nepal file. Nepal Immigration timed out again.
- Royal Thai Embassy Dhaka and Thai MFA pages entered maintenance at 22:00 Thailand time on 25 December 2026. Thai e-Visa also redirected to maintenance. The 30-day exemption list dated 15 September 2026 was re-read and still does not include Bangladesh. Thailand fee, checklist, and processing pages could not be re-read after maintenance started. Recheck those official pages before treating the Thailand fee as freshly confirmed.

## How to run

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Needs JDK 17+ and Android SDK platform 36.
