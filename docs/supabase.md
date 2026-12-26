# Supabase setup for Chhuti 3

## Project owner

1. Enable email and password under Authentication. Keep email confirmation enabled. Set a valid confirmation landing page as the Site URL. After confirmation, users return to the app and sign in.
2. In Authentication email templates, include the one-time token in the Reset password message. The Android recovery screen asks the user to paste this code.

   ```html
   <p>Enter this code in Chhuti to reset your password.</p>
   <strong>{{ .Token }}</strong>
   ```

3. Apply [private trips](../supabase/migrations/202612250001_private_trips.sql) followed by [account deletion](../supabase/migrations/202612250002_delete_account.sql) once each using Supabase SQL Editor or the project's migration pipeline. Do not run the files under supabase/tests on a live instance. They are for isolated PostgreSQL only. A client key cannot install database tables.
4. Configure the following public client settings in the build environment, then rebuild. The APK embeds these values. Never use a database password, service role or secret key.

| Variable | Value |
| --- | --- |
| SUPABASE_URL | HTTPS project URL ending in .supabase.co |
| SUPABASE_PUBLISHABLE_KEY | The client key beginning with sb_publishable_ |

A test APK built without settings asks for both values under Connect cloud account. The project owner can enter them directly on a test phone. Use Change project on the login screen to correct an entry. Production builds should include both settings so travellers only see sign-in.

## Verify the deployed project

- Confirm that signup, email confirmation, sign-in, recovery and sign-out work on a connected device. Verify the app prompts for login again after sign-out.
- As user A, create a trip and choose Account → Back up. Load backups and restore one copy. Edit the copy and verify the original is unchanged.
- Sign in as user B on the same device. Verify that neither the local trips nor the cloud backups from A appear. Switch back to A and delete the test snapshot.
- With a disposable test user, choose Account → Delete account, check cancellation, then confirm deletion. Verify the user and snapshots disappear while the second account is unaffected. Verify mail delivery, rate limits, production sender configuration, account deletion and retention policies before public distribution.

## Data model

The client uploads only the trip JSON. PostgreSQL derives ownership from auth.uid() and enforces it using row-level security. Owners can insert, list and delete their own snapshots. Rows are immutable, with a one MiB payload limit. Removing the auth user deletes their snapshots. This version uses manual snapshots. There is no live co-editing, conflict merging or unattended background upload.

## Place listings

1. Also apply [the daily quota migration](../supabase/migrations/202612250003_place_quota.sql) once. It creates a private counter for authenticated users with a maximum of 20 attempts per UTC day. Deleting a user removes their counter.
2. For Google listings, enable Places API (New) on a billing-enabled Google Cloud project. Restrict a dedicated server key to that API. Configure provider quotas and alerts before exposing the endpoint. Text Search with reviews and the optional photo request can incur separate charges. The per-user cap does not limit total project spend.
3. Set GOOGLE_PLACES_API_KEY as a Supabase Edge Function secret. Keep it out of Android build settings. Deploy the place-details directory using the Supabase CLI from the linked repository with `supabase functions deploy place-details`. The function verifies the bearer token with Supabase Auth and checks the database quota before making any Google request. For a project using asymmetric signing keys, configure gateway verification for that key type. Keep the function's Auth check in place.
4. In a signed-in staging profile open a stop, choose Photos, reviews & tickets and load a listing. Verify the address, Google attribution, author links and unavailable-listing handling. An area match up to 300 metres away can be a different business.
5. Review provider terms, required attribution, privacy policy and regional availability before release. Wikimedia area images, OpenStreetMap discovery and external booking links work independently of this function.

Run `node --test supabase/tests/places.test.mjs` for the local provider tests. Files in supabase/tests are only for local testing.
