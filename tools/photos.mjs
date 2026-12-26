// Finds a freely licensed Wikimedia Commons photo for every guide, place, country and dish, and writes destinations/photos.json
// and the photos in destinations/food.json. Needs network access; behind a proxy set NODE_USE_ENV_PROXY=1.
//   node tools/photos.mjs                 find and write. Answers are cached in PHOTOS_CACHE, so a stopped run goes on where it was
//   node tools/photos.mjs --only=osaka    work out these keys only (a prefix) and leave the rest of the file alone
//   node tools/photos.mjs --thumbs=DIR    also save 330 px thumbnails there, to look at every picture before it ships
// A wrong picture is worse than none. What a person decided after looking is in tools/photos-picks.json and always wins:
//   use   key → the exact Commons file      item  key → the English Wikipedia article, Wikidata id or Commons "Category:…" to take it from
//   drop  keys that stay without a picture
// Keys: "<guide>", "<guide>/<place>", "country:<id>", "food:<country>/<dish>".
import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from "node:fs"
import { createHash } from "node:crypto"
import { tmpdir } from "node:os"
import { join } from "node:path"
import { allowedLicence, besideGuides, km } from "./content.mjs"

const option = name => process.argv.find(a => a.startsWith(`--${name}=`))?.slice(name.length + 3)
const store = process.env.PHOTOS_CACHE || join(tmpdir(), "chhuti-photos")
const only = option("only"), thumbs = option("thumbs")
for (const folder of [store, thumbs]) if (folder) mkdirSync(folder, { recursive: true })
const headers = { "User-Agent": "travel-research/1.0" }
const wait = ms => new Promise(done => setTimeout(done, ms))
const read = path => JSON.parse(readFileSync(path, "utf8"))
const chunks = (list, size) => Array.from({ length: Math.ceil(list.length / size) }, (_, i) => list.slice(i * size, (i + 1) * size))

const ready = {}
/** One request at a time, at most one a second for each service, slower when it asks for that. */
async function get(url, kind = "json", gap = 1100) {
  const file = join(store, createHash("sha1").update(url).digest("hex"))
  if (existsSync(file)) return kind === "json" ? read(file) : readFileSync(file)
  const host = new URL(url).host
  for (let attempt = 1; ; attempt++) {
    await wait(Math.max(0, (ready[host] ?? 0) - Date.now()))
    let problem, pause = attempt * 5000
    try {
      const response = await fetch(url, { headers, signal: AbortSignal.timeout(70_000) })
      if (response.ok) {
        const body = Buffer.from(await response.arrayBuffer())
        const data = kind === "json" ? JSON.parse(body.toString()) : body
        if (!data.error) { ready[host] = Date.now() + gap; writeFileSync(file, body); return data }
        problem = data.error.code
      } else {
        problem = `HTTP ${response.status}`
        if (response.status === 404 || response.status === 400) attempt = 99
        if (response.status === 429) pause = ((Number(response.headers.get("retry-after")) || 15) + 3 * attempt) * 1000
      }
    } catch (e) { problem = e.message }
    ready[host] = Date.now() + pause
    if (attempt >= 12) throw new Error(`${problem} for ${url.slice(0, 160)}`)
  }
}
const api = (host, query) => get(`https://${host}/w/api.php?${new URLSearchParams({ action: "query", format: "json", formatversion: "2", ...query })}`)
const sparql = async query => (await get("https://query.wikidata.org/sparql?" + new URLSearchParams({ format: "json", query }), "json", 1500)).results.bindings
  .map(row => Object.fromEntries(Object.entries(row).map(([key, cell]) => [key, cell.value])))
const quoted = text => JSON.stringify(text)
const qid = uri => uri.split("/").pop()

// ---- What needs a picture ----
const files = readdirSync("destinations").filter(name => name.endsWith(".json") && !besideGuides.includes(name)).sort()
const countries = files.map(name => read(`destinations/${name}`))
const food = existsSync("destinations/food.json") ? read("destinations/food.json") : {}
const picks = { use: {}, item: {}, drop: [], ...read("tools/photos-picks.json") }
let wanted = countries.flatMap(c => [
  { key: `country:${c.id}`, name: c.name },
  ...c.guides.flatMap(g => [{ key: g.id, name: g.name, lat: g.lat, lon: g.lon, reach: 40 },
    ...g.places.map(p => ({ key: `${g.id}/${p.id}`, name: p.name, lat: p.lat, lon: p.lon, osm: p.osm, reach: ["park", "nature", "island", "lake", "activity"].includes(p.kind) ? 15 : 4 }))]),
  ...(food[c.id] ?? []).map(d => ({ key: `food:${c.id}/${d.id}`, name: d.name })),
])
const known = new Set(wanted.map(w => w.key))
for (const key of [...Object.keys(picks.use), ...Object.keys(picks.item), ...picks.drop]) if (!known.has(key)) throw new Error(`tools/photos-picks.json names an unknown key: ${key}`)
wanted = wanted.filter(w => !only || w.key.startsWith(only))
const open = wanted.filter(w => !picks.drop.includes(w.key) && !picks.use[w.key])

