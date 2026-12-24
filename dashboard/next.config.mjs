import { readFileSync } from "node:fs";

// The hash of the code Google Play's reviewers use (reviewCode in ota/live.json), for the AI endpoint.
// And where the app sends its usage events (a public key), so the server can note what the AI costs,
// and the AI plan's monthly limits, which the server counts for each subscription.
let reviewHash = "";
let analytics = {};
let ai = {};
try {
  const live = JSON.parse(readFileSync(new URL("../ota/live.json", import.meta.url), "utf8"));
  reviewHash = String(live.reviewCode ?? "").trim().toLowerCase();
  analytics = live.analytics ?? {};
  ai = live.ai ?? {};
} catch {}

/** @type {import('next').NextConfig} */
export default {
  poweredByHeader: false,
  env: { REVIEW_CODE_HASH: reviewHash, POSTHOG_PROJECT_KEY: String(analytics.key ?? ""), POSTHOG_INGEST_HOST: String(analytics.host ?? ""),
    AI_VIDEOS: String(ai.videosPerMonth ?? ""), AI_PROMPTS: String(ai.promptsPerVideo ?? ""), AI_SCENES: String(ai.scenesPerMonth ?? "") },
  // The app's live config: short cache so a change reaches phones within minutes.
  async headers() {
    return [{ source: "/live.json", headers: [{ key: "Cache-Control", value: "public, max-age=60, s-maxage=60" }] }];
  },
};
