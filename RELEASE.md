# Releasing Edio on Google Play

## 1. Upload key (once)

Play signs the app for users with its own key (Play App Signing). You sign each upload with an
**upload key**. Make it once and keep it safe:

```bash
keytool -genkeypair -v -keystore edio-upload.jks -alias edio -keyalg RSA -keysize 4096 -validity 10000
```

- Back up `edio-upload.jks` and both passwords (password manager plus a private cloud folder).
  Never commit it: `*.jks` is ignored, and this repo is public.
- If it is ever lost, Play Console can reset the upload key (Setup > App signing). That takes a few days.

Add four repository secrets (GitHub: Settings > Secrets and variables > Actions):

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | output of `base64 -w0 edio-upload.jks` (macOS: `base64 -i edio-upload.jks`) |
| `RELEASE_KEYSTORE_PASSWORD` | the keystore password |
| `RELEASE_KEY_ALIAS` | `edio` (or the alias you chose) |
| `RELEASE_KEY_PASSWORD` | the key password |

## 2. Build the AAB

- Push a tag: `git tag v1.0.0 && git push origin v1.0.0`. The tag becomes the version name.
- Or: Actions > **Android build** > Run workflow.

The run's summary shows the version, the AAB size and the SHA-256 of the key that signed it. Download the
**Edio-release** artifact: it holds the `.aab` to upload, plus the R8 mapping and native symbols (both are
also inside the AAB, so Play Console picks them up by itself).

The version code is the workflow run number, so every build is higher than the last.

Without the secrets the release step stops with a message instead of making an AAB Play would reject.
To test the whole pipeline without them, tick **Test the release build with a throwaway key**
when you run the workflow: everything is built and checked, but there is no file to upload.

## 3. Play Console (first release)

- **Package name** `com.reelcap.app` is permanent after the first upload.
- **Products** (Monetize > Products):
  - Subscription `reelcap_pro` with base plans `monthly` and `yearly` (add a free-trial offer if you want one).
  - Subscription `edio_ai` with one base plan `monthly` (Pro plus the AI chat), with a free-trial offer.
- **App content**:
  - Privacy policy: https://reel-cap-dashboard.vercel.app/privacy (the same text as the in-app policy;
    `dashboard/app/legal/legal.json`, kept equal to the app by `LegalTextTest`).
    On its own domain: put the `legal-site/` folder on any web host (on Vercel: new project from this repo, Root Directory
    `legal-site`, Framework Preset "Other", then add the domain). The pages are `/privacy` and `/terms`. After changing the
    legal text run `python3 scripts/legal-site.py`. Then change the link here, and `PRIVACY_URL` and `TERMS_URL` in
    `BillingConfig.kt` for the next build.
  - Ads: the app has no ads.
  - Data safety: the app sends anonymous usage to PostHog. Declare it as collected, not shared, encrypted in
    transit, not linked to a name or account, and optional (Settings > Share anonymous usage):
    - App activity: app interactions
    - App info and performance: crash logs, diagnostics
    - Device or other IDs: a random install ID made by the app
    - Approximate location: the country PostHog reads from the IP address (the dashboard's countries panel)
    - Financial info: purchase history (which plan was bought; payments themselves go through Google Play)

    Videos never leave the phone. Captions stay on the phone too, except with the AI chat (AI plan):
    then the caption text and the request go to Edio's server and Google's Gemini to work out the edit.
    Declare that as App activity > Other user-generated content, collected, not shared for ads, encrypted in transit.
  - Foreground services: *data sync* (downloading the caption engine) and *media processing*
    (captioning and removing music). Play may ask for a short screen recording of each.
  - Content rating questionnaire and target audience.
- **Store listing**: 512×512 icon, 1024×500 feature graphic, and at least two phone screenshots no taller
  than 2:1 (for example 1080×1920).
- **Testing**: new personal developer accounts must run a closed test with at least 12 testers for 14 days
  before Play allows a production release. Start with Internal testing, then Closed testing.
