#!/usr/bin/env node
// Refreshes the measured data the planner compares destinations with. Nothing in it is estimated by hand.
//   data/climate.json  usual highs, lows and rainy days of each month for every guide, from ten years of ERA5 weather data and station records
//   data/prices.json   how expensive everyday life is compared with Bangladesh, from World Bank price levels
//   data/advice.json   whether the UK government advises against travel to a country or parts of it, from GOV.UK
//
//   node tools/update-data.mjs climate|prices|advice [--all]
// Climate normally only fetches guides that are new or have moved. --all fetches everything again.
import { mkdirSync, readFileSync, readdirSync, writeFileSync, existsSync } from "node:fs"
import { tmpdir } from "node:os"
import { gunzipSync } from "node:zlib"
import { fileURLToPath } from "node:url"
import path from "node:path"

const root = path.dirname(path.dirname(fileURLToPath(import.meta.url)))
const [task, flag] = process.argv.slice(2)
const headers = { "User-Agent": "travel-research/1.0" }
const today = new Date().toISOString().slice(0, 10)
const pause = ms => new Promise(done => setTimeout(done, ms))

function destinations() {
  const folder = process.env.DESTINATIONS ?? path.join(root, "destinations")
  return readdirSync(folder).filter(name => name.endsWith(".json") && !["credits.json", "photos.json", "food.json"].includes(name)).map(name => JSON.parse(readFileSync(path.join(folder, name), "utf8")))
}

function save(name, data) {
  mkdirSync(path.join(root, "data"), { recursive: true })
  writeFileSync(path.join(root, "data", name), JSON.stringify(data, null, 1).replace(/\[\s+([^\[\]{}]*?)\s+\]/g, (_, body) => `[${body.replace(/\s+/g, " ")}]`) + "\n")
}

async function json(url) {
  for (let attempt = 1; ; attempt++) {
    const response = await fetch(url, { headers }).catch(error => ({ ok: false, status: error.message }))
    if (response.ok) return response.json()
    if (attempt === 5) throw new Error(`${response.status} from ${new URL(url).host}`)
    // The archive answers 429 when a minute's allowance is used up.
    await pause(response.status === 429 ? 61_000 : 3000 * attempt)
  }
}

const YEARS = [2016, 2025]
const RAINY_MM = 3
/** The nearest weather stations for islands too small for either grid. */
const STATIONS = { male: "43555099999", maafushi: "43555099999" }

/** Averages daily weather-model records into twelve months: the middle of the day's range, and days with at least 3 mm of rain. */
export function months(daily) {
  const sums = Array.from({ length: 12 }, () => ({ days: 0, mean: 0, rain: 0, months: new Set() }))
  daily.time.forEach((date, i) => {
    const high = daily.temperature_2m_max[i], low = daily.temperature_2m_min[i], mm = daily.precipitation_sum[i]
    if (high == null || low == null || mm == null) return
    const month = sums[Number(date.slice(5, 7)) - 1]
    month.days++; month.mean += (high + low) / 2; if (mm >= RAINY_MM) month.rain++
    month.months.add(date.slice(0, 7))
  })
  if (sums.some(month => month.days < 28)) throw new Error("Incomplete weather record")
  return { mean: sums.map(m => m.mean / m.days), rain: sums.map(m => m.rain / m.months.size) }
}

/**
 * A weather model knows how warm a place has been lately but makes days too cool and nights too warm, and it sees drizzle
 * where stations see none. Station records from 1961 to 1990 have the range between day and night and the rainy days right,
 * but are cooler than today. Together they are off by about 0.8 °C by day, 0.9 °C at night and 1.7 rainy days a month,
 * measured against the official averages of 26 to 30 cities. Alone, the model is off by 1.4 °C, 1.0 °C and 2.8 days.
 * Where they are more than 3 °C apart the model's cell is not the place at all: for Hunza it is a glacier above the valley.
 */
export function blend(model, record) {
  const apart = record.mean ? Math.abs(model.mean.reduce((sum, mean, i) => sum + mean - record.mean[i], 0) / 12) : 0
  const middle = apart > 3 ? record.mean : model.mean
  return {
    high: middle.map((mean, i) => Math.round(mean + record.range[i] / 2)),
    low: middle.map((mean, i) => Math.round(mean - record.range[i] / 2)),
    rain: model.rain.map((days, i) => Math.round((days + (record.rain?.[i] ?? days)) / 2)),
  }
}

