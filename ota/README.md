# Edio live updates

Every Edio install reads `ota/live.json` from this repo's default branch when it opens (at most every 30 minutes).
Edit the file on GitHub and commit: phones pick it up the next time someone opens the app. No new APK needed.

A broken file is ignored (the app keeps the last good copy), and every number is clamped to a safe range.

| Key | What it does |
| --- | --- |
| `minVersionCode` | Builds below this show a full-screen "Time to update Edio" and must update. Use it for broken versions only. |
| `flags.*` | Kill switches. Set one to `false` to hide that feature everywhere: `smartEdit`, `musicRemoval`, `cameraFollow`, `brollIdeas`, `keepOffFace`, `updatePrompts` (the "new version" popup). |
| `tuning.musicThreshold` | Music check: how sure (0.15 to 0.8) a second must be to count as music. Higher blocks fewer videos. |
| `tuning.musicMinShare` | Music check: share of the video (0.01 to 0.5) that must be music before it is blocked. |
| `tuning.updateCheckHours` | How often the app looks for a new version (1 to 72). |
| `templates` | Extra caption templates. Each one is `{ "id", "name", "category", "style": { ...CaptionStyle... }, "sample", "description" }`. |
| `announcement` | A card on Home until the person closes it: `{ "id", "title", "message", "from": "2026-12-20", "until": "2026-12-31" }`. Use a new `id` for each message. |

Example announcement:

```json
"announcement": { "id": "dec-looks", "title": "New caption looks", "message": "Three new styles just landed in Templates.", "until": "2026-12-31" }
```

## App updates

- Play Store installs use Google Play's in-app updates.
- Test builds (debug and preview) update themselves from the `edio-dev` release, which CI refreshes on every push to the default branch.
