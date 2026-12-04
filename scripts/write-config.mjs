// Runs as the Vercel build step: writes static/config.js from environment variables.
import { writeFileSync } from "node:fs";

const supabaseUrl = process.env.SUPABASE_URL;
const supabaseKey = process.env.SUPABASE_ANON_KEY;
if (!supabaseUrl || !supabaseKey) {
  console.error("Set SUPABASE_URL and SUPABASE_ANON_KEY in Vercel > Project > Settings > Environment Variables.");
  process.exit(1);
}
if (supabaseKey.startsWith("sb_secret_") || supabaseKey.includes("service_role")) {
  console.error("SUPABASE_ANON_KEY must be the anon / publishable key, never the secret or service_role key.");
  process.exit(1);
}
writeFileSync(new URL("../static/config.js", import.meta.url),
  `window.SHUTTLE_CONFIG = ${JSON.stringify({ supabaseUrl, supabaseKey }, null, 2)};\n`);
console.log("Wrote static/config.js for", supabaseUrl);
