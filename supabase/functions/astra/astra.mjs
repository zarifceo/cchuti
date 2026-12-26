// One request from a phone to one checked answer. Who asks, whether they may, the question, the check, the bill.
import { actions, BadRequest, CHARACTER, PART_ROOM, readFiles, TooLarge, Unusable } from "./actions.mjs"

export const MODEL = "claude-haiku-5-5"
/** The phone waits 120 seconds, the platform 150. */
const TOTAL = 100_000
/** A second try needs at least this long to be worth it. */
const AGAIN = 20_000
const BODY = 6_200_000
/** A long PDF costs more than a day of planning. Confirmations have a few pages. */
const FILE_TOKENS = 60_000
/** Above 100,000 tokens everything costs five times as much. */
const LONG_TOKENS = 95_000
/** A post of thirty busy days needs about half of this. More waits for a person, so that nobody's post eats up the day's budget. */
const REVIEW_TOKENS = 30_000
const REVIEW_PHOTOS = 8
const KEY_MINUTES = 5

const status = {
  bad_request: 400, signed_out: 401, too_large: 413, refused: 422, daily_limit: 429, slow_down: 429, budget_reached: 429,
  ai_unavailable: 502, not_configured: 503, switched_off: 503,
}
class Stop extends Error {
  constructor(code, more = {}) { super(code); this.code = code; this.more = more }
}
const reply = (body, code = 200) => Response.json(body, { status: code, headers: { "Cache-Control": "private, no-store" } })

// Dollars per million tokens are millionths of a dollar per token.
export function cost(usage) {
  const { input_tokens: fresh = 0, output_tokens: out = 0, cache_read_input_tokens: read = 0, cache_creation_input_tokens: write = 0 } = usage ?? {}
  const long = (fresh ?? 0) + (read ?? 0) + (write ?? 0) > 100_000
  const [input, output] = long ? [0.5, 2.5] : [0.1, 0.5]
  return Math.ceil((fresh ?? 0) * input + (write ?? 0) * input * 1.25 + (read ?? 0) * input * 0.1 + (out ?? 0) * output)
}

let kept = { key: "", until: 0 }
export const forgetKey = () => { kept = { key: "", until: 0 } }

/** Reads the body without letting anybody fill the memory first. */
async function readBody(req) {
  if (+(req.headers.get("content-length") ?? 0) > BODY) throw new Stop("too_large")
  const parts = []
  let size = 0
  for await (const part of req.body ?? []) {
    size += part.length
    if (size > BODY) throw new Stop("too_large")
    parts.push(part)
  }
  const bytes = new Uint8Array(size)
  let at = 0
  for (const part of parts) { bytes.set(part, at); at += part.length }
  try { return JSON.parse(new TextDecoder().decode(bytes)) } catch { throw new Stop("bad_request") }
}

/** At least as many tokens as the text can have. Bengali and Thai take far more of them than English does. */
const tokensOf = words => { const wide = words.match(/[^\x00-\x7f]/g)?.length ?? 0; return (words.length - wide) / 2 + wide * 1.5 }

const add = (sum, usage) => { for (const key of Object.keys(sum)) sum[key] += usage?.[key] ?? 0 }

