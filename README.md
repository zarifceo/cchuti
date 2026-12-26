# Chhuti · ছুটি

Chhuti is an Android trip planner for groups from Bangladesh, in English and Bengali. It answers one question first: **where can our group go with these passports, dates and budget?** Then the group plans together.

- **Where to go.** Compares 38 other countries and Bangladesh itself for your dates. 18 of them have entry rules read from official pages, with fees, deadlines and open questions. The rest are marked "not checked".
- **84 city guides** with 620 places and 15 ready-made routes, and search for anywhere else.
- **Day plans** with travel times on real roads, the best order, a map and warnings when a day is too full.
- **Shared trips.** Owner, editors and viewers, invitation codes, votes, comments, history. Works offline and asks when two people changed the same thing.
- **Money.** Bills in 31 currencies, uneven shares, people left out, exact settlement in taka.
- **Preparation.** Visa papers, packing, bookings, reminders, PDF.

[Engineering handoff](HANDOFF.md) · [Supabase setup](docs/supabase.md) · [Release checks](docs/release.md) · [Adding a country](docs/adding-a-country.md) · [Privacy](docs/privacy.md)

## Build

JDK 21, Android platform 36, Build Tools 35.0.0. The app runs on Android 8 and newer.

```sh
export SUPABASE_URL=https://<project>.supabase.co SUPABASE_PUBLISHABLE_KEY=sb_publishable_…
./gradlew testDebugUnitTest assembleDebug
```

Without the two settings the app offers a separate profile behind the phone's screen lock. That is for testing only. All settings are in [release checks](docs/release.md).

## Data and licences

Maps: [OpenFreeMap](https://openfreemap.org) with data from [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). Search: Photon by komoot. Nearby: Overpass. Routes: OSRM at FOSSGIS. Weather: Open-Meteo, with climate from ERA5 and CRU CL 2.0. Rates: ExchangeRate-API. Prices: World Bank. Travel advice: GOV.UK. Cover photos: Wikimedia Commons, each credited in `destinations/credits.json` and in the app. Six covers are still artwork from version 3.2. The public servers are for light use, see [release checks](docs/release.md).

Entry rules are dated notes, not legal advice. Always check with the authorities.

[Font licence](docs/fonts-OFL.txt) · [MIT licence](LICENSE)
