// Checks a deployed project over HTTPS with two disposable, already-confirmed staging accounts.
// It never runs in CI. Account A is permanently deleted when DELETE_ACCOUNT_A=yes.
//
//   SUPABASE_URL=… SUPABASE_PUBLISHABLE_KEY=… \
//   QA_A_EMAIL=… QA_A_PASSWORD=… QA_B_EMAIL=… QA_B_PASSWORD=… \
//   node --test supabase/tests/hosted-account.mjs
import test from "node:test"
import assert from "node:assert/strict"

const need = name => process.env[name] || assert.fail(`Set ${name}`)
const url = need("SUPABASE_URL").replace(/\/$/, "")
const key = need("SUPABASE_PUBLISHABLE_KEY")
assert.match(key, /^sb_publishable_/, "Only the publishable client key belongs in this check")

async function call(path, { method = "POST", token, body, headers = {} } = {}) {
  const response = await fetch(url + path, {
    method,
    headers: { apikey: key, "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}), ...headers },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  const text = await response.text()
  let data = null
  try { data = text ? JSON.parse(text) : null } catch { data = text }
  return { status: response.status, data }
}
const signIn = (email, password) => call("/auth/v1/token?grant_type=password", { body: { email, password } })
const table = "/rest/v1/chhuti_backups"
const trip = (name, extra = {}) => ({
  id: crypto.randomUUID(), name, startDate: "2027-02-08", endDate: "2027-02-09",
  travellers: [{ id: "1", name: "A", kind: "Adult" }], ...extra,
})

let a, b
test("Email sign-up is on and requires confirmation", async () => {
  const { status, data } = await call("/auth/v1/settings", { method: "GET" })
  assert.equal(status, 200)
  assert.equal(data.external.email, true)
  assert.equal(data.disable_signup, false)
  assert.equal(data.mailer_autoconfirm, false)
  assert.equal(data.external.anonymous_users, false)
})
test("Signed-out callers reach nothing private", async () => {
  assert.notEqual((await call(`${table}?select=id`, { method: "GET" })).status, 200)
  assert.notEqual((await call(table, { body: { payload: trip("anon") } })).status, 201)
  assert.notEqual((await call("/rest/v1/rpc/chhuti_delete_account", { body: {} })).status, 200)
  assert.notEqual((await call("/rest/v1/rpc/chhuti_place_quota", { body: {} })).status, 200)
})
test("Password sign-in works and a wrong password is refused", async () => {
  const wrong = await signIn(need("QA_A_EMAIL"), "definitely-not-the-password")
  assert.equal(wrong.status, 400)
  assert.equal(wrong.data.error_code, "invalid_credentials")
  a = await signIn(need("QA_A_EMAIL"), need("QA_A_PASSWORD"))
  b = await signIn(need("QA_B_EMAIL"), need("QA_B_PASSWORD"))
  assert.equal(a.status, 200)
  assert.equal(b.status, 200)
  assert.notEqual(a.data.user.id, b.data.user.id)
})
test("A session renews from its refresh token", async () => {
  const renewed = await call("/auth/v1/token?grant_type=refresh_token", { body: { refresh_token: a.data.refresh_token } })
  assert.equal(renewed.status, 200)
  assert.equal(renewed.data.user.id, a.data.user.id)
  assert.ok(renewed.data.expires_in > 0)
  a = renewed
  const bogus = await call("/auth/v1/token?grant_type=refresh_token", { body: { refresh_token: "not-a-token" } })
  assert.equal(bogus.status, 400)
})
test("Snapshots belong to one account", async () => {
  const [A, B] = [a.data.access_token, b.data.access_token]
  assert.equal((await call(table, { token: A, body: { payload: trip("Private to A") } })).status, 201)
  const mine = await call(`${table}?select=id,owner_id,name:payload-%3E%3Ename&order=created_at.desc`, { method: "GET", token: A })
  assert.equal(mine.status, 200)
  assert.ok(mine.data.length >= 1)
  assert.ok(mine.data.every(row => row.owner_id === a.data.user.id))
  const id = mine.data[0].id
  assert.deepEqual((await call(`${table}?select=payload&id=eq.${id}`, { method: "GET", token: B })).data, [])
  assert.deepEqual((await call(`${table}?id=eq.${id}`, { method: "DELETE", token: B, headers: { Prefer: "return=representation" } })).data, [])
  assert.equal((await call(`${table}?select=id&id=eq.${id}`, { method: "GET", token: A })).data.length, 1)
  const forged = await call(table, { token: B, body: { payload: trip("Forged"), owner_id: a.data.user.id } })
  assert.ok([401, 403].includes(forged.status), `Forged owner returned ${forged.status}`)
  const edited = await call(`${table}?id=eq.${id}`, { method: "PATCH", token: A, body: { payload: trip("Edited") } })
  assert.ok([401, 403].includes(edited.status), `Snapshots must be immutable, got ${edited.status}`)
})
test("Malformed and oversized snapshots are refused", async () => {
  const token = a.data.access_token
  assert.equal((await call(table, { token, body: { payload: { name: "No dates" } } })).status, 400)
  assert.equal((await call(table, { token, body: { payload: trip("Huge", { memo: "x".repeat(1_100_000) }) } })).status, 400)
})
test("Place look-ups stop at the daily limit for one account only", async () => {
  const answers = []
  for (let i = 0; i < 21; i++) answers.push((await call("/rest/v1/rpc/chhuti_place_quota", { token: b.data.access_token, body: {} })).data)
  assert.equal(answers.at(-1), false)
  assert.equal((await call("/rest/v1/rpc/chhuti_place_quota", { token: a.data.access_token, body: {} })).data, true)
})
test("Signing out ends the session", async () => {
  const other = await signIn(need("QA_B_EMAIL"), need("QA_B_PASSWORD"))
  assert.equal((await call("/auth/v1/logout?scope=local", { token: other.data.access_token })).status, 204)
  const reuse = await call("/auth/v1/token?grant_type=refresh_token", { body: { refresh_token: other.data.refresh_token } })
  assert.equal(reuse.status, 400)
})
test("Deleting an account removes its data and nothing else", { skip: process.env.DELETE_ACCOUNT_A !== "yes" }, async () => {
  const [A, B] = [a.data.access_token, b.data.access_token]
  assert.equal((await call(table, { token: B, body: { payload: trip("Private to B") } })).status, 201)
  const deleted = await call("/rest/v1/rpc/chhuti_delete_account", { token: A, body: {} })
  assert.equal(deleted.status, 200)
  assert.equal(deleted.data, true)
  assert.equal((await signIn(need("QA_A_EMAIL"), need("QA_A_PASSWORD"))).status, 400)
  assert.equal((await call("/auth/v1/token?grant_type=refresh_token", { body: { refresh_token: a.data.refresh_token } })).status, 400)
  assert.deepEqual((await call(`${table}?select=id`, { method: "GET", token: A })).data, [])
  assert.ok((await call(`${table}?select=id`, { method: "GET", token: B })).data.length >= 1)
})
