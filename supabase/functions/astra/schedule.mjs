// Pure checks that keep a plan possible in time and space, whatever the model wrote.
export const minutesOf = time => {
  const found = /^([01]\d|2[0-3]):([0-5]\d)$/.exec(time ?? "")
  return found ? found[1] * 60 + +found[2] : null
}
export const clock = minutes => String(Math.floor(minutes / 60)).padStart(2, "0") + ":" + String(minutes % 60).padStart(2, "0")
export const bounded = (value, low, high, otherwise = low) => Number.isFinite(value) ? Math.min(high, Math.max(low, Math.round(value))) : otherwise
const five = minutes => Math.ceil(minutes / 5) * 5
const quarter = minutes => Math.ceil(minutes / 15) * 15

export function km(a, b) {
  const rad = Math.PI / 180
  const h = Math.sin((b.lat - a.lat) * rad / 2) ** 2 +
    Math.cos(a.lat * rad) * Math.cos(b.lat * rad) * Math.sin((b.lon - a.lon) * rad / 2) ** 2
  return 12742 * Math.asin(Math.sqrt(Math.min(1, h)))
}
const located = place => Number.isFinite(place?.lat) && Number.isFinite(place?.lon)

/** A careful guess at the minutes between two places: on foot when near, otherwise through city traffic or by road. */
export function between(a, b) {
  if (!located(a) || !located(b)) return 15
  const far = km(a, b)
  if (far < 0.2) return 5
  if (far < 1.5) return five(far * 1.3 / 4.5 * 60)
  return five(far * 1.3 / (far > 30 ? 50 : 20) * 60 + 10)
}

const EARLIEST = 4 * 60 + 30
const LATEST = 23 * 60
export const FAR = 90
const EVENING = 17 * 60

const length = stops => stops.slice(1).reduce((sum, stop, i) => sum + km(stops[i].place, stop.place), 0)

/** Every order of a short list. */
function* orders(list) {
  if (list.length < 2) { yield list; return }
  for (let i = 0; i < list.length; i++) for (const rest of orders([...list.slice(0, i), ...list.slice(i + 1)])) yield [list[i], ...rest]
}

/** Untangles a day that crosses the city again and again. The first stop and the evening stay, because sunsets and night markets have their hour. */
export function untangled(stops) {
  if (stops.length < 4 || stops.length > 8 || !stops.every(stop => located(stop.place))) return stops
  const end = stops.findIndex((stop, i) => i > 0 && stop.at >= EVENING)
  const middle = stops.slice(1, end < 0 ? stops.length : end)
  const tail = stops.slice(1 + middle.length)
  let best = stops
  for (const order of orders(middle)) {
    const path = [stops[0], ...order, ...tail]
    if (length(path) < length(best)) best = path
  }
  if (length(stops) < length(best) * 1.6 || length(stops) - length(best) < 8) return stops
  return best.map((stop, i) => ({ ...stop, at: stops[i].at }))
}

/** Puts one day's stops one after the other with time to get from each to the next. What no longer fits is left out. */
export function layDay(stops, from = EARLIEST, until = LATEST) {
  let last = 9 * 60
  const timed = stops.map(stop => ({ ...stop, at: last = minutesOf(stop.time) ?? last }))
  const kept = []
  let free = from
  let before = null
  for (const stop of untangled(timed.sort((a, b) => a.at - b.at))) {
    const earliest = before ? free + between(before.place, stop.place) : free
    // An hour that had to give way becomes one people say aloud.
    const at = stop.at >= earliest ? five(stop.at) : quarter(earliest)
    const minutes = Math.min(stop.minutes, until - at)
    // Half a visit is honest, a glimpse at closing time isn't.
    if (minutes < Math.min(30, stop.minutes) || minutes * 2 < stop.minutes) continue
    kept.push({ ...stop, at, minutes, time: clock(at) })
    free = at + minutes
    before = stop
  }
  return kept
}

function middle(places) {
  const known = places.filter(located)
  if (!known.length) return null
  // The place with the least distance to all others, so one far outlier can't pull the middle away.
  return known.map(place => [place, known.reduce((sum, other) => sum + km(place, other), 0)]).sort((a, b) => a[1] - b[1])[0][0]
}

const same = (a, b) => a && b && a.trim().toLowerCase() === b.trim().toLowerCase()

