# Chhuti privacy notice

Chhuti uses Supabase to sign you in. The configured project processes your email, authentication requests and session details. The app keeps a refresh token in encrypted app preferences using Android Keystore. It does not store your password. Session restoration after a cold start requires a connection.

Trip names, dates, people, plans, reservations, checklist items and costs are stored in private app storage, separately for each account and project. Android backup and device transfer are disabled for these files. Sign-out ends local access but keeps saved trips on the device.

Choosing Back up sends a complete copy of a trip to the configured Supabase project. Only your account can access these snapshots through the app. The project operator administers the database. Deleting a local trip does not remove its remote copies. Use Account to delete each cloud backup separately.

Worldwide search sends the query and, when available, nearby coordinates to Photon. Opening the map requests tiles from OpenStreetMap, revealing the visible region to that service. These providers receive standard network metadata including your IP address. Map tiles may be cached. The app does not request device GPS permission.

Opening a source or directions passes the link or route coordinates to the receiving app. Export creates a text file in the app cache containing trip details including traveller names, notes, reservations and costs. Review it before sharing. Do not enter passwords or payment information in trip notes. Clearing app storage removes local data. It does not remove exports shared elsewhere, the Supabase account or backups.

Chhuti contains no advertising or analytics SDK.
