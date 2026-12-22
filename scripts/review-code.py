#!/usr/bin/env python3
"""Makes a new code for Google Play's reviewers and puts its SHA-256 in ota/live.json.

The code itself is only printed here. This repo is public: never commit it, only the hash.
The old code stops working once the new live.json is out. "off" as argument removes the code.
"""
import hashlib, pathlib, re, secrets, sys

LIVE = pathlib.Path(__file__).resolve().parent.parent / "ota/live.json"
code, digest = "", ""
if sys.argv[1:] != ["off"]:
    letters = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"  # nothing that looks like something else
    code = "-".join(["EDIO"] + ["".join(secrets.choice(letters) for _ in range(4)) for _ in range(4)])
    digest = hashlib.sha256(code.replace("-", "").encode()).hexdigest()
text, n = re.subn(r'"reviewCode": "[^"]*"', f'"reviewCode": "{digest}"', LIVE.read_text())
assert n == 1, "reviewCode not found in live.json"
LIVE.write_text(text)
print(code or "Review code switched off")
