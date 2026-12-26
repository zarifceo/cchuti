// Removes photos nothing points to any more, through the Storage API, because that is the only way that also deletes the file.
// It takes no instructions: the database alone decides what is left over, and at most twice a minute. So it needs no
// session, which also lets a phone call it right after its account was deleted.
const PAUSE = 30

export async function tidy(request, env, send = fetch) {
  if (request.method !== "POST") return Response.json({ error: "bad_request" }, { status: 405 })
  if (!env.project || !env.key) return Response.json({ error: "not_configured" }, { status: 503 })
  // Newer keys (sb_secret_…) aren't tokens and only go into apikey.
  const headers = { apikey: env.key, "Content-Type": "application/json", ...(env.key.startsWith("sb_") ? {} : { Authorization: `Bearer ${env.key}` }) }
  const call = async (path, method, body) => {
    const answer = await send(env.project + path, { method, headers, body: JSON.stringify(body), signal: AbortSignal.timeout(15_000) })
    if (!answer.ok) { await answer.body?.cancel(); throw new Error(`HTTP ${answer.status}`) }
    return answer.json()
  }
  try {
    const files = await call("/rest/v1/rpc/chhuti_orphans", "POST", { most: 300, pause: env.pause ?? PAUSE })
    let removed = 0
    for (const bucket of new Set(files.map(f => f.bucket)))
      removed += (await call(`/storage/v1/object/${bucket}`, "DELETE", { prefixes: files.filter(f => f.bucket === bucket).map(f => f.path) })).length
    return Response.json({ removed })
  } catch {
    return Response.json({ error: "unavailable" }, { status: 502 })
  }
}
