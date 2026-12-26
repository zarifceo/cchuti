# Chhuti 3 engineering handoff

Configured builds require Supabase authentication. Only unconfigured test builds offer an isolated device profile authenticated with Android credentials. Review [README](README.md), [Supabase setup](docs/supabase.md) and [release checks](docs/release.md).

## Code map

- Account.kt manages sign-in, session renewal, per-account storage and the device-confirmed legacy import. Supabase.kt implements HTTPS calls, session parsing and snapshot restore validation.
- Discover.kt and Guides.kt implement guide browsing, coordinate entry and explicit Photon searches. Covers are bundled WebP images. Overview.kt handles city ranges, notes, ideas and hotel searches.
- Itinerary.kt and Planning.kt handle daily schedules, saved places, overlap detection, direct-distance optimization and expense settlement. RouteMap.kt renders osmdroid tiles, markers and polylines.
- Organizer.kt manages reservations, packing, visa documents and the budget summary. ChhutiRoot.kt contains navigation, the visa comparison, trip editing and expense entry. ExportTrip.kt renders shareable text and PDF.
- The local store remains JSON. Version 1 files stay untouched until device credential confirmation and successful import. Account sign-out leaves saved local data on the device.
- The migrations add private immutable snapshots and authenticated account deletion. The SQL tests use a disposable database with a stand-in for auth.uid(). Use supabase/migrations for SQL and supabase/functions for the optional commercial listings service.

## Limits to verify

The build environment exposed Supabase public client settings. Auth health and email settings responded. The backup table returned PGRST205. Hosted migrations, Edge Function deployment, real mail delivery, sign-in and backup round trips remain unverified. Photon, Overpass, weather and exchange rates have opt-in live tests. Test on a connected phone before distribution. The emulator ran without hardware acceleration and experienced slow cold starts. Do not interpret local test fixtures as proof of hosted behavior.

Provider data is approximate. The route helper optimizes straight-line distances and preserves time slots. It cannot infer roads, ferry schedules, opening hours or transit times. Keep visa data in countries/*.json. The Thai embassy and Nepal Immigration sites need a fresh check before publication.
