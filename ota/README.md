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
| `ai.*` | The AI chat (AI plan): `on` shows or hides it, `name` is what people see, `model` is the Gemini model behind it (e.g. `gemini-3.1-flash-lite`), `scenesPerMonth` is how many new scenes Spark may draw for one person in a month (one pool for all their videos), `videosPerMonth` and `promptsPerVideo` are the limits, `beta` shows the Beta tag, `endpoint` is the dashboard's `https://…/api/spark` address (empty keeps the chat off). |
| `ai.thinking` | How hard Spark thinks before it answers: `off`, `minimal`, `low`, `medium` or `high` (default). Higher is smarter but slower. Builds 128+. |
| `ai.rules` | Extra rules added to Spark's instructions, e.g. `["Always answer in English."]`. Up to 12, 240 characters each. Builds 128+. |
| `ai.upcoming` | Models shown locked under Spark in the chat's model menu: `[{ "name": "Edio Vision", "about": "Sees your video", "note": "March 2027" }]`. `note` is the badge (default "Coming soon"). Up to 4. `[]` hides them. Builds 128+. |
| `free.videosPerWeek` | How many new videos a week the free plan allows (default 3). Pro has no limit. `0` means every new video needs Pro. |
| `flags.*` | Kill switches. Set one to `false` to hide that feature everywhere: `musicRemoval`, `cameraFollow`, `brollIdeas`, `keepOffFace`, `scenes` (full-screen scenes the app adds by itself), `titles` (words that land over the speaker's head; off gives new videos pop-ups instead), `drawnScenes` (brand new scenes Spark draws when asked; how it draws them is in `dashboard/app/api/spark/scene.ts` and changes without an app update), `smoothPreview` (the light copy of each video that the editor plays; off plays the video itself, builds 216+), `updatePrompts` (the "new version" popup), `keepAction` (a game or a match keeps the parts without talking until the person turns Cut silences on; off cuts them like any pause, builds 237+). `smartEdit: false` hides Smart edit and Chat in builds 95 and older (newer builds don't have them). |
| `tuning.musicThreshold` | Music check: how sure (0.15 to 0.8) a second must be to count as music. Higher blocks fewer videos. |
| `tuning.musicMinShare` | Music check: share of the video (0.01 to 0.5) that must be music before it is blocked. |
| `tuning.updateCheckHours` | How often the app looks for a new version (1 to 72). |
| `tuning.cutPausesFrom` | Cut silences: the shortest pause that is cut, in ms (200 to 2000). |
| `tuning.keepAfterWord`, `tuning.keepBeforeWord` | Cut silences: how much quiet stays after a word (40 to 400 ms) and before the next (30 to 400 ms). |
| `tuning.keepActionUnder`, `tuning.keepActionSound` | When a video counts as action rather than talking: the cuts would leave less than this share of it (0 to 1, default 0.75), and there is something to hear in this share of it (0.01 to 1, default 0.08). `keepActionUnder: 0` never does. Builds 237+. |
| `reviewCode` | SHA-256 of the code Google Play's reviewers type under Settings > Enter code to see the paid features on their phone. Run `python3 scripts/review-code.py` for a new one (it prints the code and writes the hash here) or `… off` to stop it. Never commit the code itself. Builds 174+. |
| `templates` | Extra caption styles, see "New caption styles" below. |
| `popups` | Extra pop-up designs, see "New pop-up designs" below. Builds 172+. |
| `announcement` | A card on Home until the person closes it: `{ "id", "title", "message", "from": "2026-12-20", "until": "2026-12-31" }`. Use a new `id` for each message. |
| `limits.maxVideoMinutes` | Longest video people can import (1 to 30, default 15). Longer ones can run out of memory on small phones. Builds 154+. |
| `limits.export4k` / `limits.export60` | `false` hides 4K or 60 fps on the export screen. Builds 154+. |
| `links.supportEmail` | The address behind "Send feedback". Builds 154+. |
| `links.voiceSetup` / `links.captionSetup` | New https home for the Remove music files / the caption engine files, if the usual one ever disappears. `captionSetup` is a folder; the file name is added to it. Builds 154+. |
| `links.personSetup` | New https home for the file that finds the person when the background is changed. It has to be the same file, and that is another one since build 241 (`matting.onnx`, before it a `.tflite`): each build refuses the other's file, so setting this helps one side only. Builds 220+. |
| `onboarding.skip` | First-run pages to leave out: Welcome, Make, Platforms, Captions, Speak, Cuts, Time, Graphics, BRoll, Editor, Goal, Spark, Building. Builds 154+. |
| `onboarding.showPlans` | `false` skips the plans at the end of onboarding. Builds 154+. |
| `newVideo.*` | What new videos start with: `template` (a template id), `cutPauses`, `autoZoom`, `popUps`, `titles` (true or false). `null` leaves it to the person's settings (for `titles`, builds 192+: the editing style they picked, big titles or pop-ups). Builds 154+. |
| `rating.*` | Google Play's own rating card, right after a finished export: `on`, `afterReels` (how many finished exports first, 1–100), `everyDays` (how long to wait before asking again, 7–365). Google decides whether it really shows, limits how often, and only shows it to people who installed from Play. Builds 194+. |
| `legal` | New privacy policy and terms: `{ "updated": "1 March 2027", "privacy": [{ "title", "body" }], "terms": [...] }`. Send the full text; fewer than 5 sections is ignored. Keep `dashboard/app/legal/legal.json` the same. Builds 154+. |
| `signers` | SHA-256 fingerprints a real Edio is signed with (see "Copied apps" below). `[]` skips the check. Builds 154+. |
| `flags.guard` | `false` switches off the check for changed copies of the app. Builds 154+. |
| `ui.words` | **Any other words in the app.** The key is exactly what the app says now, the value is what it should say: `{ "Export video": "Save video" }`. Write numbers as `#`: `{ "# of # free videos left this week": "# free edits left" }`. Works on screens, pop-ups and notifications. Avoid single everyday words, since a caption with only that word would change on screen too. Up to 300 characters. Builds 154+. |
| `ui.hideTools` / `ui.hideTemplates` / `ui.hideSounds` | Takes away editor tools (same names as `toolOrder`), caption templates (by id) or sounds (by id: whoosh, swoosh, pop, click, tap, camera, impact, riser, typing, paper, glitch). Builds 154+. |
| `ui.accent` / `ui.accentDark` | Brand color as `"#RRGGBB"` for light / dark mode. Buttons, tints and highlights follow it. `null` keeps Edio red. |
| `ui.text` | Replace words. Keys: `home.title`, and in builds 190+ `home.hero` (the big words on Home, `\n` starts a new line) and `home.button`, `templates.title`, `projects.title`, `paywall.headline`, `paywall.button`, `paywall.subline`, and in builds 128+ `chat.empty.title`, `chat.empty.body`, `chat.placeholder`, `chat.disclaimer`, `chat.model.about`, `brief.title`, `brief.subtitle`, and in builds 142+ `consent.title` and `consent.body` (the usage consent pop-up). Max 140 characters each. |
| `ui.toolOrder` | Editor tools in this order, e.g. `["Captions", "B-roll", "Style"]`. Tools: Brief, Chat, Looks, Captions, Style, Position, Text, Stickers, Graphics, Scenes, B-roll, Pictures, AddClip, Split, Trim, Speed, Transitions, Volume, Crop, Ratio, Background, Color, Zoom, Effects, Sounds, SaveFrame. Ones you leave out follow in their usual order. |
| `ui.simpleTools` | Which tools the simple editor shows. Empty keeps the built-in set. |
| `ui.banners` | Up to 3 promo cards on Home: `{ "id", "title", "message", "imageUrl": "https://…", "link": "https://…", "button": "See how", "from", "until" }`. Only https links and images. |
| `ui.paywall.highlight` | Plan picked when the paywall opens: `"monthly"`, `"yearly"` or `"ai"`. `null` picks the AI plan (or yearly where it is not sold) in builds 158+. |
| `ui.paywall.badge` | Badge on that plan, e.g. `"Recommended"`. `""` hides it. `null` shows "Most popular" on the AI plan and "Best value" on yearly in builds 158+. |
| `ui.paywall.pro` / `ui.paywall.ai` | The "What you get" list on the paywall for the Pro plans / the AI plan: up to 6 lines, 60 characters each. `{free}`, `{videos}`, `{prompts}`, `{scenes}` and `{name}` are filled in. `null` keeps the built-in lines. Builds 121 and newer. |
| `ui.paywall.plans` | Which plans show, in this order: `["ai", "yearly", "monthly"]`. `[]` shows all. Builds 154+. |
| `ui.paywall.closeSeconds` | Wait before the close button after onboarding (0 to 10, default 5). Builds 154+. |
| `ui.paywall.imageUrl` | https picture at the top of the paywall. `null` keeps the built-in one. Builds 154+. |

