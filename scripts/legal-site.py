#!/usr/bin/env python3
"""Writes legal-site/: the privacy policy and terms as plain pages, ready for any web host.

The words come from dashboard/app/legal/legal.json, the same text the app shows
(LegalTextTest fails when one of them falls behind). Run it after changing that file.
"""
import html, json, pathlib, shutil

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "legal-site"
LEGAL = json.loads((ROOT / "dashboard/app/legal/legal.json").read_text())
PAGES = {"privacy": "Privacy Policy", "terms": "Terms of Use"}

CSS = """@font-face { font-family: Geist; src: url(geist_regular.ttf); font-weight: 400; font-display: swap; }
@font-face { font-family: Geist; src: url(geist_bold.ttf); font-weight: 700; font-display: swap; }
:root { color-scheme: light; --page: #fff4f0; --ink: #1c0d09; --ink-2: #6b5a54; --ink-3: #806f69; --accent: #cf2a19; }
@media (prefers-color-scheme: dark) {
  :root { color-scheme: dark; --page: #141012; --ink: #f3ece9; --ink-2: #a8988f; --ink-3: #94857f; --accent: #ff5a45; }
}
body { margin: 0; background: var(--page); color: var(--ink); font-family: Geist, system-ui, sans-serif; }
main { max-width: 680px; margin: 0 auto; padding: 40px 22px 64px; font-size: 16px; line-height: 1.6; overflow-wrap: break-word; }
.brand { display: inline-block; font-weight: 700; font-size: 18px; letter-spacing: -0.02em; color: var(--accent); margin-bottom: 18px; }
h1 { font-size: 32px; line-height: 1.15; letter-spacing: -0.03em; margin: 0 0 6px; }
h2 { font-size: 17px; margin: 26px 0 6px; }
section p { margin: 0; color: var(--ink-2); }
.date { color: var(--ink-3); margin: 0 0 28px; font-size: 14px; }
nav { display: flex; gap: 10px; margin-top: 40px; color: var(--ink-3); font-size: 14px; }
nav a { color: var(--ink-2); font-weight: 700; text-decoration: none; }
nav a:hover, nav a:focus-visible { color: var(--ink); text-decoration: underline; }
"""


def page(kind):
    title = PAGES[kind]
    body = "\n".join(
        f"    <section>\n      <h2>{html.escape(h, quote=False)}</h2>\n      <p>{html.escape(t, quote=False)}</p>\n    </section>"
        for h, t in LEGAL[kind]
    )
    return f"""<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Edio · {title}</title>
  <link rel="icon" href="../icon.svg" type="image/svg+xml">
  <link rel="stylesheet" href="../style.css">
</head>
<body>
  <main>
    <span class="brand">Edio</span>
    <h1>{title}</h1>
    <p class="date">Last updated {html.escape(LEGAL["updated"])}</p>
{body}
    <nav>
      <a href="../privacy/">Privacy Policy</a>
      <span>·</span>
      <a href="../terms/">Terms of Use</a>
    </nav>
  </main>
</body>
</html>
"""


for kind in PAGES:
    (OUT / kind).mkdir(parents=True, exist_ok=True)
    (OUT / kind / "index.html").write_text(page(kind))
# The bare domain has no page of its own: it opens the privacy policy.
(OUT / "index.html").write_text("""<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <title>Edio · Privacy Policy</title>
  <meta http-equiv="refresh" content="0; url=privacy/">
</head>
<body><a href="privacy/">Privacy Policy</a> · <a href="terms/">Terms of Use</a></body>
</html>
""")
(OUT / "style.css").write_text(CSS)
shutil.copy(ROOT / "dashboard/app/icon.svg", OUT / "icon.svg")
for f in ("geist_regular.ttf", "geist_bold.ttf"):
    shutil.copy(ROOT / "app/src/main/res/font" / f, OUT / f)
print("legal-site written")
