# Booking links

Chhuti sells nothing. It lists what a trip still has to book and opens a seller's page, filled in as far as that seller allows. There are no live fares, room prices or free seats in the app: those need partner accounts and keys that we don't have.

- `Booking.kt`: needs of a trip, partners, links, matching with reservations.
- `StayFinder.kt`: hotels recorded on OpenStreetMap near a stay.
- `values/book.xml`, `values-bn/book.xml`: partner notes and labels.
- `BookingTest.kt`: the exact links and rules.

## How links were checked

Checked on 26 December 2026 with a plain HTTP client that says it is automated. No bot protection was bypassed.

- **Checked**: the filled-in page was seen, or the partner's own documents, plugin or website code build the same link.
- **Reported**: others describe the link, but the partner refused our requests.
- **Page**: opens the partner's page and fills in nothing.

`Offer.carries` lists only what a link is known to fill in, and `Offer.proof` says how sure that is. No link was followed through to a payment. "Built from their code" means we read the format and didn't see results load.

| Partner | For | Fills in | Status | Evidence |
|---|---|---|---|---|
| KAYAK | Flights, cars | Route or airport, dates, people | Checked | Page title and page state showed the route, dates, adults and ages. Children need ages. |
| GoZayaan | Flights; hotel page | Route, dates, people | Checked | Built from their code. The page opened, results not seen. Missing ages would silently become 4, so children are left out until all ages are known. |
| ShareTrip | Flights; hotel and holiday pages | Route, dates, people | Checked | Built from their code, results not seen. Hotels need internal ids. |
| NOVOAIR | Domestic flights | Route, dates, people | Checked | Same form as the links on their own site. Our request lost the values on a redirect. Only Dhaka to and from CGP, CXB, SPD and ZYL. |
| Google Flights | Flights | Route, dates, people | Reported | Text search in `q`. Google repeated the query but served us a verification page. |
| Trip.com | Flights | Route | Checked | Pattern in their `llms.txt`. One-word cities only; no dates. The page itself was a bot check. |
| Skyscanner | Flights | Nothing | Page | A dated path (`/transport/flights/dac/bkk/270310/`) is described by others. We got a captcha. |
| US-Bangla, Biman, Air Astra | Flights | Nothing | Page | No public format found. Biman refused our request. |
| Booking.com | Stays; taxi and car pages | Place, dates, adults | Checked | Their WordPress plugin (`ss`, `checkin`, `checkout`) and API documents (`group_adults`, `no_rooms`). Children and ages are sent but only others describe them, so they are not claimed. The page itself was a bot check. |
| Airbnb | Stays | Place, dates, people | Checked | Title and page state. |
| Agoda | Stays | Place | Checked | City pages opened one by one. Cities whose page was missing or empty get the front page. Dates in the link are ignored. |
| Hostelworld | Stays | Place | Checked | City pages opened one by one. Their Bali address leads to Paris, so Bali gets the front page. |
| HalalBooking | Stays | Nothing | Page | Their search path answered 404. |
| Shohoz | Bus | Route, date | Checked | Their code and indexed result pages. Only for Dhaka, Cox's Bazar, Sylhet, Bandarban and Kuakata, whose spelling was seen there. |
| Bangladesh Railway | Train | Nothing | Page | Needs an account and exact station names. |
| 12Go | Train, bus, ferry | Route | Checked | Indexed route pages. The site gave us an empty answer. Not every pair of listed cities was seen. Only countries where it says its coverage is deepest. |
| Rome2Rio | Every way there | Route | Checked | Pattern in their `llms.txt`; four pages seen. |
| redBus | Bus | Nothing | Page | Refused our request. |
| Welcome Pickups | Transfer | City | Checked | City pages opened one by one. |
| Uber | Rides in Bangladesh | Destination | Checked | Uber's developer documents. |
| Pathao, OBHAI | Rides in Bangladesh | Nothing | Page | No public link format found. |
| Klook | Activities, transfer, rail, cars, eSIM in Asia | Country, for activities and rail | Checked | Pages listed in their `llms.txt`. Search links were refused. |
| GetYourGuide | Activities | Place | Checked | The form in their WordPress plugin. |
| Tiqets | Activities | Place | Checked | Search forwards to the city's page. For cities it doesn't cover (Kandy, Baku, Makkah) it stays on an unnamed search page. |
| Viator | Activities | Nothing | Page | Refused our request. |
| Airalo, Holafly | eSIM | Country | Checked | Addresses from their sitemaps. |
| Bimafy, Green Delta | Insurance | Nothing | Page | Pages opened. Whether an embassy accepts a policy is for the embassy to say. |

## What a trip needs

`Trip.needs(atlas, home, rules)` walks through the stays: the way out, airport transfer, nights in each city, every leg, the way home, an eSIM per foreign country, and insurance.

- Insurance is listed when the reviewed country file has an `insurance` document or the country is in Schengen. It is `required` only when that entry is confirmed, or for Schengen.
- `bookBy` is our rule of thumb (flights 42 days, stays 30, insurance for Schengen 45). It is not a seller's or embassy's deadline.
- Two different airports give two single tickets, not a return.
- Airports come from the guides, then from a short list in `Booking.kt` taken from OurAirports (public domain). The nearest of both counts, so Cumilla gets Dhaka. Without an airport within 200 km in the same country, the app doesn't guess.
- An existing reservation counts by kind and date. One made with `Trip.book` counts by its id, `need:<id>@<date>`, until the trip's dates move. Noted again while it still fits, it keeps that id and its bill; noted for a new date, it is a new reservation with a bill of its own.
- `ToBook.open(day)` says whether something can still be booked: a flight out that has left is over even when its way back is to come.
- Words about insurance, the country and `required` always come from the same country's rules.

Children have no age in a trip, so the screen must ask and pass `childAges`. Without ages for everyone, flight sites that need them only get the adults, and `Carry.CHILDREN` is missing.

## Hotels from the map

`hotelsNear` asks Overpass for places to stay within 1.5, 3 or 6 km. Stars, website, phone, halal and step-free are what somebody recorded; a missing tag means unknown. Show "© OpenStreetMap contributors". The hotel's name is only sent to Booking.com when the traveller opens that link.

## Adding affiliate ids later

Join the programme, then pass the ids to `Bookings`:

```kotlin
Bookings(mapOf("booking" to "1234567", "agoda" to "1234567", "getyourguide" to "ABC123", "viator" to "P00012345,42383"))
```

| Partner | Added to the link | Source |
|---|---|---|
| Booking.com | `aid` | Their plugin and API documents |
| Agoda | `cid` | Their partner FAQ |
| GetYourGuide | `partner_id` | Their plugin |
| Viator | `pid`, `mcid`, `medium=link` | Their partner resource centre |

These ids are public, not secrets. Any other partner in the map is ignored: Trip.com, KAYAK, 12Go, Klook, Airalo, Holafly, Hostelworld, Welcome Pickups and Skyscanner want links made in their own dashboards. Once an id is in use, show `book_paid_links` next to the links, and test each link in the partner's dashboard.

## Checking again

Sites change. Before a release, open one link per partner on a phone and compare the route, dates and people. Start with Google Flights, GoZayaan, ShareTrip, NOVOAIR and Booking.com, because we could not see their results.