/** The grid cell that fits a place best: near it, and at about its height. Its temperatures are moved to the place's height, in metres. */
export function bestCell(cells, at, height) {
  let best = null
  for (const cell of cells) {
    const km = Math.hypot((cell.lat - at[0]) * 111, (cell.lon - at[1]) * 111 * Math.cos(at[0] * Math.PI / 180))
    const cost = km + Math.abs(cell.height - height) / 12
    if (km <= 45 && (!best || cost < best.cost)) best = { ...cell, cost }
  }
  return best && { ...best, mean: best.mean.map(mean => mean + (best.height - height) * 0.0065) }
}

/** Station climatology on a 10-minute grid: New and others 2002, "CRU CL 2.0". Four text files of up to 11 MB, kept in the temporary folder. */
async function stationGrid(places) {
  const cells = new Map()
  for (const [name, use] of [["elv", v => ({ height: v[0] * 1000 })], ["tmp", v => ({ mean: v })], ["dtr", v => ({ range: v })], ["rd0", v => ({ rain: v })]]) {
    const file = path.join(tmpdir(), `cru-cl-2-${name}.gz`)
    if (!existsSync(file)) {
      const answer = await fetch(`https://crudata.uea.ac.uk/cru/data/hrg/tmc/grid_10min_${name}.dat.gz`, { headers })
      if (!answer.ok) throw new Error(`${answer.status} for the station grid`)
      writeFileSync(file, Buffer.from(await answer.arrayBuffer()))
    }
    for (const line of gunzipSync(readFileSync(file)).toString("latin1").split("\n")) {
      const [lat, lon, ...values] = line.trim().split(/\s+/).map(Number)
      if (!values.length || !places.some(at => Math.abs(at[0] - lat) < 0.5 && Math.abs(at[1] - lon) < 0.5)) continue
      cells.set(`${lat},${lon}`, { ...cells.get(`${lat},${lon}`), lat, lon, ...use(values) })
    }
  }
  return [...cells.values()].filter(cell => cell.height !== undefined && cell.mean && cell.range && cell.rain)
}

