#!/usr/bin/env bash
# Prints each screenshot as numbered base64 lines ("SHOT <file> <n>/<total> <data>") in the job
# log, so images can be recovered from the log when artifact downloads aren't reachable.
set -euo pipefail
DIR=${1:-screenshots}
TMP=$(mktemp -d)
for f in "$DIR"/*.png; do
  ffmpeg -loglevel error -y -i "$f" -vf scale=720:-2 -q:v 4 "$TMP/$(basename "${f%.png}").jpg" || echo "skipped $f"
done
for f in "$TMP"/*.jpg; do
  name=$(basename "$f")
  base64 -w 1500 "$f" > "$TMP/b64"
  total=$(wc -l < "$TMP/b64")
  n=0
  while IFS= read -r line; do n=$((n + 1)); echo "SHOT $name $n/$total $line"; done < "$TMP/b64"
  sleep 1
done

# Small videos travel the same way, whole.
for f in "$DIR"/*.mp4; do
  [ -f "$f" ] || continue
  name=$(basename "$f")
  base64 -w 1500 "$f" > "$TMP/b64"
  total=$(wc -l < "$TMP/b64")
  n=0
  while IFS= read -r line; do n=$((n + 1)); echo "SHOT $name $n/$total $line"; done < "$TMP/b64"
done

if [ -f "$DIR/logcat.txt" ]; then
  grep -E "Transformer|VideoFrameProcessor|ExportException|FrameProcessing|GlUtil|GlProgram|OverlayEffect|BitmapOverlay|reelcap|ReelCap|AndroidRuntime|FATAL|Caused by|	at " "$DIR/logcat.txt" | tail -300 | sed 's/^/LOGCAT /' || true
fi
