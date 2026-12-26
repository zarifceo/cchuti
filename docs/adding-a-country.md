# Adding a country or a guide

Chhuti keeps two kinds of content, one JSON file per country in each folder. The Android build copies both folders into the app.

| Folder | What it holds | Who relies on it |
|---|---|---|
| `countries/` | Entry rules for an ordinary Bangladeshi passport, from official pages | Visa comparison, deadlines, budgets, checklists |
| `destinations/` | Guides, places, practical facts and Bangladeshi mission contacts | Explore, starter itineraries, covers, offline facts |

A guide never implies that entry rules were reviewed. A country can have a guide without a visa file, and the app then says that no visa guide exists.

Three more places belong to a country:

- `countries/bn/<id>.json` holds the Bengali words for a visa file. It repeats no facts, so a fee or a date can never differ between the languages.
- `docs/evidence/<id>.md` says which official sentence supports each rule, and what was looked for and not found. Files under `docs/evidence/held/` belong to rules that are **not** good enough to ship. Oman and Cambodia are held there.
- `data/` holds measured figures for the planner: usual weather, price levels and the UK government's travel advice. `node tools/update-data.mjs climate|prices|advice` refreshes them. Never type one in by hand.

## Visa files

Wrong visa information can ruin a trip. Use official pages only: the destination’s immigration authority or foreign ministry, its embassy or high commission for Bangladesh, or the application centre that the embassy itself names. Search results, blogs, agencies and AI answers can help you find a page. They are never a source. If an official page does not say something, put that gap in `unconfirmed`.

Name the file after its id: `countries/sri-lanka.json`. Ids never change after release, because saved trips store them.

```json
{
  "id": "sri-lanka",
  "iso": "LK",
  "name": "Sri Lanka",
  "nameBn": "শ্রীলঙ্কা",
  "hub": "Colombo",
  "tripIdea": "One sentence a family might recognise.",
  "passport": "Ordinary Bangladeshi passport",
  "checkedOn": "2026-12-26",
  "visa": {
    "kind": "eta",
    "status": "open",
    "statusNote": "",
    "headline": "Short status line",
    "summary": "What an ordinary Bangladeshi passport needs, in plain language.",
    "stayDays": 30,
    "stayNote": "What the official page says about length of stay.",
    "stayConfirmed": true,
    "fee": {
      "label": "Tourist ETA",
      "amount": 20,
      "currency": "USD",
      "perPerson": true,
      "confirmed": true,
      "note": "Where the fee was published, and what it excludes."
    },
    "extraFees": [
      { "label": "Application centre service charge", "amount": 1500, "currency": "BDT", "confirmed": true, "note": "" }
    ],
    "processing": {
      "workingDaysMin": 1,
      "workingDaysMax": 3,
      "weekend": "sat_sun",
      "confirmed": true,
      "note": "The official processing sentence, including what it excludes."
    },
    "applyLeadCalendarDays": 14,
    "applyLeadNote": "Any official advice to apply a set number of days before travel.",
    "applyEarliestCalendarDays": 90,
    "applyUrl": "https://example.gov/apply",
    "applyHow": "Where a person in Bangladesh actually submits the application.",
    "passportMonths": 6
  },
  "arrival": [
    { "name": "Arrival card", "url": "https://example.gov/card", "openDays": 3, "confirmed": true, "note": "Free. Submit within three days before arrival." }
  ],
  "documents": [
    { "id": "passport", "text": "Passport rule from the official page.", "confirmed": true }
  ],
  "unconfirmed": [
    "Anything you looked for and could not confirm."
  ],
  "sources": [
    { "title": "Name of the official page", "url": "https://example.gov/page", "checkedOn": "2026-12-26" }
  ]
}
```

### Field notes

- `visa.kind` is one of:
  - `visa_free` — no visa and no advance authorisation.
  - `on_arrival` — issued at the border.
  - `eta` — an electronic authorisation needed before travel.
  - `evisa` — a visa applied for online and issued before travel.
  - `embassy` — a visa through a mission or its application centre.
  - `required_before_travel` — a visa is needed and the channel is mixed or unclear.
