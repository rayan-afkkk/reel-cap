# Edio analytics dashboard

Your own private dashboard for Edio's anonymous usage: active users, retention, the install → Pro funnel,
top features, time per screen, lag by screen and phone, slow jobs, crashes, and onboarding answers.

The app sends events to **PostHog** (free: 1M events a month, no card; extra events are dropped, never billed).
This site reads them with PostHog's query API. Without keys it shows **sample data**, clearly labelled.

## 1. PostHog (5 minutes)

1. Sign up at posthog.com (free, no card). Pick **US** or **EU** cloud and remember which.
2. **Project key for the app:** Settings → Project → *Project API key* (starts with `phc_`).
   Put it in the repo's `gradle.properties` as `posthogKey=phc_...` (it is public by design: it can only send events),
   or ship it over the air in `ota/live.json` as `"analytics": { "key": "phc_..." }`.
   EU cloud: also set `posthogHost=https://eu.i.posthog.com` (or `"host"` in live.json).
3. **Project ID:** Settings → Project → *Project ID* (a number).
4. **Personal API key for this dashboard:** Settings → *Personal API keys* → Create → scope **Query: Read**,
   limited to your project. This one is secret: only put it in Vercel.
5. Optional, more private: Settings → Project → turn on *Discard client IP data*.

## 2. Vercel

1. vercel.com → Add New → Project → import this GitHub repo.
2. **Root Directory: `dashboard`** (important). Framework: Next.js (auto).
3. Environment variables:

| Name | Value |
| --- | --- |
| `DASHBOARD_PASSWORD` | a password you pick |
| `POSTHOG_PROJECT_ID` | from step 1.3 |
| `POSTHOG_PERSONAL_API_KEY` | from step 1.4 |
| `POSTHOG_HOST` | `https://us.posthog.com` (or `https://eu.posthog.com`) |

4. Deploy. Open the site, type the password. Numbers refresh every 10 minutes.

Lovable can import the repo too, but Vercel runs this folder as-is for free (Hobby plan).

## Run locally

```bash
cd dashboard && npm install && npm run dev
```

Copy `.env.example` to `.env.local` and fill it in, or leave it empty to see sample data.

## What the app sends

| Event | Details |
| --- | --- |
| `app_open`, `app_close` | first open, first today |
| `screen_view`, `screen_time` | screen, ms |
| `frames` | screen, frames, janky, slowest_ms |
| `task_time` | task (captioning, export, smart edit…), ms |
| `app_crash` | error type, message, code location, screen |
| `app_error` | a problem the app caught and recovered from: error type, message, code location, screen, what it was doing |
| `onboarding_step`, `onboarding_done` | answers: makes, platforms, speaks, script, edit_time, goals |
| `paywall_view`, `purchase_start`, `purchase_done`, `purchase_cancel`, `purchase_failed` | plan |
| feature events (`tool_open`, `export_done`, `smart_edit`, `captions_made`, …) | detail |

Every event also has app version, build type, Android version, phone model and language, and a random install ID.
No videos, sound, captions, names or emails. People can turn sharing off in Settings → *Share anonymous usage*.
Debug and preview builds send too (tagged `build`); use **Play Store only** in the dashboard to hide them.
CI screenshot runs send nothing. To stop all sending over the air, set `"flags": { "cloudAnalytics": false }` in `ota/live.json`.
