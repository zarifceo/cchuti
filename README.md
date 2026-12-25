# Chhuti

Chhuti is an offline Android trip planner for people travelling on an ordinary Bangladeshi passport. The first question is the visa: whether one is needed, how long it takes, what it costs, and the latest day to apply. After a destination is chosen, the trip can be planned day by day, with costs for everyone in taka.

The name is the Bangla word for a holiday, ছুটি.

## What it does

- Start a trip with dates, travellers, and a budget in taka.
- Compare five family destinations from Dhaka: Thailand, Malaysia, Singapore, Maldives, and Nepal.
- Show documents, the planning deadline, official source links, and the date those sources were checked.
- Say plainly when a rule could not be confirmed.
- Keep a day-by-day plan and a running total for the whole party.
- Save trips on the phone, work with no network, and export a trip as text to share.

There is no account, no backend, and no analytics. The app does not request internet permission. A source link opens in the browser only when someone taps it.

## Big decisions

- **Native Android, Kotlin, Jetpack Compose.** The deliverable is an installable APK, and the trip data never needs a server.
- **Visa notes are JSON files, one per country, in `countries/`.** Anyone can correct a country on GitHub without touching app code. See [docs/adding-a-country.md](docs/adding-a-country.md).
- **Five starting countries.** Thailand, Malaysia, and Singapore need a visa before travel. Maldives and Nepal are the easier family options, with visa on arrival. That mix is the usual first map for a Dhaka family trip.
- **Only official sources.** Embassy, high commission, immigration, and the destination’s foreign ministry. Fees, processing times, and document lists are copied from those pages. Gaps stay visible in the app.
- **Budget fit uses visa fees, not guessed hotel prices.** Flight and hotel amounts are entered by the traveller. Malaysia’s taka figures are the Dhaka mission’s published approximations. Singapore stays in Singapore dollars until the traveller enters a rate.
- **Planning deadlines are conservative.** Where an office publishes both a processing time and an “apply at least N days before” rule, Chhuti uses the earlier date. Visa on arrival does not get a fake apply-by date. Public holidays are not in the calendar. Taka amounts use Bangladeshi grouping, such as ৳2,50,000.
- **Red and white, with red reserved for actions and status.** The look is plain and spacious. It does not use any bank’s logo or artwork. Type is Noto Sans Bengali so Bangla names render on the phone. The font license is [docs/fonts-OFL.txt](docs/fonts-OFL.txt).
- **Local storage only.** Trips are written to app storage as JSON. Export uses the Android share sheet.

## Visa information

Each country file records `checkedOn`. The notes in this first version were checked on 25 December 2026. Visa rules change. The app is a planning aid, not a visa decision, and entry is always decided by the destination.

## Run locally

You need JDK 17 or newer and an Android SDK with platform 36.

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`.

Install it on a phone or emulator:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Status

The default test task runs the visa calculations, local storage and export tests, and a four-person Compose trip under Robolectric. The first run downloads test SDKs from Maven Central. The same trip test also runs on an Android device.

See the [release checklist](docs/release.md) for device testing, packaging and signing, the [privacy notice](docs/privacy.md) for data handling, and [HANDOFF.md](HANDOFF.md) for verification notes.

## License

MIT. See [LICENSE](LICENSE).
