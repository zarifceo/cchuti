// Community, trip chat and album on the local stack, as several separate phones. Start it with `supabase start`, then:
//   eval $(supabase status -o json | jq -r '"export SUPABASE_PUBLISHABLE_KEY=\(.PUBLISHABLE_KEY) SUPABASE_SERVICE_KEY=\(.SERVICE_ROLE_KEY)"')
//   node --test supabase/tests/community.test.mjs
import test, { before, after } from "node:test"
import assert from "node:assert/strict"
import { execFileSync } from "node:child_process"
import { connect, refused, trip } from "./client.mjs"
import { tidy } from "../functions/tidy/tidy.mjs"

const url = process.env.SUPABASE_URL || "http://127.0.0.1:54321"
const mailbox = process.env.MAILPIT_URL || "http://127.0.0.1:54324"
const database = process.env.DB_CONTAINER || "supabase_db_chhuti"
assert.match(url, /^http:\/\/(127\.0\.0\.1|localhost)[:/]/, "These checks create and delete accounts. Run them on the local stack only")
const key = process.env.SUPABASE_PUBLISHABLE_KEY || assert.fail("Set SUPABASE_PUBLISHABLE_KEY")
const secret = process.env.SUPABASE_SERVICE_KEY || assert.fail("Set SUPABASE_SERVICE_KEY")
const { call, get, rpc } = connect(url, key)
const server = connect(url, secret)
const run = Date.now().toString(36)
const password = "a-long-test-password"
const sql = text => execFileSync("docker", ["exec", "-i", database, "psql", "-U", "postgres", "-X", "-q", "-t", "-A", "-v", "ON_ERROR_STOP=1"], { input: text, encoding: "utf8" }).trim()
const uuid = () => crypto.randomUUID()

/** Accounts go through the real sign-up, with the code from the stack's own mailbox. */
async function join(name) {
  const email = `${name}-${uuid().slice(0, 8)}-${run}@example.test`
  assert.equal((await call("/auth/v1/signup", { body: { email, password } })).status, 200)
  for (let i = 0; i < 50; i++) {
    const found = await (await fetch(`${mailbox}/api/v1/search?query=${encodeURIComponent(`to:"${email}"`)}`)).json()
    if (found.messages?.length) {
      const code = (await (await fetch(`${mailbox}/api/v1/message/${found.messages[0].ID}`)).json()).HTML.match(/>\s*(\d{6})\s*</)?.[1]
      const session = await call("/auth/v1/verify", { body: { type: "signup", email, token: code } })
      assert.equal(session.status, 200, JSON.stringify(session.data))
      return { name, id: session.data.user.id, token: session.data.access_token }
    }
    await new Promise(done => setTimeout(done, 100))
  }
  assert.fail(`No email for ${email}`)
}
const ok = answer => { assert.ok(answer.status < 300, JSON.stringify(answer)); return answer.data }
const profile = (who, handle = `${who.name}_${run}`.slice(0, 20), extra = {}) => rpc("chhuti_save_profile", who.token, { handle, name: who.name, ...extra })
async function person(name) { const who = await join(name); ok(await profile(who)); return who }
const publish = (who, extra = {}) => rpc("chhuti_publish", who.token, { id: uuid(), kind: "tip", title: "A useful tip", body: "Carry small notes for the bus.", ...extra })
const live = async (who, extra) => { const p = ok(await publish(who, extra)); ok(await review("post", p.id)); return p }
const review = (kind, id, status = "live", reason = "") => server.rpc("chhuti_review_set", secret, { kind, id, status, reason })
const feed = async (who, extra = {}) => ok(await rpc("chhuti_feed", who.token, extra))
const sees = async (who, id, extra = {}) => (await feed(who, extra)).posts.some(p => p.id === id)

// The start and end of a real JPEG. Storage only looks at the declared type.
const jpeg = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(2000, 7), Buffer.from([0xff, 0xd9])])
async function upload(who, bucket, path, { type = "image/jpeg", bytes = jpeg, upsert } = {}) {
  const answer = await fetch(`${url}/storage/v1/object/${bucket}/${path}`, { method: "POST", body: bytes,
    headers: { apikey: key, "Content-Type": type, ...(who ? { Authorization: `Bearer ${who.token}` } : {}), ...(upsert ? { "x-upsert": "true" } : {}) } })
  await answer.text()
  return answer.status
}
const photo = async who => { const path = `${who.id}/${uuid()}.jpg`; assert.equal(await upload(who, "community", path), 200); return path }
const remove = (who, bucket, ...prefixes) => call(`/storage/v1/object/${bucket}`, { method: "DELETE", token: who.token, body: { prefixes } })
const open = async path => { const r = await fetch(`${url}/storage/v1/object/public/community/${path}`); await r.arrayBuffer(); return r.status }
const stored = path => sql(`select count(*) from storage.objects where name = '${path}'`)
const files = () => execFileSync("docker", ["exec", process.env.STORAGE_CONTAINER || "supabase_storage_chhuti", "find", "/mnt", "-type", "d"], { encoding: "utf8" })
const sweep = async () => (await tidy(new Request("http://x", { method: "POST" }), { project: url, key: secret, pause: 0 })).json()

const place = (name, extra = {}) => ({ name, area: "Krabi", lat: 8.0316123456, lon: 98.8225, country: "thailand", guide: "krabi/railay-west", ...extra })
const plan = (extra = {}) => ({ days: 2, plan: [{ day: 1, title: "Beach day", city: place("Krabi", { guide: "krabi" }), transport: "Flight" }],
  stops: [{ place: place("Railay West"), day: 1, time: "09:00", minutes: 90, by: "walk" }, { place: place("Night market"), day: 2 }], ...extra })

let setting
before(() => { setting = sql("select review from chhuti_private.community_settings"); sql("update chhuti_private.community_settings set review = 'ai'") })
after(() => { sql(`update chhuti_private.community_settings set review = '${setting}'`); sql(`delete from auth.users where email like '%-${run}@example.test'`) })

