// Checks the content files the app ships with. From the command line, and in CI:
//   node tools/content.mjs countries/*.json countries/bn/*.json destinations/*.json
import { readFileSync, readdirSync } from "node:fs"
import { basename, dirname, join } from "node:path"

const slug = /^[a-z0-9]+(-[a-z0-9]+)*$/
const day = /^20\d\d-\d\d-\d\d$/
const bengali = /[\u0980-\u09ff]/
export const kinds = ["visa_free", "on_arrival", "eta", "evisa", "embassy", "required_before_travel"]
export const weekends = ["fri_sat", "sat_sun", "sun", "none", "bangladesh", "malaysia"]
export const themes = ["beach", "nature", "mountains", "culture", "city", "food", "shopping", "family", "faith", "wildlife", "adventure", "romance"]
export const placeKinds = ["beach", "island", "viewpoint", "park", "nature", "temple", "mosque", "church", "museum", "palace", "fort", "ruins", "market", "mall",
  "street", "square", "tower", "bridge", "themepark", "zoo", "lake", "waterfall", "cafe", "activity", "landmark"]

export function km(a, b) {
  const rad = x => x * Math.PI / 180
  const h = Math.sin(rad(b.lat - a.lat) / 2) ** 2 + Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(rad(b.lon - a.lon) / 2) ** 2
  return 12742 * Math.asin(Math.min(1, Math.sqrt(h)))
}

function checker() {
  const problems = []
  const need = (ok, message) => { if (!ok) problems.push(message) }
  const text = (value, name) => need(typeof value === "string" && value.trim().length > 0, `${name} is missing`)
  const maybe = (value, name, test) => { if (value !== undefined && value !== null) need(test(value), `${name} is invalid: ${JSON.stringify(value)}`) }
  const https = (value, name) => {
    try { need(new URL(value).protocol === "https:", `${name} must use https: ${value}`) } catch { need(false, `${name} is not a URL: ${value}`) }
  }
  const sources = (list, name) => {
    need(Array.isArray(list) && list.length > 0, `${name} needs at least one source`)
    for (const s of list ?? []) { text(s.title, `${name} title`); https(s.url, name); need(day.test(s.checkedOn ?? ""), `${name} needs checkedOn: ${s.url}`) }
  }
  return { problems, need, text, maybe, https, sources }
}

const count = n => Number.isInteger(n) && n >= 0
const money = (fee, name, { need, text }) => {
  text(fee?.label, `${name} label`)
  // null: there is a fee, but nobody publishes it.
  need(fee?.amount === null ? fee.confirmed === false : typeof fee?.amount === "number" && fee.amount >= 0, `${name} amount must be a number, or null for an unpublished fee`)
  need(fee?.childAmount == null || (typeof fee.childAmount === "number" && fee.childAmount >= 0), `${name} childAmount must be a number`)
  need(/^[A-Z]{3}$/.test(fee?.currency ?? ""), `${name} currency must be a three-letter code`)
  need(typeof fee?.confirmed === "boolean", `${name} needs confirmed`)
  need(typeof fee?.note === "string", `${name} needs a note`)
}

