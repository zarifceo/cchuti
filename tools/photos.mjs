// Finds a freely licensed Wikimedia Commons photo for every guide, place, country and dish, and writes destinations/photos.json
// and the photos in destinations/food.json. Needs network access; behind a proxy set NODE_USE_ENV_PROXY=1.
//   node tools/photos.mjs                 find and write. Answers are cached in PHOTOS_CACHE, so a stopped run goes on where it was
//   node tools/photos.mjs --only=osaka    work out these keys only (a prefix) and leave the rest of the file alone
//   node tools/photos.mjs --check         also compare every author and licence with Commons itself, which can take long when it is busy
//   node tools/photos.mjs --thumbs=DIR    also save 330 px thumbnails there, to look at every picture before it ships
// A wrong picture is worse than none. What a person decided after looking is in tools/photos-picks.json and always wins:
//   use   key → the exact Commons file      item  key → the English Wikipedia article or Wikidata id to take it from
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

/** Groups that still fit in one web address. */
function fitting(list, most, length) {
  const groups = [[]]
  let used = 0
  for (const x of list) {
    const size = encodeURIComponent(length(x)).length
    if (groups.at(-1).length === most || (used + size > 5500 && groups.at(-1).length)) { groups.push([]); used = 0 }
    groups.at(-1).push(x); used += size
  }
  return groups.filter(g => g.length)
}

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
        if (response.status === 404 || response.status === 400) attempt = 999
        if (response.status === 429) { pause = ((Number(response.headers.get("retry-after")) || 15) + 1) * 1000; console.log(`  ${host} asks to wait ${Math.round(pause / 1000)} s`) }
      }
    } catch (e) { problem = e.message }
    ready[host] = Date.now() + pause
    if (attempt === 3) console.log(`  ${problem} from ${url.slice(0, 90)}…`)
    if (attempt >= 60 || (attempt >= 8 && problem !== "HTTP 429")) throw new Error(`${problem} for ${url.slice(0, 160)}`)
  }
}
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
for (const w of open) { const hint = picks.item[w.key]; if (/^Q\d+$/.test(hint ?? "")) w.item = hint; else w.article = hint }
for (const part of chunks(open.filter(w => w.osm && !w.item && !w.article), 50)) {
  const ids = part.map(w => w.osm[0].toUpperCase() + w.osm.split("/")[1])
  const found = await get(`https://nominatim.openstreetmap.org/lookup?osm_ids=${ids}&format=jsonv2&extratags=1&accept-language=en`, "json", 1500)
  for (const w of part) {
    const tags = found.find(o => `${o.osm_type}/${o.osm_id}` === w.osm)?.extratags ?? {}
    if (/^Q\d+$/.test(tags.wikidata ?? "")) { w.item = tags.wikidata; w.sure = true }
    else if (tags.wikipedia?.startsWith("en:")) w.article = tags.wikipedia.slice(3)
    if (tags.wikimedia_commons?.startsWith("File:")) w.files = [tags.wikimedia_commons.slice(5)]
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

// ---- 2. The item's own pictures, and every Commons file that says it shows this item ----
// Commons keeps size, licence, author and "depicts" as data. QLever serves a copy of it, so the busy Commons API is left alone.
const prefixes = `PREFIX schema: <http://schema.org/> PREFIX wd: <http://www.wikidata.org/entity/> PREFIX wdt: <http://www.wikidata.org/prop/direct/> PREFIX p: <http://www.wikidata.org/prop/> PREFIX pq: <http://www.wikidata.org/prop/qualifier/>
PREFIX geo: <http://www.opengis.net/ont/geosparql#> PREFIX geof: <http://www.opengis.net/def/function/geosparql/> `
const commons = async query => (await get("https://qlever.dev/api/wikimedia-commons?" + new URLSearchParams({ query: prefixes + query, action: "json_export" }), "json", 1100)).results.bindings
  .map(row => Object.fromEntries(Object.entries(row).map(([key, cell]) => [key, cell.value])))
const urls = {}
const address = f => urls[f] ?? "http://commons.wikimedia.org/wiki/Special:FilePath/" + encodeURIComponent(f).replace(/[!'()*]/g, c => ({ "'": "%27" })[c] ?? c).replace(/%3A/g, ":")
const nameOf = url => { const f = decodeURIComponent(url.split("Special:FilePath/")[1]).replaceAll("_", " "); urls[f] = url; return f }

const items = [...new Set(open.map(w => w.item).filter(Boolean))], facts = {}
for (const part of chunks(items, 80)) {
  const values = `VALUES ?i { ${part.map(id => "wd:" + id).join(" ")} }`
  for (const r of await sparql(`SELECT ?i ?label ?at { ${values} OPTIONAL { ?i rdfs:label ?label. FILTER(LANG(?label)="en") } OPTIONAL { ?i wdt:P625 ?at } }`)) facts[qid(r.i)] ??= { ...r, own: [], more: {} }
  for (const r of await sparql(`SELECT ?i ?f { ${values} ?i wdt:P18|wdt:P8517|wdt:P3451 ?f }`)) facts[qid(r.i)].own.push(nameOf(r.f))
}
const awards = { Q63348049: 3, Q63348069: 2, Q63348040: 2 } // featured, quality, valued
for (const id of items) {
  const rows = await commons(`SELECT ?u ?w ?h ?q { ?f wdt:P180 wd:${id}; schema:url ?u; schema:width ?w; schema:height ?h; schema:encodingFormat "image/jpeg". FILTER(?w >= 1600 && ?w > 1.2 * ?h && ?w < 2.4 * ?h) OPTIONAL { ?f wdt:P6731 ?q } } ORDER BY DESC(BOUND(?q)) DESC(?w) LIMIT 60`)
  for (const r of rows) facts[id].more[nameOf(r.u)] = Math.max(facts[id].more[nameOf(r.u)] ?? 0, awards[qid(r.q ?? "")] ?? 0)
}
for (const w of open) {
  const f = facts[w.item]
  if (!f) continue
  if (w.lat && !picks.item[w.key] && point(f.at) && km(w, point(f.at)) > Math.max(w.reach, w.sure ? 15 : 0)) { console.log(`? ${w.key}: ${f.label} is ${Math.round(km(w, point(f.at)))} km away`); continue }
  w.own = [...(w.files ?? []), ...f.own]
  w.more = Object.entries(f.more).sort((a, b) => b[1] - a[1]).map(([name]) => name).slice(0, 12)
  w.label = f.label
}
for (const w of open.filter(w => w.osm && !w.own?.length && !w.more?.length)) {
  const rows = await commons(`SELECT ?u { ?f wdt:P1259 ?at. FILTER(geof:distance(?at, "POINT(${w.lon} ${w.lat})"^^geo:wktLiteral) < ${Math.min(w.reach, 6)}) ?f schema:url ?u; schema:width ?w; schema:height ?h. FILTER(?w >= 1200 && ?w > 1.1 * ?h) } LIMIT 5000`)
  w.near = rows.map(r => nameOf(r.u)).filter(f => alike(w.name, f) >= 0.99).slice(0, 25)
}

// ---- 3. Size, licence and author ----
const licences = Object.fromEntries((await sparql(`SELECT DISTINCT ?l ?s { ?l wdt:P1813 ?s. FILTER(REGEX(?s, "^CC BY(-SA)? [1-4][.][0-9]( [A-Z]+)?$")) }`)).map(r => [qid(r.l), r.s.replace(/ [A-Z]{2,4}$/, port => port.toLowerCase())]))
Object.assign(licences, { Q6938433: "CC0", Q19652: "Public domain", Q98592850: "Public domain" })
const best = names => names.map(id => licences[id]).filter(l => allowedLicence.test(l ?? "")).sort((a, b) => /^Public/.test(a) - /^Public/.test(b) || (b === "CC0") - (a === "CC0") || a.split(" ").length - b.split(" ").length || b.localeCompare(a))[0]
const tidy = a => a?.replace(/<[^>]+>/g, " ").replace(/^(User:|Photo(graph)?( by)?:?|Author:?|©)\s*/i, "").replace(/\s*\((talk|Talk)[^)]*\)$|\s+(talk|contribs)$/g, "").replace(/\s+/g, " ").trim()
const isName = a => a && a.length <= 70 && !/unknown|anonymous|see below|https?:|[<>]/i.test(a)
const shots = {}
async function look(names) {
  for (const part of fitting([...new Set(names)].filter(f => !shots[f]), 40, address)) {
    // Two plain questions: asked as one with nested OPTIONALs this takes a hundred times longer.
    const values = `VALUES ?u { ${part.map(f => `<${address(f)}>`).join(" ")} } ?f schema:url ?u`
    const rows = [...await commons(`SELECT ?u ?w ?h ?m ?l ?c ?q { ${values}; schema:width ?w; schema:height ?h; schema:encodingFormat ?m. OPTIONAL { ?f wdt:P275 ?l } OPTIONAL { ?f wdt:P6216 ?c } OPTIONAL { ?f wdt:P6731 ?q } }`),
      ...await commons(`SELECT ?u ?who ?by { ${values}; p:P170 ?s. { ?s pq:P2093 ?who } UNION { ?s <http://www.wikidata.org/prop/statement/P170> ?by } }`)]
    const people = [...new Set(rows.filter(r => !r.who && /\/Q\d+$/.test(r.by ?? "")).map(r => qid(r.by)))]
    const called = people.length ? Object.fromEntries((await sparql(`SELECT ?i ?label { VALUES ?i { ${people.map(id => "wd:" + id).join(" ")} } ?i rdfs:label ?label. FILTER(LANG(?label) IN ("en","mul")) }`)).map(r => [qid(r.i), r.label])) : {}
    for (const f of part) {
      const own = rows.filter(r => nameOf(r.u) === f)
      if (!own[0]?.w) continue
      const { w, h, m } = own[0], a = own.map(r => tidy(r.who ?? called[qid(r.by ?? "")])).find(isName), l = best(own.flatMap(r => [qid(r.l ?? ""), qid(r.c ?? "")]))
      shots[f] = { f, a, l, w: +w, h: +h, award: Math.max(...own.map(r => awards[qid(r.q ?? "")] ?? 0)), fine: ["image/jpeg", "image/png"].includes(m) && +w >= 1000 && +h >= 560 && w / h < 3.2 && !!a && !!l }
    }
  }
}
// Older files say it only on their page: ask Commons itself, 50 at a time.
const plain = html => html.replace(/<(style|script)[\s\S]*?<\/\1>/g, "").replace(/<[^>]+>/g, " ").replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(n)).replace(/&nbsp;/g, " ").replace(/&quot;/g, "\"").replace(/&#x27;|&apos;/g, "'").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&amp;/g, "&").replace(/\s+/g, " ").trim()
async function ask(names) {
  for (const part of fitting([...new Set(names)].sort(), 50, f => `File:${f}|`)) {
    const { query } = await get("https://commons.wikimedia.org/w/api.php?" + new URLSearchParams({ action: "query", format: "json", formatversion: "2", titles: part.map(f => "File:" + f).join("|"), redirects: "1", prop: "imageinfo", iiprop: "size|mime|extmetadata", iiextmetadatafilter: "Artist|LicenseShortName|Attribution" }))
    for (const page of query.pages) {
      const info = page.imageinfo?.[0], f = page.title.slice(5)
      if (!info) { console.log(`! Commons has no ${page.title}`); shots[f] = { f, fine: false }; continue }
      const meta = key => plain(info.extmetadata?.[key]?.value ?? "")
      const l = meta("LicenseShortName").replace(/^CC0 1\.0$/, "CC0"), a = [meta("Attribution"), meta("Artist")].map(tidy).find(isName)
      shots[f] = { ...shots[f], f, a, l, w: info.width, h: info.height, fine: ["image/jpeg", "image/png"].includes(info.mime) && info.width >= 1000 && info.height >= 560 && info.width / info.height < 3.2 && !!a && allowedLicence.test(l) }
    }
    for (const r of [...(query.redirects ?? []), ...(query.normalized ?? [])].reverse()) shots[r.from.slice(5)] = shots[r.to.slice(5)]
  }
}
await look([...Object.values(picks.use), ...open.flatMap(w => [...(w.own ?? []), ...(w.more ?? []), ...(w.near ?? [])])])
const not = /\b(maps?|flag|logo|coat of arms|plan|diagram|locator|seal|signs?|signboard|poster|stamp|portrait|collage|montage|graph|icon|panorama 360|airport|station|ISS0\d+|satellite|landsat|sentinel)\b/i
const usable = names => (names ?? []).map(f => shots[f]).filter(s => s?.fine && !not.test(s.f))
const wide = s => s.w / s.h >= 1.15 && s.w / s.h <= 2.6
// Files whose page alone names the author or the licence, when nothing else would do.
await ask([...Object.values(picks.use), ...open.filter(w => !usable(w.own).some(wide) && !usable(w.more).length).flatMap(w => [...(w.own ?? []), ...(w.near ?? []).slice(0, 5)])].filter(f => !shots[f]?.fine))

/** The item's own picture first: people chose it to show exactly this. Then files that depict it, awarded ones before others. */
const options = w => {
  const own = usable(w.own), more = usable(w.more), near = usable(w.near).sort((a, b) => b.award - a.award || b.w - a.w)
  return [...new Set([...own.filter(s => wide(s) && (s.w >= 1600 || !more.length)), ...more, ...own.filter(wide), ...near.filter(wide), ...own])]
}
const chosen = {}
for (const w of wanted) {
  if (picks.drop.includes(w.key)) continue
  if (!picks.use[w.key]) { w.options = options(w); if (w.options[0]) chosen[w.key] = w.options[0]; continue }
  const s = shots[picks.use[w.key]]
  if (s?.fine) chosen[w.key] = s; else console.log(`! ${w.key}: the picked file cannot be used: ${JSON.stringify(s ?? picks.use[w.key])}`)
}
// Last, what Commons itself says today about every photo that ships.
if (process.argv.includes("--check")) {
  await ask(Object.values(chosen).map(s => s.f))
  for (const key of Object.keys(chosen)) {
    const now = shots[chosen[key].f]
    if (now.fine) { if (now.l !== chosen[key].l || now.a !== chosen[key].a) console.log(`  ${key}: ${chosen[key].a}, ${chosen[key].l} → ${now.a}, ${now.l}`); chosen[key] = now }
    else { console.log(`! ${key}: Commons does not agree: ${JSON.stringify(now)}`); delete chosen[key] }
  }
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
writeFileSync(join(store, "report.json"), JSON.stringify(wanted.map(w => ({ key: w.key, name: w.name, item: w.item, label: w.label, guess: w.guess, near: !!w.near, shot: chosen[w.key], options: w.options?.slice(1, 12) })), null, 1))

// The address that Commons' own imageinfo gives for thumbnails.
if (thumbs) for (const w of wanted) {
  const s = chosen[w.key]
  if (!s) continue
  const name = s.f.replaceAll(" ", "_"), hash = createHash("md5").update(name).digest("hex")
  const file = join(thumbs, w.key.replace(/[:/]/g, "__") + ".jpg")
  try { writeFileSync(file, await get(`https://thumb.wikimedia.org/wikipedia/commons/thumb/${hash[0]}/${hash.slice(0, 2)}/${encodeURIComponent(name)}/330px-${encodeURIComponent(name)}`, "bytes", 1200)) } catch (e) { console.log(`! ${w.key}: ${e.message}`) }
}