- `visa.status` is `open`, `limited` or `suspended`. Use `limited` when ordinary tourists can only apply in some cases, and `suspended` when an official page says tourist applications are not accepted. Explain it in `statusNote` with the date and issuer. The app never recommends a suspended destination.
- `stayDays` may be `null` when no official page gives a number. Set `stayConfirmed` to `false` in that case.
- `fee.currency` is the currency the authority publishes. If the mission publishes a taka amount, prefer `BDT`. If it publishes only an approximation, keep the original currency and add `approxBdtPerPerson`. Do not convert it yourself. The app converts with a rate the traveller can see and change.
- `fee.amount` is `null` when no official page publishes a fee. Set `confirmed` to `false` too. The app then says so. It never shows an unknown fee as free.
- `fee.childAmount` is the fee for a child under 12, if it differs.
- `entries` is how many arrivals one visa covers. Leave it out for one. The app adds another fee when a route enters the country more often.
- `fee.laterFeeBdt` is only for Nepal’s free first visa of the year.
- `extraFees` lists unavoidable charges beside the visa fee, such as an application centre’s service charge.
- `processing.weekend` is `fri_sat`, `sat_sun`, `sun` or `none`: the days the office that processes the visa is closed.
- `applyLeadCalendarDays` is the official “apply at least N days before travel” figure. The app uses the earlier of this date and the processing-time date. Visa-free and on-arrival entries get no deadline.
- `applyEarliestCalendarDays` is optional. Use it when the authority says not to apply more than N days before arrival.
- `passportMonths` is the passport validity required from the arrival date. Leave it out if no official page gives it. If the rule counts from the day of leaving, add `passportFromDeparture: true`.
- `arrival` lists forms every visitor completes around arrival. `openDays` is how many days before arrival the form opens.
- Every source needs the URL and the date you opened it. `checkedOn` is the date you last read the official pages, not the date you edited a sentence.

## Destination files

Name the file after the country id: `destinations/thailand.json`. Use the same id as the visa file when one exists.

```json
{
  "id": "thailand",
  "iso": "TH",
  "name": "Thailand",
  "nameBn": "থাইল্যান্ড",
  "facts": {
    "currency": "THB",
    "callingCode": "+66",
    "plugs": "A, B, C, O",
    "volts": "230 V",
    "drivesOn": "left",
    "emergency": [ { "label": "Police", "number": "191" } ],
    "mission": {
      "name": "Embassy of Bangladesh, Bangkok",
      "address": "As published by the mission",
      "phone": "+66 …",
      "url": "https://…"
    },
    "sources": [ { "title": "…", "url": "https://…", "checkedOn": "2026-12-26" } ]
  },
  "guides": [
    {
      "id": "krabi",
      "name": "Krabi",
      "nameBn": "ক্রাবি",
      "lat": 8.063,
      "lon": 98.916,
      "zone": "Asia/Bangkok",
      "airport": "KBV",
      "themes": ["beach", "nature"],
      "days": 3,
      "tagline": "Limestone cliffs & island hopping",
      "taglineBn": "…",
      "season": "November to March for drier beach days",
      "seasonBn": "…",
      "bestMonths": [11, 12, 1, 2, 3],
      "food": "southern crab curry and roti in Ao Nang.",
      "foodBn": "…",
      "halal": "What you know about halal food here, or leave it out.",
      "note": "Permits, seasonal closures or other rules a visitor must know, with the source in facts.sources.",
      "places": [
        {
          "id": "ao-nang-beach",
          "name": "Ao Nang Beach",
          "nameBn": "আও নাং সৈকত",
          "lat": 8.0316,
          "lon": 98.8225,
          "kind": "beach",
          "minutes": 120,
          "tip": "One useful, durable sentence.",
          "tipBn": "…",
          "osm": "way/123456"
        }
      ]
    }
  ],
  "routes": [
    {
      "id": "thailand-city-and-sea",
      "name": "City and sea",
      "nameBn": "শহর আর সাগর",
      "tagline": "Markets in Bangkok, then the limestone coast",
      "taglineBn": "…",
      "days": 6,
      "mode": "Flight",
      "guides": ["bangkok", "krabi"]
    }
  ]
}
```

### Guide notes

