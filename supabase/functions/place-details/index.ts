import { handle } from "./places.mjs"

Deno.serve((request: Request) => handle(request, {
  project: Deno.env.get("SUPABASE_URL"),
  anon: Deno.env.get("SUPABASE_ANON_KEY"),
  key: Deno.env.get("GOOGLE_PLACES_API_KEY")
}))
