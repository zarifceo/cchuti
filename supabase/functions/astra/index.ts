import Anthropic from "npm:@anthropic-ai/sdk@1.25.0"
import { handle } from "./astra.mjs"

// Legacy keys come one to a variable, newer projects get a dictionary.
const named = (list: string, legacy: string) => {
  try { return Deno.env.get(legacy) || JSON.parse(Deno.env.get(list) || "{}").default } catch { return undefined }
}

Deno.serve((request: Request) => handle(request, {
  project: Deno.env.get("SUPABASE_URL"),
  anon: named("SUPABASE_PUBLISHABLE_KEYS", "SUPABASE_ANON_KEY"),
  service: named("SUPABASE_SECRET_KEYS", "SUPABASE_SERVICE_ROLE_KEY"),
  key: Deno.env.get("ANTHROPIC_API_KEY"),
}, {
  // The SDK reads ANTHROPIC_BASE_URL itself, which is how the tests put a stand-in there.
  model: (apiKey: string) => new Anthropic({ apiKey, authToken: null, maxRetries: 1, logLevel: "off" }),
}))
