import type { DashboardData, Range } from "./types";

/** Made-up numbers so the dashboard can be seen before PostHog is connected. The page labels them "Sample data". */
export function sampleDashboard(range: Range): DashboardData {
  let seed = 7;
  const rnd = () => ((seed = (seed * 16807) % 2147483647) / 2147483647);
  const ok = <T,>(data: T) => ({ ok: true as const, data });
  const daily = Array.from({ length: range }, (_, i) => {
    const d = new Date(Date.now() - (range - 1 - i) * 86400000);
    const trend = 60 + i * (180 / range);
    const weekend = [0, 6].includes(d.getDay()) ? 1.18 : 1;
    const users = Math.round(trend * weekend * (0.88 + rnd() * 0.24));
    return { day: d.toISOString().slice(0, 10), users, newUsers: Math.round(users * (0.22 + rnd() * 0.12)) };
  });
  return {
    sample: true,
    kpis: ok({ today: daily[daily.length - 1].users, week: 742, month: 1984, installs: daily.reduce((a, d) => a + d.newUsers, 0), sessions: 9120, minutesPerUserDay: 11.4, exports: 3208, purchases: 61, crashes: 14 }),
    daily: ok(daily),
    retention: ok({ d1: 0.41, d7: 0.23, d30: 0.11 }),
    funnel: ok([
      { label: "Installed", value: 1320 },
      { label: "Finished onboarding", value: 1012 },
      { label: "Saw paywall", value: 987 },
      { label: "Tapped buy", value: 164 },
      { label: "Bought a plan", value: 61 },
    ]),
    features: ok([
      { label: "Exported reel · 1080p", value: 2410, sub: "802 people" },
      { label: "Opened tool · Captions", value: 2205, sub: "910 people" },
      { label: "Captions made · ur · ROMAN", value: 1630, sub: "611 people" },
      { label: "Spark request", value: 1288, sub: "140 people" },
      { label: "Split a clip", value: 940, sub: "402 people" },
      { label: "Opened tool · Style", value: 1104, sub: "498 people" },
      { label: "Opened tool · B-roll", value: 702, sub: "301 people" },
      { label: "Camera follow · on", value: 655, sub: "288 people" },
      { label: "Opened tool · Graphics", value: 590, sub: "260 people" },
      { label: "Music blocked", value: 212, sub: "160 people" },
      { label: "Music removed", value: 138, sub: "121 people" },
    ]),
    screens: ok([
      { label: "Editor", value: 14.2, sub: "905 people" },
      { label: "Editor · Captions", value: 6.1, sub: "760 people" },
      { label: "Home", value: 3.4, sub: "1210 people" },
      { label: "Export", value: 2.8, sub: "802 people" },
      { label: "Editor · Style", value: 2.2, sub: "498 people" },
      { label: "Onboarding", value: 1.9, sub: "1012 people" },
      { label: "Paywall", value: 0.7, sub: "987 people" },
    ]),
    lagScreens: ok([
      { name: "Editor · B-roll", frames: 81200, janky: 5900, slowestMs: 412 },
      { name: "Editor", frames: 402000, janky: 18100, slowestMs: 388 },
      { name: "Export", frames: 120400, janky: 3100, slowestMs: 240 },
      { name: "Home", frames: 210000, janky: 2300, slowestMs: 96 },
    ]),
    lagDevices: ok([
      { name: "samsung SM-A125F", frames: 61000, janky: 7400, slowestMs: 640 },
      { name: "Xiaomi Redmi 9A", frames: 52000, janky: 5100, slowestMs: 520 },
      { name: "OPPO CPH2269", frames: 40000, janky: 2200, slowestMs: 300 },
      { name: "Google Pixel 7", frames: 88000, janky: 900, slowestMs: 110 },
    ]),
    tasks: ok([
      { task: "Captioning a video", runs: 1630, avgMs: 41000, p90Ms: 96000 },
      { task: "Exporting a reel", runs: 2410, avgMs: 52000, p90Ms: 121000 },
      { task: "Chat edit", runs: 1180, avgMs: 6200, p90Ms: 11800 },
      { task: "Music check", runs: 1700, avgMs: 2100, p90Ms: 4800 },
      { task: "Removing music", runs: 138, avgMs: 64000, p90Ms: 140000 },
    ]),
    crashes: ok([
      { crashed: true, error: "OutOfMemoryError", at: "ExportPipeline.render:212", screen: "Export", message: "Failed to allocate a 33177612 byte allocation", count: 8, users: 6, last: new Date(Date.now() - 3600e3 * 5).toISOString(), version: "1.0.0", during: "" },
      { crashed: true, error: "IllegalStateException", at: "EditorViewModel.applyBroll:530", screen: "Editor · B-roll", message: "Clip not ready", count: 4, users: 4, last: new Date(Date.now() - 3600e3 * 30).toISOString(), version: "1.0.0", during: "" },
      { crashed: false, error: "IOException", at: "ProjectRepository.save:121", screen: "Editor", message: "write failed: ENOSPC (No space left on device)", count: 23, users: 9, last: new Date(Date.now() - 3600e3 * 2).toISOString(), version: "1.0.0", during: "save project" },
      { crashed: false, error: "UserFacingException", at: "AudioDecoder.open:36", screen: "New project", message: "Your phone can't read this video's sound.", count: 6, users: 5, last: new Date(Date.now() - 3600e3 * 11).toISOString(), version: "1.0.0", during: "captioning" },
    ]),
    answers: ok({
      makes: [{ label: "Talking-head tips", value: 410 }, { label: "Business & money", value: 260 }, { label: "Teaching & how-to", value: 190 }, { label: "Podcasts & interviews", value: 92 }, { label: "Vlogs & lifestyle", value: 60 }],
      speaks: [{ label: "Urdu", value: 420 }, { label: "English", value: 300 }, { label: "Hindi", value: 180 }, { label: "A mix of them", value: 112 }],
      platforms: [{ label: "Instagram Reels", value: 880 }, { label: "TikTok", value: 610 }, { label: "YouTube Shorts", value: 540 }, { label: "Facebook", value: 230 }],
      goals: [{ label: "Grow my followers", value: 720 }, { label: "Save time every week", value: 560 }, { label: "Get clients and sales", value: 330 }, { label: "Look more professional", value: 290 }],
      edit_time: [{ label: "30 to 60 minutes", value: 380 }, { label: "15 to 30 minutes", value: 260 }, { label: "Over an hour", value: 210 }, { label: "Under 15 minutes", value: 92 }, { label: "I don't edit yet", value: 70 }],
      script: [{ label: "Roman", value: 470 }, { label: "Native", value: 130 }],
    }),
    versions: ok([{ label: "1.0.0", value: 1810 }, { label: "0.9.4", value: 174 }]),
    plans: ok([
      { label: "Pro yearly", value: 27, sub: "27 people" },
      { label: "Pro monthly", value: 22, sub: "22 people" },
      { label: "Pro + AI", value: 12, sub: "12 people" },
    ]),
    free: ok({ people: 1120, videos: 2650, hitLimit: 410, limitPaywall: 398, boughtAfterLimit: 38 }),
    spark: ok({ people: 140, requests: 1288, edits: 1010, talk: 170, failed: 38, avgMs: 6200, trials: 12 }),
    countries: ok([{ label: "Pakistan", value: 980 }, { label: "India", value: 520 }, { label: "United Arab Emirates", value: 160 }, { label: "United Kingdom", value: 120 }, { label: "United States", value: 96 }]),
  };
}