/** The place in the middle of each day's city, or of the day's own stops. Null when nothing is known. */
export const anchorsOf = (days, places) => days.map(day => middle(places.filter(place => same(place.city, day.city))) ?? middle((day.stops ?? []).map(stop => stop.place)))

/** When a day that begins in another city can start: after a morning drive, or in the afternoon when people fly. Null on other days. */
export function arrivals(anchors) {
  return anchors.map((here, i) => {
    const before = anchors[i - 1]
    const far = before && here ? km(before, here) : 0
    return far <= 60 ? null : Math.min(15 * 60, quarter(8 * 60 + far * 1.3 / 50 * 60 + 60))
  })
}

/** The days of the trip that the calculated Islamic calendar sets apart. The moon may shift them by a day. */
const islamic = (() => { try { return new Intl.DateTimeFormat("en-u-ca-islamic-umalqura", { month: "numeric", day: "numeric", timeZone: "UTC" }) } catch { return null } })()
export function season(date) {
  if (!islamic) return ""
  const part = Object.fromEntries(islamic.formatToParts(new Date(date)).map(({ type, value }) => [type, +value]))
  if (part.month === 9) return "Ramadan, expected"
  if (part.month === 10 && part.day <= 3) return "Eid al-Fitr, expected"
  if (part.month === 12 && part.day >= 8 && part.day <= 13) return "Hajj and Eid al-Adha, expected"
  return ""
}
export const weekday = date => new Date(date).toLocaleDateString("en", { weekday: "long", timeZone: "UTC" })

const AREA = 3
/**
 * Says in words where places lie, because a model compares words faster and better than coordinates: the same `area` for
 * neighbours, and `where` from the middle of their city.
 */
export function laid(places) {
  const areas = []
  const middles = new Map()
  const said = new Map()
  for (const place of places) {
    if (!located(place)) continue
    const city = (place.city ?? "").trim().toLowerCase()
    if (!middles.has(city)) middles.set(city, middle(places.filter(other => same(other.city, place.city) || other === place)))
    let area = areas.find(area => area.every(other => km(other, place) <= AREA))
    if (area) area.push(place); else areas.push(area = [place])
    const centre = middles.get(city)
    const far = km(centre, place)
    const angle = Math.atan2((place.lon - centre.lon) * Math.cos(place.lat * Math.PI / 180), place.lat - centre.lat) * 180 / Math.PI
    said.set(place, { area: "A" + (areas.indexOf(area) + 1), where: far < 1.5 ? "centre" : `${Math.round(far)} km ${["N", "NE", "E", "SE", "S", "SW", "W", "NW"][Math.round((angle + 360) / 45) % 8]}` })
  }
  return said
}

/** Moves places that lie far from the rest of their day to a day spent near them, or leaves them out. */
export function gathered(days, places, most, anchors = anchorsOf(days, places)) {
  const near = (i, place) => !anchors[i] || !located(place) || km(anchors[i], place) <= FAR
  const result = days.map((day, i) => ({ ...day, stops: day.stops.filter(stop => near(i, stop.place)) }))
  days.forEach((day, i) => {
    for (const stop of day.stops) if (!near(i, stop.place)) {
      const other = result.find((next, j) => anchors[j] && near(j, stop.place) && next.stops.length < most)
      if (other) other.stops.push(stop)
    }
  })
  return result
}

/**
 * Checks proposed changes against the trip as it is. [stops] are the current ones by id, [places] the candidates.
 * Returns only operations that name real things, stay inside the trip, and leave no two timed stops at once.
 */