export function checkCountry(data, id) {
  const c = checker()
  const { need, text, maybe, https, sources } = c
  need(data.id === id && slug.test(id), `id must match the file name: ${data.id}`)
  maybe(data.iso, "iso", v => /^[A-Z]{2}$/.test(v))
  for (const key of ["name", "nameBn", "hub", "tripIdea", "passport"]) text(data[key], key)
  need(bengali.test(data.nameBn ?? ""), "nameBn must be Bengali")
  need(day.test(data.checkedOn ?? ""), "checkedOn must be a date")
  const v = data.visa ?? {}
  need(kinds.includes(v.kind), `visa.kind is unknown: ${v.kind}`)
  maybe(v.status, "visa.status", s => ["open", "limited", "suspended"].includes(s))
  if (v.status && v.status !== "open") text(v.statusNote, "visa.statusNote")
  for (const key of ["headline", "summary", "stayNote", "applyLeadNote", "applyHow"]) text(v[key], `visa.${key}`)
  need((v.headline ?? "").length <= 90, "visa.headline is too long for a card")
  need(typeof v.stayConfirmed === "boolean", "visa.stayConfirmed is missing")
  need(!v.stayConfirmed || count(v.stayDays), "visa.stayDays is needed when the stay is confirmed")
  maybe(v.stayDays, "visa.stayDays", count)
  https(v.applyUrl, "visa.applyUrl")
  money(v.fee, "visa.fee", c)
  need(typeof v.fee?.perPerson === "boolean", "visa.fee.perPerson is missing")
  maybe(v.fee?.approxBdtPerPerson, "visa.fee.approxBdtPerPerson", count)
  for (const fee of v.extraFees ?? []) { money(fee, "visa.extraFees", c); maybe(fee.perNight, "visa.extraFees.perNight", v => typeof v === "boolean") }
  const p = v.processing ?? {}
  need(count(p.workingDaysMin) && count(p.workingDaysMax) && p.workingDaysMin <= p.workingDaysMax, "visa.processing days are invalid")
  need(weekends.includes(p.weekend), `visa.processing.weekend is unknown: ${p.weekend}`)
  need(typeof p.confirmed === "boolean", "visa.processing.confirmed is missing")
  text(p.note, "visa.processing.note")
  maybe(v.applyLeadCalendarDays, "visa.applyLeadCalendarDays", count)
  maybe(v.applyEarliestCalendarDays, "visa.applyEarliestCalendarDays", count)
  maybe(v.passportMonths, "visa.passportMonths", n => count(n) && n <= 24)
  maybe(v.passportFromDeparture, "visa.passportFromDeparture", b => typeof b === "boolean" && v.passportMonths != null)
  maybe(v.entries, "visa.entries", n => count(n) && n >= 1)
  for (const form of data.arrival ?? []) {
    text(form.name, "arrival name"); https(form.url, "arrival url")
    maybe(form.openDays, "arrival openDays", count)
    need(typeof form.confirmed === "boolean" && typeof form.note === "string", "arrival needs confirmed and a note")
  }
  need(data.documents?.length > 0, "documents are missing")
  const ids = (data.documents ?? []).map(d => d.id)
  need(new Set(ids).size === ids.length, "document ids repeat")
  for (const d of data.documents ?? []) { need(slug.test(d.id ?? ""), `document id is invalid: ${d.id}`); text(d.text, `document ${d.id}`); need(typeof d.confirmed === "boolean", `document ${d.id} needs confirmed`) }
  need(Array.isArray(data.unconfirmed), "unconfirmed is missing")
  sources(data.sources, "sources")
  return c.problems
}

