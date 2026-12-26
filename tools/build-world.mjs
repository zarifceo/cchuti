#!/usr/bin/env node
// Turns Natural Earth's public-domain country shapes into two small files the app draws itself.
//   data/world.bin   110m shapes for the globe, with a point for each country too small to have a shape there
//   data/region.bin  50m shapes, simplified, for route maps closer in
//
//   node tools/build-world.mjs [folder with the downloaded .geojson files]
// Without a folder it downloads them from the official repository. app/src/main/java/app/chhuti/World.kt reads the result.
// A border is stored once, as an arc both countries refer to, so neighbours never drift apart when it is simplified.
import { mkdirSync, readFileSync, writeFileSync } from "node:fs"
import { fileURLToPath } from "node:url"
import path from "node:path"

const root = path.dirname(path.dirname(fileURLToPath(import.meta.url)))
const folder = process.argv[2]
const LIMIT = 120 * 1024

async function shapes(scale) {
  const name = `ne_${scale}_admin_0_countries.geojson`
  if (folder) return JSON.parse(readFileSync(path.join(folder, name), "utf8"))
  const response = await fetch(`https://raw.githubusercontent.com/nvkelso/natural-earth-vector/master/geojson/${name}`, { headers: { "User-Agent": "travel-research/1.0" } })
  if (!response.ok) throw new Error(`${name}: ${response.status}`)
  return response.json()
}

// Natural Earth gives these no ISO code of their own. Siachen stays without a country: it belongs to a dispute, not to a trip.
const folded = { CYN: "CY", SOL: "SO" }
const isoOf = p => /^[A-Z]{2}$/.test(p.ISO_A2_EH) ? p.ISO_A2_EH : folded[p.ADM0_A3] ?? "--"
const key = ([x, y]) => `${x.toFixed(5)},${y.toFixed(5)}`
const area = ring => Math.abs(ring.reduce((sum, [x, y], i) => { const [a, b] = ring[(i + 1) % ring.length]; return sum + x * b - a * y }, 0) / 2) * Math.cos(ring[0][1] * Math.PI / 180)
// The cuts along the date line and at the south pole are in the data, not on the ground.
const cut = (a, b) => Math.abs(a[0]) > 179.99 && a[0] === b[0] || a[1] < -89.9 && b[1] < -89.9

function simplify(points, tolerance) {
  const keep = new Uint8Array(points.length)
  keep[0] = keep[points.length - 1] = 1
  const work = [[0, points.length - 1]]
  while (work.length) {
    const [from, to] = work.pop()
    const [ax, ay] = points[from], [bx, by] = points[to]
    const squeeze = Math.cos((ay + by) / 2 * Math.PI / 180)
    const dx = (bx - ax) * squeeze, dy = by - ay, length = dx * dx + dy * dy
    let far = tolerance, at = -1
    for (let i = from + 1; i < to; i++) {
      const px = (points[i][0] - ax) * squeeze, py = points[i][1] - ay
      const t = length ? Math.min(1, Math.max(0, (px * dx + py * dy) / length)) : 0
      const d = Math.hypot(px - t * dx, py - t * dy)
      if (d > far) { far = d; at = i }
    }
    if (at > 0) { keep[at] = 1; work.push([from, at], [at, to]) }
  }
  return points.filter((_, i) => keep[i])
}

