import { tidy } from "./tidy.mjs"

Deno.serve((request: Request) => tidy(request, { project: Deno.env.get("SUPABASE_URL"), key: Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") }))
