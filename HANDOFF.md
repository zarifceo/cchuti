# Chhuti 2 engineering handoff

The current app requires Supabase authentication. It replaces the earlier guest-only design. Review [README](README.md), [Supabase setup](docs/supabase.md) and [release checks](docs/release.md).

## Code map

- Account.kt manages sign-in, session renewal, per-account storage and the device-confirmed legacy import. Supabase.kt implements HTTPS calls, session parsing and snapshot restore validation.
- Discover.kt and Guides.kt implement guide browsing, coordinate entry and explicit Photon searches. The eight illustrations are bundled WebP assets.
- Itinerary.kt and Planning.kt handle daily schedules, saved places, overlap detection, direct-distance optimization and expense settlement. RouteMap.kt renders osmdroid tiles, markers and polylines.
- Organizer.kt manages reservations, packing, visa documents and the budget summary. ChhutiRoot.kt contains navigation, the visa comparison, trip editing and expense entry. ExportTrip.kt renders shareable text.
- The local store remains JSON. Version 1 files stay untouched until device credential confirmation and successful import. Account sign-out leaves saved local data on the device.
- The migration is for private immutable snapshots. The SQL tests use a disposable database with a stand-in for auth.uid(). Only files under supabase/migrations belong in a hosted project.

## Limits to verify

The development cloud did not expose Supabase project values or a management connector. The hosted migration, real mail delivery, sign-in and backup round trips remain unverified. Network policy also blocked direct Photon and OpenStreetMap checks. Test on a connected phone before distribution. The emulator ran without hardware acceleration and experienced slow cold starts. Do not interpret local test fixtures as proof of hosted behavior.

Provider data is approximate. The route helper optimizes straight-line distances and preserves time slots. It cannot infer roads, ferry schedules, opening hours or transit times. Keep visa data in countries/*.json. The Thai embassy and Nepal Immigration sites need a fresh check before publication.