// ---- 1. Which Wikidata item is it? By hand, by the OpenStreetMap object's own link, then by name and distance ----
for (const w of open) { const hint = picks.item[w.key]; if (/^Q\d+$/.test(hint ?? "")) w.item = hint; else if (hint?.startsWith("Category:")) w.category = hint.slice(9); else w.article = hint }
for (const part of chunks(open.filter(w => w.osm && !w.item && !w.article && !w.category), 50)) {
  const ids = part.map(w => w.osm[0].toUpperCase() + w.osm.split("/")[1])
  const found = await get(`https://nominatim.openstreetmap.org/lookup?osm_ids=${ids}&format=jsonv2&extratags=1&accept-language=en`, "json", 1500)
  for (const w of part) {
    const tags = found.find(o => `${o.osm_type}/${o.osm_id}` === w.osm)?.extratags ?? {}
    if (/^Q\d+$/.test(tags.wikidata ?? "")) { w.item = tags.wikidata; w.sure = true }
    else if (tags.wikipedia?.startsWith("en:")) w.article = tags.wikipedia.slice(3)
    if (tags.wikimedia_commons?.startsWith("File:")) w.files = [tags.wikimedia_commons.slice(5)]
    else if (tags.wikimedia_commons?.startsWith("Category:")) w.category = tags.wikimedia_commons.slice(9)
  }
}
for (const part of chunks(open.filter(w => w.article && !w.item), 60)) {
  const rows = await sparql(`SELECT ?t ?i { VALUES ?t { ${part.map(w => quoted(w.article) + "@en").join(" ")} } ?a schema:name ?t; schema:isPartOf <https://en.wikipedia.org/>; schema:about ?i }`)
  for (const w of part) w.item = rows.filter(r => r.t === w.article).map(r => qid(r.i))[0]
  const lost = part.filter(w => !w.item)
  if (!lost.length) continue
  const named = await sparql(`SELECT DISTINCT ?t ?i { VALUES ?t { ${lost.map(w => quoted(w.article) + "@en").join(" ")} } ?i rdfs:label|skos:altLabel ?t; wdt:P18 ?p FILTER NOT EXISTS { ?i wdt:P31 wd:Q5 } }`)
  for (const w of lost) if (!w.lat) w.item = named.filter(r => r.t === w.article).map(r => qid(r.i))[0]
  for (const w of lost) if (!w.item) console.log(`? no article called ${w.article} for ${w.key}`)
}
const point = text => { const [, lon, lat] = /Point\((\S+) (\S+)\)/.exec(text ?? "") ?? []; return lat ? { lat: +lat, lon: +lon } : null }
const near = (w, at) => at && km(w, at) <= w.reach
for (const part of chunks(open.filter(w => !w.item && w.lat), 40)) {
  const names = [...new Set(part.flatMap(w => [w.name, w.name.replace(/\s*\(.*\)|,.*$/g, "")]))]
  const rows = await sparql(`SELECT DISTINCT ?t ?i ?at { VALUES ?t { ${names.map(n => quoted(n) + "@en").join(" ")} } ?i rdfs:label|skos:altLabel ?t; wdt:P625 ?at }`)
  for (const w of part) w.item = rows.filter(r => w.name.startsWith(r.t) && near(w, point(r.at)))
    .sort((a, b) => km(w, point(a.at)) - km(w, point(b.at))).map(r => qid(r.i))[0]
}
const dull = new Set("the of and de la el al le in at old new town city national park museum temple beach market street road square garden gardens mosque lake waterfall falls island palace fort tower bridge viewpoint centre center night great grand public saint st".split(" "))
const tokens = text => text.normalize("NFD").replace(/[\u0300-\u036f'’]/g, "").toLowerCase().split(/[^\p{L}\p{N}]+/u).filter(Boolean)
/** How much of the place's own name the other text repeats, leaving out words like "beach" unless there is nothing else. */
function alike(name, other) {
  const all = tokens(name.replace(/\(.*\)/, "")), own = all.filter(t => !dull.has(t)), use = own.length ? own : all, there = tokens(other).join(" ")
  return use.filter(t => there.includes(t)).length / use.length
}
for (const w of open.filter(w => !w.item && w.lat && w.osm)) {
  const rows = await sparql(`SELECT ?i ?label ?at { SERVICE wikibase:around { ?i wdt:P625 ?at. bd:serviceParam wikibase:center "Point(${w.lon} ${w.lat})"^^geo:wktLiteral; wikibase:radius "${Math.min(w.reach, 4)}" } ?i wdt:P18 ?p; rdfs:label ?label. FILTER(LANG(?label)="en") } LIMIT 600`)
  const best = rows.map(r => ({ id: qid(r.i), label: r.label, score: alike(w.name, r.label) + alike(r.label, w.name), far: km(w, point(r.at)) })).filter(r => r.score >= 1.5).sort((a, b) => b.score - a.score || a.far - b.far)[0]
  if (best) { w.item = best.id; w.guess = best.label }
}

// ---- 2. The item's pictures ----
const items = [...new Set(open.map(w => w.item).filter(Boolean))], facts = {}
for (const part of chunks(items, 80)) {
  const values = `VALUES ?i { ${part.map(id => "wd:" + id).join(" ")} }`
  for (const r of await sparql(`SELECT ?i ?label ?at ?category { ${values} OPTIONAL { ?i rdfs:label ?label. FILTER(LANG(?label)="en") } OPTIONAL { ?i wdt:P625 ?at } OPTIONAL { ?i wdt:P373 ?category } }`)) facts[qid(r.i)] ??= { ...r, files: [] }
  for (const r of await sparql(`SELECT ?i ?f { ${values} ?i wdt:P18|wdt:P8517|wdt:P3451 ?f }`)) facts[qid(r.i)].files.push(decodeURIComponent(r.f.split("Special:FilePath/")[1]).replaceAll("_", " "))
}
for (const w of open) {
  const f = facts[w.item]
  if (!f) continue
  if (w.lat && !picks.item[w.key] && point(f.at) && km(w, point(f.at)) > Math.max(w.reach, w.sure ? 15 : 0)) { console.log(`? ${w.key}: ${f.label} is ${Math.round(km(w, point(f.at)))} km away`); continue }
  w.files = [...(w.files ?? []), ...f.files]
  w.category ??= f.category
  w.label = f.label
}

// ---- 3. Size, licence and author from Commons ----
const plain = html => html.replace(/<(style|script)[\s\S]*?<\/\1>/g, "").replace(/<[^>]+>/g, " ").replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(n)).replace(/&nbsp;/g, " ").replace(/&quot;/g, "\"").replace(/&#x27;|&apos;/g, "'").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&amp;/g, "&").replace(/\s+/g, " ").trim()
const details = { prop: "imageinfo", iiprop: "size|mime|extmetadata", iiextmetadatafilter: "Artist|LicenseShortName|Attribution|Categories|ImageDescription" }
const shots = {}
function keep(page) {
  const info = page.imageinfo?.[0], f = page.title.slice(5)
  if (!info) return
  const meta = key => plain(info.extmetadata?.[key]?.value ?? "")
  const licence = meta("LicenseShortName").replace(/^CC0 1\.0$/, "CC0").replace(/^CC-BY/, "CC BY"), categories = meta("Categories")
  const artist = [meta("Artist"), meta("Attribution")].map(a => a.replace(/^(User:|Photo(graph)?( by)?:?|Author:?|©)\s*/i, "").replace(/\s*\((talk|Talk)[^)]*\)$|\s+(talk|contribs)$/g, "").replace(/^(.{3,})\s+\1$/, "$1").trim())
    .find(a => a && a.length <= 70 && !/unknown|anonymous|see below|https?:/i.test(a))
  shots[f] = { f, a: artist, l: licence, w: info.width, h: info.height, about: meta("ImageDescription"),
    good: /Featured pictures|Quality images|Valued images/.test(categories),
    fine: ["image/jpeg", "image/png"].includes(info.mime) && info.width >= 1000 && info.height >= 560 && info.width / info.height < 3.2 && !!artist && allowedLicence.test(licence) }
}
async function look(names) {
  for (const part of chunks([...new Set(names)].filter(f => !shots[f]), 50)) {
    const found = await api("commons.wikimedia.org", { titles: part.map(f => "File:" + f).join("|"), redirects: "1", ...details })
    found.query.pages.forEach(keep)
    for (const r of [...(found.query.normalized ?? []), ...(found.query.redirects ?? [])]) if (shots[r.to.slice(5)]) shots[r.from.slice(5)] = shots[r.to.slice(5)]
  }
}
await look([...Object.values(picks.use), ...open.flatMap(w => w.files ?? [])])
const wide = s => s.w / s.h >= 1.15
const not = /\b(map|flag|logo|coat of arms|plan|diagram|locator|seal|sign|poster|stamp|portrait|collage|montage|graph|icon|statue of liberty replica)\b/i
const order = (a, b) => (b.good + 2 * wide(b)) - (a.good + 2 * wide(a)) || Math.min(b.w, 4000) - Math.min(a.w, 4000)
const chosen = {}
let done = 0
for (const w of wanted) {
  if (++done % 50 === 0) console.log(`${done} of ${wanted.length}`)
  if (picks.drop.includes(w.key)) continue
  if (picks.use[w.key]) {
    const s = shots[picks.use[w.key]]
    if (!s?.fine) console.log(`! ${w.key}: the picked file cannot be used: ${picks.use[w.key]} ${JSON.stringify(s)?.slice(0, 200)}`)
    else chosen[w.key] = s
    continue
  }
  const own = (w.files ?? []).map(f => shots[f]).filter(s => s?.fine && !not.test(s.f))
  let best = own.find(wide)
  if (!best && w.category) {
    const found = await api("commons.wikimedia.org", { generator: "categorymembers", gcmtitle: "Category:" + w.category, gcmtype: "file", gcmlimit: "50", ...details })
    const before = new Set(Object.keys(shots))
    ;(found.query?.pages ?? []).forEach(keep)
    best = (found.query?.pages ?? []).map(p => shots[p.title.slice(5)]).filter(s => s?.fine && wide(s) && !not.test(s.f)).sort(order)[0]
    w.from = `category ${w.category}`
  }
  best ??= own[0]
  if (!best && w.lat && w.osm) {
    const found = await api("commons.wikimedia.org", { generator: "geosearch", ggscoord: `${w.lat}|${w.lon}`, ggsradius: "1500", ggslimit: "50", ggsnamespace: "6", ...details })
    ;(found.query?.pages ?? []).forEach(keep)
    best = (found.query?.pages ?? []).map(p => shots[p.title.slice(5)]).filter(s => s?.fine && !not.test(s.f) && alike(w.name, `${s.f} ${s.about}`) >= 0.99).sort(order)[0]
    w.from = "nearby"
  }
  if (!best && w.key.startsWith("food:")) {
    const found = await api("commons.wikimedia.org", { generator: "search", gsrsearch: `${w.name} filetype:bitmap`, gsrnamespace: "6", gsrlimit: "30", ...details })
    ;(found.query?.pages ?? []).forEach(keep)
    best = (found.query?.pages ?? []).map(p => shots[p.title.slice(5)]).filter(s => s?.fine && !not.test(s.f) && alike(w.name, s.f) >= 0.99).sort(order)[0]
    w.from = "search"
  }
  if (best) chosen[w.key] = best
}

// ---- 4. Write ----
// The width is only written when the original is too small for our largest size.
const entry = s => ({ f: s.f, a: s.a, l: s.l, ...(s.w <= 1280 ? { w: s.w } : {}) })
const path = "destinations/photos.json", photos = only && existsSync(path) ? read(path) : {}
for (const w of wanted.filter(w => !w.key.startsWith("food:"))) { delete photos[w.key]; if (chosen[w.key]) photos[w.key] = entry(chosen[w.key]) }
writeFileSync(path, "{\n" + Object.keys(photos).sort().map(key => `${quoted(key)}:${JSON.stringify(photos[key])}`).join(",\n") + "\n}\n")
for (const [country, dishes] of Object.entries(food)) for (const d of dishes) {
  const key = `food:${country}/${d.id}`
  if (!wanted.some(w => w.key === key)) continue
  delete d.photo
  if (chosen[key]) d.photo = entry(chosen[key])
}
if (Object.keys(food).length) writeFileSync("destinations/food.json", "{\n" + Object.entries(food).map(([id, dishes]) => `${quoted(id)}: [\n${dishes.map(d => "  " + JSON.stringify(d)).join(",\n")}\n]`).join(",\n") + "\n}\n")
const tally = (name, test) => { const all = wanted.filter(w => test(w.key)); console.log(`${name}: ${all.filter(w => chosen[w.key]).length} of ${all.length}`) }
tally("countries", k => k.startsWith("country:")); tally("dishes", k => k.startsWith("food:")); tally("places", k => k.includes("/") && !k.startsWith("food:")); tally("guides", k => !/[:/]/.test(k))
console.log("without: " + wanted.filter(w => !chosen[w.key]).map(w => w.key).join(" "))
writeFileSync(join(store, "report.json"), JSON.stringify(wanted.map(w => ({ key: w.key, name: w.name, item: w.item, label: w.label, guess: w.guess, from: w.from, category: w.category, shot: chosen[w.key] })), null, 1))

if (thumbs) for (const w of wanted) {
  const s = chosen[w.key]
  if (!s) continue
  const name = s.f.replaceAll(" ", "_"), hash = createHash("md5").update(name).digest("hex")
  const file = join(thumbs, w.key.replace(/[:/]/g, "__") + ".jpg")
  try { writeFileSync(file, await get(`https://upload.wikimedia.org/wikipedia/commons/thumb/${hash[0]}/${hash.slice(0, 2)}/${encodeURIComponent(name)}/330px-${encodeURIComponent(name)}`, "bytes", 1200)) } catch (e) { console.log(`! ${w.key}: ${e.message}`) }
}