test("Signed-out people and direct table access reach nothing", async () => {
  const me = await join("nobody")
  for (const table of ["profiles", "posts", "follows", "likes", "saves", "comments", "reports", "blocks", "travelling", "messages", "album"]) {
    assert.ok([401, 403].includes((await get(`chhuti_${table}?select=*`)).status), table)
    assert.equal((await get(`chhuti_${table}?select=*`, me.token)).status, 403, table)
    assert.equal((await call(`/rest/v1/chhuti_${table}`, { token: me.token, body: {} })).status, 403, table)
  }
  for (const name of ["feed", "profile", "blocked"]) assert.equal((await rpc(`chhuti_${name}`)).status, 401, name)
  for (const [name, body] of [["review_get", { kind: "post", id: uuid() }], ["review_set", { kind: "post", id: uuid(), status: "live" }], ["review_waiting", {}], ["orphans", {}]]) {
    assert.equal((await rpc(`chhuti_${name}`, me.token, body)).status, 403, name)
    assert.equal((await rpc(`chhuti_${name}`, undefined, body)).status, 401, name)
  }
  for (const name of ["card", "clean_trip", "spend", "person"]) assert.equal((await rpc(name, me.token)).status, 404, name)
})

test("Profiles", async t => {
  const rafi = await join("rafi"), nila = await join("nila")
  await t.test("Nobody has one until they make it", async () => {
    assert.equal((await rpc("chhuti_profile", rafi.token)).data, null)
    refused(await publish(rafi), 409, "profile_needed")
    refused(await rpc("chhuti_profile", nila.token, { who: rafi.id }), 404, "profile_not_found")
  })
  await t.test("Handles are lower case, unique and can't pose as the app", async () => {
    const made = ok(await profile(rafi, ` Rafi_${run}`, { name: "  Rafi \u202e  R ", bio: "Slow trains.\n\n\n\n\nMore tea.", countries: ["thailand", "nepal", "nepal", "<b>"] }))
    assert.deepEqual([made.handle, made.name, made.bio, made.countries, made.mine], [`rafi_${run}`, "Rafi R", "Slow trains.\n\nMore tea.", ["nepal", "thailand"], true])
    refused(await profile(nila, `RAFI_${run}`), 409, "handle_taken")
    for (const bad of ["ab", "with space", "রাফি", "x".repeat(21), "a-b"]) refused(await profile(nila, bad), 422, "handle_invalid")
    for (const bad of ["chhuti_team", "admin", "astra", "_official"]) refused(await profile(nila, bad), 409, "handle_taken")
    refused(await profile(nila, `nila_${run}`, { name: " " }), 422, "name_needed")
    refused(await profile(nila, `nila_${run}`, { bio: "x".repeat(301) }), 422, "text_too_long")
    ok(await profile(nila))
  })
  await t.test("A profile shows counts and carries no email", async () => {
    assert.equal(ok(await rpc("chhuti_follow", nila.token, { who: rafi.id, follow: true })), true)
    ok(await rpc("chhuti_follow", nila.token, { who: rafi.id, follow: true }))
    const seen = ok(await rpc("chhuti_profile", nila.token, { handle: `rafi_${run}` }))
    assert.deepEqual([seen.followers, seen.following, seen.posts, seen.followed, seen.mine], [1, 0, 0, true, false])
    assert.doesNotMatch(JSON.stringify(seen), /example\.test/)
    assert.deepEqual(ok(await rpc("chhuti_people", rafi.token, { who: rafi.id, side: "followers" })).people.map(p => p.id), [nila.id])
    assert.deepEqual(ok(await rpc("chhuti_people", rafi.token, { who: nila.id, side: "following" })).people.map(p => p.id), [rafi.id])
    refused(await rpc("chhuti_follow", nila.token, { who: nila.id, follow: true }), 422, "not_yourself")
  })
  await t.test("An avatar has to be the person's own uploaded photo", async () => {
    refused(await profile(nila, undefined, { avatar: await photo(rafi) }), 422, "photo_missing")
    refused(await profile(nila, undefined, { avatar: `${nila.id}/${uuid()}.jpg` }), 422, "photo_missing")
    const mine = await photo(nila)
    assert.equal(ok(await profile(nila, undefined, { avatar: mine })).avatar, mine)
  })
  await t.test("Travelling now is a country and a last day, and ends by itself", async () => {
    const list = async () => ok(await rpc("chhuti_travellers", rafi.token, { country: "bhutan" })).filter(p => p.id === nila.id)
    const day = n => new Date(Date.now() + n * 864e5).toISOString().slice(0, 10)
    assert.deepEqual(await list(), [])
    ok(await rpc("chhuti_set_travelling", nila.token, { country: "bhutan", until: day(5) }))
    assert.deepEqual((await list()).map(p => p.until), [day(5)])
    refused(await rpc("chhuti_set_travelling", nila.token, { country: "bhutan", until: day(90) }), 422, "travelling_invalid")
    refused(await rpc("chhuti_set_travelling", nila.token, { country: "bhutan", until: day(-1) }), 422, "travelling_invalid")
    ok(await rpc("chhuti_block", rafi.token, { who: nila.id, block: true }))
    assert.deepEqual(await list(), [])
    ok(await rpc("chhuti_block", rafi.token, { who: nila.id, block: false }))
    sql(`update public.chhuti_travelling set until = current_date - 1 where user_id = '${nila.id}'`)
    assert.deepEqual(await list(), [])
    assert.equal(ok(await rpc("chhuti_profile", rafi.token, { who: nila.id })).travelling, null)
    ok(await rpc("chhuti_set_travelling", nila.token, { country: "bhutan", until: day(5) }))
    ok(await rpc("chhuti_set_travelling", nila.token))
    assert.deepEqual(await list(), [])
  })
})

