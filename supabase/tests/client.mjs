// A small client shared by the backend checks. It speaks the same HTTP calls as the Android app.
import assert from "node:assert/strict"

export function connect(address, key) {
  const url = address.replace(/\/$/, "")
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
  const get = (path, token) => call(`/rest/v1/${path}`, { method: "GET", token })
  const rpc = (name, token, body = {}) => call(`/rest/v1/rpc/${name}`, { token, body })
  return { call, signIn, get, rpc }
}

export const trip = (name, extra = {}) => ({
  id: crypto.randomUUID(), name, startDate: "2027-02-08", endDate: "2027-02-09",
  travellers: [{ id: "1", name: "A", kind: "Adult" }], ...extra,
})

export function refused(answer, status, message) {
  assert.equal(answer.status, status, JSON.stringify(answer.data))
  if (message) assert.equal(answer.data.message, message)
}