/** Measured highs and lows at one station, from NOAA's Global Summary of the Day. */
async function station(id) {
  const sums = Array.from({ length: 12 }, () => ({ days: 0, high: 0, low: 0 }))
  for (let year = YEARS[0]; year <= YEARS[1]; year++) {
    const answer = await fetch(`https://www.ncei.noaa.gov/data/global-summary-of-the-day/access/${year}/${id}.csv`, { headers })
    if (!answer.ok) throw new Error(`${answer.status} for station ${id}`)
    const [head, ...rows] = (await answer.text()).trim().split("\n").map(line => [...line.matchAll(/"([^"]*)"/g)].map(match => match[1].trim()))
    for (const row of rows) {
      const value = name => Number(row[head.indexOf(name)])
      if (value("MAX") > 900 || value("MIN") > 900) continue
      const month = sums[Number(row[head.indexOf("DATE")].slice(5, 7)) - 1]
      month.days++; month.high += (value("MAX") - 32) / 1.8; month.low += (value("MIN") - 32) / 1.8
    }
  }
  if (sums.some(month => month.days < 200)) throw new Error(`Station ${id} has too few days`)
  return { mean: sums.map(m => (m.high + m.low) / 2 / m.days), range: sums.map(m => (m.high - m.low) / m.days) }
}

async function climate() {
  const file = path.join(root, "data", "climate.json")
  const old = existsSync(file) && flag !== "--all" ? JSON.parse(readFileSync(file, "utf8")).guides : {}
  const result = {}
  const wanted = []
  for (const guide of destinations().flatMap(country => country.guides)) {
    const at = [guide.lat, guide.lon].map(value => Number(value.toFixed(2)))
    if (old[guide.id] && old[guide.id].at.join() === at.join()) result[guide.id] = old[guide.id]
    else wanted.push({ id: guide.id, at })
  }
  const write = () => save("climate.json", { ...CLIMATE, checkedOn: today, guides: Object.fromEntries(Object.entries(result).sort(([a], [b]) => a.localeCompare(b))) })
  const grid = wanted.length ? await stationGrid(wanted.map(guide => guide.at)) : []
  for (const [i, guide] of wanted.entries()) {
    const answer = await json(`https://archive-api.open-meteo.com/v1/archive?latitude=${guide.at[0]}&longitude=${guide.at[1]}&start_date=${YEARS[0]}-01-01&end_date=${YEARS[1]}-12-31` +
      "&daily=temperature_2m_max,temperature_2m_min,precipitation_sum&timezone=auto")
    let model = months(answer.daily), record = bestCell(grid, guide.at, answer.elevation)
    if (!record) {
      if (!STATIONS[guide.id]) throw new Error(`No station record near ${guide.id}. Add the nearest station to STATIONS.`)
      record = await station(STATIONS[guide.id]); model = { ...model, mean: record.mean }
    }
    result[guide.id] = { at: guide.at, ...blend(model, record) }
    console.log(`${i + 1}/${wanted.length} ${guide.id} ${result[guide.id].high.join(" ")}`)
    // The archive allows about twenty of these long requests a day. What is done is kept, so run it again tomorrow for the rest.
    write()
    await pause(1500)
  }
  write()
}

export const CLIMATE = {
  source: "Temperatures 2016–2025: ERA5 and ERA5-Land, Copernicus Climate Change Service, via Open-Meteo.com (CC BY 4.0). Day and night range and rainy days: Climatic Research Unit, University of East Anglia, CRU CL 2.0 (ODbL). Malé: NOAA Global Summary of the Day.",
  url: "https://open-meteo.com/en/docs/historical-weather-api", license: "This file is available under the Open Database License 1.0.", years: YEARS.join("–"),
}

async function prices() {
  // Price level = purchasing power parity for household spending divided by the exchange rate.
  const countries = [...new Set(["BD", ...destinations().map(country => country.iso)])].sort()
  const indicator = async name => {
    const values = {}
    const [, rows] = await json(`https://api.worldbank.org/v2/country/${countries.filter(code => code !== "TW").join(";")}/indicator/${name}?format=json&date=2015:2030&per_page=5000`)
    for (const row of rows ?? []) if (row.value != null) (values[row.country.id] ??= {})[row.date] = row.value
    return values
  }
  const parity = await indicator("PA.NUS.PRVT.PP"), exchange = await indicator("PA.NUS.FCRF")
  const level = code => {
    // The euro area's exchange rate is published for the area, not for each member.
    const rates = exchange[code] ?? {}
    const year = Object.keys(parity[code] ?? {}).filter(y => rates[y]).sort().at(-1)
    return year && { value: parity[code][year] / rates[year], year }
  }
  const home = level("BD")
  const levels = {}
  for (const code of countries) {
    const there = level(code)
    if (there) levels[code] = { level: Number((there.value / home.value).toFixed(2)), year: Number(there.year) }
    else console.warn(`No price level for ${code}`)
  }
  save("prices.json", {
    source: "World Bank, World Development Indicators: PPP conversion factor for household consumption and official exchange rate (CC BY 4.0)",
    url: "https://data.worldbank.org/indicator/PA.NUS.PRVT.PP", checkedOn: today, comparedWith: "BD", levels,
  })
  console.log(levels)
}

/** The only government travel advice we found as open, dated data. It is written for British travellers, and the app says so. */
async function advice() {
  const slugs = { uae: "united-arab-emirates", turkiye: "turkey" }
  const countries = {}
  for (const { id } of destinations()) {
    if (id === "bangladesh" || id === "uk") continue
    const page = await json(`https://www.gov.uk/api/content/foreign-travel-advice/${slugs[id] ?? id}`)
    const levels = page.details.alert_status ?? []
    const odd = levels.filter(level => !/^avoid_all(_but_essential)?_travel_to_(parts|whole_country)$/.test(level))
    if (odd.length) throw new Error(`Unknown level for ${id}: ${odd}`)
    countries[id] = { levels, reviewedOn: (page.details.reviewed_at ?? page.public_updated_at).slice(0, 10), url: page.web_url ?? `https://www.gov.uk${page.base_path}` }
    await pause(200)
  }
  save("advice.json", { source: "GOV.UK foreign travel advice (Open Government Licence v3.0)", url: "https://www.gov.uk/foreign-travel-advice", checkedOn: today, countries })
  console.log(Object.entries(countries).filter(([, a]) => a.levels.length).map(([id, a]) => `${id}: ${a.levels.join(", ")}`).join("\n"))
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  if (task === "climate") await climate()
  else if (task === "prices") await prices()
  else if (task === "advice") await advice()
  else { console.error("Use climate, prices or advice."); process.exit(2) }
}