## New caption styles

Add as many as you like to `templates`. In builds 158+ they show up in Templates and in the editor's Style tool; older builds show
them in Templates only, drawn with the plain `type`.

```json
{
  "id": "ice", "name": "Ice", "category": "VIRAL",
  "sample": "New styles arrive like this", "description": "Icy letters that glow",
  "style": {
    "type": "BOLD_POP", "font": "BEBAS", "size": "L", "highlightColor": "#7FE7FF", "textColor": "#FFFFFF",
    "wordsPerLine": 3, "uppercase": true, "animation": "POP", "position": "LOWER_THIRD",
    "look": { "word": "color", "outline": 0.07, "outlineColor": "#0B2A4A", "highlightTo": "#2F8CFF", "glow": 0.3, "lean": 0.18, "pop": 1.15 }
  }
}
```

- `category`: VIRAL, PODCAST, MINIMAL, KARAOKE. `font`: GEIST_BLACK, MONTSERRAT, ANTON, BEBAS, POPPINS, INTER. `size`: S, M, L, XL.
- `type`: BOLD_POP, KARAOKE, MINIMAL, OUTLINE, BOX, GLOW. `animation`: POP, BOUNCE, FADE, SLIDE, TYPEWRITER. `position`: TOP, MIDDLE, LOWER_THIRD.
- Colours are `"#RRGGBB"` or `"#AARRGGBB"` in builds 158+. **Older builds can't read those**, and would ignore the whole live file: until
  `minVersionCode` is 158 or more, write colours as numbers (`"#7FE7FF"` is `-8394753`).

