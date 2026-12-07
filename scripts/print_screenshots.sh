#!/usr/bin/env bash
# Prints the screenshots as base64 lines ("B64:...") in the job log, so they can be
# recovered from the log when artifact downloads aren't reachable.
set -euo pipefail
DIR=${1:-screenshots}
TMP=$(mktemp -d)
for f in "$DIR"/*.png; do ffmpeg -loglevel error -y -i "$f" -q:v 3 "$TMP/$(basename "${f%.png}").jpg"; done
cp "$DIR"/*.txt "$TMP"/ 2>/dev/null || true
tar czf - -C "$TMP" . | base64 -w 0 | fold -w 4000 | sed 's/^/B64:/'
echo