test("A published trip only holds what the allowlist names", async () => {
  const author = await person("author"), reader = await person("reader")
  const planted = ["Zubaida", "SECRETNOTE", "PNR7QX", "98765", "2027-02-08", "BD1234567", "private-comment", "poll-question", "journalwords", "rafi@mail.test", "01711000000", "Feb"]
  const dirty = plan({
    name: "Zubaida's trip 2027-02-08", startDate: "2027-02-08", endDate: "2027-02-09", budgetBdt: 98765, memo: "SECRETNOTE", id: "Zubaida",
    travellers: [{ id: "1", name: "Zubaida", passport: "BD1234567" }], costs: [{ label: "SECRETNOTE", amountBdt: 98765 }], payments: [{ amountBdt: 98765 }],
    bookings: [{ name: "Hotel", details: "PNR7QX" }], comments: [{ text: "private-comment" }], polls: [{ question: "poll-question" }], checklist: [{ name: "SECRETNOTE" }],
    kept: { a: { reflection: "journalwords" } }, ideas: ["SECRETNOTE"], rates: { USD: "98765" }, destination: place("Krabi", { memo: "SECRETNOTE" }),
    plan: [
      { day: 1, title: "Beach day", notes: "SECRETNOTE", date: "2027-02-08", city: { ...place("Krabi"), owner: "Zubaida" }, transport: "PNR7QX" },
      { day: 2, title: "Fly 2027-02-08 PNR7QX" }, { day: 99, title: "SECRETNOTE" }, { day: 1, title: "SECRETNOTE twice" }, "SECRETNOTE", { day: "2", title: "SECRETNOTE" }],
    stops: [
      { place: { ...place("Railay West"), phone: "01711000000" }, day: 1, time: "09:00", minutes: 90, notes: "SECRETNOTE", reflection: "journalwords", stars: 5, votes: { Zubaida: 1 }, id: "Zubaida", date: "2027-02-08" },
      { place: place("Bad", { lat: 200 }), day: 1 }, { place: { name: { text: "SECRETNOTE" }, lat: 1, lon: 1 }, day: 1 }, "SECRETNOTE", { place: "SECRETNOTE" },
      { place: place("Night market", { guide: "PNR7QX/../x", country: "Zubaida" }), day: 7, time: "PNR7QX", minutes: 1e9, by: "Zubaida" }],
  })
  const post = await live(author, { kind: "trip", title: "Four slow days", body: "", country: "thailand", guide: "krabi", doc: dirty })
  const seen = ok(await rpc("chhuti_post", reader.token, { id: post.id }))
  const at = sql(`select doc from public.chhuti_posts where id = '${post.id}'`)
  for (const word of planted) for (const text of [JSON.stringify(seen), JSON.stringify(await feed(reader)), at]) assert.ok(!text.includes(word), `${word} came out`)
  assert.deepEqual(seen.doc, { v: 1, days: 2, destination: place("Krabi", { lat: 8.03161 }),
    plan: [{ day: 1, title: "Beach day", city: place("Krabi", { lat: 8.03161 }), transport: "" }, { day: 2, title: "", transport: "" }],
    stops: [{ place: place("Railay West", { lat: 8.03161 }), day: 1, time: "09:00", minutes: 90, by: "" },
      { place: { name: "Night market", area: "Krabi", lat: 8.03161, lon: 98.8225 }, day: 0, time: "", minutes: 60, by: "" }] })
  assert.deepEqual([seen.days, seen.stops, seen.author.id], [2, 2, author.id])
  // Headlines keep ordinary numbers and lose dates, numbers to call and links, in both languages.
  const heads = async titles => ok(await rpc("chhuti_post", author.token, { id: ok(await publish(author, { kind: "trip", doc: plan({ days: 9, plan: titles.map((title, i) => ({ day: i + 1, title })) }) })).id })).doc.plan.map(d => d.title)
  assert.deepEqual(await heads(["Day 2 markets", "৩টি দ্বীপ", "8 Feb: arrive", "Arrive March 12", "৮ ফেব্রুয়ারি", "call 01711 000000", "see www.x.test", "8/2/2027"]), ["Day 2 markets", "৩টি দ্বীপ", "", "", "", "", "", ""])
  for (const doc of [null, {}, plan({ stops: [] }), plan({ days: 0 }), plan({ days: 400 }), plan({ stops: "x" }), [1], plan({ plan: 3 })]) refused(await publish(author, { kind: "trip", doc }), 422, "trip_invalid")
})

