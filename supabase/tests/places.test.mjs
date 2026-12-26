import test from "node:test"
import assert from "node:assert/strict"
import {handle} from "../functions/place-details/places.mjs"

const env = {project:"https://project.invalid", anon:"client", key:"test-key"}
const request = (lat=35, signed=true) => new Request("https://app.invalid",{
  method:"POST",headers:signed?{Authorization:"Bearer test"}:{},
  body:JSON.stringify({name:"Museum",lat,lon:140})
})
test("Reject unsigned and invalid coordinates before looking up data", async () => {
  const noCalls = () => { throw Error("No requests expected") }
  assert.equal((await handle(request(35,false),env,noCalls)).status,401)
  assert.equal((await handle(request(90.5),env,noCalls)).status,400)
  assert.equal((await handle(request(),{},noCalls)).status,503)
})
test("Invalid sessions and exhausted quotas never trigger a Google call",async () => {
  const denied = await handle(request(),env,async () => Response.json({}, {status:401}))
  assert.equal(denied.status,401)
  let calls = 0
  const exhausted = await handle(request(),env,async () => Response.json(++calls === 1 ? {id:1}:false))
  assert.equal(exhausted.status,429)
  assert.equal(calls,2)
})
test("Keep attribution, check distance and separate provider credentials", async () => {
  const response = await handle(request(),env,async (url,opts) => {
    if (url.startsWith(env.project)) {
      assert.equal(opts.headers.authorization,"Bearer test")
      assert.equal(opts.headers["X-Goog-Api-Key"],undefined)
      return Response.json(url.endsWith("/user")? {id:1}:true)
    }
    assert.equal(opts.headers.authorization,undefined)
    assert.equal(opts.headers["X-Goog-Api-Key"],env.key)
    if (url.includes("/media?")) return Response.json({photoUri:"https://lh3.googleusercontent.com/example"})
    return Response.json({places:[
      {id:"far",location:{latitude:36,longitude:140}},
      {id:"near",location:{latitude:35.001,longitude:140},rating:4.5,
      reviews:[{authorAttribution:{displayName:"Reviewer"}}],
      photos:[{name:"places/P/photos/I",authorAttributions:[{displayName:"Creator"}]}]}
    ]})
  })
  assert.equal(response.status,200)
  const listing = await response.json()
  assert.equal(listing.id,"near")
  assert.equal(listing.rating,4.5)
  assert.equal(listing.reviews[0].authorAttribution.displayName,"Reviewer")
  assert.equal(listing.image.authors[0].displayName,"Creator")
  assert.ok(listing.image.url)
  assert.equal(listing.photos,undefined)
})
