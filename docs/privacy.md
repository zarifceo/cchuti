# Chhuti privacy notice

In builds without a configured project, you can unlock a separate local profile using your Android screen lock. Anyone able to unlock the phone can access it. Use Account → Lock planner when finished. Android handles device credentials. If you later sign in and choose Move device trips, Android asks for confirmation before transferring local trips into the signed-in profile. Nothing is uploaded until you choose Back up.

Chhuti uses Supabase to sign you in. The configured project processes your email, authentication requests and session details. The app keeps a refresh token in encrypted app preferences using Android Keystore. It does not store your password. Session restoration after a cold start requires a connection.

Trip names, dates, people, plans, reservations, checklist items and costs are stored in private app storage, separately for each account and project. Android backup and device transfer are disabled for these files. Sign-out ends local access but keeps saved trips on the device.

Choosing Back up sends a complete copy of a trip to the configured Supabase project. Only your account can access these snapshots through the app. The project operator administers the database. Deleting a local trip does not remove its remote copies. Use Account to delete each cloud backup separately. Delete account removes the authenticated account, its snapshots and its trips on this device. Copies on other devices and files shared with others may remain.

Worldwide search sends the query and, when available, nearby coordinates to Photon. Explore nearby sends the selected coordinates, search radius and category to the public Overpass API. The optional Google Maps fallback shares the selected coordinates and category with Google. Opening the map requests tiles from OpenStreetMap, revealing the visible region to that service. These providers receive standard network metadata including your IP address. Map tiles may be cached. The app does not request device GPS permission.

Opening a Booking.com search passes your destination and dates to that website. Opening a saved link, source or directions passes the link or route coordinates to the receiving app. Export creates a text file or PDF in the app cache containing trip details including traveller names, notes, reservations and costs. Review it before sharing. Do not enter passwords or payment information in trip notes. Clearing app storage removes local data. It does not remove exports shared elsewhere, the Supabase account or backups.

Chhuti contains no advertising or analytics SDK.
