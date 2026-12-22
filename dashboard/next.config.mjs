import { readFileSync } from "node:fs";

// The hash of the code Google Play's reviewers use (reviewCode in ota/live.json), for the AI endpoint.
let reviewHash = "";
try {
  reviewHash = String(JSON.parse(readFileSync(new URL("../ota/live.json", import.meta.url), "utf8")).reviewCode ?? "").trim().toLowerCase();
} catch {}

/** @type {import('next').NextConfig} */
export default {
  poweredByHeader: false,
  env: { REVIEW_CODE_HASH: reviewHash },
  // The app's live config: short cache so a change reaches phones within minutes.
  async headers() {
    return [{ source: "/live.json", headers: [{ key: "Cache-Control", value: "public, max-age=60, s-maxage=60" }] }];
  },
};
