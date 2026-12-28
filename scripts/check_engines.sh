#!/usr/bin/env bash
# check_engines.sh <apk or aab>: both builds of the caption engine are in it, offer the app the same functions, are laid
# out for 16 KB pages, and only the one for newer phones uses instructions that older phones don't know.
set -euo pipefail
BIN=$(ls -d "${ANDROID_HOME:?}"/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/bin | sort -V | tail -1)
TMP=$(mktemp -d)
unzip -q -j "$1" '*lib/arm64-v8a/libreelcap_whisper*.so' -d "$TMP"
bad() { echo "::error::$1"; exit 1; }
functions() { "$BIN/llvm-nm" -D --defined-only "$1" | awk '{print $3}' | sed 's/@.*//' | grep '^Java_' | sort; }
for lib in reelcap_whisper reelcap_whisper_fast; do
  f="$TMP/lib$lib.so"
  [ -f "$f" ] || bad "$1 has no lib$lib.so"
  "$BIN/llvm-readelf" -lW "$f" | awk '$1 == "LOAD" && $NF != "0x4000" {exit 1}' || bad "lib$lib.so is not laid out for 16 KB pages"
  functions "$f" > "$TMP/$lib.txt"
  "$BIN/llvm-objdump" -d --mattr=+dotprod,+fullfp16 "$f" > "$TMP/$lib.asm"
  echo "$lib: $(du -h "$f" | cut -f1), $(wc -l < "$TMP/$lib.txt") functions, $(grep -cE '\s(sdot|udot)\s' "$TMP/$lib.asm" || true) fast multiplications"
done
[ -s "$TMP/reelcap_whisper.txt" ] || bad "the engine offers no functions"
cmp "$TMP/reelcap_whisper.txt" "$TMP/reelcap_whisper_fast.txt" || bad "the two engines don't offer the same functions"
grep -qE '\s(sdot|udot)\s' "$TMP/reelcap_whisper_fast.asm" || bad "the fast engine isn't fast"
if grep -qE '\s(sdot|udot)\s' "$TMP/reelcap_whisper.asm"; then bad "the engine for older phones uses instructions they don't have"; fi
