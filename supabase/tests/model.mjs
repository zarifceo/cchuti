// Stands in for the Messages API, so that nothing here needs a key or costs money. It refuses the requests the real
// service would refuse for claude-haiku-5-5, answers in the shape it was asked for, and fails on demand.
//   node supabase/tests/model.mjs 8790        then point ANTHROPIC_BASE_URL at it
//   curl -d '["refusal","error529"]' localhost:8790/next   makes the next two answers fail that way
import { createServer } from "node:http"
import { pathToFileURL } from "node:url"

const bengali = body => /in Bengali|into Bengali/.test(JSON.stringify(body.messages))
const words = body => bengali(body)
  ? { short: "সকালের হাঁটা", long: "সকাল নয়টার আগে গেলে রোদ কম থাকে। হালাল খাবারের কথা দোকানে জিজ্ঞেস করে নিন।", item: "হালকা ছাতা" }
  : { short: "A slow morning", long: "Go before nine, the steps have no shade. Ask at the counter whether the meat is halal.", item: "A light umbrella" }

/** The frames of a request, by name. */
export function frames(body) {
  const said = body.messages.at(-1).content.filter(block => block.type === "text").map(block => block.text).join("\n\n")
  return Object.fromEntries([...said.matchAll(/<data name="([\w-]+)">\n(.*)\n<\/data>/g)].map(([, name, json]) => [name, JSON.parse(json)]))
}

/** Which action a request belongs to, told by the shape it wants back. */
export function actionOf(body) {
  const has = Object.keys(body.output_config.format.schema.properties)
  const is = (...keys) => keys.every(key => has.includes(key))
  return is("days", "unmet") ? "plan" : is("days") ? "planDays" : is("intro", "packing") ? "planIntro" : is("picks") ? "match" : is("reply") ? "guide" : is("score") ? "check" : is("bookings") ? "import" : is("merchant") ? "receipt" :
    is("about") ? "place" : is("lines") ? "read" : is("phrases") ? "phrases" : is("story") ? "recap" : "review"
}

const answers = {
  plan(body, sloppy) {
    const { trip, brief, places } = frames(body)
    const each = { easy: 2, balanced: 3, full: 5 }[brief.pace]
    const rest = [...places]
    const days = trip.days.map(day => {
      const own = rest.filter(place => !day.city || place.city === day.city).slice(0, each)
      own.forEach(place => rest.splice(rest.indexOf(place), 1))
      return { date: day.date, stops: own.map((place, i) => ({ id: place.id, time: ["09:00", "11:30", "15:00", "17:30", "20:00"][i], minutes: place.minutes ?? 60 })) }
    })
    if (sloppy) {
      days[0].stops.push({ id: "p999", time: "10:00", minutes: 60 }, { ...days[0].stops[0] })
      for (const stop of days[0].stops) Object.assign(stop, { time: "09:00", minutes: 9000 })
      days.push({ date: "2031-01-01", stops: [{ id: places.at(-1).id, time: "25:00", minutes: -5 }] })
    }
    return { days, unmet: "" }
  },
  planDays(body) {
    const w = words(body)
    return { days: frames(body).plan.map(day => ({ date: day.date, title: w.short, note: w.long, stops: day.stops.map(stop => ({ id: stop.id, why: w.long })) })) }
  },
  planIntro: body => ({ title: words(body).short, intro: words(body).long, tips: [words(body).long], packing: [words(body).item, words(body).item] }),
  match(body, sloppy) {
    const { options } = frames(body)
    const w = words(body)
    const picks = options.map(option => ({ id: option.id, headline: w.short, why: w.long, watch: w.long }))
    return { intro: w.long, picks: sloppy ? [{ ...picks[0], id: "atlantis" }, ...picks.map(pick => ({ ...pick, why: "You don't need a visa. The food is good." }))] : picks.filter((_, i) => options[i].answer !== "no").slice(0, 3) }
  },
  guide(body, sloppy) {
    const { trip, places } = frames(body)
    const w = words(body)
    const date = trip.days[0].date
    const [first] = trip.days.flatMap(day => day.stops)
    const ops = []
    if (places[0]) ops.push({ type: "add_stop", place: places[0].id, date, time: "16:00", minutes: 60, why: w.long })
    if (first) ops.push({ type: "move_stop", stop: first.id, date: trip.days.at(-1).date, time: "09:30" })
    if (sloppy) ops.push({ type: "remove_stop", stop: "s999", why: "" }, { type: "move_stop", stop: first?.id ?? "s1", date: "2031-01-01", time: "09:00" }, { type: "add_stop", place: "Eiffel Tower", date, time: "10:00", minutes: 60, why: "" }, { type: "delete_trip" })
    ops.push({ type: "pack", item: w.item })
    return { reply: w.long, ops, follow: [w.short] }
  },
  check(body) {
    const { trip } = frames(body)
    const w = words(body)
    const [first] = trip.days.flatMap(day => day.stops)
    return { score: 72, good: [w.short], cards: [{ level: "warn", title: w.short, text: w.long, date: trip.days[0].date, ops: first ? [{ type: "set_minutes", stop: first.id, minutes: 45 }] : [] }] }
  },
  import: () => ({
    bookings: [{ kind: "Flight", name: "BG 388 Dhaka to Bangkok", date: "2027-02-08", time: "10:45", address: "Hazrat Shahjalal International Airport", details: "Terminal 1, 30 kg", code: "X7K2PQ" }],
    places: [{ name: "Wat Arun", city: "Bangkok", country: "Thailand", note: "", day: null }], costs: [{ label: "Tickets", amount: 41250, currency: "BDT", date: "2027-01-03", category: "Transport" }], unclear: [],
  }),
  receipt: () => ({ merchant: "Krua Halal", date: "2027-02-09", currency: "THB", total: 480, category: "Food", items: [{ name: "Fried rice", amount: 240 }, { name: "Fish soup", amount: 240 }], unclear: "" }),
  place: body => ({ about: words(body).long, tips: [words(body).long], eat: ["Khao mok"], halal: words(body).long, best: words(body).short, avoid: "", phrase: { text: "ฮาลาลไหม", say: "halal mai", meaning: "Is it halal?" } }),
  read: body => ({ language: "Thai", summary: words(body).long, lines: [{ text: "ข้าวผัดกุ้ง", translation: words(body).short, note: "" }], halal: { level: "ask", why: words(body).long } }),
  phrases: body => ({ language: "Thai", phrases: [{ for: words(body).short, text: "ขอบคุณ", say: /[\u0980-\u09ff]/.test(words(body).short) ? "খপ খুন" : "khop khun" }] }),
  recap: body => ({ title: words(body).short, story: words(body).long, highlights: frames(body).trip.stops.slice(0, 3).map(stop => stop.name) }),
  review(body) {
    const bad = /whatsapp|\+?880\d{8,}/i.test(JSON.stringify(frames(body)))
    return { status: bad ? "blocked" : "live", reason: bad ? "Please leave out phone numbers." : "" }
  },
}