export function checkOps(raw, { stops, places, dates, kinds }, text, most = 12) {
  const now = new Map([...stops].map(([id, stop]) => [id, { ...stop }]))
  const taken = new Set([...stops.values()].map(stop => stop.name?.trim().toLowerCase()))
  const once = new Set()
  const ops = []
  const asked = new Map()
  const hour = value => minutesOf(value) === null ? "" : value
  for (const op of Array.isArray(raw) ? raw.slice(0, 40) : []) {
    if (ops.length >= most) break
    const before = ops.length
    const date = dates.has(op?.date) ? op.date : null
    // One change to one thing. A second opinion about the same stop would make the preview impossible to follow.
    const first = key => !once.has(key) && !!once.add(key)
    switch (op?.type) {
      case "add_stop": {
        const place = places.get(op.place)
        if (!place || !date || taken.has(place.name.trim().toLowerCase()) || !first("p" + op.place)) break
        const next = { type: "add_stop", place: place.id, date, time: hour(op.time), minutes: bounded(op.minutes, 15, 600, place.minutes || 60), why: text(op.why, 240) }
        now.set("new " + op.place, { ...place, date, time: next.time, minutes: next.minutes, op: next })
        ops.push(next)
        break
      }
      case "move_stop": {
        const stop = now.get(op.stop)
        if (!stop || !stops.has(op.stop) || !date || !first("s" + op.stop)) break
        const time = hour(op.time)
        if (stop.date === date && stop.time === time) break
        const next = { type: "move_stop", stop: stop.id, date, time }
        Object.assign(stop, { date, time, op: next })
        ops.push(next)
        break
      }
      case "set_minutes": {
        const stop = now.get(op.stop)
        const minutes = bounded(op.minutes, 15, 600, 0)
        if (!stop || !stops.has(op.stop) || !minutes || minutes === stop.minutes || !first("m" + op.stop)) break
        const next = { type: "set_minutes", stop: stop.id, minutes }
        Object.assign(stop, { minutes, length: next })
        ops.push(next)
        break
      }
      case "remove_stop": {
        const stop = stops.get(op.stop)
        if (!stop || !first("s" + op.stop)) break
        now.delete(op.stop)
        ops.push({ type: "remove_stop", stop: stop.id, why: text(op.why, 240) })
        break
      }
      case "day": {
        const [title, note] = [text(op.title, 60), text(op.note, 300)]
        if (date && (title || note) && first("d" + date)) ops.push({ type: "day", date, title, note })
        break
      }
      case "pack": { const item = text(op.item, 60); if (item && first("i" + item.toLowerCase())) ops.push({ type: "pack", item }); break }
      case "idea": { const idea = text(op.text, 200); if (idea && first("t" + idea.toLowerCase())) ops.push({ type: "idea", text: idea }); break }
      case "todo_booking": {
        const name = text(op.name, 100)
        if (name && kinds.includes(op.kind) && first("b" + name.toLowerCase())) ops.push({ type: "todo_booking", kind: op.kind, name, date: date ?? "" })
      }
    }
    if (ops.length > before) asked.set(ops[before], op)
  }
  const fine = settled(ops, [...now.values()])
  // Whatever counted on a dropped change has to be looked at again without it.
  return fine.length === ops.length ? ops : checkOps(fine.map(op => asked.get(op)), { stops, places, dates, kinds }, text, most)
}

/** Gives every stop an operation touched a free time on its day. One that finds none, or was only lengthened into the next, is dropped. */
function settled(ops, stops) {
  const dropped = new Set()
  const span = stop => { const at = minutesOf(stop.time); return at === null ? null : [at, at + stop.minutes] }
  const touched = stops.filter(stop => stop.op || stop.length)
  const fixed = stops.filter(stop => !stop.op && !stop.length)
  for (const stop of touched.sort((a, b) => (minutesOf(a.time) ?? 0) - (minutesOf(b.time) ?? 0))) {
    const own = span(stop)
    const around = fixed.filter(other => other.date === stop.date && located(other) && located(stop))
    // Nobody spends one day in two cities far apart. Without a fixed hour a clash would not show it.
    if (stop.op && stop.date && around.length && around.every(other => km(other, stop) > FAR * 2)) { dropped.add(stop.op); dropped.add(stop.length); continue }
    if (own) {
      const day = fixed.filter(other => other.date === stop.date && span(other)).map(other => [other, ...span(other)]).sort((a, b) => a[1] - b[1])
      const clash = day.filter(([, from, to]) => from < own[1] && own[0] < to)
      if (clash.length && !stop.op) {
        const room = clash[0][1] - own[0]
        if (room >= 15 && stop.length) stop.minutes = stop.length.minutes = room; else dropped.add(stop.length)
      } else if (clash.length) {
        let at = own[0]
        for (const [other, from, to] of day) if (from < at + stop.minutes && at < to) at = five(to + between(other, stop))
        if (at + stop.minutes > LATEST) { dropped.add(stop.op); dropped.add(stop.length); continue }
        stop.time = stop.op.time = clock(at)
      }
    }
    fixed.push(stop)
  }
  return ops.filter(op => !dropped.has(op))
}