- `state` marks a guide that is closed or officially advised against, with the reason in `note`. It stays readable but is never suggested.
- `shut` lists dated closures, such as `[{ "from": "2027-04-08", "to": "2027-05-21" }]` for Makkah around Hajj. It needs a `note`. The planner skips the guide on those days, and a trip that touches them shows a warning.

- Guide and place ids are lowercase words joined by hyphens. Guide ids are unique across the whole app, and place ids are unique inside a guide. Never reuse or rename a released id.
- Order places as a sensible route. The starter itinerary uses that order, two or three stops a day.
- `themes` come from: `beach`, `nature`, `mountains`, `culture`, `city`, `food`, `shopping`, `family`, `faith`, `wildlife`, `adventure`, `romance`.
- `kind` comes from: `beach`, `island`, `viewpoint`, `park`, `nature`, `temple`, `mosque`, `church`, `museum`, `palace`, `fort`, `ruins`, `market`, `mall`, `street`, `square`, `tower`, `bridge`, `themepark`, `zoo`, `lake`, `waterfall`, `cafe`, `activity`, `landmark`.
- Take coordinates from OpenStreetMap and keep the object in `osm` (`node/…`, `way/…` or `relation/…`). `node tools/check-destinations.mjs --suggest <file>` finds candidates, and the same command without `--suggest` checks every place.
- `routes` are optional multi-city starters. `guides` lists guide ids in travel order, `mode` is how you travel between them (`Train`, `Flight`, `Car`, `Bus` or `Ferry`), and `days` is the total, with at least two days per guide.
- Do not write prices, opening hours or “open now” claims in tips. They go stale and nobody rechecks them.
- Covers are `destinations/covers/<guide or route id>.webp`, 760 pixels wide. A guide without one gets a drawn landscape. Record the author, license and source of every photo in `destinations/credits.json`. The app shows them under Profile → Sources.

## Pictures and food

`destinations/photos.json` holds one Wikimedia Commons photo for a guide (`"osaka"`), a place (`"osaka/osaka-castle"`) or a country (`"country:japan"`). The app loads them from Wikimedia in its standard sizes and shows author and licence.

```json
{ "osaka/osaka-castle": { "f": "File name.jpg", "a": "Author", "l": "CC BY-SA 4.0" } }
```

- `f` is the exact Commons file name without `File:`. `a` is the author as plain text. `l` is `CC BY…`, `CC BY-SA…`, `CC0` or `Public domain`. Nothing else is allowed, NC and ND included. `w` is written only when the original is at most 1280 pixels wide. 1000 is the minimum.
- Don't edit the file by hand. `NODE_USE_ENV_PROXY=1 node tools/photos.mjs --only=osaka --thumbs=/tmp/look` finds the photos of a new guide through OpenStreetMap, Wikidata and Commons and saves small copies. Without `--only` it does everything. Answers are cached in `PHOTOS_CACHE`, so a stopped run goes on where it was. It asks at most once a second and waits when Wikimedia says so.
- **Look at every picture.** Is it this place, and does it make someone want to go? No maps, flags, logos, close-ups of people or building sites. Write your decisions in `tools/photos-picks.json`, which always wins: `use` names a file, `item` names the Wikipedia article, Wikidata id or Commons category to take it from, `drop` leaves the place without a photo. A wrong picture is worse than none.

`destinations/food.json` holds six dishes or drinks for every country:

```json
{ "id": "ramen", "name": "Ramen", "nameBn": "রামেন", "local": "ラーメン", "text": "…", "textBn": "…", "halal": "ask" }
```

- `halal` is `usually` (nothing in the usual recipe is a problem, or the country's kitchens are halal), `ask` (meat of unknown slaughter, or often made with wine, lard or pork) or `no` (pork or alcohol belongs to it). When in doubt, write `ask` and say in the text what to ask about.
- The script adds `photo` in the same form as above. Name its article or category under `item` with the key `food:<country>/<dish>`.

## After editing

1. Run `node tools/content.mjs countries/*.json countries/bn/*.json destinations/*.json` and `./gradlew testDebugUnitTest`. They check ids, dates, sources, coordinates and required fields.
2. Open the country in the app and read “Could not confirm”. If that box is empty, you are claiming every listed rule was confirmed.
3. Update `checkedOn` only after you have re-read the sources. The app asks travellers to recheck rules older than 60 days.