export function checkDestination(data, id) {
  const c = checker()
  const { need, text, maybe, https, sources } = c
  need(data.id === id && slug.test(id), `id must match the file name: ${data.id}`)
  need(/^[A-Z]{2}$/.test(data.iso ?? ""), "iso must be a two-letter code")
  text(data.name, "name")
  need(bengali.test(data.nameBn ?? ""), "nameBn must be Bengali")
  const f = data.facts ?? {}
  need(/^[A-Z]{3}$/.test(f.currency ?? ""), "facts.currency must be a three-letter code")
  need(/^\+\d[\d ]*$/.test(f.callingCode ?? ""), "facts.callingCode is invalid")
  for (const key of ["plugs", "volts"]) text(f[key], `facts.${key}`)
  need(["left", "right"].includes(f.drivesOn), "facts.drivesOn must be left or right")
  for (const e of f.emergency ?? []) { text(e.label, "emergency label"); need(/^[+\d][\d ]*$/.test(e.number ?? ""), `emergency number is invalid: ${e.number}`) }
  if (f.mission) { text(f.mission.name, "mission name"); text(f.mission.address, "mission address"); https(f.mission.url, "mission url") }
  if (f.emergency?.length || f.mission) sources(f.sources, "facts.sources")
  need(data.guides?.length > 0, "guides are missing")
  for (const g of data.guides ?? []) {
    const at = `guide ${g.id}`
    need(slug.test(g.id ?? ""), `${at} id is invalid`)
    for (const key of ["name", "tagline", "season", "food", "zone"]) text(g[key], `${at} ${key}`)
    for (const key of ["nameBn", "taglineBn", "seasonBn", "foodBn"]) need(bengali.test(g[key] ?? ""), `${at} ${key} must be Bengali`)
    need((g.tagline ?? "").length <= 60, `${at} tagline is too long`)
    try { new Intl.DateTimeFormat("en", { timeZone: g.zone }) } catch { need(false, `${at} zone is unknown: ${g.zone}`) }
    maybe(g.airport, `${at} airport`, v => /^[A-Z]{3}$/.test(v))
    need(g.themes?.length > 0 && g.themes.every(t => themes.includes(t)), `${at} themes are invalid: ${g.themes}`)
    need(count(g.days) && g.days >= 1 && g.days <= 14, `${at} days is invalid`)
    need(g.bestMonths?.length > 0 && g.bestMonths.every(m => m >= 1 && m <= 12), `${at} bestMonths are invalid`)
    // "closed": officials keep visitors out for now. "advised_against": a government advises against all travel there. Both need a note saying who, since when and where to ask.
    maybe(g.state, `${at} state`, v => ["closed", "advised_against"].includes(v))
    for (const s of g.shut ?? []) need(day.test(s.from ?? "") && day.test(s.to ?? "") && s.from <= s.to, `${at} shut dates are invalid`)
    if (g.state || g.note || g.shut) { text(g.note, `${at} note`); need(bengali.test(g.noteBn ?? ""), `${at} noteBn must be Bengali`) }
    need(g.places?.length >= 4 && g.places.length <= 14, `${at} needs 4 to 14 places`)
    const ids = (g.places ?? []).map(p => p.id)
    need(new Set(ids).size === ids.length, `${at} place ids repeat`)
    for (const p of [g, ...(g.places ?? [])]) need(Math.abs(p.lat) <= 90 && Math.abs(p.lon) <= 180, `${at} ${p.id} coordinates are invalid`)
    for (const p of g.places ?? []) {
      need(slug.test(p.id ?? ""), `${at} place id is invalid: ${p.id}`)
      text(p.name, `${at} ${p.id} name`)
      need(bengali.test(p.nameBn ?? ""), `${at} ${p.id} nameBn must be Bengali`)
      need(placeKinds.includes(p.kind), `${at} ${p.id} kind is unknown: ${p.kind}`)
      need(count(p.minutes) && p.minutes >= 15 && p.minutes <= 720, `${at} ${p.id} minutes is invalid`)
      text(p.tip, `${at} ${p.id} tip`)
      maybe(p.osm, `${at} ${p.id} osm`, v => /^(node|way|relation)\/\d+$/.test(v))
      need(bengali.test(p.tipBn ?? ""), `${at} ${p.id} tipBn must be Bengali`)
      need(km(g, p) <= 160, `${at} ${p.id} is ${Math.round(km(g, p))} km from the guide centre`)
    }
  }
  const guides = new Set((data.guides ?? []).map(g => g.id))
  need(guides.size === data.guides?.length, "guide ids repeat")
  for (const r of data.routes ?? []) {
    need(slug.test(r.id ?? "") && !guides.has(r.id), `route id is invalid: ${r.id}`)
    for (const key of ["name", "tagline"]) text(r[key], `route ${r.id} ${key}`)
    for (const key of ["nameBn", "taglineBn"]) need(bengali.test(r[key] ?? ""), `route ${r.id} ${key} must be Bengali`)
    need(r.guides?.length >= 2 && r.guides.every(g => guides.has(g)), `route ${r.id} names an unknown guide`)
    need(["Train", "Flight", "Car", "Bus", "Ferry"].includes(r.mode), `route ${r.id} mode is unknown: ${r.mode}`)
    need(count(r.days) && r.days >= 2 * (r.guides?.length ?? 1) && r.days <= 21, `route ${r.id} days is invalid`)
  }
  return c.problems
}

const words = { one: 1, once: 1, two: 2, twice: 2, both: 2, three: 3, four: 4, five: 5, six: 6, seven: 7, eight: 8, nine: 9, ten: 10, eleven: 11, twelve: 12, half: 0.5, fifteen: 15, twenty: 20, thirty: 30, ninety: 90 }
/** The numbers in a text, whichever digits it uses. "১,৫০০" and "1,500" are the same number. */
export function numbers(text) {
  const plain = text.replace(/[০-৯]/g, d => String.fromCharCode(d.charCodeAt(0) - 0x09e6 + 48))
  return (plain.match(/\d+(?:[,.]\d+)*/g) ?? []).map(n => Number(n.replace(/,/g, "").replace(/^(\d+)\.(\d+)\..*$/, "$1.$2")))
}

