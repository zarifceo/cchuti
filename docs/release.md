# Chhuti Android release

## Build and verify

Use JDK 21, Android SDK 36 and Build Tools 35.0.0. Run from the repository root.

```sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest lintRelease assembleRelease bundleRelease
```

Use a dedicated API 26+ test phone or emulator with Wi-Fi and mobile data disabled. The UI test creates a sample trip and opens the Android chooser. It does not send anything.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class app.chhuti.OfflineTripTest app.chhuti.test/androidx.test.runner.AndroidJUnitRunner
adb shell am force-stop app.chhuti
adb shell am start -n app.chhuti/.MainActivity
```

Open Kuala Lumpur week. Verify four travellers, two checked documents, seven titled days with notes, flights and hotel, and ৳1,77,400 including estimated visas. Confirm that sharing offers the text file and cancelling leaves the plan unchanged.

## Distribution

The release bundle is at `app/build/outputs/bundle/release/app-release.aab`. Sign with the publisher’s upload key before submitting to Play. Keep the key outside version control. Test builds signed with an Android debug key are for evaluation only. A different signing certificate prevents an in-place update. Share any trips you need to keep before uninstalling, since uninstalling clears local data and text exports cannot be imported.

Before publication, recheck the official sources flagged in the country files, especially Thailand fees and Nepal arrival terms. Publish the privacy notice at a public URL and complete Play Console disclosures, content rating and audience settings.

## Store listing draft

**Chhuti**

Plan a family trip from Bangladesh with offline visa notes and a shared budget.

Compare Malaysia, Maldives, Nepal, Singapore and Thailand for an ordinary Bangladeshi passport. Check the suggested application date, read official source notes, and mark documents as you gather them. Add a plan for each day and track the whole family’s costs in taka. Share a text itinerary through an app you choose.

Planning works offline without an account. Official websites require a connection. Visa rules and fees can change. Always confirm with the relevant authority before paying or travelling.
