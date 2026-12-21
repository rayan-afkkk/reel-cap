# Edio live updates

Every Edio install reads `ota/live.json` when it opens (at most every 30 minutes). Edit the file on GitHub and commit:
phones pick it up the next time someone opens the app. No new APK needed.

Builds 128 and newer read it from the dashboard site first (`https://reel-cap-dashboard.vercel.app/live.json`, copied
from this file on every Vercel deploy) and from GitHub second, so updates keep working if this repo is made private.
Older builds read only GitHub, which stops working for them once the repo is private.

A broken file is ignored (the app keeps the last good copy), and every number is clamped to a safe range.

| Key | What it does |
| --- | --- |
| `minVersionCode` | Builds below this show a full-screen "Time to update Edio" and must update. Use it for broken versions only. |
| `ai.*` | The AI chat (AI plan): `on` shows or hides it, `name` is what people see, `model` is the Gemini model behind it (e.g. `gemini-3.1-flash-lite`), `videosPerMonth` and `promptsPerVideo` are the limits, `beta` shows the Beta tag, `endpoint` is the dashboard's `https://…/api/spark` address (empty keeps the chat off). |
| `ai.thinking` | How hard Spark thinks before it answers: `off`, `minimal`, `low`, `medium` or `high` (default). Higher is smarter but slower. Builds 128+. |
| `ai.rules` | Extra rules added to Spark's instructions, e.g. `["Always answer in English."]`. Up to 12, 240 characters each. Builds 128+. |
| `ai.upcoming` | Models shown locked under Spark in the chat's model menu: `[{ "name": "Edio Vision", "about": "Sees your video", "note": "March 2027" }]`. `note` is the badge (default "Coming soon"). Up to 4. `[]` hides them. Builds 128+. |
| `free.videosPerWeek` | How many new videos a week the free plan allows (default 3). Pro has no limit. `0` means every new video needs Pro. |
| `flags.*` | Kill switches. Set one to `false` to hide that feature everywhere: `musicRemoval`, `cameraFollow`, `brollIdeas`, `keepOffFace`, `updatePrompts` (the "new version" popup). `smartEdit: false` hides Smart edit and Chat in builds 95 and older (newer builds don't have them). |
| `tuning.musicThreshold` | Music check: how sure (0.15 to 0.8) a second must be to count as music. Higher blocks fewer videos. |
| `tuning.musicMinShare` | Music check: share of the video (0.01 to 0.5) that must be music before it is blocked. |
| `tuning.updateCheckHours` | How often the app looks for a new version (1 to 72). |
| `templates` | Extra caption templates. Each one is `{ "id", "name", "category", "style": { ...CaptionStyle... }, "sample", "description" }`. |
| `announcement` | A card on Home until the person closes it: `{ "id", "title", "message", "from": "2026-12-20", "until": "2026-12-31" }`. Use a new `id` for each message. |

| `ui.accent` / `ui.accentDark` | Brand color as `"#RRGGBB"` for light / dark mode. Buttons, tints and highlights follow it. `null` keeps Edio red. |
| `ui.text` | Replace words. Keys: `home.title`, `templates.title`, `projects.title`, `paywall.headline`, `paywall.button`, `paywall.subline`, and in builds 128+ `chat.empty.title`, `chat.empty.body`, `chat.placeholder`, `chat.disclaimer`, `chat.model.about`, `brief.title`, `brief.subtitle`, and in builds 134+ `settings.terms.subtitle` (empty by default) and `legal.licenses.link`. Max 140 characters each. |
| `ui.toolOrder` | Editor tools in this order, e.g. `["Captions", "B-roll", "Style"]`. Tools: Brief, Smart, Captions, Style, Position, Text, Graphics, B-roll, Color, Zoom, Trim, Effects. Ones you leave out follow in their usual order. |
| `ui.simpleTools` | Which tools the simple editor shows. Empty keeps the built-in set. |
| `ui.banners` | Up to 3 promo cards on Home: `{ "id", "title", "message", "imageUrl": "https://…", "link": "https://…", "button": "See how", "from", "until" }`. Only https links and images. |
| `ui.paywall.highlight` | Plan picked when the paywall opens: `"monthly"`, `"yearly"` or `"ai"`. |
| `ui.paywall.badge` | Badge on that plan, e.g. `"Most loved"`. `""` hides it. |
| `ui.paywall.pro` / `ui.paywall.ai` | The "What you get" list on the paywall for the Pro plans / the AI plan: up to 6 lines, 60 characters each. `{free}`, `{videos}`, `{prompts}` and `{name}` are filled in. `null` keeps the built-in lines. Builds 121 and newer. |

## Free access (skip the paywall)

```json
"freeAccess": { "on": true, "maxVersionCode": 88, "until": "2027-01-31" }
```

| Key | What it does |
| --- | --- |
| `freeAccess.on` | `true` lets people past the paywall without paying, e.g. testers before Play billing is set up. `false` brings the paywall back. |
| `freeAccess.maxVersionCode` | Only builds up to this version code get it (the run number of the GitHub Actions build). A newer build stays locked, so a store release can't be opened up by a switch you forgot. Required: without it nothing is unlocked. |
| `freeAccess.until` | Optional last day, `yyyy-MM-dd`. |

Settings shows "Free access is on" while it applies. Purchases are untouched: people who paid keep Pro.

Example announcement:

```json
"announcement": { "id": "dec-looks", "title": "New caption looks", "message": "Three new styles just landed in Templates.", "until": "2026-12-31" }
```

Example look change:

```json
"ui": {
  "accent": "#1F6FEB",
  "text": { "home.title": "Your edits", "paywall.headline": "Go viral without the grind" },
  "banners": [{ "id": "music-removal", "title": "Music removal is here", "message": "Keep just your voice.", "link": "https://example.com", "button": "See how" }],
  "paywall": { "highlight": "monthly", "badge": "Most loved" }
}
```

What can't change over the air: new screens, new buttons and layout. Those ship in a new version, which people get from the update popup.

## App updates

- Play Store installs use Google Play's in-app updates.
- Test builds (debug and preview) update themselves from the `edio-dev` release, which CI refreshes on every push to the default branch.

## Analytics

| Key | What it does |
| --- | --- |
| `analytics.key` | PostHog project key (`phc_...`) for anonymous usage, if it isn't built into the app yet. |
| `analytics.host` | `https://us.i.posthog.com` (default) or `https://eu.i.posthog.com`. |
| `flags.cloudAnalytics` | `false` stops sending usage (events wait on the phone). |

See `dashboard/README.md` for the dashboard.
