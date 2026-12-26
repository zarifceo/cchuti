// Shares one trip between the two disposable staging accounts of a deployed project, then removes it again.
// It never runs in CI. It needs the same variables as hosted-account.mjs.
import test, { after } from "node:test"
import assert from "node:assert/strict"
import { connect, refused, trip } from "./client.mjs"

const need = name => process.env[name] || assert.fail(`Set ${name}`)
const { signIn, get, rpc, call } = connect(need("SUPABASE_URL").replace(/\/$/, ""), need("SUPABASE_PUBLISHABLE_KEY"))
const id = crypto.randomUUID()
const doc = { ...trip("Hosted sharing check"), id }
let a, b
const enter = async (email, password) => {
  const { status, data } = await signIn(email, password)
  assert.equal(status, 200)
  return { id: data.user.id, token: data.access_token }
}
const read = who => get(`chhuti_trips?select=revision,doc&id=eq.${id}`, who.token)
const push = (who, expected, change) => rpc("chhuti_push_trip", who.token, { trip: id, expected, doc: { ...doc, ...change }, changes: [] })

after(async () => { if (a) await rpc("chhuti_stop_sharing", a.token, { trip: id }) })

test("Two accounts plan one trip", async t => {
  a = await enter(need("QA_A_EMAIL"), need("QA_A_PASSWORD"))
  b = await enter(need("QA_B_EMAIL"), need("QA_B_PASSWORD"))
  await t.test("Sharing twice gives one trip", async () => {
    for (let i = 0; i < 2; i++) assert.equal((await rpc("chhuti_share_trip", a.token, { trip: id, doc, name: "A" })).data, 1)
    assert.deepEqual((await read(b)).data, [])
  })
  await t.test("A visitor without an account gets nothing", async () => {
    for (const table of ["chhuti_trips", "chhuti_members", "chhuti_invites", "chhuti_history"]) assert.ok((await call(`/rest/v1/${table}?select=*`, { method: "GET" })).status >= 400, table)
    assert.ok((await call("/rest/v1/rpc/chhuti_join_trip", { body: { code: "X", name: "X" } })).status >= 400)
  })
  let code
  await t.test("The other joins with a code, edits, and a late edit is refused", async () => {
    code = (await rpc("chhuti_create_invite", a.token, { trip: id, role: "editor" })).data
    assert.match(code, /^[0-9A-Z]{10}$/)
    assert.deepEqual((await rpc("chhuti_join_trip", b.token, { code: code.toLowerCase(), name: "B" })).data, [{ trip_id: id, role: "editor" }])
    assert.equal((await push(b, 1, { memo: "from B" })).data, 2)
    refused(await push(a, 1, { memo: "late" }), 409, "stale")
    assert.equal((await read(a)).data[0].doc.memo, "from B")
  })
  await t.test("A viewer cannot write", async () => {
    assert.equal((await rpc("chhuti_set_role", a.token, { trip: id, member: b.id, role: "viewer" })).status, 204)
    refused(await push(b, 2, {}), 403, "not_allowed")
  })
  await t.test("Somebody removed is out, and an old code does not help", async () => {
    code = (await rpc("chhuti_create_invite", a.token, { trip: id, role: "editor" })).data
    assert.equal((await rpc("chhuti_remove_member", a.token, { trip: id, member: b.id })).data, true)
    assert.deepEqual((await read(b)).data, [])
    assert.equal((await rpc("chhuti_join_trip", b.token, { code, name: "B" })).data[0].role, "invite_not_found")
  })
  await t.test("Stopping removes the shared copy", async () => {
    assert.equal((await rpc("chhuti_stop_sharing", a.token, { trip: id })).data, true)
    assert.deepEqual((await read(a)).data, [])
    a = null
  })
})