test("Reviews, blocks and reports decide who sees a post", async t => {
  const author = await person("writer"), reader = await person("visitor"), others = [await person("one"), await person("two")]
  let post, comment
  await t.test("A new post waits with its author until it passes", async () => {
    const id = uuid()
    post = ok(await publish(author, { id, country: "nepal" }))
    assert.equal(post.status, "review")
    assert.equal(ok(await publish(author, { id })).id, id, "Sending it again must not publish it twice")
    refused(await publish(reader, { id }), 409, "post_taken")
    assert.equal(await sees(author, id), true)
    assert.equal(await sees(reader, id), false)
    for (const [name, body] of [["post", { id }], ["comments", { post: id }], ["like", { post: id, liked: true }], ["save", { post: id, saved: true }], ["comment", { id: uuid(), post: id, body: "hi" }], ["report", { kind: "post", id, reason: "spam" }]])
      refused(await rpc(`chhuti_${name}`, reader.token, body), 404, "post_not_found")
    refused(await rpc("chhuti_comment", author.token, { id: uuid(), post: id, body: "hi" }), 409, "post_not_live")
    assert.ok(ok(await server.rpc("chhuti_review_waiting", secret, { most: 200 })).some(w => w.id === id && w.kind === "post"))
    const text = ok(await server.rpc("chhuti_review_get", secret, { kind: "post", id }))
    assert.deepEqual([text.author, text.status, text.title], [author.id, "review", "A useful tip"])
    assert.equal(ok(await server.rpc("chhuti_review_get", secret, { kind: "post", id: uuid() })), null)
    assert.equal(ok(await review("post", id)), true)
    assert.equal(await sees(reader, id), true)
  })
  await t.test("A refused post stays with its author, who learns why", async () => {
    const bad = ok(await publish(author))
    ok(await review("post", bad.id, "blocked", "advert"))
    assert.equal(ok(await rpc("chhuti_post", author.token, { id: bad.id })).reason, "advert")
    refused(await rpc("chhuti_post", reader.token, { id: bad.id }), 404, "post_not_found")
    refused(await review("post", bad.id, "nonsense"), 422, "review_invalid")
  })
  await t.test("With the review off, posts show at once", async () => {
    sql("update chhuti_private.community_settings set review = 'off'")
    try { assert.equal(ok(await publish(author)).status, "live") } finally { sql("update chhuti_private.community_settings set review = 'ai'") }
  })
  await t.test("Likes, saves and comments count once each and show on the card", async () => {
    const id = post.id
    assert.deepEqual(ok(await rpc("chhuti_like", reader.token, { post: id, liked: true })), { liked: true, likes: 1 })
    assert.deepEqual(ok(await rpc("chhuti_like", reader.token, { post: id, liked: true })), { liked: true, likes: 1 })
    assert.deepEqual(ok(await rpc("chhuti_save", reader.token, { post: id, saved: true })), { saved: true, saves: 1 })
    comment = ok(await rpc("chhuti_comment", reader.token, { id: uuid(), post: id, body: "  Thank you!  " }))
    assert.deepEqual([comment.status, comment.body, comment.mine], ["review", "Thank you!", true])
    const list = async who => ok(await rpc("chhuti_comments", who.token, { post: id })).comments.map(c => c.id)
    assert.deepEqual([await list(reader), await list(author)], [[comment.id], []])
    assert.equal((await feed(reader)).posts.find(p => p.id === id).comments, 0)
    ok(await review("comment", comment.id))
    assert.deepEqual(await list(author), [comment.id])
    const card = (await feed(reader)).posts.find(p => p.id === id)
    assert.deepEqual([card.likes, card.saves, card.comments, card.liked, card.saved, card.author.name], [1, 1, 1, true, true, "writer"])
    assert.deepEqual((await feed(reader, { tab: "saved" })).posts.map(p => p.id), [id])
    assert.deepEqual((await feed(author, { tab: "saved" })).posts, [])
    for (const [body, code] of [[" ", "text_needed"], ["x".repeat(1001), "text_too_long"]]) refused(await rpc("chhuti_comment", reader.token, { id: uuid(), post: id, body }), 422, code)
  })
  await t.test("A block hides both people from each other everywhere", async () => {
    const id = post.id
    ok(await rpc("chhuti_follow", reader.token, { who: author.id, follow: true }))
    assert.equal(await sees(reader, id, { tab: "following" }), true)
    ok(await rpc("chhuti_block", author.token, { who: reader.id, block: true }))
    for (const tab of ["latest", "popular", "following", "saved"]) assert.equal(await sees(reader, id, { tab }), false, tab)
    refused(await rpc("chhuti_post", reader.token, { id }), 404, "post_not_found")
    for (const [a, b] of [[reader, author], [author, reader]]) {
      refused(await rpc("chhuti_profile", a.token, { who: b.id }), 404, "profile_not_found")
      refused(await rpc("chhuti_follow", a.token, { who: b.id, follow: true }), 404, "profile_not_found")
      assert.deepEqual(ok(await rpc("chhuti_search", a.token, { words: b.name })).people.filter(p => p.id === b.id), [])
    }
    assert.deepEqual(ok(await rpc("chhuti_search", reader.token, { words: "useful tip" })).posts.filter(p => p.id === id), [])
    assert.deepEqual(ok(await rpc("chhuti_comments", author.token, { post: id })).comments, [])
    assert.deepEqual(ok(await rpc("chhuti_blocked", author.token)).map(p => p.id), [reader.id])
    assert.deepEqual(ok(await rpc("chhuti_blocked", reader.token)), [], "Nobody is told that they were blocked")
    ok(await rpc("chhuti_block", author.token, { who: reader.id, block: false }))
    assert.equal(await sees(reader, id), true)
    assert.equal((await feed(reader)).posts.find(p => p.id === id).author.followed, false, "Blocking ends following")
  })
  await t.test("The third person to report it hides it, and a review settles that", async () => {
    const id = post.id, report = (who, kind, target) => rpc("chhuti_report", who.token, { kind, id: target, reason: "spam" })
    refused(await report(author, "post", id), 422, "not_yourself")
    ok(await report(reader, "post", id)); ok(await report(reader, "post", id)); ok(await report(others[0], "post", id))
    assert.equal(await sees(others[1], id), true, "One person's repeated report counts once")
    ok(await report(others[1], "post", id))
    assert.equal(await sees(reader, id), false)
    assert.equal(ok(await rpc("chhuti_post", author.token, { id })).status, "hidden")
    assert.deepEqual(ok(await server.rpc("chhuti_review_get", secret, { kind: "post", id })).reports, ["spam", "spam", "spam"])
    ok(await review("post", id))
    ok(await report(reader, "post", id))
    assert.equal(await sees(reader, id), true)
    for (const who of [author, ...others]) ok(await report(who, "comment", comment.id))
    assert.deepEqual(ok(await rpc("chhuti_comments", author.token, { post: id })).comments, [])
    assert.equal(ok(await rpc("chhuti_post", author.token, { id })).comments, 0)
    ok(await report(reader, "person", author.id))
    refused(await rpc("chhuti_report", reader.token, { kind: "post", id, reason: "because" }), 422, "report_invalid")
  })
  await t.test("Only the right people delete", async () => {
    refused(await rpc("chhuti_delete_post", reader.token, { id: post.id }), 404, "post_not_found")
    refused(await rpc("chhuti_delete_comment", others[0].token, { id: comment.id }), 404, "comment_not_found")
    ok(await rpc("chhuti_delete_comment", author.token, { id: comment.id }))
    assert.deepEqual(ok(await rpc("chhuti_delete_post", author.token, { id: post.id })), [])
    assert.equal(sql(`select (select count(*) from public.chhuti_likes where post_id = '${post.id}') + (select count(*) from public.chhuti_reports where target in ('${post.id}','${comment.id}'))`), "0")
  })
})

test("Feeds page through everything once, filter, and rank", async () => {
  const author = await person("many"), reader = await person("scroll")
  // 45 posts, several of them in the same microsecond.
  sql(`insert into public.chhuti_posts(id, author, kind, title, country, status, likes, created_at) select gen_random_uuid(), '${author.id}', case when n % 2 = 0 then 'tip' else 'moment' end,
    'Pagetest ' || n, case when n % 3 = 0 then 'oman' else 'laos' end, 'live', n % 5, now() - (n / 4) * interval '1 minute' from generate_series(1, 45) n;`)
  for (const tab of ["latest", "popular"]) {
    const all = []; let cursor = null, pages = 0
    do { const page = await feed(reader, { tab, author: author.id, cursor }); all.push(...page.posts); cursor = page.next; pages++ } while (cursor)
    assert.deepEqual([pages, all.length, new Set(all.map(p => p.id)).size], [3, 45, 45], tab)
    const order = all.map(p => tab === "popular" ? -p.likes : -Date.parse(p.at))
    assert.deepEqual(order, [...order].sort((a, b) => a - b), tab)
  }
  assert.equal((await feed(reader, { author: author.id, country: "oman" })).posts.length, 15)
  assert.ok((await feed(reader, { author: author.id, kind: "tip" })).posts.every(p => p.kind === "tip"))
  assert.deepEqual((await feed(reader, { tab: "following" })).posts, [])
  ok(await rpc("chhuti_follow", reader.token, { who: author.id, follow: true }))
  assert.equal((await feed(reader, { tab: "following" })).posts.length, 20)
  const ids = (await feed(reader, { author: author.id })).posts.map(p => p.id)
  sql(`insert into public.chhuti_saves(user_id, post_id, created_at) select '${reader.id}', id, now() - random() * interval '1 day' from public.chhuti_posts where author = '${author.id}'`)
  const first = await feed(reader, { tab: "saved" }), second = await feed(reader, { tab: "saved", cursor: first.next })
  assert.equal(new Set([...first.posts, ...second.posts].map(p => p.id)).size, 40)
  for (const cursor of ["x", "1_2_3", `0_1_${ids[0]}'`]) refused(await rpc("chhuti_feed", reader.token, { cursor }), 422, "cursor_invalid")
  refused(await rpc("chhuti_feed", reader.token, { tab: "everything" }), 422, "tab_invalid")
  assert.equal(ok(await rpc("chhuti_search", reader.token, { words: "PAGETEST 45" })).posts[0].title, "Pagetest 45")
  assert.deepEqual(ok(await rpc("chhuti_search", reader.token, { words: "pagetest %_" })).posts, [], "Wildcards are ordinary characters")
  assert.deepEqual(ok(await rpc("chhuti_search", reader.token, { words: "  " })), { people: [], posts: [] })
  sql(`insert into public.chhuti_comments(id, post_id, author, body, status) select gen_random_uuid(), '${ids[0]}', '${author.id}', 'c' || n, 'live' from generate_series(1, 35) n`)
  const one = ok(await rpc("chhuti_comments", reader.token, { post: ids[0] })), two = ok(await rpc("chhuti_comments", reader.token, { post: ids[0], cursor: one.next }))
  assert.deepEqual([one.comments.length, two.comments.length, two.next], [30, 5, null])
})

