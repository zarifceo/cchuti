// Exercises the whole backend on the local stack as five separate phones. Start it with `supabase start`, then:
//   SUPABASE_PUBLISHABLE_KEY=$(supabase status -o json | jq -r .PUBLISHABLE_KEY) node --test supabase/tests/local-stack.test.mjs
// Accounts are created through the real sign-up flow, reading codes from the stack's own test mailbox.
import test, { before } from "node:test"
import assert from "node:assert/strict"
import { execFileSync } from "node:child_process"
import { connect, refused, trip } from "./client.mjs"

const url = process.env.SUPABASE_URL || "http://127.0.0.1:54321"
const mailbox = process.env.MAILPIT_URL || "http://127.0.0.1:54324"
const database = process.env.DB_CONTAINER || "supabase_db_chhuti"
assert.match(url, /^http:\/\/(127\.0\.0\.1|localhost)[:/]/, "These checks create and delete accounts. Run them on the local stack only")
const key = process.env.SUPABASE_PUBLISHABLE_KEY || assert.fail("Set SUPABASE_PUBLISHABLE_KEY")
const { call, signIn, get, rpc } = connect(url, key)
const run = Date.now().toString(36)
const password = "a-long-test-password"
const sql = text => execFileSync("docker", ["exec", "-i", database, "psql", "-U", "postgres", "-X", "-q", "-t", "-A", "-v", "ON_ERROR_STOP=1"], { input: text, encoding: "utf8" }).trim()

async function code(email, subject) {
  for (let i = 0; i < 40; i++) {
    const found = await (await fetch(`${mailbox}/api/v1/search?query=${encodeURIComponent(`to:"${email}" subject:"${subject}"`)}`)).json()
    if (found.messages?.length) {
      const message = await (await fetch(`${mailbox}/api/v1/message/${found.messages[0].ID}`)).json()
      return { code: message.HTML.match(/>\s*(\d{6})\s*</)?.[1], message }
    }
    await new Promise(done => setTimeout(done, 100))
  }
  assert.fail(`No email for ${email}`)
}
async function join(name) {
  const email = `${name}-${run}@example.test`
  assert.equal((await call("/auth/v1/signup", { body: { email, password } })).status, 200)
  const verified = await call("/auth/v1/verify", { body: { type: "signup", email, token: (await code(email, "your Chhuti code")).code } })
  assert.equal(verified.status, 200, JSON.stringify(verified.data))
  return { email, id: verified.data.user.id, token: verified.data.access_token, refresh: verified.data.refresh_token }
}

// For a few seconds after a start, Auth still sends its built-in message instead of the project's templates.
before(async () => {
  for (let i = 0; i < 5; i++) {
    const email = `warm-${i}-${run}@example.test`
    await call("/auth/v1/signup", { body: { email, password } })
    if (await code(email, "your Chhuti code").catch(() => null)) return
  }
  assert.fail("The local stack is not using the project's email templates")
})

test("Account emails", async t => {
  const email = `new-${run}@example.test`
  await t.test("Sign-up sends a code, and the account stays closed until it is entered", async () => {
    const created = await call("/auth/v1/signup", { body: { email, password } })
    assert.equal(created.status, 200)
    assert.equal(created.data.access_token, undefined)
    refused(await signIn(email, password), 400)
    assert.equal((await signIn(email, password)).data.error_code, "email_not_confirmed")
  })
  await t.test("The message carries a readable code and no link, in both languages", async () => {
    const mail = await code(email, "your Chhuti code")
    assert.match(mail.code, /^\d{6}$/)
    assert.ok(mail.message.Subject.startsWith(mail.code))
    assert.match(mail.message.HTML, /[\u0980-\u09ff]/)
    assert.doesNotMatch(mail.message.HTML, /href=/)
  })
  await t.test("A wrong code is refused and the right one signs in", async () => {
    const sent = (await code(email, "your Chhuti code")).code
    const wrong = await call("/auth/v1/verify", { body: { type: "signup", email, token: sent === "000000" ? "111111" : "000000" } })
    assert.equal(wrong.status, 403)
    assert.equal(wrong.data.error_code, "otp_expired")
    const right = await call("/auth/v1/verify", { body: { type: "signup", email, token: sent } })
    assert.equal(right.status, 200)
    assert.ok(right.data.access_token && right.data.refresh_token)
    assert.equal((await signIn(email, password)).status, 200)
  })
  await t.test("Signing up twice does not reveal that the address has an account", async () => {
    const again = await call("/auth/v1/signup", { body: { email, password: "another-password" } })
    assert.equal(again.status, 200)
    assert.deepEqual(again.data.identities, [])
    assert.equal((await signIn(email, "another-password")).status, 400)
  })
  await t.test("A recovery code allows a new password and retires the old one", async () => {
    assert.equal((await call("/auth/v1/recover", { body: { email } })).status, 200)
    const sent = (await code(email, "Reset your Chhuti password")).code
    const session = await call("/auth/v1/verify", { body: { type: "recovery", email, token: sent } })
    assert.equal(session.status, 200, JSON.stringify(session.data))
    assert.equal((await call("/auth/v1/user", { method: "PUT", token: session.data.access_token, body: { password: "a-brand-new-password" } })).status, 200)
    assert.equal((await signIn(email, password)).status, 400)
    assert.equal((await signIn(email, "a-brand-new-password")).status, 200)
    refused(await call("/auth/v1/verify", { body: { type: "recovery", email, token: sent } }), 403)
  })
  await t.test("Recovery gives the same answer for an unknown address", async () => {
    assert.equal((await call("/auth/v1/recover", { body: { email: `nobody-${run}@example.test` } })).status, 200)
  })
})

