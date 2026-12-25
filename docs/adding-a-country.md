# Adding a country

Visa notes live in `countries/`, one JSON file per country. The Android build copies that folder into the app. Edit the file, rebuild, and the new notes ship with the next APK.

Wrong visa information can ruin a trip. Use official pages only: the destination’s immigration authority, or the embassy or high commission that handles Bangladeshi applications. If a page does not say something, put that gap in `unconfirmed` instead of filling it from a blog or a memory.

## File name

Use a short lowercase id, for example `countries/sri-lanka.json`. The `id` field inside the file must match.

## Required fields

```json
{
  "id": "sri-lanka",
  "name": "Sri Lanka",
  "nameBn": "শ্রীলঙ্কা",
  "hub": "Colombo",
  "tripIdea": "One sentence a family might recognise.",
  "passport": "Ordinary Bangladeshi passport",
  "checkedOn": "2026-12-25",
  "visa": {
    "kind": "required_before_travel",
    "headline": "Short status line",
    "summary": "What an ordinary Bangladeshi passport needs, in plain language.",
    "stayDays": 30,
    "stayNote": "What the official page says about length of stay.",
    "stayConfirmed": true,
    "fee": {
      "label": "Tourist visa",
      "amount": 20,
      "currency": "USD",
      "perPerson": true,
      "confirmed": true,
      "note": "Where the fee was published, and what it excludes."
    },
    "processing": {
      "workingDaysMin": 1,
      "workingDaysMax": 3,
      "weekend": "bangladesh",
      "confirmed": true,
      "note": "The official processing sentence, including what it excludes."
    },
    "applyLeadCalendarDays": 14,
    "applyLeadNote": "Any official advice to apply a set number of days before travel.",
    "applyUrl": "https://example.gov/apply",
    "applyHow": "Where a person in Bangladesh actually submits the application."
  },
  "documents": [
    { "id": "passport", "text": "Passport rule from the official page.", "confirmed": true }
  ],
  "unconfirmed": [
    "Anything you looked for and could not confirm."
  ],
  "sources": [
    {
      "title": "Name of the official page",
      "url": "https://example.gov/page",
      "checkedOn": "2026-12-25"
    }
  ]
}
```

## Field notes

- `visa.kind` is `required_before_travel`, `on_arrival`, or `visa_free`.
- `stayDays` may be `null` when the official page does not give a number. Set `stayConfirmed` to `false` in that case.
- `fee.currency` can be `BDT`, or another currency. If the mission publishes a taka approximation, put it in `approxBdtPerPerson`. Do not invent an exchange rate.
- `fee.laterFeeBdt` is only needed when a later visit costs a published taka fee, as with Nepal.
- `processing.weekend` is `bangladesh` (Friday and Saturday off), `malaysia` (Saturday and Sunday off), or `none`.
- `applyLeadCalendarDays` is the official “apply at least N days before travel” figure. Use `0` or omit a deadline for visa on arrival. For a visa that must be issued before travel, the app uses the earlier of this date and the processing-time date.
- Visa on arrival and visa-free entries do not get a latest apply date, even if an optional embassy route has a processing time. Put that optional timing in `applyLeadNote`.
- `applyEarliestCalendarDays` is optional. Use it when the authority says not to apply more than N days before arrival.
- Every source needs the URL and the date you opened it.
- `checkedOn` is the date you last read the official pages, not the date you edited a sentence.

## After editing

1. Run `./gradlew testDebugUnitTest`. The country-file test checks that every JSON file has sources, documents, and a check date.
2. Open the country in the app and read the “Could not confirm” box. If that box is empty, you are claiming every listed rule was confirmed.
3. Update `checkedOn` only after you have re-read the sources.