test("Daily limits hold, also for requests that arrive together", async () => {
  const me = await person("busy")
  const answers = await Promise.all(Array.from({ length: 13 }, () => publish(me)))
  assert.deepEqual([answers.filter(a => a.status === 200).length, answers.filter(a => a.status === 429 && a.data.message === "daily_limit").length], [10, 3])
  ok(await rpc("chhuti_delete_post", me.token, { id: answers.find(a => a.status === 200).data.id }))
  refused(await publish(me), 429, "daily_limit")
  sql(`update chhuti_private.daily set used_on = used_on - 1 where user_id = '${me.id}'`)
  const post = await live(me)
  for (const [kind, most, go] of [["comment", 60, () => rpc("chhuti_comment", me.token, { id: uuid(), post: post.id, body: "x" })], ["follow", 100, () => rpc("chhuti_follow", me.token, { who: other.id, follow: true })], ["report", 20, () => rpc("chhuti_report", me.token, { kind: "person", id: other.id, reason: "spam" })]]) {
    var other = other ?? await person("target")
    sql(`insert into chhuti_private.daily values ('${me.id}', '${kind}', (now() at time zone 'UTC')::date, ${most}) on conflict (user_id, kind) do update set used = ${most}, used_on = excluded.used_on`)
    refused(await go(), 429, "daily_limit")
  }
})

test("Community photos", async t => {
  const me = await person("camera"), other = await person("thief")
  const path = await photo(me)
  await t.test("Anyone can open one by its address, and only its owner can list it", async () => {
    assert.equal(await open(path), 200)
    const list = async who => ok(await call("/storage/v1/object/list/community", { token: who.token, body: { prefix: `${me.id}/` } })).length
    assert.deepEqual([await list(me), await list(other)], [1, 0])
  })
  await t.test("Uploads are small JPEGs with a random name in one's own folder", async () => {
    const mine = () => `${me.id}/${uuid()}.jpg`
    for (const [who, name, options] of [[other, mine()], [null, mine()], [me, `${me.id}/holiday.jpg`], [me, `${me.id}/a/${uuid()}.jpg`], [me, `${uuid()}.jpg`],
      [me, mine(), { type: "text/html" }], [me, mine(), { type: "image/svg+xml" }], [me, mine(), { bytes: Buffer.alloc(520_000) }], [me, path], [me, path, { upsert: true }]])
      assert.notEqual(await upload(who, "community", name, options), 200, name)
  })
  await t.test("A post takes one's own photos, eight at most", async () => {
    for (const photos of [[await photo(other)], [`${me.id}/${uuid()}.jpg`], [path, path], Array(9).fill(path)]) assert.equal((await publish(me, { kind: "moment", title: "", body: "", photos })).status, 422)
    refused(await publish(me, { kind: "moment", title: "", body: "" }), 422, "text_needed")
    const post = await live(me, { kind: "moment", title: "", body: "", photos: [path] })
    assert.deepEqual((await feed(other)).posts.find(p => p.id === post.id).photos, [path])
    ok(await remove(other, "community", path))
    assert.equal(await open(path), 200, "Somebody else's delete must not do anything")
    ok(await remove(me, "community", path))
    assert.equal(stored(path), "0")
    assert.notEqual(await upload(me, "community", path), 200, "A reviewed photo can't be swapped for another")
    assert.deepEqual(ok(await rpc("chhuti_delete_post", me.token, { id: post.id })), [path])
  })
})