export async function handle(req, env, { send = fetch, model, now = Date.now } = {}) {
  if (req.method !== "POST") return reply({ error: "bad_request" }, 405)
  const start = now()
  const left = () => TOTAL - (now() - start)
  let name = "?"

  /** A database function only the server may call. */
  async function server(rpc, body) {
    const headers = { apikey: env.service, "Content-Type": "application/json" }
    // The newer secret keys aren't tokens. The gateway turns them into one.
    if (!env.service.startsWith("sb_")) headers.Authorization = "Bearer " + env.service
    const answer = await send(`${env.project}/rest/v1/rpc/${rpc}`, { method: "POST", headers, body: JSON.stringify(body), signal: AbortSignal.timeout(10_000) })
    const value = await answer.json().catch(() => null)
    if (answer.ok) return value
    if (value?.message in status) throw new Stop(value.message, value.details ? { limit: value.details } : {})
    console.error("astra", rpc, answer.status, value?.code)
    throw new Stop("ai_unavailable")
  }

  async function caller() {
    const token = req.headers.get("authorization")?.match(/^Bearer (.+)$/)?.[1]
    // The scheduled review comes with the server's own key and belongs to nobody. Newer keys travel in "apikey" alone.
    if (token === env.service || req.headers.get("apikey") === env.service) return null
    if (!token) throw new Stop("signed_out")
    const answer = await send(env.project + "/auth/v1/user", { headers: { Authorization: "Bearer " + token, apikey: env.anon }, signal: AbortSignal.timeout(10_000) })
    if (answer.status >= 500) throw new Stop("ai_unavailable")
    const id = answer.ok ? (await answer.json()).id : null
    if (!id) throw new Stop("signed_out")
    return id
  }

  async function modelKey() {
    if (env.key) return env.key
    if (kept.key && kept.until > now()) return kept.key
    const key = await server("chhuti_astra_key", {})
    if (typeof key !== "string" || !key) throw new Stop("not_configured")
    kept = { key, until: now() + KEY_MINUTES * 60_000 }
    return key
  }

  async function reviewItem(ctx) {
    const found = await server("chhuti_review_get", { kind: ctx.kind, id: ctx.id })
    return Array.isArray(found) ? found[0] : found
  }

  /** New posts wait for anybody's review. What reports have hidden is only looked at again by the scheduled one, not whenever its author asks. */
  const waits = (item, person) => item?.status === "review" || person === null && item?.status === "hidden"

  /** What a review is about, and whether this person may ask for it. Answers with the state when there is nothing to decide here. */
  async function reviewed(ctx, person) {
    const item = await reviewItem(ctx)
    if (!item || person && item.author !== person) throw new Stop("bad_request")
    if (!waits(item, person)) return item.status
    const { author: _author, status: _status, id: _id, photos, ...content } = item
    const pictures = Array.isArray(photos) ? photos : []
    // Never decided by its first half. It stays as it is until a person has read it, and costs nothing.
    if (tokensOf(JSON.stringify(content)) > REVIEW_TOKENS || pictures.length > REVIEW_PHOTOS) {
      console.warn("astra review", ctx.kind, ctx.id, "is too long and waits for a person")
      return item.status
    }
    ctx.item = content
    ctx.files = await Promise.all(pictures.map(async path => {
      if (typeof path !== "string" || !/^[\w/-]+\.(jpe?g|png|webp)$/i.test(path)) throw new Stop("bad_request")
      const photo = await send(`${env.project}/storage/v1/object/public/community/${path}`, { signal: AbortSignal.timeout(10_000) })
      if (!photo.ok) throw new Stop("ai_unavailable")
      const bytes = new Uint8Array(await photo.arrayBuffer())
      if (bytes.length > 1_500_000) throw new Stop("too_large")
      let binary = ""
      for (let i = 0; i < bytes.length; i += 8192) binary += String.fromCharCode(...bytes.subarray(i, i + 8192))
      const type = binary.startsWith("\x89PNG") ? "image/png" : binary.startsWith("RIFF") ? "image/webp" : "image/jpeg"
      return readFiles([{ type, data: btoa(binary) }])[0]
    }))
    return null
  }

  try {
    if (!env.project || !env.anon || !env.service) throw new Stop("not_configured")
    const person = await caller()
    const input = await readBody(req)
    if (!input || typeof input !== "object" || typeof input.action !== "string" || !Object.hasOwn(actions, input.action)) throw new Stop("bad_request")
    name = input.action
    const action = actions[name]
    if (person === null && name !== "review") throw new Stop("signed_out")
    if (!["en", "bn"].includes(input.locale) || !/^20\d\d-\d\d-\d\d$/.test(input.today ?? "")) throw new Stop("bad_request")
    const ctx = action.read(input)
    ctx.locale = input.locale
    if (name === "review") {
      const settled = await reviewed(ctx, person)
      if (settled) return reply({ result: { status: settled, reason: "" }, left: null })
    }
    const key = await modelKey()

    const files = ctx.files ?? []
    const language = (ctx.language ?? input.locale) === "bn" ? "Bengali, as spoken in Bangladesh" : "English"
    /** One question. The character is the same in all of them, so it is cached on its own. The language stands last, where it is remembered best. */
    const question = (part, about, files = []) => ({
      model: MODEL,
      system: [{ type: "text", text: CHARACTER, cache_control: { type: "ephemeral" } }, { type: "text", text: `# The task\n${part.rules}`, cache_control: { type: "ephemeral" } }],
      messages: [{ role: "user", content: [...files, { type: "text", text: [`Today is ${input.today}.`, ...part.ask(about), `Write every text in ${language}${part.except ? `, except ${part.except}` : ""}.`].join("\n\n") }] }],
    })
    const request = question(action, ctx, files)
    const words = request.messages[0].content.at(-1).text
    const pdf = files.some(file => file.type === "document")
    const longest = pdf ? FILE_TOKENS : LONG_TOKENS
    const guess = tokensOf(words) + 6000 + files.length * 5000
    const again = room => Math.min(20_000, room * 1.5)
    /** The most one try can cost, and both together. */
    const once = room => Math.ceil((pdf ? longest : Math.min(guess, longest)) * 0.125 + room * 0.5)
    const tries = room => once(room) + once(again(room))
    const most = tries(action.room) + (action.parts ? action.parts.count(ctx) * tries(PART_ROOM) : 0)
    // Pictures of a post don't use up the person's file scans.
    const place = await server("chhuti_astra_reserve", { person, action: name, files: name !== "review" && files.length > 0, most })

    const used = { input_tokens: 0, output_tokens: 0, cache_read_input_tokens: 0, cache_creation_input_tokens: 0 }
    let spent = 0
    async function settle(giveBack) {
      try {
        return await server("chhuti_astra_settle", { id: place.id, give_back: giveBack, cost: spent, input: used.input_tokens, output: used.output_tokens, cache_read: used.cache_read_input_tokens, cache_write: used.cache_creation_input_tokens })
      } catch { console.error("astra", name, "not settled"); return place.left }
    }

    try {
      const client = model(key)
      const options = () => ({ timeout: Math.max(1000, left()), signal: AbortSignal.timeout(Math.max(1000, left())) })
      if (pdf || guess > longest) {
        const { input_tokens } = await client.messages.countTokens(request, options())
        if (input_tokens > longest) throw new Stop("too_large")
      }
      /** Asks until the answer is usable, twice at most. */
      async function answered(part, asked, about) {
        for (let attempt = 1, room = part.room; ; attempt++, room = again(room)) {
          const asking = now()
          const answer = await client.messages.create({
            ...asked, ...(part.think === false ? { thinking: { type: "disabled" } } : {}), max_tokens: room, output_config: { effort: part.effort, format: { type: "json_schema", schema: part.shape } },
          }, options()).catch(e => {
            // Whoever hangs up on the model still pays for what it was writing.
            if (e?.status === undefined && left() < 1000) spent += once(room)
            throw e
          })
          add(used, answer.usage)
          spent += cost(answer.usage)
          console.log("astra", name, part === action ? "" : "words", ((now() - asking) / 1000).toFixed(1) + " s", answer.usage?.output_tokens, "tokens")
          if (answer.stop_reason === "refusal") {
            // Only the kind. A kind that keeps coming back on ordinary trips is a mistake in our own question.
            console.error("astra", name, "refused", answer.stop_details?.category ?? "no category")
            throw new Stop("refused")
          }
          try {
            // "max_tokens" and "schema_enforcement_failed" both leave half an answer that must not be read.
            if (answer.stop_reason !== "end_turn") throw new Unusable(answer.stop_reason)
            const raw = JSON.parse(answer.content.findLast(block => block.type === "text")?.text ?? "")
            if (!raw || typeof raw !== "object") throw new Unusable("shape")
            return part.finish(raw, about)
          } catch (e) {
            if (!(e instanceof Unusable || e instanceof SyntaxError)) throw e
            console.error("astra", name, "unusable", e instanceof SyntaxError ? "json" : e.message || "empty")
            if (attempt > 1 || left() < AGAIN) throw new Stop("ai_unavailable")
          }
        }
      }
      let result = await answered(action, request, ctx)
      if (action.parts) {
        const parts = await Promise.allSettled(action.parts.split(ctx, result).map(part => answered(part, question(part, part.ctx), part.ctx)))
        // A plan without one day's words still leads through the city. Without any it is only a list.
        if (parts.every(part => part.status === "rejected")) throw parts[0].reason
        for (const part of parts) if (part.status === "rejected") console.error("astra", name, "without some words", part.reason?.status ?? part.reason?.message)
        result = action.parts.join(result, parts.map(part => part.status === "fulfilled" ? part.value : null))
      }
      // Two reviews of one post may run at once. The first to finish decides.
      if (name === "review") {
        const item = await reviewItem(ctx)
        if (!waits(item, person)) result = { status: item?.status ?? result.status, reason: "" }
        else await server("chhuti_review_set", { kind: ctx.kind, id: ctx.id, status: result.status, reason: result.reason })
      }
      return reply({ result, left: await settle(false) })
    } catch (e) {
      // A refusal is an answer, so it counts. Everything else is given back.
      await settle(!(e instanceof Stop && e.code === "refused"))
      if (e instanceof Stop) throw e
      // Only the kind of failure is written down. The message could quote the question.
      console.error("astra", name, "failed", e?.status ?? e?.name)
      if (e?.status === 401 || e?.status === 403) { forgetKey(); throw new Stop("not_configured") }
      if (e?.status === 413) throw new Stop("too_large")
      if (e?.status === 400 && files.length) throw new Stop("bad_request")
      throw new Stop("ai_unavailable")
    }
  } catch (e) {
    const stop = e instanceof Stop ? e : new Stop(e instanceof BadRequest ? "bad_request" : e instanceof TooLarge ? "too_large" : "ai_unavailable")
    if (!(e instanceof Stop || e instanceof BadRequest || e instanceof TooLarge)) console.error("astra", name, "error", e?.name)
    return reply({ error: stop.code, ...stop.more }, status[stop.code])
  }
}