test("Backups stop at 100 for one account", async () => {
  const me = await join("backups")
  sql(`insert into public.chhuti_backups(owner_id, payload) select '${me.id}', '${JSON.stringify(trip("Old"))}'::jsonb from generate_series(1, 99);`)
  const add = () => call("/rest/v1/chhuti_backups", { token: me.token, body: { payload: trip("New") } })
  const answers = (await Promise.all([add(), add(), add()])).map(a => a.status).sort()
  assert.deepEqual(answers, [201, 409, 409])
  refused(await add(), 409, "backup_limit")
})

test("Shared trips", async t => {
  const owner = await join("owner"), editor = await join("editor"), viewer = await join("viewer"), outsider = await join("outsider")
  const doc = trip("Krabi together", { days: [{ date: "2027-02-08", title: "Arrive" }] })
  const id = doc.id
  const push = (who, expected, change, changes = []) => rpc("chhuti_push_trip", who.token, { trip: id, expected, doc: { ...doc, ...change }, changes })
  const read = async who => (await get(`chhuti_trips?select=revision,doc,updated_by&id=eq.${id}`, who.token)).data
  const invite = async role => (await rpc("chhuti_create_invite", owner.token, { trip: id, role })).data
  const accept = (who, value, name = "Someone") => rpc("chhuti_join_trip", who.token, { code: value, name })

  await t.test("Signed-out callers reach nothing", async () => {
    for (const table of ["chhuti_trips", "chhuti_members", "chhuti_invites", "chhuti_history"]) assert.notEqual((await get(`${table}?select=*`)).status, 200)
    for (const name of ["chhuti_share_trip", "chhuti_join_trip", "chhuti_push_trip", "chhuti_stop_sharing"]) assert.notEqual((await rpc(name)).status, 200)
  })
  await t.test("Sharing is safe to repeat and starts at revision 1", async () => {
    const first = await rpc("chhuti_share_trip", owner.token, { trip: id, doc, name: " Rafi " })
    assert.equal(first.status, 200, JSON.stringify(first.data))
    assert.equal(first.data, 1)
    assert.equal((await rpc("chhuti_share_trip", owner.token, { trip: id, doc, name: "Rafi" })).data, 1)
    assert.equal((await get(`chhuti_members?select=role,name&trip_id=eq.${id}`, owner.token)).data[0].name, "Rafi")
  })
  await t.test("An outsider can neither see, change nor claim it", async () => {
    assert.deepEqual(await read(outsider), [])
    refused(await push(outsider, 1, {}), 404, "trip_not_found")
    refused(await rpc("chhuti_share_trip", outsider.token, { trip: id, doc, name: "X" }), 409, "trip_taken")
    refused(await rpc("chhuti_stop_sharing", outsider.token, { trip: id }), 404, "trip_not_found")
    refused(await rpc("chhuti_create_invite", outsider.token, { trip: id, role: "editor" }), 404, "trip_not_found")
    refused(await rpc("chhuti_remove_member", outsider.token, { trip: id, member: owner.id }), 404, "trip_not_found")
  })
  await t.test("Tables cannot be written directly, even by the owner", async () => {
    const forged = await call("/rest/v1/chhuti_members", { token: owner.token, body: { trip_id: id, user_id: outsider.id, role: "editor", name: "X" } })
    assert.equal(forged.status, 403)
    assert.equal((await call(`/rest/v1/chhuti_trips?id=eq.${id}`, { method: "PATCH", token: owner.token, body: { revision: 9 } })).status, 403)
    assert.equal((await call(`/rest/v1/chhuti_trips?id=eq.${id}`, { method: "DELETE", token: owner.token })).status, 403)
    refused(await get("chhuti_invites?select=code_hash", owner.token), 403)
  })
  await t.test("Private helpers are not reachable through the API", async () => {
    for (const name of ["my_role", "my_trips", "remember", "require_role"]) assert.equal((await rpc(name, owner.token, { trip: id })).status, 404)
  })
  await t.test("Invites carry a role and work with sloppy typing", async () => {
    const forEditor = await invite("editor"), forViewer = await invite("viewer")
    assert.match(forEditor, /^[0-9A-HJKMNP-TV-Z]{10}$/)
    const joined = await accept(editor, ` ${forEditor.slice(0, 5).toLowerCase()}-${forEditor.slice(5)} `, "Nila")
    assert.deepEqual(joined.data, [{ trip_id: id, role: "editor" }])
    assert.deepEqual((await accept(viewer, forViewer, "Abba")).data, [{ trip_id: id, role: "viewer" }])
    assert.deepEqual((await accept(editor, forViewer, "Nila")).data, [{ trip_id: id, role: "editor" }], "Joining again must not change a role")
    const members = (await get(`chhuti_members?select=name,role&trip_id=eq.${id}&order=joined_at`, viewer.token)).data
    assert.deepEqual(members.map(m => `${m.name}:${m.role}`), ["Rafi:owner", "Nila:editor", "Abba:viewer"])
  })
  await t.test("Joining needs a name, and a wrong or expired code is refused", async () => {
    const value = await invite("viewer")
    assert.equal((await accept(outsider, value, "  ")).data[0].role, "name_needed")
    assert.equal((await accept(outsider, "0000000000")).data[0].role, "invite_not_found")
    sql(`update public.chhuti_invites set expires_at = now() - interval '1 second' where trip_id = '${id}';`)
    assert.equal((await accept(outsider, value)).data[0].role, "invite_not_found")
  })
  await t.test("A viewer reads everything and changes nothing", async () => {
    assert.equal((await read(viewer))[0].doc.name, "Krabi together")
    refused(await push(viewer, 1, { name: "Hijacked" }), 403, "not_allowed")
    refused(await rpc("chhuti_create_invite", viewer.token, { trip: id, role: "editor" }), 403, "not_allowed")
    refused(await rpc("chhuti_set_role", viewer.token, { trip: id, member: viewer.id, role: "editor" }), 403, "not_allowed")
    refused(await rpc("chhuti_remove_member", viewer.token, { trip: id, member: editor.id }), 403, "not_allowed")
    refused(await rpc("chhuti_stop_sharing", viewer.token, { trip: id }), 403, "not_allowed")
    assert.deepEqual((await get("chhuti_invites?select=id", viewer.token)).data, [])
  })
  await t.test("An editor changes the plan but not the group", async () => {
    assert.equal((await push(editor, 1, { memo: "from the editor" }, [{ kind: "memo" }])).data, 2)
    refused(await rpc("chhuti_create_invite", editor.token, { trip: id, role: "viewer" }), 403, "not_allowed")
    refused(await rpc("chhuti_remove_member", editor.token, { trip: id, member: viewer.id }), 403, "not_allowed")
    const seen = (await read(owner))[0]
    assert.equal(seen.doc.memo, "from the editor")
    assert.equal(seen.updated_by, editor.id)
  })
  await t.test("An edit on an old revision is refused with the current one", async () => {
    const stale = await push(owner, 1, { memo: "too late" })
    refused(stale, 409, "stale")
    assert.equal(stale.data.details, "2")
    assert.equal((await read(owner))[0].doc.memo, "from the editor")
  })
  await t.test("Of many simultaneous edits exactly one wins", async () => {
    const answers = await Promise.all(Array.from({ length: 8 }, (_, i) => push(i % 2 ? owner : editor, 2, { memo: `race ${i}` })))
    assert.equal(answers.filter(a => a.status === 200).length, 1)
    assert.equal(answers.filter(a => a.status === 409 && a.data.message === "stale").length, 7)
    assert.equal((await read(owner))[0].revision, 3)
  })
  await t.test("Malformed and oversized plans are refused", async () => {
    refused(await rpc("chhuti_push_trip", owner.token, { trip: id, expected: 3, doc: { name: "No dates" } }), 422, "trip_invalid")
    refused(await push(owner, 3, { memo: "x".repeat(600_000) }), 422, "trip_invalid")
    refused(await push(owner, 3, {}, "not a list"), 422, "trip_invalid")
    assert.equal((await read(owner))[0].revision, 3)
  })
  await t.test("History groups one person's session and keeps the latest forty", async () => {
    let revision = 3
    for (let i = 0; i < 4; i++) assert.equal((await push(owner, revision, { memo: `draft ${i}` }, [{ kind: "memo", i }])).data, ++revision)
    const rows = (await get(`chhuti_history?select=revision,author_id,changes&trip_id=eq.${id}&order=revision.desc`, owner.token)).data
    assert.equal(rows[0].revision, 7)
    assert.equal(rows[0].changes.length >= 4, true)
    assert.equal(rows.at(-1).revision, 1, "The first version is always kept while it fits")
    assert.ok(rows.length <= 4)
    for (let i = 0; i < 44; i++) assert.equal((await push(i % 2 ? owner : editor, revision, { memo: `turn ${i}` })).data, ++revision)
    assert.equal((await get(`chhuti_history?select=revision&trip_id=eq.${id}`, owner.token)).data.length, 40)
  })
  await t.test("Someone removed loses access at once, even to history", async () => {
    const known = (await rpc("chhuti_create_invite", owner.token, { trip: id, role: "editor" })).data
    assert.equal((await rpc("chhuti_remove_member", owner.token, { trip: id, member: viewer.id })).data, true)
    assert.equal((await rpc("chhuti_join_trip", viewer.token, { code: known, name: "Back" })).data[0].role, "invite_not_found", "An old code must not let them back in")
    assert.deepEqual(await read(viewer), [])
    assert.deepEqual((await get("chhuti_history?select=revision", viewer.token)).data, [])
    assert.deepEqual((await get("chhuti_members?select=user_id", viewer.token)).data, [])
  })
  await t.test("A role change applies immediately", async () => {
    const at = (await read(owner))[0].revision
    await rpc("chhuti_create_invite", owner.token, { trip: id, role: "editor" })
    assert.equal((await rpc("chhuti_set_role", owner.token, { trip: id, member: editor.id, role: "viewer" })).status, 204)
    assert.deepEqual((await get(`chhuti_invites?select=id&trip_id=eq.${id}`, owner.token)).data, [], "They could leave and rejoin as an editor")
    refused(await push(editor, at, {}), 403, "not_allowed")
    assert.equal((await rpc("chhuti_set_role", owner.token, { trip: id, member: editor.id, role: "editor" })).status, 204)
    assert.equal((await push(editor, at, { memo: "back again" })).data, at + 1)
    refused(await rpc("chhuti_set_role", owner.token, { trip: id, member: outsider.id, role: "editor" }), 404, "member_not_found")
    refused(await rpc("chhuti_set_role", owner.token, { trip: id, member: editor.id, role: "admin" }), 422, "role_invalid")
  })
  await t.test("The owner hands the trip over before leaving", async () => {
    refused(await rpc("chhuti_remove_member", owner.token, { trip: id, member: owner.id }), 409, "owner_must_hand_over")
    assert.equal((await rpc("chhuti_set_role", owner.token, { trip: id, member: editor.id, role: "owner" })).status, 204)
    const roles = (await get(`chhuti_members?select=user_id,role&trip_id=eq.${id}`, owner.token)).data
    assert.deepEqual(roles.filter(m => m.role === "owner").map(m => m.user_id), [editor.id])
    refused(await rpc("chhuti_stop_sharing", owner.token, { trip: id }), 403, "not_allowed")
    assert.equal((await rpc("chhuti_remove_member", owner.token, { trip: id, member: owner.id })).data, true)
    assert.deepEqual(await read(owner), [])
  })
  await t.test("Names can be changed by their owner only", async () => {
    assert.equal((await rpc("chhuti_rename_me", editor.token, { trip: id, name: "Nila R" })).status, 204)
    refused(await rpc("chhuti_rename_me", editor.token, { trip: id, name: " " }), 422, "name_needed")
    refused(await rpc("chhuti_rename_me", outsider.token, { trip: id, name: "X" }), 404, "trip_not_found")
  })
  await t.test("Guessing codes is limited", async () => {
    const answers = []
    for (let i = 0; i < 24; i++) answers.push((await accept(outsider, `GUESS${String(i).padStart(5, "0")}`)).data[0].role)
    assert.equal(answers.at(-1), "too_many_attempts")
  })
  await t.test("Newcomers don't see what was taken out before they joined", async () => {
    // The last versions become an hour old, as they would be in real life.
    sql(`update public.chhuti_history set saved_at = saved_at - interval '1 hour' where trip_id = '${id}';`)
    const value = (await rpc("chhuti_create_invite", editor.token, { trip: id, role: "editor" })).data
    assert.equal((await accept(owner, value, "Rafi")).data[0].role, "editor")
    const versions = person => get(`chhuti_history?select=revision&trip_id=eq.${id}`, person.token)
    assert.deepEqual((await versions(owner)).data, [])
    assert.ok((await versions(editor)).data.length > 1, "The owner sees every version")
    const at = (await read(owner))[0].revision
    assert.equal((await push(owner, at, { memo: "since I joined" })).data, at + 1)
    assert.deepEqual((await versions(owner)).data.map(r => r.revision), [at + 1])
  })
  await t.test("A document nested deeper than any trip is refused", async () => {
    const at = (await read(editor))[0].revision
    const deep = levels => { let value = 1; for (let i = 0; i < levels; i++) value = { a: value }; return value }
    refused(await push(editor, at, { extra: deep(200) }), 422, "trip_invalid")
    assert.equal((await push(editor, at, { extra: deep(10) })).data, at + 1, "Newer versions may add a level or two")
  })
  await t.test("Deleting an account takes its comments and votes out of other people's trips", async () => {
    const at = (await read(owner))[0].revision
    const says = (by, text) => ({ id: text, by: by.id, name: "x", text, at: 1 })
    assert.equal((await push(owner, at, {
      comments: [says(owner, "mine"), says(editor, "yours")],
      travellers: [{ id: "1", name: "Rafi", kind: "Adult", member: owner.id }, { id: "2", name: "Nila", kind: "Adult", member: editor.id }],
      stops: [{ id: "s", place: { name: "P", area: "", lat: 1, lon: 1 }, votes: { [owner.id]: 1, [editor.id]: -1 } }],
      polls: [{ id: "p", question: "?", options: [], votes: { [owner.id]: "a", [editor.id]: "b" } }],
    })).data, at + 1)
  })
  await t.test("Deleting an account keeps other people's trips and ends its own", async () => {
    const theirs = trip("Owner's second trip")
    assert.equal((await rpc("chhuti_share_trip", owner.token, { trip: theirs.id, doc: theirs, name: "Rafi" })).data, 1)
    const value = (await rpc("chhuti_create_invite", owner.token, { trip: theirs.id, role: "editor" })).data
    assert.equal((await accept(editor, value, "Nila")).data[0].role, "editor")
    assert.equal((await rpc("chhuti_delete_account", owner.token)).data, true)
    assert.deepEqual((await get(`chhuti_trips?select=id&id=eq.${theirs.id}`, editor.token)).data, [])
    assert.equal((await read(editor)).length, 1, "The trip that was handed over must survive")
    const [left] = await read(editor)
    assert.equal(left.updated_by, null)
    const kept = (await get(`chhuti_trips?select=doc&id=eq.${id}`, editor.token)).data[0].doc
    assert.deepEqual(kept.comments.map(c => c.text), ["yours"])
    assert.deepEqual(kept.stops[0].votes, { [editor.id]: -1 })
    assert.deepEqual(kept.polls[0].votes, { [editor.id]: "b" })
    assert.deepEqual(kept.travellers.map(p => [p.name, p.member ?? null]), [["Rafi", null], ["Nila", editor.id]])
    assert.equal(sql(`select count(*) from public.chhuti_history where trip_id = '${id}' and doc::text like '%${owner.id}%';`), "0")
  })
  await t.test("Stopping removes the shared copy, history and invites", async () => {
    assert.equal((await rpc("chhuti_create_invite", editor.token, { trip: id, role: "viewer" })).status, 200)
    assert.equal((await rpc("chhuti_stop_sharing", editor.token, { trip: id })).data, true)
    assert.equal(sql(`select (select count(*) from public.chhuti_trips where id = '${id}') + (select count(*) from public.chhuti_members where trip_id = '${id}')
      + (select count(*) from public.chhuti_history where trip_id = '${id}') + (select count(*) from public.chhuti_invites where trip_id = '${id}');`), "0")
  })
})