test("Trip chat and album", async t => {
  const owner = await join("host"), viewer = await join("guest"), outsider = await join("stranger")
  const doc = trip("Krabi together"), id = doc.id
  ok(await rpc("chhuti_share_trip", owner.token, { trip: id, doc, name: "Rafi" }))
  const code = ok(await rpc("chhuti_create_invite", owner.token, { trip: id, role: "viewer" }))
  assert.equal(ok(await rpc("chhuti_join_trip", viewer.token, { code, name: "Nila" }))[0].role, "viewer")
  const send = (who, body, extra = {}) => rpc("chhuti_send", who.token, { trip: id, id: uuid(), body, ...extra })
  const since = async (who, extra = {}) => ok(await rpc("chhuti_messages_since", who.token, { trip: id, ...extra }))
  const add = (who, photoId, extra = {}) => rpc("chhuti_album_add", who.token, { trip: id, id: photoId, ...extra })
  const picture = async who => { const p = uuid(); assert.equal(await upload(who, "album", `${id}/${p}.jpg`), 200); return p }
  const sign = (who, ...paths) => call("/storage/v1/object/sign/album", { token: who.token, body: { expiresIn: 60, paths } })

  await t.test("Members talk, viewers too, and nobody else hears it", async () => {
    const first = ok(await send(owner, "Gate 5 at six?"))
    assert.deepEqual([first.name, first.mine, first.seq], ["Rafi", true, 1])
    const answer = ok(await send(viewer, "Yes!", { reply_to: first.id }))
    assert.equal(answer.replyTo, first.id)
    assert.equal(ok(await send(viewer, "to nothing", { reply_to: uuid() })).replyTo, null)
    for (const [name, body] of [["send", { trip: id, id: uuid(), body: "hi" }], ["messages_since", { trip: id }], ["album_list", { trip: id }], ["album_add", { trip: id, id: uuid() }]])
      refused(await rpc(`chhuti_${name}`, outsider.token, body), 404, "trip_not_found")
    assert.equal(ok(await send(owner, "changed", { id: first.id })).body, "Gate 5 at six?", "A repeated send is the same message")
    refused(await send(viewer, "x", { id: first.id }), 409, "message_taken")
    refused(await send(owner, " \n "), 422, "text_needed")
    refused(await send(owner, "x".repeat(2001)), 422, "text_too_long")
  })
  await t.test("Asking for what's new never misses a message or a deletion", async () => {
    let last = (await since(viewer)).last
    const heard = []
    let sending = true
    const listen = (async () => { for (;;) { const done = !sending, page = await since(viewer, { after: last }); heard.push(...page.messages.map(m => m.id)); last = page.last; if (done && !page.more) return } })()
    const sent = (await Promise.all(Array.from({ length: 80 }, (_, i) => send(i % 2 ? owner : viewer, `m${i}`)))).map(a => ok(a).id)
    sending = false
    await listen
    assert.deepEqual([...heard].sort(), [...sent].sort())
    const mine = (await since(owner)).messages.find(m => m.mine)
    refused(await rpc("chhuti_unsend", viewer.token, { id: mine.id }), 404, "message_not_found")
    ok(await rpc("chhuti_unsend", owner.token, { id: mine.id }))
    const news = await since(viewer, { after: last })
    assert.deepEqual(news.messages.map(m => [m.id, m.deleted, m.body]), [[mine.id, true, ""]])
    assert.deepEqual((await since(viewer, { after: news.last })).messages, [])
    const latest = await since(viewer), older = await since(viewer, { before: latest.messages[0].seq })
    assert.deepEqual([latest.messages.length, latest.more, older.messages.length, older.more], [60, true, 23, false])
    assert.ok(older.messages.at(-1).seq < latest.messages[0].seq)
    sql(`update chhuti_private.daily set used = 500 where user_id = '${viewer.id}' and kind = 'message'`)
    refused(await send(viewer, "one too many"), 429, "daily_limit")
  })
  await t.test("The album is private to the trip", async () => {
    const p = await picture(viewer), path = `${id}/${p}.jpg`
    refused(await add(owner, p), 422, "photo_missing")
    refused(await add(viewer, uuid()), 422, "photo_missing")
    const card = ok(await add(viewer, p, { caption: " Sunset ", day: "2027-02-08", width: 1600, height: 1200 }))
    assert.deepEqual([card.path, card.caption, card.name, card.mine], [path, "Sunset", "Nila", true])
    assert.equal(ok(await add(viewer, p)).id, p)
    assert.deepEqual(ok(await rpc("chhuti_album_list", owner.token, { trip: id })).map(x => [x.id, x.mine]), [[p, false]])
    const signed = ok(await sign(owner, path))[0].signedURL
    assert.equal((await fetch(`${url}/storage/v1${signed}`)).status, 200)
    assert.ok(!(await sign(outsider, path)).data?.[0]?.signedURL)
    assert.notEqual((await call(`/storage/v1/object/authenticated/album/${path}`, { method: "GET", token: outsider.token })).status, 200)
    assert.notEqual((await fetch(`${url}/storage/v1/object/public/album/${path}`)).status, 200)
    assert.notEqual(await upload(outsider, "album", `${id}/${uuid()}.jpg`), 200)
    assert.notEqual(await upload(viewer, "album", `${id}/party.jpg`), 200)
    ok(await remove(outsider, "album", path))
    assert.equal(stored(path), "1")
    const his = await picture(owner); ok(await add(owner, his))
    refused(await rpc("chhuti_album_remove", viewer.token, { id: his }), 403, "not_allowed")
    refused(await rpc("chhuti_album_remove", outsider.token, { id: his }), 404, "photo_not_found")
    assert.equal(ok(await rpc("chhuti_album_remove", owner.token, { id: p })), path)
    ok(await remove(owner, "album", path))
    assert.equal(stored(path), "0", "The owner of the trip may remove anyone's photo")
  })
  await t.test("A hundred photos fit", async () => {
    const extra = [await picture(viewer), await picture(viewer), await picture(viewer)]
    sql(`insert into public.chhuti_album(id, trip_id, author, name) select gen_random_uuid(), '${id}', '${owner.id}', 'x' from generate_series(1, 98)`)
    const answers = await Promise.all(extra.map(p => add(viewer, p)))
    assert.deepEqual(answers.map(a => a.status).sort(), [200, 409, 409])
    assert.equal(answers.find(a => a.status === 409).data.message, "album_full")
  })
  await t.test("Someone removed loses the chat and the album at once", async () => {
    const his = await picture(owner)
    ok(await rpc("chhuti_remove_member", owner.token, { trip: id, member: viewer.id }))
    refused(await rpc("chhuti_messages_since", viewer.token, { trip: id }), 404, "trip_not_found")
    refused(await rpc("chhuti_album_list", viewer.token, { trip: id }), 404, "trip_not_found")
    assert.ok(!(await sign(viewer, `${id}/${his}.jpg`)).data?.[0]?.signedURL)
    assert.notEqual(await upload(viewer, "album", `${id}/${uuid()}.jpg`), 200)
  })
})

