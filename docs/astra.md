# Astra, the AI guide

Astra answers through one Edge Function, `astra`, with the model `claude-haiku-5-5`. The phone never talks to the model itself and never holds a key. Setting it up is described in [supabase.md](supabase.md#astra-the-ai-guide-paid).

## What each action costs and takes

Measured on the hosted project on 26 December 2026, with 46 realistic questions in English and Bengali that all got an answer. Times are what the phone waits, with the middle one of all answers first. Costs are the model's list prices ($0.10 per million tokens in, $0.50 out).

| Action | What it does | Middle wait | Longest | Average cost | Highest cost |
| --- | --- | --- | --- | --- | --- |
| `plan` | Plans every day of a trip | 17 s | 26 s (15 days) | $0.0045 | $0.0087 |
| `check` | Looks over a trip and offers repairs | 18 s | 20 s | $0.0025 | $0.0040 |
| `read` | Reads a menu, sign or message | 10 s | 16 s | $0.0013 | $0.0021 |
| `match` | Picks from the planner's results | 4 and 14 s, only two asked | 14 s | $0.0010 | $0.0015 |
| `import` | Reads confirmations | 7 s | 8 s | $0.0007 | $0.0008 |
| `recap` | Writes the story of a trip | 3 and 11 s, only two asked | 11 s | $0.0007 | $0.0009 |
| `place` | Tells about one place | 8 s | 10 s | $0.0006 | $0.0010 |
| `guide` | Answers a request with changes | 6 s | 8 s | $0.0006 | $0.0009 |
| `receipt` | Reads a receipt | 7 s | 8 s | $0.0006 | $0.0008 |
| `phrases` | Phrases for a country | 7 s | 8 s | $0.0005 | $0.0009 |

These are single afternoons, not guarantees. In an earlier round one `check` in Bengali took 35 seconds. The function gives up after 100 seconds, the phone after 120. `review`, for community posts, has only been run against a stand-in model, so it has no measured cost yet.

A person who used up the whole day's share with the dearest actions, 12 plans and 48 checks, would cost about $0.17. The budget of $3 a day is enough for roughly 650 plans.

## Limits

They stand in one row, `chhuti_private.astra_settings`:

| Column | Default | Meaning |
| --- | --- | --- |
| `actions` | 60 | Requests a person and UTC day |
| `plans` | 12 | Of these, plans |
| `scans` | 25 | Of these, requests with files |
| `reviews` | 60 | Reviews of a person's own posts, counted apart |
| `per_minute` | 8 | Requests a person and minute |
| `give_backs` | 10 | Failed answers that cost money and are still given back, a person and day |
| `daily_budget` | 3000000 | Millionths of a dollar for everybody together in one UTC day |
| `enabled` | true | The switch |

The most a request can cost is set aside before the model is asked, so the budget can't be overrun by many requests at once. A failed answer doesn't count against the person. A refusal does.

## Switching it off

```sql
update chhuti_private.astra_settings set enabled = false;
```

This works from the next request on, for everybody and every action, including reviews. The app gets `switched_off`, and everything else keeps working. `true` switches it on again.

## What is sent

The function passes these on to the model's provider, Anthropic, and only when somebody uses that action:

- **Plan, guide, check:** dates, cities, the titles of days, the number of adults and children, the budget, what the person wrote into the wish or the request, and places with their coordinates and our own tips. Guide and check also get the stops with their hours, the kind, date, hour and name of bookings, the sums planned and paid, and guide the last eight messages of the conversation.
- **Match:** the planner's results, with the entry rule in the words of the reviewed file.
- **Import, receipt, read:** the file or text itself, with everything that stands on it. A ticket shows names and numbers. The model is told to leave names, passport and card numbers out of its answer.
- **Place, phrases:** the name of the place or country.
- **Recap:** the trip's name, its days and stops, and the person's stars and journal words. This is the only action that sends the journal, and only when somebody asks for their story.
- **Review:** the text and pictures of a post or comment, and the reasons of reports about it.

## What never is

- Names of travellers, notes, memos, addresses, booking codes, seat numbers, comments, polls, packing lists and who paid what stay on the phone for plan, guide and check. From titles, booking names and names of own places the app also removes travellers' names and whatever looks like a code, phone number, card number or email address. What a person types into the request itself is sent as it is.
- The account, its email address and the person's id. The model can't tell who asks.
- The model key. It is known to the server only.

Our database keeps who asked, when, which action, tokens and cost for 60 days. Questions, answers and files are not stored, and logs hold only the kind of a failure. When an account is deleted, its rows lose the link to the person and only the cost stays.

## What the function checks itself

The model's answer is never passed on as it is:

- Places and stops have to be among those that were sent. An invented one is dropped.
- Days are laid out again with the time from stop to stop. A half-day boat trip goes into the morning, a night market into the evening, and what has no room is left out.
- A sentence that promises an easy entry without a visa is removed, unless the reviewed file says so.
- A booking code read from text has to stand in that text. Prices on a menu have to match the column of prices.
- Sounds in a Bengali phrase list have to be in Bengali letters.
- Half an answer or one of the wrong shape is asked for once more.

## Reviews of community posts

- An author can have a new post reviewed (`status = 'review'`). What reports have hidden (`status = 'hidden'`) is reviewed again only by the scheduled job, which comes with the server's own key.
- A post of more than about 30,000 tokens or 8 pictures is not judged by its first part. It keeps its status, costs nothing, and the log says `is too long and waits for a person`. A plan of 30 busy days in Bengali stays below that.
- No tool shows these waiting posts to an operator yet. Look for them with `select id, status from public.chhuti_posts where status in ('review', 'hidden');`.

## When you change the questions

- **Never ask the model to write down its thinking.** `check` once asked for "notes for yourself" and every single trip was refused. Let it think, or ask for a short explanation of the result, as `plan` does with `idea`.
- Without that explanation plans got worse: the boat trip ran into the dark in 4 of 10.
- Compare several answers to the same question. They differ from one to the next.
- Look for `refused` and `unusable` in the function's logs afterwards.

Real answers are saved in `app/src/test/resources/astra/`, named by action and language. The answers are unchanged. The numbers under `left` were set to what they are under the default limits. `node --test supabase/tests/astra.test.mjs` and `AstraTest` read them.

## Known weaknesses

- Halal advice is right most of the time, but one of 11 plans in the last round said people could eat in Ao Nang "without asking". The app should keep its own note about halal food next to Astra's.
- A tip can name another hour than the plan, such as "shop in the morning" beside an afternoon visit, or a prayer before its time.
- Plans differ in how full they are. Now and then the last day stays free although there would be room.
- A recap sometimes adds a small feeling or closing sentence nobody wrote.
