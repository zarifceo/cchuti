# Chhuti privacy notice

> **Before publishing:** the operator must add their name, postal address and contact email here, and a lawyer should review the text. The app shows the same facts in shorter form under Profile → Privacy, in English and Bengali.

## In short

Trips live on the phone. They leave it only when you share a trip, back it up or export it. There is no advertising, analytics or tracking code in the app, and it never asks for your location.

## Your account

Supabase, the company that hosts Chhuti's accounts, stores your email address and a protected form of your password. The app keeps a sign-in key on the phone, encrypted with Android Keystore. It never stores your password. You stay signed in without a connection, and your trips open offline.

## On the phone

Plans, costs, notes, reservations, document checklists and your journal are kept in private app storage, in a separate file for each account. Android's own backup and device transfer are switched off for these files. Signing out closes them but does not delete them. A deleted trip can be recovered on the phone for 30 days.

## Shared trips

Sharing is off until you choose it for a trip. It then places these on the server, where everyone you invite can read them: the trip's plan, notes, reservations, costs, packing list, polls and comments, and the name you chose for yourself. For each traveller it includes the name, the passport country, whether they are a child, and the answer about a first visit to Nepal this year. Members do not see your email address.

These stay on your phone: your journal, your star ratings and your visa document checklist.

The server keeps up to 40 earlier versions of a shared trip so that mistakes can be undone. Members can open the versions saved since they joined, the owner all of them. When you leave a trip or are removed, the server stops serving it to you, though copies already on a phone remain there. An invitation is a code that expires after at most 30 days, and its owner can withdraw it.

## Backups

A backup is a full copy of a trip, including your journal. Only your account can open it through the app. The people who operate the database could technically read shared trips and backups, so do not write passport numbers, passwords or card details in notes.

## Outside services

Features ask these services for what they need and send nothing about your trip beyond what is listed. Each of them sees your internet address, as any website does.

| Service | When | What it receives |
| --- | --- | --- |
| Photon (komoot) | You search for a place | The words, and the area you are planning in |
| OpenFreeMap | You open a map | The region on screen |
| FOSSGIS routing (OSRM) | You open a day with several stops, or ask for the best order | Coordinates of the stops |
| Open-Meteo | Weather for a trip in the next 16 days, or the weather tool | Coordinates of the city |
| ExchangeRate-API | When the app opens, at most every six hours | Nothing about you. The same table is fetched for everyone |
| Overpass (OpenStreetMap) | You explore nearby places or look for help | Coordinates, radius and category |
| Wikimedia Commons | You load photos of an area | Coordinates |
| Google Places, through our server | Only in builds where the operator switched it on, and you load a listing | The place's name and coordinates. A daily count per account is kept |

Google Maps, Google Flights, Google Translate, Booking.com, GetYourGuide and official pages open in your browser or their own app, with the place, dates or words in the link. Flight links also carry the airports and the size of your group, hotel links the number of adults and children. A calendar entry goes to the calendar app you choose.

## Exports and reminders

An export is a text or PDF file that you send yourself. It contains names, notes, reservations and costs, but not your journal. Reminders are worked out on the phone. For shared trips the app also asks the server from time to time whether something changed.

## Deleting

- **A backup:** Profile → Backups. It is removed from the server.
- **A shared trip:** its owner can stop sharing, which removes the trip, its history, members and invitations from the server.
- **Your account:** Profile → Delete account. This removes the account, its backups, the shared trips you own and your membership of other trips, and the trips of that account on this phone. In trips that belong to others it takes out your comments, your votes and the link between you and a traveller, also from their earlier versions. Comments in a trip you left before can remain.

Copies on other people's phones, and files you sent, remain with them.
