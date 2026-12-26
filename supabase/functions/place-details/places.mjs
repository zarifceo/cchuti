// Only signed-in travellers can initiate a billable lookup. Never forward user tokens to Google.
const reply = (data, status = 200) => Response.json(data, {
  status, headers: { "Cache-Control": "private, no-store" }
})
const maps = "https://places.googleapis.com/v1/"
const mask = ["id", "displayName", "formattedAddress", "location", "googleMapsUri", "rating",
  "userRatingCount", "photos", "reviews", "attributions", "regularOpeningHours",
  "websiteUri", "nationalPhoneNumber"].map(field => "places." + field).join(",")

export async function handle(req, env, send = fetch) {
  if (req.method !== "POST") return reply({}, 405)
  const authorization = req.headers.get("authorization")
  if (!authorization?.startsWith("Bearer ")) return reply({}, 401)
  if (!env.key || !env.project || !env.anon) return reply({}, 503)
  const input = await req.json().catch(() => null)
  if (!input || typeof input.name !== "string" || !input.name.trim() || input.name.length > 200 ||
      !Number.isFinite(input.lat) || !Number.isFinite(input.lon) ||
      Math.abs(input.lat) > 90 || Math.abs(input.lon) > 180) return reply({}, 400)
  const headers = { authorization, apikey: env.anon }
  try {
    const auth = await send(env.project + "/auth/v1/user", {headers})
    if (!auth.ok || !(await auth.json()).id) return reply({}, 401)
    const quota = await send(env.project + "/rest/v1/rpc/chhuti_place_quota", {
      method: "POST", headers: {...headers,"Content-Type":"application/json"}, body: "{}"
    })
    if (!quota.ok) return reply({},503)
    if (await quota.json() !== true) return reply({},429)
    const google = { "X-Goog-Api-Key": env.key }
    const response = await send(maps + "places:searchText", {
      method: "POST",
      headers: {...google,"Content-Type":"application/json","X-Goog-FieldMask":mask},
      body: JSON.stringify({textQuery:input.name.trim(),pageSize:3,
        locationBias:{circle:{center:{latitude:input.lat,longitude:input.lon},radius:300}}})
    })
    if (!response.ok) return reply({},502)
    const {places = []} = await response.json()
    const place = places.find(({location:p}) => p && Math.hypot(
      p.latitude - input.lat,
      (p.longitude - input.lon)*Math.cos(input.lat*Math.PI/180)
    ) * 111320 <= 300)
    if (!place) return reply({},404)
    const {photos, reviews, ...listing} = place
    const photo = photos?.[0]
    let image
    if (photo?.name?.match(/^places\/[\w-]+\/photos\/[\w-]+$/)) {
      try {
        const res = await send(maps + photo.name + "/media?maxWidthPx=900&skipHttpRedirect=true", {headers:google})
        if (res.ok) image = {url:(await res.json()).photoUri, authors:photo.authorAttributions}
      } catch { /* A missing image should not hide the listing. */ }
    }
    return reply({...listing, image, reviews:reviews?.slice(0,3)})
  } catch { return reply({},502) }
}
