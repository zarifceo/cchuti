# Supabase setup

Chhuti needs one Supabase project for accounts, backups, shared trips, community, chat, shared photos and Astra. A release build must contain both client settings, so that travellers only ever see sign-in.

| Build variable | Value |
| --- | --- |
| `SUPABASE_URL` | The project's `https://….supabase.co` address |
| `SUPABASE_PUBLISHABLE_KEY` | The client key that starts with `sb_publishable_` |

Both are public and end up inside the APK. Never build with a database password, secret key or service role key.

## Database

Apply the files in `supabase/migrations/` in the order of their names, once each, with `supabase db push` from a linked checkout or the SQL editor.

| Migration | Adds |
| --- | --- |
| `202612250001_private_trips.sql` | Private backups with row-level security |
| `202612250002_delete_account.sql` | Account deletion |
| `202612250003_place_quota.sql` | Daily limit for Google listings |
| `202612260001_hardening.sql` | Narrower grants, limits on backups, stable error codes |
| `202612260002_shared_trips.sql` | Shared trips: members, roles, invitations, revisions and history |
| `202612260003_shared_trip_privacy.sql` | Deletion clears a person's words from other people's trips, history starts when you join, a limit on nested data |
| `202612270001_astra.sql` | Astra: limits, daily budget, off switch, usage ledger |
| `202612270002_community.sql` | Profiles, posts, comments, follows, saving, reports, blocking and the public bucket `community` |
| `202612270003_trip_chat_album.sql` | Chat and shared photos of a trip, with the private bucket `album` |

The last two put triggers on `storage.objects`. They hold the limits for uploads, so don't drop them.

Deploy the function that removes files nothing points to any more with `supabase functions deploy tidy --no-verify-jwt`. It takes no instructions, and the database allows it to run twice a minute at most. The app calls it after an account is deleted. A daily call from outside is a good addition.

Do not run them again over existing tables. Never run the files in `supabase/tests` on a live project, except `hosted-account.mjs` and `hosted-sharing.mjs`, which only use the public API with two disposable accounts.

Shared trips can only be read through row-level security and only be written through functions that check the caller's role. The functions answer errors as `PTxyz`, which PostgREST turns into HTTP status `xyz` with a stable code as the message. `Supabase.kt` maps those codes to texts.

Limits: 40 members a trip, 60 shared trips an owner, 10 open invitations a trip, 20 uses an invitation, 20 attempts to join an hour, 40 kept revisions. One author's edits within ten minutes count as one revision.

## Authentication settings

`supabase/config.jsonc` and `supabase/templates/` hold the settings the app expects. `supabase config push` applies them to a linked project, or copy them by hand:

- Email sign-in with confirmation on.
- The confirmation and recovery emails must contain `{{ .Token }}`. The app asks for the six digits and opens no link.
- **A custom SMTP sender.** Supabase's built-in sender only delivers to members of the project's organisation, so nobody else can create an account without one.
- Leaked-password protection, if the plan offers it.

## Try everything on your own computer

With Docker and the Supabase CLI:

```sh
supabase start
```

```sh
SUPABASE_PUBLISHABLE_KEY=$(supabase status -o json | jq -r .PUBLISHABLE_KEY) node --test supabase/tests/local-stack.test.mjs
```

This plays five phones against the real services: sign-up by emailed code, roles, invitations, conflicts, removal, handing over and deletion.

`LocalStackTest` runs the app's own sync code against the same stack. It is skipped unless both variables are set:

```sh
LOCAL_SUPABASE_URL=http://127.0.0.1:54321 LOCAL_SUPABASE_KEY=<publishable key> ./gradlew testDebugUnitTest --tests '*LocalStackTest*'
```

A **debug** build accepts `SUPABASE_URL=http://127.0.0.1:54321` (after `adb reverse tcp:54321 tcp:54321`) or `http://10.0.2.2:54321` on an emulator. A release build refuses anything but HTTPS. Emails of the local stack appear at <http://127.0.0.1:54324>.

`GroupTest` plays a whole journey on the app's own screens against that stack: an invitation, a conflicting edit made offline, a bill in baht that leaves one person out, a vote, the settlement and a removal. It uses the same two variables. Add `CHHUTI_SCREENS=1` to keep pictures in `app/build/screens`.

```sh
CHHUTI_SCREENS=1 LOCAL_SUPABASE_URL=http://127.0.0.1:54321 LOCAL_SUPABASE_KEY=<publishable key> ./gradlew testDebugUnitTest --tests '*GroupTest*'
```

## Check a hosted project

`supabase/tests/hosted-account.mjs` checks sign-in, refresh, backup isolation between two accounts and sign-out. `hosted-sharing.mjs` shares a trip between them and removes it again. The headers list the variables they need. By hand, on two phones: create accounts with real inboxes, recover a password, share a trip, edit it on both, switch one phone offline and back, make one person a viewer and then remove them, and delete one account.

## Google listings (optional, paid)

Off by default. To use them:

1. Enable Places API (New) in a Google Cloud project with billing, restrict a server key to that API, and set quotas and alerts. The limit of 20 requests a day for each account does not cap the total.
2. Store the key as the Edge Function secret `GOOGLE_PLACES_API_KEY` and run `supabase functions deploy place-details`. The function checks the caller with Supabase Auth and the daily limit before it asks Google.
3. Build with `CHHUTI_LISTINGS=true`.

`node --test supabase/tests/places.test.mjs` tests the function without Google.

## Astra, the AI guide (paid)

Apply `202612270001_astra.sql`, give the function a key, and deploy it with `supabase functions deploy astra`. Without a key every request answers `not_configured` and costs nothing. The key belongs to the server only. Put it in one of two places:

- As the Edge Function secret `ANTHROPIC_API_KEY`: `supabase secrets set ANTHROPIC_API_KEY=…`, or the dashboard. This one wins.
- In Vault, for when function secrets can't be saved: `select vault.create_secret('…', 'ANTHROPIC_API_KEY');` in the SQL editor. Only the service role can read it back, through `chhuti_astra_key()`. A changed key is picked up within five minutes.

One row holds the limits: 60 requests a person and UTC day, of which 12 plans and 25 with files, 8 a minute, and $3 a day for everybody together. A failed answer is given back to the person. When it did cost money that happens ten times a day (`give_backs`), so that nobody can empty the day's budget with questions made to fail.

```sql
update chhuti_private.astra_settings set enabled = false;          -- stop at once
update chhuti_private.astra_settings set daily_budget = 5000000;   -- $5 a day
select day, action, count(*), sum(cost) / 1e6 as dollars from chhuti_private.astra_usage group by 1, 2 order by 1 desc, 4 desc;
```

The ledger keeps who, when, which action, tokens and cost for 60 days, and never a question or an answer. Set a spending limit at the provider too.

`node --test supabase/tests/astra.test.mjs` runs the function's rules with a stand-in model. To try the function itself without a key, start `node supabase/tests/model.mjs 8790`, serve the function with `ANTHROPIC_BASE_URL` pointing at it and any text as `ANTHROPIC_API_KEY`, and set `ASTRA_URL`, `ASTRA_MODEL` and `SUPABASE_PUBLISHABLE_KEY` for the test.
