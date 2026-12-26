// Compares guide places with OpenStreetMap. Needs network access.
//   node tools/check-destinations.mjs destinations/thailand.json            report anything that looks misplaced
//   node tools/check-destinations.mjs --suggest destinations/thailand.json  list OpenStreetMap candidates for places without an osm id
// Behind a proxy, set NODE_USE_ENV_PROXY=1. Nominatim allows one request a second, shared here across processes. Answers are cached.
import { existsSync, mkdirSync, readFileSync, rmSync, statSync, writeFileSync } from "node:fs"
import { createHash } from "node:crypto"
import { tmpdir } from "node:os"
import { join } from "node:path"
import { km } from "./content.mjs"

const store = process.env.OSM_CACHE || join(tmpdir(), "osm-cache")
mkdirSync(store, { recursive: true })
const wait = ms => new Promise(done => setTimeout(done, ms))

async function turn() {
  const lock = join(store, "lock"), stamp = join(store, "last")
  for (;;) {
    try { mkdirSync(lock); break } catch {
      try { if (Date.now() - statSync(lock).mtimeMs > 40_000) rmSync(lock, { recursive: true, force: true }) } catch { /* another process released it */ }
      await wait(120)
    }
  }
  const last = existsSync(stamp) ? Number(readFileSync(stamp, "utf8")) : 0
  await wait(Math.max(0, last + 1100 - Date.now()))
  return () => { writeFileSync(stamp, String(Date.now())); rmSync(lock, { recursive: true, force: true }) }
}

async function ask(path) {
  const file = join(store, createHash("sha1").update(path).digest("hex") + ".json")
  if (existsSync(file)) return JSON.parse(readFileSync(file, "utf8"))
  for (let attempt = 1; ; attempt++) {
    const release = await turn()
    try {
      const response = await fetch("https://nominatim.openstreetmap.org" + path, {
        headers: { "User-Agent": "travel-content-check/1.0", "Accept-Language": "en" }, signal: AbortSignal.timeout(25_000) })
      if (!response.ok) throw new Error(`HTTP ${response.status}`)
      const data = await response.json()
      writeFileSync(file, JSON.stringify(data))
      return data
    } catch (e) {
      if (attempt === 4) throw new Error(`OpenStreetMap lookup failed: ${e.message}`)
      await wait(attempt * 4000)
    } finally { release() }
  }
}

const ref = r => `${r.osm_type}/${r.osm_id}`
const at = r => ({ lat: Number(r.lat), lon: Number(r.lon) })
// Half the diagonal of the mapped shape: a national park's centre can sit far from its visitor entrance.
const reach = r => { const [s, n, w, e] = (r.boundingbox ?? [0, 0, 0, 0]).map(Number); return km({ lat: s, lon: w }, { lat: n, lon: e }) / 2 }

async function search(name, near, span = 0.7) {
  const box = [near.lon - span, near.lat + span, near.lon + span, near.lat - span].map(x => x.toFixed(3)).join(",")
  return ask(`/search?format=jsonv2&limit=5&bounded=1&viewbox=${box}&q=${encodeURIComponent(name)}`)
}

const suggest = process.argv.includes("--suggest")
let warnings = 0
for (const path of process.argv.slice(2).filter(a => !a.startsWith("--"))) {
  const data = JSON.parse(readFileSync(path, "utf8"))
  const known = new Map()
  const ids = data.guides.flatMap(g => g.places).map(p => p.osm).filter(Boolean)
  for (let i = 0; i < ids.length; i += 40) {
    const batch = ids.slice(i, i + 40).map(id => id[0].toUpperCase() + id.split("/")[1]).join(",")
    for (const r of await ask(`/lookup?format=jsonv2&osm_ids=${batch}`)) known.set(ref(r), r)
  }
  for (const guide of data.guides) for (const place of guide.places) {
    const label = `${data.id}/${guide.id}/${place.id}`
    if (place.osm) {
      const found = known.get(place.osm)
      const off = found && km(place, at(found))
      if (!found) { warnings++; console.log(`✗ ${label}: ${place.osm} is not on OpenStreetMap`) }
      else if (off > Math.max(0.4, reach(found))) { warnings++; console.log(`✗ ${label}: ${off.toFixed(2)} km from ${place.osm} "${found.name || found.display_name}" at ${found.lat},${found.lon}`) }
      else if (suggest) console.log(`✓ ${label}: ${place.osm} "${found.name || found.display_name.split(",")[0]}"`)
      continue
    }
    if (!suggest) { warnings++; console.log(`? ${label}: no osm id`); continue }
    const results = await search(place.name, guide)
    console.log(`? ${label} "${place.name}" now ${place.lat},${place.lon}`)
    for (const r of results) console.log(`     ${ref(r)}  ${Number(r.lat).toFixed(5)},${Number(r.lon).toFixed(5)}  ${km(place, at(r)).toFixed(2)} km  ${r.category}/${r.type}  ${r.display_name.slice(0, 90)}`)
    if (!results.length) console.log("     nothing found within range")
  }
}
if (!suggest) console.log(warnings ? `${warnings} places need a look` : "All places match OpenStreetMap")
process.exitCode = !suggest && warnings ? 1 : 0