`look` (all optional, sizes are parts of the text size):

| Knob | What it does |
| --- | --- |
| `word` | The word being said: `color`, `fill` (sweeps), `box`, `marker`, `underline` or `none`. |
| `outline`, `outlineColor` | Line around the letters (0 to 0.2). |
| `shadowX`, `shadowY`, `shadowColor` | A hard copy of the text behind it. |
| `soft` | Soft dark shadow. |
| `glow` | Light around the spoken word. |
| `highlightTo` | The highlight fades into this colour. |
| `colors` | Words take turns with these colours (up to 8). |
| `others` | How visible the other words are (0.15 to 1). |
| `panel`, `corner` | A plate behind the caption, and how round it and the word box are. |
| `spacing`, `tilt`, `lean`, `pop` | Letter spacing, turn in degrees, slant, size of the spoken word. |
| `enter` | How words arrive: `none`, `rise`, `drop` or `pop`. |

Still needs a new version: new fonts, and movements that aren't in these lists.

## New pop-up designs

Add designs to `popups` (builds 172+; older builds ignore them). Seven ready ones are in `ota/examples/popups.json`: copy the ones you want.
They show up next to the built-in designs in the editor's Graphics tool, and Spark can use them when someone asks for one by name.
Videos keep their own copy, so changing or removing a design never changes a finished video.

