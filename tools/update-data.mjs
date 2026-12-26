#!/usr/bin/env node
// Refreshes the measured data the planner compares destinations with. Nothing in it is estimated by hand.
//   data/climate.json  monthly highs, lows and rainy days for every guide, from ERA5 weather records via Open-Meteo
//   data/prices.json   how expensive everyday life is compared with Bangladesh, from World Bank price levels
//   data/advice.json   whether the UK government advises against travel to a country or parts of it, from GOV.UK
//
//   node tools/update-data.mjs climate|prices|advice [--all]
// Climate normally only fetches guides that are new or have moved. --all fetches everything again.
import { mkdirSync, readFileSync, readdirSync, writeFileSync, existsSync } from "node:fs"
import { fileURLToPath } from "node:url"
import path from "node:path"

const root = path.dirname(path.dirname(fileURLToPath(import.meta.url)))
const [task, flag] = process.argv.slice(2)
const headers = { "User-Agent": "travel-research/1.0" }
const today = new Date().toISOString().slice(0, 10)
const pause = ms => new Promise(done => setTimeout(done, ms))

function destinations() {
  const folder = process.env.DESTINATIONS ?? path.join(root, "destinations")
  return readdirSync(folder).filter(name => name.endsWith(".json")).map(name => JSON.parse(readFileSync(path.join(folder, name), "utf8")))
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

/** Averages daily records into twelve months. A rainy day has at least 1 mm. */
export function months(daily) {
  const sums = Array.from({ length: 12 }, () => ({ days: 0, high: 0, low: 0, rain: 0, mm: 0, months: new Set() }))
  daily.time.forEach((date, i) => {
    const high = daily.temperature_2m_max[i], low = daily.temperature_2m_min[i], mm = daily.precipitation_sum[i]
    if (high == null || low == null || mm == null) return
    const month = sums[Number(date.slice(5, 7)) - 1]
    month.days++; month.high += high; month.low += low; month.mm += mm; if (mm >= 1) month.rain++
    month.months.add(date.slice(0, 7))
  })
  if (sums.some(month => month.days < 28)) throw new Error("Incomplete weather record")
  return {
    high: sums.map(m => Math.round(m.high / m.days)), low: sums.map(m => Math.round(m.low / m.days)),
    rain: sums.map(m => Math.round(m.rain / m.months.size)), mm: sums.map(m => Math.round(m.mm / m.months.size)),
  }
}

async function climate() {
  const file = path.join(root, "data", "climate.json")
  const old = existsSync(file) && flag !== "--all" ? JSON.parse(readFileSync(file, "utf8")).guides : {}
  const guides = destinations().flatMap(country => country.guides)
  const result = {}
  const wanted = []
  for (const guide of guides) {
    const at = [guide.lat, guide.lon].map(value => Number(value.toFixed(2)))
    if (old[guide.id] && old[guide.id].at.join() === at.join()) result[guide.id] = old[guide.id]
    else wanted.push({ id: guide.id, at })
  }
  const data = () => ({
    source: "ERA5 reanalysis, Copernicus Climate Change Service, via Open-Meteo.com (CC BY 4.0)", url: "https://open-meteo.com/en/docs/historical-weather-api",
    years: YEARS.join("–"), checkedOn: today, guides: Object.fromEntries(Object.entries(result).sort(([a], [b]) => a.localeCompare(b))),
  })
  for (const [i, guide] of wanted.entries()) {
    const answer = await json(`https://archive-api.open-meteo.com/v1/archive?latitude=${guide.at[0]}&longitude=${guide.at[1]}&start_date=${YEARS[0]}-01-01&end_date=${YEARS[1]}-12-31` +
      "&daily=temperature_2m_max,temperature_2m_min,precipitation_sum&timezone=auto")
    result[guide.id] = { at: guide.at, ...months(answer.daily) }
    console.log(`${i + 1}/${wanted.length} ${guide.id} ${result[guide.id].high.join(" ")}`)
    if (i % 10 === 9) save("climate.json", data())
    await pause(1500)
  }
  save("climate.json", data())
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
