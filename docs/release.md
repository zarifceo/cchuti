# Chhuti 3 release checks

## Build

Use JDK 21, Android SDK 36 and Build Tools 35.0.0. Complete [Supabase setup](supabase.md) first. A build with a project setup screen is for project-owner testing only.

```sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest lintRelease assembleRelease bundleRelease
```

## Planner checks

On a dedicated API 26+ device, use the debug and instrumentation APKs from the same build. The tests mount Compose with isolated test storage. They exercise planner behavior without creating a real account or sending messages.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class app.chhuti.OfflineTripTest,app.chhuti.PdfTest app.chhuti.test/androidx.test.runner.AndroidJUnitRunner
```

- Confirm the four-person Malaysia itinerary has seven days and two checked documents. Estimated visas, flights and hotel total ৳1,77,400 for the group.
- Start Japan by rail. Confirm six days and twelve stops. Change the last city, save trip notes and check the PDF in a reader. Enter JPY 15,000 at 0.82 BDT and check the ৳12,300 total. Exclude one participant and verify the transfers.
- Create the Krabi itinerary. Check all four stops. Edit Ao Nang Beach, save notes, add the essentials list and a reservation.
- On a connected physical device, search for an address outside a guide. Verify the map labels and attribution, drop a pin, reorder stops, check external directions, then verify saved plans with the network disabled while signed in.
- Test the previous APK upgrade with the same signing certificate. Sign in and choose Account → Import local trips. Android device credentials are required. Confirm new and existing trips survive force-stop and session refresh.
- Run the separate [account tests](supabase.md) against a configured staging project. Verify password recovery with a real email inbox.

## Publication

The publisher must sign the release bundle in `app/build/outputs/bundle/release/` with the upload key. The test APK uses a debug certificate. Different signing certificates prevent an in-place update. Do not uninstall a version containing the only copy of unsynced trips.

Before distribution, configure the production Supabase project, account deletion process, email sender and rate limits. Publish a reviewed privacy notice with operator contact details. Confirm provider capacity and attribution for maps and search. Recheck visa sources, particularly the Thailand and Nepal gaps. Complete Play Console data disclosures and store requirements.

## Store copy draft

**Chhuti — Trip Planner**

Build an itinerary, map each day and split travel costs in taka.

Start with a city guide or search for a place anywhere in the world. Move saved places into your itinerary, check time conflicts and find a shorter stop order. Keep reservations and packing lists together, track shared expenses and share a PDF.

A Chhuti account is required. Search, map tiles, sign-in and private backups use an internet connection. Visa notes cover five destinations for ordinary Bangladeshi passports. Always verify entry rules with the authorities.
