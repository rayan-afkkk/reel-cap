// Serves the app's live config from this site too (/live.json), so over-the-air updates keep
// working if the GitHub repo is made private. The source stays ota/live.json in the repo.
import { copyFileSync, existsSync, mkdirSync } from "node:fs";

const from = new URL("../../ota/live.json", import.meta.url);
const to = new URL("../public/live.json", import.meta.url);
if (existsSync(from)) {
  mkdirSync(new URL("../public/", import.meta.url), { recursive: true });
  copyFileSync(from, to);
  console.log("live.json copied to public/");
} else {
  console.warn("ota/live.json not found; /live.json will not be served (the app falls back to GitHub).");
}