/** What the real service answers with a 400, as far as this function could get it wrong. Null when the request is fine. */
export function mistake(body, counting = false) {
  if (body.model !== "claude-haiku-5-5") return "model"
  for (const gone of ["temperature", "top_p", "top_k", "fallbacks"]) if (gone in body) return gone
  if (body.thinking?.budget_tokens) return "budget_tokens"
  if (!body.messages?.length || body.messages.at(-1).role !== "user") return "prefill"
  if (counting) return null
  if (!Number.isInteger(body.max_tokens) || body.max_tokens < 1 || body.max_tokens > 128000) return "max_tokens"
  if (!["low", "medium", "high"].includes(body.output_config?.effort)) return "effort"
  const known = new Set(["type", "properties", "required", "additionalProperties", "items", "enum", "const", "anyOf"])
  const wrong = shape => {
    for (const key of Object.keys(shape)) if (!known.has(key)) return key
    if (shape.type === "object" && (shape.additionalProperties !== false || shape.required.length !== Object.keys(shape.properties).length)) return "object"
    return [...Object.values(shape.properties ?? {}), ...(shape.anyOf ?? []), ...(shape.items ? [shape.items] : [])].map(wrong).find(Boolean) ?? null
  }
  return wrong(body.output_config.format.schema)
}

const message = (body, content, stop_reason, output_tokens = 900) => ({
  id: "msg_stand_in", type: "message", role: "assistant", model: body.model, content, stop_reason, stop_sequence: null,
  usage: { input_tokens: 1200, output_tokens, cache_read_input_tokens: 1500, cache_creation_input_tokens: 0 },
})

/** One answer. Returns { status, body } like the service would. */
export function answer(body, mode = "") {
  const wrong = mistake(body)
  if (wrong) return { status: 400, body: { type: "error", error: { type: "invalid_request_error", message: wrong } } }
  if (mode.startsWith("error")) return { status: +mode.slice(5), body: { type: "error", error: { type: "api_error", message: "Stand-in failure" } } }
  if (mode === "refusal") return { status: 200, body: { ...message(body, [], "refusal", 5), stop_details: { type: "refusal", category: "general_harms", explanation: null } } }
  if (mode === "schema") return { status: 200, body: message(body, [], "schema_enforcement_failed") }
  const thinking = { type: "thinking", thinking: "", signature: "stand-in" }
  const json = JSON.stringify(mode === "empty" ? Object.fromEntries(Object.keys(body.output_config.format.schema.properties).map(key => [key, ""])) : answers[actionOf(body)](body, mode === "sloppy"))
  if (mode === "cut") return { status: 200, body: message(body, [thinking, { type: "text", text: json.slice(0, json.length / 2) }], "max_tokens", body.max_tokens) }
  return { status: 200, body: message(body, [thinking, { type: "text", text: json }], "end_turn") }
}

/** Runs it as a server. `calls` are the requests it saw, `next` what goes wrong with the following ones. */
export async function serve(port = 0, host = "127.0.0.1") {
  const calls = []
  let next = []
  const server = createServer(async (req, res) => {
    let raw = ""
    for await (const part of req) raw += part
    const send = (status, body) => { res.writeHead(status, { "Content-Type": "application/json" }); res.end(JSON.stringify(body)) }
    const body = raw ? JSON.parse(raw) : null
    if (req.url === "/next") { next = body; return send(200, {}) }
    if (req.url === "/calls") return send(200, calls)
    if (!req.headers["x-api-key"] && !req.headers.authorization) return send(401, { type: "error", error: { type: "authentication_error", message: "No key" } })
    const path = req.url.split("?")[0]
    calls.push({ path, headers: { version: req.headers["anthropic-version"], beta: req.headers["anthropic-beta"] }, body })
    if (path === "/v1/messages/count_tokens") return mistake(body, true) ? send(400, {}) : send(200, { input_tokens: 9000 })
    if (path !== "/v1/messages") return send(404, { type: "error", error: { type: "not_found_error", message: path } })
    const mode = next.shift()
    if (mode === "hang") return
    const { status, body: said } = answer(body, mode)
    send(status, said)
  })
  await new Promise(done => server.listen(port, host, done))
  return { url: `http://${host}:${server.address().port}`, calls, next: (...modes) => { next = modes }, close: () => { server.closeAllConnections(); server.close() } }
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) console.log("Stand-in model at", (await serve(+(process.argv[2] ?? 8790))).url)