/** Every text a reader sees in a country file, by its place in the file. Names, dates, amounts and links stay in the English file. */
export function countryTexts(data) {
  const v = data.visa ?? {}
  const found = { tripIdea: data.tripIdea, passport: data.passport }
  for (const key of ["headline", "summary", "statusNote", "stayNote", "applyLeadNote", "applyHow"]) found[`visa.${key}`] = v[key]
  for (const key of ["label", "note"]) found[`visa.fee.${key}`] = v.fee?.[key]
  found["visa.processing.note"] = v.processing?.note
  ;(v.extraFees ?? []).forEach((fee, i) => { for (const key of ["label", "note"]) found[`visa.extraFees.${i}.${key}`] = fee[key] })
  ;(data.arrival ?? []).forEach((form, i) => { found[`arrival.${i}.note`] = form.note })
  ;(data.documents ?? []).forEach((paper, i) => { found[`documents.${i}.text`] = paper.text })
  ;(data.unconfirmed ?? []).forEach((text, i) => { found[`unconfirmed.${i}`] = text })
  return Object.fromEntries(Object.entries(found).filter(([, text]) => typeof text === "string" && text.trim()))
}

function leaves(value, path = "") {
  if (value !== null && typeof value === "object") return Object.entries(value).flatMap(([key, inner]) => leaves(inner, path ? `${path}.${key}` : key))
  return [[path, value]]
}

/** The Bengali text beside a country file: the same shape, nothing but text, nothing missing and no number changed. */
export function checkBengaliCountry(base, bn) {
  const problems = []
  const wanted = countryTexts(base)
  const given = Object.fromEntries(leaves(bn))
  for (const list of ["visa.extraFees", "arrival", "documents", "unconfirmed"]) {
    const [a, b] = [base, bn].map(file => list.split(".").reduce((at, key) => at?.[key], file)?.length ?? 0)
    if (a !== b) problems.push(`${list} has ${b} entries instead of ${a}`)
  }
  for (const path of Object.keys(given)) if (!(path in wanted)) problems.push(`${path} does not belong here`)
  for (const [path, english] of Object.entries(wanted)) {
    const text = given[path]
    if (typeof text !== "string" || !bengali.test(text)) { problems.push(`${path} is missing or not Bengali`); continue }
    const from = numbers(english), to = numbers(text)
    const spelled = english.toLowerCase().match(/[a-z]+/g)?.flatMap(word => words[word] ?? []) ?? []
    const lost = from.filter(n => !to.includes(n)), extra = to.filter(n => !from.includes(n) && !spelled.includes(n))
    if (lost.length) problems.push(`${path} lost the number ${lost.join(", ")}`)
    if (extra.length) problems.push(`${path} has a number the English text doesn't: ${extra.join(", ")}`)
    if (/[\u0980-\u09ff]\.(\s|$)/.test(text)) problems.push(`${path} ends a sentence with a full stop instead of ।`)
  }
  if ((given["visa.headline"] ?? "").length > 90) problems.push("visa.headline is too long for a card")
  return problems
}

/** The artwork that came with version 3.2 and still waits for a photo. Everything else needs a credit. */
const artwork = ["istanbul", "kathmandu", "krabi", "male", "paris", "singapore"]

/** Licences whose terms the app meets by naming the author and linking the licence. NC and ND are not among them. */
export const allowedLicence = /^(CC BY(-SA)? [1-4]\.\d( [a-z]{2,4})?|CC0|Public domain)$/

/** Every cover photo names its author, licence and source, and every credit has its photo. */
export function checkCredits(credits, covers) {
  const problems = []
  for (const id of covers) if (!credits[id] && !artwork.includes(id)) problems.push(`${id}.webp has no credit`)
  for (const [id, c] of Object.entries(credits)) {
    if (!covers.includes(id)) problems.push(`${id} has a credit but no picture`)
    for (const key of ["title", "artist", "license", "licenseUrl", "source"]) if (typeof c[key] !== "string" || !c[key].trim()) problems.push(`${id} ${key} is missing`)
    for (const key of ["licenseUrl", "source"]) if (!c[key]?.startsWith("https://")) problems.push(`${id} ${key} must use https`)
    if (!/^(CC BY(-SA)? \d|CC0|Public domain)/i.test(c.license ?? "")) problems.push(`${id} has a licence we have not agreed to: ${c.license}`)
    if ((c.artist ?? "").length > 70) problems.push(`${id} artist is not a name`)
  }
  return problems
}

