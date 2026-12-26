# Release checks

## Build

JDK 21, Android SDK 36 and Build Tools 35.0.0. Finish [Supabase setup](supabase.md) first. Without a project there is no sign-in, Astra, sharing or Community.

| Variable | Needed | Meaning |
|---|---|---|
| `SUPABASE_URL`, `SUPABASE_PUBLISHABLE_KEY` | Yes | The project, see [Supabase setup](supabase.md) |
| `CHHUTI_USER_AGENT` | Yes | How public map services recognise the app, with a way to reach the operator. FOSSGIS and Wikimedia ask for this. |
| `CHHUTI_KEYSTORE`, `CHHUTI_KEYSTORE_PASSWORD`, `CHHUTI_KEY_ALIAS`, `CHHUTI_KEY_PASSWORD` | To sign | The publisher's upload key. Without them the bundle is unsigned. |
| `CHHUTI_ROUTING_URL`, `CHHUTI_MAP_LIGHT`, `CHHUTI_MAP_DARK` | Before many people use it | Your own or a paid routing server and map styles |
| `CHHUTI_LISTINGS` | No | `true` switches on the paid Google listings |

```sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest lintRelease assembleRelease bundleRelease
```

Raise `versionCode` for every upload. Never build with a secret or service role key.

## Automatic checks

| Check | Covers |
|---|---|
| `./gradlew testDebugUnitTest` | Rules, money, merging, storage, upgrades from 1.0, 2.0 and 3.2, and whole journeys on the real screens in English and Bengali |
| The same with the local stack | `LocalStackTest` and `GroupTest`: accounts, two people, conflicts, see [Supabase setup](supabase.md) |
| `node tools/content.mjs …` | Every country and guide file |
| `node --test supabase/tests/…` | Backend rules |
| `CHHUTI_SCREENS=1 ./gradlew testDebugUnitTest --tests '*GalleryTest*'` | Pictures of the main screens in light, dark, Bengali and large text, in `app/build/screens` |
| `CHHUTI_ONLINE_TESTS=1 ./gradlew testDebugUnitTest --tests '*OnlineTest*'` | The public services still answer as expected |

`PdfTest` needs a device:

```sh
adb shell am instrument -w -e class app.chhuti.PdfTest app.chhuti.test/androidx.test.runner.AndroidJUnitRunner
```

## By hand, on a physical phone

1. Install the previous release, plan a trip, then install the new one over it. The person stays signed in and nothing in the trip changed. Never uninstall a phone's only copy of a trip.
2. Create an account with a real inbox, recover the password, sign out and in.
3. On two phones: share, edit both, take one offline and back, make somebody a viewer, remove them.
4. Open the app in flight mode, more than an hour after the last use.
5. Drag the map, follow the route, open directions, share the PDF, add a booking to the calendar, wait for a reminder.
6. Ask Astra for a plan, by typing and by voice, in Bengali and English. Photograph a menu and a receipt. Give it a ticket as PDF.
7. In Book, open every seller for a real trip and compare route, dates and people with what the app shows. Google Flights, GoZayaan, ShareTrip, NOVOAIR and Booking.com first.
8. Publish a trip and a photo, read it on the other phone, comment, report, block. Write in the trip's chat and add photos to the album.
9. Start without an account, plan a trip, then sign in and move it.
10. Look at dark and true black on an AMOLED screen, scroll fast through Discover and Community.
11. Walk through once with TalkBack and once in Bengali.

## Publication

- Sign with the publisher's upload key. Installed copies only update if the signing lineage stays the same.
- Put the operator's name, address and contact email into [privacy](privacy.md), have it reviewed and publish it, together with a page on how to delete an account.
- Agree capacity with the providers of map tiles, routing and search. The public servers are fine for testing, not for many users.
- Read the official pages behind each country again. The app itself warns when a rule is older than 60 days.
- Declare content made by users and the use of AI, name who handles reports, and fill in Play's data safety form from the table in [privacy](privacy.md). Test internally first, then roll out in stages.

## Store copy draft

**Chhuti: Trip Planner**

Where can our group go?

Tell Chhuti who is travelling, when and with how much. It compares entry rules for Bangladeshi passports, application deadlines, usual weather and money per day, and shows where the official source is.

Then plan together. Everyone sees the same days and the same map, votes on places and splits bills in any currency, down to the last taka. It works offline and catches up later.

Ask Astra, the guide in the app, for a plan by day, a menu in your language or a check of your whole trip. See what still has to be booked and open the seller with your dates filled in. Afterwards, share your trip with other travellers from Bangladesh.

In Bengali and English. You can start without an account. Always check entry rules with the authorities before you pay for anything.