A design: `id`, `name`, `type` (TOPIC, LIST, QUOTE, PERCENT, COUNTER, STEP, CTA, CALLOUT, TEXT, COMPARE, RATING, SOCIAL, CHART), `height`, `width`
(0 hugs the text), `pad`, `maxWidth`, `row` (height added per extra item), `enter` (focus, rise, drop, left, right, pop), `enterMs`,
`auto` (`"no"`: only when picked, `"sometimes"`: new videos take turns, `"always"`: every new video), `minVersionCode` and up to 16 `layers`, back to front.
Sizes are hundredths of the video's width.

| Layer | What it does |
| --- | --- |
| `kind` | `box`, `circle`, `ring`, `icon` or `text`. |
| `from`, `edge`, `x`, `y` | Which card edge it sits at (`left`, `center`, `right`; `top`, `center`, `bottom`) and how far in. |
| `w`, `h`, `radius`, `stroke`, `tilt` | Size (0 fills the card), round corners, outline thickness (0 is filled), turn in degrees. |
| `color`, `colorTo`, `alpha`, `shadow`, `shadowColor` | `"#RRGGBB"`, `"#AARRGGBB"`, or the video's own `accent`, `onaccent`, `card`, `ink`, and `mark`, `onmark` (the accent that stays visible on a `card`). |
| `text`, `size`, `font`, `caps`, `lines` | Words with `{label}`, `{value}`, `{from}`, `{item}`, `{n}`, `{count}`, `{left}`, `{right}`, `{name}`. Fonts: `bold`, `medium`, `light`, `tall`. |
| `icon` | A fixed icon by name; empty uses the pop-up's own. |
| `anim`, `delay`, `ms` | How it arrives: `none`, `fade`, `rise`, `drop`, `left`, `right`, `pop`, `grow`, `type`, `count`. |
| `loop` | Keeps moving: `none`, `pulse`, `bob`, `spin`. |
| `each` | Drawn once per list item, topic note or side of a comparison. |
| `meter` | Width, or how much of a ring, follows the number. |

Still needs a new version: photos or videos inside pop-ups, and movements that aren't in these lists.

## Copied apps

`signers` makes Edio refuse to run when someone changes the app and signs it again. To switch it on:

1. Play Console, your app, **Test and release > App integrity > App signing**. Copy the **SHA-256** under *App signing key certificate*.
2. Put it in `signers`, e.g. `["AB:CD:…"]`. If you use internal app sharing, add that certificate's SHA-256 as well, or those installs stop.
3. If anything goes wrong, set `signers` back to `[]` and people are let in again the next time they open the app.

## Paid checks

The licensing key (Play Console, **Monetise with Play > Monetisation setup > Licensing**) is public. Two places use it:

- `playLicenseKey` in `gradle.properties`: the app then ignores purchases Google Play didn't sign.
- `PLAY_LICENSE_KEY` in Vercel: Spark then only answers people whose AI plan receipt is genuine. Builds before 154 don't send a receipt,
  so set it once everyone who has the AI plan is on 154 or newer (raise `minVersionCode` first). Test builds can't use Spark after that.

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

Asking for ratings on Home (works on every build). Someone who closed the card doesn't see that `id` again: to ask everyone
once more, for example when the app is public on Play (testers' ratings stay private), change it to `rate-2`.
Keep it neutral: Google doesn't allow asking for 5 stars or giving something in return.
Pictures for cards go in `dashboard/public/live-art/`.

News behind the bell on Home: the Activity list says "You're all caught up." when no video is being made. Change those words
(builds 154+); `\n` starts a new line, about 40 characters fit on one. Take the entry out to get the usual line back.

```json
"ui": { "words": { "You're all caught up.": "We've reached 2 testers in alpha testing!\nThanks for being one of the first." } }
```

```json
"ui": { "banners": [{ "id": "rate-1", "title": "Rate Edio", "message": "Tell us what you like and what to fix next.", "imageUrl": "https://reel-cap-dashboard.vercel.app/live-art/rate.jpg", "link": "https://play.google.com/store/apps/details?id=com.reelcap.app", "button": "Rate on Google Play" }] }
```

What can't change over the air: new screens, new buttons, layout and bug fixes in code. Google Play doesn't allow apps to
download new code, so those ship in a new version, which people get from the update popup.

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