/** A photo from tools/photos.mjs: a Commons file, its author and its licence, all plain text. */
function checkShot(s, name) {
  const problems = []
  const need = (ok, message) => { if (!ok) problems.push(`${name} ${message}`) }
  need(/^[^<>\[\]{}|#\/]+\.(jpe?g|png)$/i.test(s?.f ?? "") && !s.f.startsWith("File:"), `file name is invalid: ${s?.f}`)
  need(typeof s?.a === "string" && s.a.trim().length > 0 && s.a.length <= 70, "needs its author")
  need(!/<[^>]*>|&[a-z#0-9]+;|https?:/i.test(s?.a ?? ""), `author must be plain text: ${s?.a}`)
  need(allowedLicence.test(s?.l ?? ""), `has a licence we have not agreed to: ${s?.l}`)
  need(s?.w === undefined || (count(s.w) && s.w >= 1000 && s.w <= 1280), `width is invalid: ${s?.w}`)
  for (const key of Object.keys(s ?? {})) need(["f", "a", "l", "w"].includes(key), `has an unknown field: ${key}`)
  return problems
}

/** Every photo belongs to a guide, place or country that exists. */
export function checkPhotos(photos, countries) {
  const known = new Set(countries.flatMap(c => [`country:${c.id}`, ...c.guides.flatMap(g => [g.id, ...g.places.map(p => `${g.id}/${p.id}`)])]))
  return Object.entries(photos).flatMap(([key, s]) => [...(known.has(key) ? [] : [`${key} is not a guide, place or country`]), ...checkShot(s, key)])
}

/** Six dishes or drinks for every country, in both languages, with an honest word about halal. */
export function checkFood(food, countries) {
  const { problems, need, text } = checker()
  for (const c of countries) need(food[c.id], `${c.id} has no dishes`)
  for (const [id, dishes] of Object.entries(food)) {
    need(countries.some(c => c.id === id), `${id} is not a country`)
    need(dishes.length === 6, `${id} needs 6 dishes`)
    need(new Set(dishes.map(d => d.id)).size === dishes.length, `${id} dish ids repeat`)
    for (const d of dishes) {
      const at = `${id} ${d.id}`
      need(slug.test(d.id ?? ""), `${at} id is invalid`)
      for (const key of ["name", "text"]) text(d[key], `${at} ${key}`)
      for (const key of ["nameBn", "textBn"]) need(bengali.test(d[key] ?? ""), `${at} ${key} must be Bengali`)
      need(!/[\u0980-\u09ff]\.(\s|$)/.test(d.textBn ?? ""), `${at} textBn ends a sentence with a full stop instead of ।`)
      need((d.text ?? "").length <= 180 && (d.textBn ?? "").length <= 180, `${at} text is too long for a card`)
      need(["usually", "ask", "no"].includes(d.halal), `${at} halal is unknown: ${d.halal}`)
      need(d.local === undefined || (typeof d.local === "string" && d.local.trim()), `${at} local is empty`)
      for (const key of ["name", "nameBn", "local", "text", "textBn"]) need(!/<[^>]*>/.test(d[key] ?? ""), `${at} ${key} has HTML`)
      if (d.photo) problems.push(...checkShot(d.photo, `${at} photo`))
    }
  }
  return problems
}

/** Files in destinations/ that hold no guides. */
export const besideGuides = ["credits.json", "photos.json", "food.json"]
const guideFiles = folder => readdirSync(folder).filter(name => name.endsWith(".json") && !besideGuides.includes(name)).map(name => JSON.parse(readFileSync(join(folder, name), "utf8")))

export function checkFile(path) {
  const id = basename(path, ".json")
  let data
  try { data = JSON.parse(readFileSync(path, "utf8")) } catch (e) { return [`not valid JSON: ${e.message}`] }
  if (id === "credits") return checkCredits(data, readdirSync(join(dirname(path), "covers")).map(name => basename(name, ".webp")))
  if (id === "photos") return checkPhotos(data, guideFiles(dirname(path)))
  if (id === "food") return checkFood(data, guideFiles(dirname(path)))
  if (basename(dirname(path)) === "bn") return checkBengaliCountry(JSON.parse(readFileSync(join(dirname(dirname(path)), basename(path)), "utf8")), data)
  return (data.visa || basename(dirname(path)) === "countries" ? checkCountry : checkDestination)(data, id)
}

if (process.argv[1]?.endsWith("content.mjs")) {
  let bad = 0
  for (const path of process.argv.slice(2)) {
    const problems = checkFile(path)
    bad += problems.length
    console.log(problems.length ? `✗ ${path}\n    ${problems.join("\n    ")}` : `✓ ${path}`)
  }
  process.exitCode = bad ? 1 : 0
}