test("Deleting an account removes every trace, files included", async t => {
  const me = await person("leaver"), friend = await person("stayer")
  const mine = trip("Mine"), theirs = trip("Theirs")
  for (const [who, doc, guest] of [[me, mine, friend], [friend, theirs, me]]) {
    ok(await rpc("chhuti_share_trip", who.token, { trip: doc.id, doc, name: who.name }))
    ok(await rpc("chhuti_join_trip", guest.token, { code: ok(await rpc("chhuti_create_invite", who.token, { trip: doc.id, role: "editor" })), name: guest.name }))
  }
  const share = async (who, doc) => { const p = uuid(), path = `${doc.id}/${p}.jpg`; assert.equal(await upload(who, "album", path), 200); ok(await rpc("chhuti_album_add", who.token, { trip: doc.id, id: p })); return path }
  const face = await photo(me), shot = await photo(me), loose = await photo(me), friendly = await photo(friend)
  ok(await profile(me, undefined, { avatar: face }))
  const post = await live(me, { kind: "moment", photos: [shot] }), hers = await live(friend, { kind: "moment", photos: [friendly] })
  ok(await rpc("chhuti_like", me.token, { post: hers.id, liked: true })); ok(await rpc("chhuti_follow", me.token, { who: friend.id, follow: true }))
  ok(await review("comment", ok(await rpc("chhuti_comment", me.token, { id: uuid(), post: hers.id, body: "bye" })).id))
  ok(await rpc("chhuti_send", me.token, { trip: theirs.id, id: uuid(), body: "mine to delete" }))
  const kept = await share(friend, theirs), gone = [face, shot, loose, await share(me, mine), await share(friend, mine), await share(me, theirs)]

  await t.test("SQL can't do it, which is why the phone asks the Storage API", () => {
    assert.throws(() => sql(`begin; delete from storage.objects where name = '${loose}'; commit;`), /Use the Storage API/)
  })
  await t.test("The phone removes everything that has to go", async () => {
    const list = ok(await rpc("chhuti_my_files", me.token))
    assert.deepEqual(list.map(f => f.path).sort(), [...gone].sort())
    refused(await rpc("chhuti_my_files", me.token, { trip: theirs.id }), 403, "not_allowed")
    assert.deepEqual(ok(await rpc("chhuti_my_files", me.token, { trip: mine.id })).length, 2)
    // One is left behind on purpose, as if the connection had broken.
    for (const bucket of ["community", "album"]) ok(await remove(me, bucket, ...list.filter(f => f.bucket === bucket && f.path !== shot && f.path !== gone[4]).map(f => f.path)))
    assert.deepEqual(gone.map(stored), ["0", "1", "0", "0", "1", "0"])
  })
  await t.test("The database forgets the person", async () => {
    assert.equal(ok(await rpc("chhuti_delete_account", me.token)), true)
    for (const [table, column] of [["profiles", "id"], ["posts", "author"], ["follows", "follower"], ["likes", "user_id"], ["comments", "author"], ["messages", "author"], ["album", "author"], ["members", "user_id"]])
      assert.equal(sql(`select count(*) from public.chhuti_${table} where ${column} = '${me.id}'`), "0", table)
    assert.equal(sql(`select count(*) from chhuti_private.daily where user_id = '${me.id}'`), "0")
    const card = ok(await rpc("chhuti_post", friend.token, { id: hers.id }))
    assert.deepEqual([card.likes, card.comments], [0, 0], "Counters follow")
    refused(await rpc("chhuti_post", friend.token, { id: post.id }), 404, "post_not_found")
  })
  await t.test("Tidy removes what was left behind, and nothing else", async () => {
    const young = await photo(friend)
    assert.ok((await sweep()).removed >= 2)
    assert.deepEqual(gone.map(stored), Array(6).fill("0"))
    assert.notEqual(await open(shot), 200)
    const disk = files()
    for (const path of gone) assert.ok(!disk.includes(path), `${path} is still on the disk`)
    for (const path of [kept, friendly, young]) { assert.equal(stored(path), "1"); assert.ok(disk.includes(path)) }
    sql(`update storage.objects set created_at = now() - interval '2 days' where name in ('${young}', '${friendly}', '${kept}')`)
    await sweep()
    assert.deepEqual([young, friendly, kept].map(stored), ["0", "1", "1"], "A photo that was never posted goes after a day")
    sql("update chhuti_private.tidied set at = clock_timestamp()")
    assert.deepEqual(ok(await server.rpc("chhuti_orphans", secret, { pause: 30 })), [], "It rests between two runs")
  })
  await t.test("Stopping a shared trip leaves its photos to tidy", async () => {
    ok(await rpc("chhuti_stop_sharing", friend.token, { trip: theirs.id }))
    await sweep()
    assert.equal(stored(kept), "0")
  })
})

