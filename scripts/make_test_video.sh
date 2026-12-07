#!/usr/bin/env bash
# Builds a short vertical test clip with synthetic speech (and a pause to cut) for CI screenshots.
set -euo pipefail
OUT=${1:-test.mp4}
TMP=$(mktemp -d)
espeak-ng -s 150 -w "$TMP/a.wav" "Hey everyone, today I will show you three simple tricks to make your videos go viral."
espeak-ng -s 150 -w "$TMP/b.wav" "First, always hook your viewers in the first three seconds. Second, add bold captions. Third, cut every awkward pause."
ffmpeg -y -loglevel error -i "$TMP/a.wav" -f lavfi -t 1.6 -i anullsrc=r=22050:cl=mono -i "$TMP/b.wav" \
  -filter_complex "[0:a][1:a][2:a]concat=n=3:v=0:a=1[a]" -map "[a]" "$TMP/speech.wav"
DUR=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$TMP/speech.wav")
ffmpeg -y -loglevel error \
  -f lavfi -i "gradients=s=720x1280:c0=0x1f3a52:c1=0xff6a3d:c2=0x2a1c16:n=3:speed=0.02:r=30" \
  -i "$TMP/speech.wav" -t "$DUR" \
  -c:v libx264 -pix_fmt yuv420p -preset veryfast -c:a aac -b:a 128k -shortest "$OUT"
echo "made $OUT ($DUR s)"
