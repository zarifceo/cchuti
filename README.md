# Chhuti · ছুটি

Chhuti is an Android travel planner for groups travelling from Bangladesh. It supports worldwide place search, ten city guides, multi-city routes, day-by-day scheduling, a map, reservations, checklists, private backups and group costs in taka.

See the [engineering handoff](HANDOFF.md) for current coverage, launch checks and the proposed roadmap.

## Plan a trip

1. Sign in or create an account. In Explore, open a guide, search for a city worldwide, or tap Plan a trip to compare visa requirements.
2. Choose dates, a budget and travellers. Starter trips include suggested stops that you can change or remove.
3. In Overview, choose Route to set a city and arrival method for a date range, collect links in Ideas, and save trip notes. Japan by rail includes Tokyo, Kyoto and Osaka over six days. Add places to a day or put them in Saved for later. Tap a stop to change its day, time or duration. Check overlap warnings. Use the arrows to reorder. Optimize keeps the first stop and looks for shorter straight-line paths across the remaining stops.
4. The Map tab shows pins for all scheduled days, a selected day or the saved list. Long press to add a pin. Get directions in Maps opens an external route for two to five stops. Confirm actual transit times, ferries, opening hours and reservations separately.
5. In Budget, choose who paid and who participated. For foreign expenses enter the BDT exchange rate from the receipt. Each bill rounds to whole taka. The group total includes estimated visa fees when known. Settlement excludes unassigned costs and visa estimates.
6. Use Details for reservations, packing and visa documents. Use the share icon to export a text itinerary or choose Overview → PDF.
7. Account can upload private snapshots, list the latest 100, restore a separate copy or delete a snapshot. Local changes do not automatically sync.

## Requirements

The app supports Android 8 and newer. Build with JDK 21, Android platform 36 and Build Tools 35.0.0. Follow [Supabase setup](docs/supabase.md) before distributing an APK. When the public client settings are absent, test builds offer a device profile protected by Android screen lock or manual configuration through Connect cloud account. The device profile is separate from cloud accounts and cannot upload trips directly. After signing in, use Account → Move device trips and confirm your screen lock to transfer them to your profile.

```sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest
./gradlew lintRelease assembleRelease bundleRelease
```

The first build downloads dependencies and Robolectric SDKs. The Compose tests mount the planner with isolated storage. See [release checks](docs/release.md) for separate authentication, upgrade and network checks.

## Coverage

Starter guides cover Krabi, Kathmandu, Kuala Lumpur, Malé, Tokyo, Kyoto, Osaka, Paris, Istanbul and Singapore. The official visa source notes cover Malaysia, Maldives, Nepal, Singapore and Thailand for an ordinary Bangladeshi passport. They are dated snapshots. Always verify current rules with the relevant authority. See [adding a country](docs/adding-a-country.md).

Use Explore nearby from Explore, Itinerary or Map. Choose a city or stop and a category. The public [Overpass API](https://overpass-api.de/) returns a sample of up to 100 mapped features. Chhuti shows up to 25 in range sorted by direct distance. Coverage and recorded hours vary. Activities are venues, with no ticket inventory or event listings. Arrange provider capacity before scaling.

Geocoding uses Photon by komoot. Map data and tiles are from [OpenStreetMap contributors](https://www.openstreetmap.org/copyright). Public endpoints are suitable for light development traffic. Review [Photon hosting](https://github.com/komoot/photon) and the [tile policy](https://operations.osmfoundation.org/policies/tiles/) before scaling. Guide covers include generated destination imagery for illustration.

[Privacy](docs/privacy.md) · [Font license](docs/fonts-OFL.txt) · [MIT license](LICENSE)

## Travel tools in 3.2

Open Overview → Travel tools for a seven-day forecast, local time, reference exchange rates, manual conversion, transit options, meeting point sharing and local help searches. Stop and reservation calendar buttons prepare all-day drafts for review. Use Android Calendar to set precise times and reminders. Stop journals are excluded from itinerary exports.

Open Photos, reviews & tickets on a nearby result or itinerary stop. Wikimedia Commons provides photos of the surrounding area, with attribution and licensing links. Google Maps and GetYourGuide open externally. Booking and payment happen with the provider. A separate Supabase Edge Function can fetch a possible Google Places match for signed-in accounts. See [provider setup](docs/supabase.md).

For optional network integration tests run `CHHUTI_ONLINE_TESTS=1 ./gradlew testDebugUnitTest`. These checks send public example coordinates to providers. Public endpoints have usage limits. Review the Open-Meteo commercial plan and ExchangeRate-API terms before a commercial launch. Weather is a rolling forecast and exchange rates are indicative.