test("What somebody dishonest would try", async t => {
  const author = await person("sly"), reader = await person("honest")
  const later = async (path, bucket = "community", who = author) => ok(await call(`/storage/v1/object/upload/sign/${bucket}/${path}`, { token: who.token, body: {} })).url
  const fill = async address => { const r = await fetch(`${url}/storage/v1${address}`, { method: "PUT", body: jpeg, headers: { apikey: key, "Content-Type": "image/jpeg" } }); await r.text(); return r.status }

  await t.test("An id can't be used again, or a review of the first text would pass the second", async () => {
    const id = uuid(), first = await live(author)
    ok(await publish(author, { id }))
    ok(await rpc("chhuti_delete_post", author.token, { id }))
    refused(await publish(author, { id, body: "Something the review never saw" }), 409, "post_taken")
    const words = { id: uuid(), post: first.id, body: "nice" }
    ok(await rpc("chhuti_comment", author.token, words))
    ok(await rpc("chhuti_delete_comment", author.token, { id: words.id }))
    refused(await rpc("chhuti_comment", author.token, { ...words, body: "not nice" }), 409, "comment_taken")
  })
  await t.test("The review reads every text that other people can read", async () => {
    const doc = plan({ destination: place("DEST-NAME", { area: "DEST-AREA" }), plan: [{ day: 1, title: "DAY-TITLE", city: place("CITY-NAME", { area: "CITY-AREA" }) }], stops: [{ place: place("STOP-NAME", { area: "STOP-AREA" }), day: 1 }] })
    const post = ok(await publish(author, { kind: "trip", doc }))
    const text = JSON.stringify(ok(await server.rpc("chhuti_review_get", secret, { kind: "post", id: post.id })).words)
    for (const word of ["DEST-NAME", "DEST-AREA", "DAY-TITLE", "CITY-NAME", "CITY-AREA", "STOP-NAME", "STOP-AREA"]) assert.ok(text.includes(word), word)
  })
  await t.test("An upload address made earlier can't swap a reviewed photo or pass the limits", async () => {
    const path = `${author.id}/${uuid()}.jpg`, address = await later(path)
    assert.equal(await upload(author, "community", path), 200)
    await live(author, { kind: "moment", photos: [path] })
    ok(await remove(author, "community", path))
    assert.notEqual(await fill(address), 200)
    assert.equal(stored(path), "0")
    const many = await Promise.all(Array.from({ length: 4 }, () => later(`${author.id}/${uuid()}.jpg`)))
    sql(`insert into storage.objects(bucket_id, name, owner_id) select 'community', '${author.id}/' || gen_random_uuid() || '.jpg', '${author.id}' from generate_series(1, 97)`)
    assert.equal((await Promise.all(many.map(fill))).filter(s => s === 200).length, 2, "A hundred a day. The deleted one counts too")
  })
  await t.test("Nor can an upload that is slower than the review", async () => {
    const who = await person("slow"), path = `${who.id}/${uuid()}.jpg`
    let finish
    const body = new ReadableStream({ start(out) { out.enqueue(jpeg.subarray(0, 100)); finish = () => { out.enqueue(Buffer.alloc(500, 9)); out.close() } } })
    const slow = fetch(`${url}/storage/v1/object/community/${path}`, { method: "POST", body, duplex: "half", headers: { apikey: key, Authorization: `Bearer ${who.token}`, "Content-Type": "image/jpeg" } })
    await new Promise(done => setTimeout(done, 400))
    assert.equal(await upload(who, "community", path), 200)
    await live(who, { kind: "moment", photos: [path] })
    finish()
    assert.notEqual((await slow).status, 200)
    assert.deepEqual(Buffer.from(await (await fetch(`${url}/storage/v1/object/public/community/${path}`)).arrayBuffer()), jpeg)
  })
  await t.test("Someone removed from a trip can't use an upload address from before, and a deleted account can't upload", async () => {
    const doc = trip("Album"), guest = await join("exguest")
    ok(await rpc("chhuti_share_trip", reader.token, { trip: doc.id, doc, name: "Host" }))
    ok(await rpc("chhuti_join_trip", guest.token, { code: ok(await rpc("chhuti_create_invite", reader.token, { trip: doc.id, role: "viewer" })), name: "Guest" }))
    const path = `${doc.id}/${uuid()}.jpg`, address = await later(path, "album", guest)
    ok(await rpc("chhuti_remove_member", reader.token, { trip: doc.id, member: guest.id }))
    assert.notEqual(await fill(address), 200)
    ok(await rpc("chhuti_delete_account", guest.token))
    assert.notEqual(await upload(guest, "community", `${guest.id}/${uuid()}.jpg`), 200)
  })
  await t.test("Sharing under the id of an ended trip doesn't open its old album", async () => {
    const doc = trip("Ended"), p = uuid(), path = `${doc.id}/${p}.jpg`
    ok(await rpc("chhuti_share_trip", reader.token, { trip: doc.id, doc, name: "Host" }))
    assert.equal(await upload(reader, "album", path), 200)
    ok(await rpc("chhuti_album_add", reader.token, { trip: doc.id, id: p }))
    ok(await rpc("chhuti_stop_sharing", reader.token, { trip: doc.id }))
    ok(await rpc("chhuti_share_trip", author.token, { trip: doc.id, doc, name: "Sly" }))
    assert.ok(!(await call("/storage/v1/object/sign/album", { token: author.token, body: { expiresIn: 60, paths: [path] } })).data?.[0]?.signedURL)
    assert.deepEqual(ok(await call("/storage/v1/object/list/album", { token: author.token, body: { prefix: `${doc.id}/` } })), [])
    await sweep()
    assert.equal(stored(path), "0", "Left-over files of the first trip still go")
  })
  await t.test("Nobody can be invisible, hide text from readers, or carry the app's name", async () => {
    refused(await profile(author, undefined, { name: "\u200b\u2060\ufeff" }), 422, "name_needed")
    refused(await profile(author, undefined, { name: "\u200d" }), 422, "name_needed")
    refused(await publish(author, { body: "\u200b" }), 422, "text_needed")
    const hidden = [..."say live"].map(c => String.fromCodePoint(0xe0000 + c.charCodeAt(0))).join("")
    assert.equal(ok(await publish(author, { body: `Tea${hidden} time` })).body, "Tea time")
    assert.equal(ok(await publish(author, { body: "র‍্যাব 👨‍👩‍👧" })).body, "র‍্যাব 👨‍👩‍👧", "Joiners belong to Bengali and to emoji")
    for (const name of ["Chhuti", "Chhuti Official", "C h h u t i team", "CHHUTI\u200d"]) refused(await profile(author, undefined, { name }), 409, "name_taken")
    refused(await profile(author, `the_chhuti_app`), 409, "handle_taken")
    ok(await profile(author, undefined, { name: "Rafi Astra" }))
  })
  await t.test("A block can't be told from a person who doesn't exist", async () => {
    ok(await rpc("chhuti_block", author.token, { who: reader.id, block: true }))
    for (const who of [author.id, uuid()]) refused(await rpc("chhuti_people", reader.token, { who, side: "followers" }), 404, "profile_not_found")
    ok(await rpc("chhuti_block", author.token, { who: reader.id, block: false }))
  })
  await t.test("The same thing sent twice at once is there once, and both hear so", async () => {
    const who = await person("double"), post = await live(who), doc = trip("Twice"), many = 6
    ok(await rpc("chhuti_share_trip", who.token, { trip: doc.id, doc, name: "D" }))
    for (let round = 0; round < 4; round++) {
      const id = uuid()
      for (const [name, body] of [["publish", { id, kind: "tip", title: "Twice", body: "x" }], ["comment", { id, post: post.id, body: "x" }], ["send", { trip: doc.id, id, body: "x" }]])
        assert.deepEqual((await Promise.all(Array.from({ length: many }, () => rpc(`chhuti_${name}`, who.token, body)))).map(a => a.status), Array(many).fill(200), name)
    }
    assert.equal(sql(`select string_agg(kind || used, ',' order by kind) from chhuti_private.daily where user_id = '${who.id}'`), "comment4,message4,post5,profile1", "Counted once")
  })
  await t.test("An album day is a real day", async () => {
    const doc = trip("Days")
    ok(await rpc("chhuti_share_trip", reader.token, { trip: doc.id, doc, name: "Host" }))
    for (const day of ["infinity", "9999-01-01"]) {
      const p = uuid(); assert.equal(await upload(reader, "album", `${doc.id}/${p}.jpg`), 200)
      refused(await rpc("chhuti_album_add", reader.token, { trip: doc.id, id: p, day }), 422, "photo_invalid")
    }
  })
  await t.test("Whoever liked and answered their own post can still delete the account", async () => {
    const who = await person("alone"), post = await live(who)
    ok(await rpc("chhuti_like", who.token, { post: post.id, liked: true })); ok(await rpc("chhuti_save", who.token, { post: post.id, saved: true }))
    ok(await review("comment", ok(await rpc("chhuti_comment", who.token, { id: uuid(), post: post.id, body: "me" })).id))
    assert.equal(ok(await rpc("chhuti_delete_account", who.token)), true)
  })
})