function build(data, { tolerance, scale, smallest, skip = [] }, points = []) {
  const countries = new Map()
  for (const { properties, geometry } of data.features) {
    const iso = isoOf(properties)
    if (skip.includes(iso)) continue
    const parts = geometry.type === "Polygon" ? [geometry.coordinates] : geometry.coordinates
    const biggest = Math.max(...parts.map(part => area(part[0])))
    const rings = parts.filter(part => area(part[0]) >= Math.min(smallest, biggest)).flat().filter((ring, i) => i === 0 || area(ring) >= smallest)
      .map(ring => ring.slice(0, -1)).map(ring => ring.map(([x, y]) => [Math.abs(x) > 179.99 ? Math.sign(x) * 180 : x, y]))
    const old = countries.get(iso)
    if (old) old.rings.push(...rings); else countries.set(iso, { iso, at: [properties.LABEL_X, properties.LABEL_Y], rings })
  }

  // A corner is a point where the neighbours along the line are not the same for everybody who uses it.
  const beside = new Map(), corners = new Set()
  for (const { rings } of countries.values()) for (const ring of rings) ring.forEach((point, i) => {
    const before = ring.at(i - 1), after = ring[(i + 1) % ring.length]
    const pair = [key(before), key(after)].sort().join("|"), id = key(point)
    if (beside.has(id) && beside.get(id) !== pair) corners.add(id)
    beside.set(id, pair)
    if (cut(before, point) !== cut(point, after)) corners.add(id)
  })

  const arcs = [], found = new Map()
  for (const country of countries.values()) country.refs = country.rings.map(ring => {
    let start = ring.findIndex(point => corners.has(key(point)))
    if (start < 0) start = ring.reduce((best, point, i) => key(point) < key(ring[best]) ? i : best, 0)
    const turned = [...ring.slice(start), ...ring.slice(0, start), ring[start]]
    const refs = []
    for (let from = 0, i = 1; i < turned.length; i++) if (corners.has(key(turned[i])) || i === turned.length - 1) {
      const line = turned.slice(from, i + 1), forward = line.map(key).join(" "), back = line.map(key).reverse().join(" ")
      let ref = found.has(forward) ? found.get(forward) * 2 : found.has(back) ? found.get(back) * 2 + 1 : -1
      if (ref < 0) { found.set(forward, arcs.length); ref = arcs.length * 2; arcs.push({ line, users: [], cut: cut(line[0], line[1]) }) }
      arcs[ref >> 1].users.push(country.iso)
      refs.push(ref); from = i
    }
    return refs
  })
  for (const arc of arcs) {
    const line = simplify(arc.line, tolerance).map(([x, y]) => [Math.round(x * scale), Math.round(y * scale)])
    arc.points = line.filter((p, i) => i === 0 || i === line.length - 1 || p[0] !== line[i - 1][0] || p[1] !== line[i - 1][1])
    arc.coast = arc.users.length === 1
    arc.border = !arc.coast && new Set(arc.users).size > 1
  }

  // The coast: every arc that only one country uses, joined into rings again.
  const starts = new Map(), land = [], used = new Set()
  for (const country of countries.values()) for (const ref of country.refs.flat()) if (arcs[ref >> 1].coast) {
    const line = arcs[ref >> 1].line, id = key(ref & 1 ? line.at(-1) : line[0])
    if (!starts.has(id)) starts.set(id, []); starts.get(id).push(ref)
  }
  for (const list of starts.values()) for (const first of list) if (!used.has(first)) {
    const ring = []; let ref = first
    while (ref !== undefined && !used.has(ref)) {
      used.add(ref); ring.push(ref)
      const line = arcs[ref >> 1].line
      ref = starts.get(key(ref & 1 ? line[0] : line.at(-1)))?.find(next => !used.has(next))
    }
    land.push(ring)
  }

  const out = [scale]
  const number = n => { while (n > 127) { out.push(n & 127 | 128); n = Math.floor(n / 128) } out.push(n) }
  const signed = n => number(n < 0 ? -2 * n - 1 : 2 * n)
  number(arcs.length)
  let x = 0, y = 0
  for (const arc of arcs) {
    out.push(arc.cut ? 0 : arc.coast ? 1 : arc.border ? 2 : 0)
    number(arc.points.length)
    for (const [px, py] of arc.points) { signed(px - x); signed(py - y); x = px; y = py }
  }
  const all = [...countries.values(), ...points.filter(p => !countries.has(p.iso))]
  number(all.length)
  for (const { iso, at, refs = [] } of all) {
    out.push(iso.charCodeAt(0), iso.charCodeAt(1)); signed(Math.round(at[0] * scale)); signed(Math.round(at[1] * scale))
    number(refs.length); for (const ring of refs) { number(ring.length); ring.forEach(number) }
  }
  number(land.length); for (const ring of land) { number(ring.length); ring.forEach(number) }
  const count = arcs.reduce((sum, arc) => sum + arc.points.length, 0)
  console.log(`${all.length} countries, ${arcs.length} arcs (${arcs.filter(a => a.border).length} borders), ${land.length} coasts, ${count} points, ${out.length} bytes`)
  return Buffer.from(out)
}

const near = await shapes("50m")
const tiny = near.features.map(f => ({ iso: isoOf(f.properties), at: [f.properties.LABEL_X, f.properties.LABEL_Y] })).filter(p => p.iso !== "--")
const files = {
  "world.bin": build(await shapes("110m"), { tolerance: 0.015, scale: 100, smallest: 0 }, tiny.filter((p, i) => tiny.findIndex(q => q.iso === p.iso) === i)),
  "region.bin": build(near, { tolerance: 0.028, scale: 100, smallest: 0.012, skip: ["AQ"] }),
}
const size = Object.values(files).reduce((sum, file) => sum + file.length, 0)
if (size > LIMIT) throw new Error(`${size} bytes is more than the ${LIMIT} the app has room for`)
mkdirSync(path.join(root, "data"), { recursive: true })
for (const [name, file] of Object.entries(files)) writeFileSync(path.join(root, "data", name), file)
console.log(`${size} bytes in all`)
