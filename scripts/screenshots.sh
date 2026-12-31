#!/usr/bin/env bash
# Drives the debug APK (and smoke-tests the optimised preview APK) on an emulator and saves screenshots to ./screenshots.
# Uses the debug-only launch extras handled in MainActivity.handleDebugIntent.
set -u
PKG=com.reelcap.app.debug
ACT=$PKG/com.reelcap.app.MainActivity
OUT=screenshots
mkdir -p "$OUT"

adb install -r -g app/build/outputs/apk/debug/app-debug.apk

# Clean status bar.
adb shell settings put global sysui_demo_allowed 1
adb shell am broadcast -a com.android.systemui.demo -e command enter >/dev/null
adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0941 >/dev/null
adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false >/dev/null
adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false >/dev/null

read -r W H < <(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1 | tr 'x' ' ')
DPI=$(adb shell wm density | grep -o '[0-9]*' | tail -1)
dp() { echo $(( $1 * DPI / 160 )); }
NAV=$(dp 24)   # gesture navigation inset
echo "screen ${W}x${H} @ ${DPI}dpi"

# The emulator's launcher sometimes hangs and its "isn't responding" dialog covers the app.
# Killing the hung launcher dismisses that dialog.
clear_anr() {
  if adb shell dumpsys window 2>/dev/null | grep -q "Application Not Responding"; then
    adb shell am force-stop com.google.android.apps.nexuslauncher >/dev/null 2>&1 || true
    sleep 1
  fi
}
# How smoothly the app drew since the last reset: "FRAMES <what> total/janky/percentiles" (this emulator
# draws in software, so compare screens and runs with each other, not with a real phone).
frames_start() { adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1 || true; }
frames() {
  adb shell dumpsys gfxinfo "$PKG" 2>/dev/null | tr -d '\r' | awk -v n="$1" '
    /Total frames rendered:/ && !t {t=$4} /Janky frames:/ && !j {j=$3" "$4} /50th percentile:/ && !a {a=$3} /90th percentile:/ && !b {b=$3} /95th percentile:/ && !c {c=$3}
    END {print "FRAMES " n ": " t " frames, janky " j ", 50th " a ", 90th " b ", 95th " c}'
}
# Crashes so far, kept before the phone's log is emptied for the next part: emptying it hid them.
keep_crashes() { timeout 20 adb logcat -d -b crash 2>/dev/null | grep -v "^---" >> "$OUT/crash-log.txt" || true; }
clear_log() { keep_crashes; adb logcat -c || true; }
shot() { sleep "${2:-0}"; clear_anr; adb exec-out screencap -p > "$OUT/$1.png"; echo "shot $1"; }
launch() { adb shell am start -n "$ACT" "$@" >/dev/null; }
tap() { adb shell input tap "$1" "$2"; }
# The first launch, past the welcome screens. Right after the phone has started, Android sometimes builds the screen twice and
# drops what the first one was told, so this looks whether it was kept and says it again if not.
first_launch() {
  for _ in 1 2 3 4 5; do
    launch --ez debug_onboarding_done true --ez debug_unlock true "$@"; sleep 5
    adb shell "run-as $PKG sh -c 'cat files/datastore/*.preferences_pb'" </dev/null 2>/dev/null | grep -aq onboarding && return 0
    echo "FIRST LAUNCH not kept, saying it again"; sleep 3
  done
}
back() { adb shell input keyevent 4; }
# Taps the first thing on screen whose text or description is exactly $1.
tap_text() {
  local b
  adb shell rm -f /data/local/tmp/ui.xml
  adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1
  b=$(adb shell cat /data/local/tmp/ui.xml 2>/dev/null | tr '>' '\n' | grep -E "(text|content-desc)=\"$1\"" | ${2:-head} -1 | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | grep -oE '[0-9]+' | tr '\n' ' ')
  [ -z "$b" ] && { echo "TAP not found: $1"; return 1; }
  set -- $b
  tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
}
# Scrolls down until $1 is well clear of the nav bar, then taps it, so a page can grow without breaking the test.
reach() {
  local y
  for _ in 1 2 3 4 5 6 7; do
    adb shell rm -f /data/local/tmp/ui.xml
    adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1
    y=$(adb shell cat /data/local/tmp/ui.xml 2>/dev/null | tr '>' '\n' | grep -E "(text|content-desc)=\"$1\"" | head -1 | grep -oE 'bounds="\[[0-9]+,[0-9]+\]' | grep -oE '[0-9]+' | sed -n 2p)
    [ -n "$y" ] && [ "$y" -gt $((H * 12 / 100)) ] && [ "$y" -lt $((H * 80 / 100)) ] && break
    scroll_down 50; sleep 1.2
  done
  tap_text "$1"
}
scroll_down() { adb shell input swipe $((W / 2)) $((H * 75 / 100)) $((W / 2)) $((H * ${1:-35} / 100)) 350; }
swipe_left() { adb shell input swipe $((W * 85 / 100)) $((H / 2)) $((W * 15 / 100)) $((H / 2)) 220; }
project_json() { adb shell "run-as $PKG sh -c 'cat files/projects/*/project.json 2>/dev/null'" 2>/dev/null; }
# What the pause finder cut, and whether any word's time runs into a cut.
pauses() { project_json | python3 -c '
import sys, json
p = json.load(sys.stdin); cut = p["silences"]; words = [w for g in p["groups"] for w in g["words"]]
gone = p["durationMs"] - sum(s["endMs"] - s["startMs"] for s in p["keepSegments"])
print("PAUSES", len(cut), "cut,", gone, "ms shorter of", p["durationMs"], " ".join("%.2f-%.2f" % (s["startMs"] / 1000, s["endMs"] / 1000) for s in cut))
hit = [w["text"] for w in words if any(min(w["endMs"], s["endMs"]) - max(w["startMs"], s["startMs"]) > 60 for s in cut)]
print("PAUSES words cut into:", hit)
print("WORDS", " ".join("%s@%.2f-%.2f" % (w["text"], w["startMs"] / 1000, w["endMs"] / 1000) for w in words))' || true
  timeout 20 adb logcat -d -s EdioPauses:* -v raw | grep -v "^---" | tail -4 | sed 's/^/PAUSES log: /' || true; }

# ONLY=chat: just the AI chat's edits, seen on the video, then the shrunk build further down.
# ONLY=scenes: just the full-screen scenes, in the editor and in an exported file, then the shrunk build.
# ONLY=titles: just the words above the speaker, in the editor, the chat and an exported file, then the shrunk build.
# ONLY=editor: every tool in the editor, used and checked in the saved project, then the screens around it and an export.
# ONLY=pictures: logos and photos on the video, new backgrounds behind the speaker, both also through the chat, then an export.
# ONLY=parts: a new background for only a part of the video, and the speaker cut out in front of scenes, by hand and through the chat, then an export.
# ONLY=front: plays a scene with the speaker in front of it, again and again, and says how the player got on.
# ONLY=open: opens the editor again and again and says how often its preview came up black.
# ONLY=long: a 2 minute video in the editor and exported, then with music through the shrunk build's music remover.
# ONLY=urdu: Urdu speech over music, the music taken out, captions in English letters; then without music on Auto.
# ONLY=game: a game with little talking stays whole until the cuts are turned on; Italian on Auto and by hand; a game clip added to a talking video.
ONLY=${ONLY:-}
if [ "$ONLY" = urdu ]; then
  first_launch --es debug_model base --es debug_consent allow --es debug_language urdu
  # Before there is a project, cat has no file and would wait for typing: it gets nothing to read.
  newest() { timeout 20 adb shell "run-as $PKG sh -c 'cat \$(ls -t files/projects/*/project.json | head -1)'" </dev/null 2>/dev/null; }
  said() { newest | python3 -c '
import sys, json
p = json.load(sys.stdin); print("URDU '"$1"'", p.get("stage"), "heard", p.get("detectedLanguage"), "music removed", p.get("musicRemoved"), "|", " ".join(w["text"] for w in p["words"]))' || true; }
  for V in urdu_music urdu; do
    adb push $V.mp4 /data/local/tmp/$V.mp4 >/dev/null; adb shell chmod 644 /data/local/tmp/$V.mp4
    adb shell "run-as $PKG sh -c 'mkdir -p files/inbox && cp /data/local/tmp/$V.mp4 files/inbox/'"
    clear_log; T0=$(date +%s)
    # The video before this one is ready already: it must not count for the new one.
    OLD=$(newest | grep -o '"id":"[^"]*"' | head -1); OLD=${OLD:-none}
    launch -a android.intent.action.SEND -t video/mp4 --eu android.intent.extra.STREAM "file:///data/user/0/$PKG/files/inbox/$V.mp4"
    if [ $V = urdu_music ]; then
      for _ in $(seq 1 40); do newest | grep -q '"musicBlocked":true' && { echo "URDU music found"; break; }; sleep 3; done
      shot u01_music_found 2; launch --ez debug_remove_music true; shot u02_removing 10
    fi
    for i in $(seq 1 180); do
      # Finished: ready, and with the music video only once the music is out.
      J=$(newest); if echo "$J" | grep -q '"stage":"READY"' && ! echo "$J" | grep -qF "$OLD"; then { [ $V = urdu ] || echo "$J" | grep -q '"musicRemoved":true'; } && break; fi
      [ $((i % 12)) = 0 ] && shot u03_${V}_wait$i 0
      sleep 5
    done
    echo "URDU $V took $(($(date +%s) - T0)) s"; said $V; shot u04_${V}_ready 2
    timeout 20 adb logcat -d -s EdioMusic:* | grep EdioMusic | tail -5 | cut -c1-200 | sed 's/^/URDU /'
    launch --es debug_open editor; sleep 7; launch --ez debug_close_ideas true; sleep 1; launch --ei debug_seek 1500; shot u05_${V}_editor 3
    if [ $V = urdu_music ]; then
      # The sound that is in the video now, to be measured below.
      timeout 60 adb exec-out "run-as $PKG sh -c 'cat \$(ls -t files/projects/*/source.mp4 | head -1)'" </dev/null > urdu_clean.mp4 2>/dev/null
      for S in urdu urdu_music urdu_clean; do echo "URDU sound $S: $(ffmpeg -hide_banner -i $S.mp4 -af volumedetect -f null - 2>&1 | grep -o 'm[a-z]*_volume: .*' | tr '\n' ' ')"; done
    fi
    launch --es debug_language auto --es debug_tab home; sleep 2
  done
fi
if [ "$ONLY" = game ]; then
  first_launch --es debug_model base --es debug_consent allow --es debug_language auto
  newest() { timeout 20 adb shell "run-as $PKG sh -c 'cat \$(ls -t files/projects/*/project.json | head -1)'" </dev/null 2>/dev/null; }
  state() { sleep 2; newest | python3 -c '
import sys, json
p = json.load(sys.stdin); kept = sum(s["endMs"] - s["startMs"] for s in p["keepSegments"]); a = p.get("action", [])
print("GAME '"$1"':", p.get("stage"), "cuts on" if p.get("cutSilences", True) else "cuts off", "|", len(p.get("silences", [])), "pauses found | keeps %.1f of %.1f s" % (kept / 1000, p["durationMs"] / 1000), "| action", [(s["startMs"], s["endMs"]) for s in a], "| heard", p.get("detectedLanguage"))
if "'"${2:-}"'": print("GAME words:", " ".join(w["text"] for w in p["words"])); print("GAME titles:", [" / ".join(r["text"] for r in g.get("rows", [])) for g in p["graphics"] if g.get("rows")], "pop-ups:", [g.get("label") for g in p["graphics"] if not g.get("rows")])' || echo "GAME $1: no project"; }
  bring() { # <file>: opens it in the app and waits until its captions are done
    adb push $1.mp4 /data/local/tmp/$1.mp4 >/dev/null; adb shell chmod 644 /data/local/tmp/$1.mp4
    adb shell "run-as $PKG sh -c 'mkdir -p files/inbox && cp /data/local/tmp/$1.mp4 files/inbox/'"
    clear_log; OLD=$(newest | grep -o '"id":"[^"]*"' | head -1); OLD=${OLD:-none}
    launch -a android.intent.action.SEND -t video/mp4 --eu android.intent.extra.STREAM "file:///data/user/0/$PKG/files/inbox/$1.mp4"
    for _ in $(seq 1 90); do
      J=$(newest); if ! echo "$J" | grep -qF "$OLD"; then
        echo "$J" | grep -q '"stage":"READY"' && break
        echo "$J" | grep -q '"stage":"FAILED"' && { echo "GAME $1 failed, trying again"; shot g_failed 0; tap_text "Try again" || true; }
      fi; sleep 4
    done
    timeout 20 adb logcat -d -s EdioPauses:* -v raw | grep -v "^---" | tail -3 | sed 's/^/GAME log: /' || true
  }
  bring game; state "game, as it comes" 1; shot g01_ready 2; scroll_down 40; shot g02_ready_switch 1.5
  launch --es debug_open editor; sleep 7; launch --ez debug_close_ideas true; sleep 1; launch --es debug_panel Trim; shot g03_trim_off 3
  tap_text "Cut silences"; sleep 5; state "after turning the cuts on"; shot g04_trim_on 1
  tap_text "Cut silences"; sleep 3; state "and off again"; launch --es debug_panel none; sleep 1
  back; sleep 2; launch --es debug_tab settings; sleep 3; reach "Language"; shot g05_languages 2; back; sleep 1; launch --es debug_tab home; sleep 1
  bring italian; state "Italian on Auto" 1; shot g06_italian_ready 2; tap_text "Language"; shot g06b_language_list 2; back; sleep 1
  launch --es debug_language italian --es debug_tab home; sleep 2
  bring italian; state "Italian by hand" 1
  launch --es debug_open editor; sleep 7; launch --ez debug_close_ideas true; sleep 1; launch --ei debug_seek 2500; shot g07_italian_editor 3; launch --ei debug_seek 7000; shot g08_italian_later 3
  launch --es debug_add_clip "file:///data/user/0/$PKG/files/inbox/game.mp4"; LEN=$(newest | grep -o '"durationMs":[0-9]*' | head -1)
  for _ in $(seq 1 50); do sleep 4; [ "$(newest | grep -o '"durationMs":[0-9]*' | head -1)" != "$LEN" ] && break; done
  for _ in $(seq 1 60); do sleep 4; adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; adb shell cat /data/local/tmp/ui.xml 2>/dev/null | grep -q "Adding clip" || break; done
  state "with the game added behind it"; launch --es debug_panel Trim; shot g09_two_clips 3
fi
if [ "$ONLY" = chat ] || [ "$ONLY" = scenes ] || [ "$ONLY" = titles ] || [ "$ONLY" = editor ] || [ "$ONLY" = pictures ] || [ "$ONLY" = parts ] || [ "$ONLY" = front ] || [ "$ONLY" = open ]; then
  first_launch --es debug_model tiny --es debug_consent allow
  if [ "$ONLY" = titles ]; then
    # How videos are edited: the choice in Settings.
    launch --es debug_tab settings; sleep 8; shot 57a_settings_closed 1; tap_text "Editing style"; shot 57_settings_style 3; tap_text "Pop-ups"; shot 57b_settings_popups 3
    frames_start; sleep 4; frames "the style previews"
    launch --ez debug_dark true; shot 57c_settings_style_dark 3; launch --ez debug_dark false; sleep 1
    tap_text "Big titles"; sleep 1; launch --es debug_tab home; sleep 1
  fi
  VIDEO=test.mp4; [ "$ONLY" = scenes ] && VIDEO=talk.mp4
  adb push $VIDEO /data/local/tmp/test.mp4 >/dev/null; adb shell chmod 644 /data/local/tmp/test.mp4
  adb shell "run-as $PKG sh -c 'mkdir -p files/inbox && cp /data/local/tmp/test.mp4 files/inbox/'"
  adb push $VIDEO /sdcard/Movies/test.mp4 >/dev/null
  adb shell content call --uri content://media --method scan_file --arg /sdcard/Movies/test.mp4 >/dev/null 2>&1 || true
  launch -a android.intent.action.SEND -t video/mp4 --eu android.intent.extra.STREAM "file:///data/user/0/$PKG/files/inbox/test.mp4"
  if [ "$ONLY" = titles ]; then sleep 5; scroll_down 40; sleep 1; tap_text "Editing style"; shot 58_new_video_style 3; tap_text "Big titles" || back; sleep 1; fi
  if [ "$ONLY" = editor ]; then shot e00_making 5; shot e00b_making 12; fi
  for _ in $(seq 1 60); do
    project_json | grep -q '"stage":"READY"' && { echo "processing ready"; break; }
    # The speech model comes from the internet, which sometimes fails here.
    project_json | grep -q '"stage":"FAILED"' && { echo "processing failed, trying again"; shot 69_failed 0; tap_text "Try again" || tap_text "Retry"; }
    sleep 5
  done
  pauses
  if [ "$ONLY" = editor ]; then shot e00c_ready 3; scroll_down 45; shot e00d_ready_more 1.5; fi
  launch --es debug_open editor; sleep 6; launch --ez debug_close_ideas true; sleep 1
  # Open the same project again, as the full run does: the edits must still reach the editor on screen.
  launch --es debug_open editor; sleep 5; launch --ez debug_close_ideas true; sleep 1
fi
if [ "$ONLY" = open ]; then
  # The brightest spot in the middle of the preview; a frame of the test video is never this dark.
  bright() { adb exec-out screencap | python3 -c '
import sys, struct
d = sys.stdin.buffer.read(); w, h = struct.unpack("<II", d[:8]); o = len(d) - w * h * 4
print(max(max(d[o + (y * w + x) * 4 : o + (y * w + x) * 4 + 3]) for y in range(h * 17 // 100, h * 26 // 100, 9) for x in range(w * 42 // 100, w * 58 // 100, 9)))' 2>/dev/null || echo 999; }
  player_log() { timeout 20 adb logcat -d -v time | grep -iE "EdioPlayer|MediaCodec|CCodec|BufferQueue|TextureView|SurfaceTexture|goldfish|c2\." | tail -${2:-45} | cut -c1-210 | sed "s/^/OPENLOG $1 /"; }
  black=0; opens=24
  for i in $(seq 1 $opens); do
    launch --es debug_tab projects; sleep 1.5; clear_log
    launch --es debug_open editor; sleep 6; b=$(bright)
    if [ "$b" -lt 24 ]; then
      black=$((black + 1)); shot open_black_$i 0; sleep 4; echo "OPEN $i black ($b), 4 s later $(bright)"
      [ $black -le 3 ] && player_log "black$i"
    else echo "OPEN $i fine ($b)"; [ $i = 2 ] && { shot open_fine_$i 0; player_log "fine$i"; }; fi
  done
  echo "OPEN black $black of $opens"
fi
if [ "$ONLY" = chat ]; then
  n=0
  for q in "Add an ending screen that says Follow for part two and make it blue" "Add a claude icon at the corner of the whole video" \
      "Make the captions yellow Karaoke style" "Add a bot pop-up when I say captions" "Remove the corner icon"; do
    n=$((n + 1)); launch --es debug_chat "'$q'"
    sleep 35; shot "88q${n}_chat" 0; back; shot "88q${n}_editor" 3
    echo "CHAT $n badge $(project_json | grep -o '"badge":{[^}]*}' | head -1) outro $(project_json | grep -o '"outro":{[^}]*}' | head -1)"
  done
fi
if [ "$ONLY" = titles ]; then
  titles() { project_json | python3 -c '
import sys, json
p = json.load(sys.stdin); ts = [g for g in p["graphics"] if g["type"] == "TITLE"]
print(sys.argv[1], "titles", len(ts), "others", len(p["graphics"]) - len(ts), "captions", p["style"].get("templateId"))
if len(sys.argv) > 2:
    for g in ts: print("  TITLE", g["atMs"], g["durationMs"], " / ".join(r.get("kind", "LINE") + ":" + r.get("text", "") for r in g["rows"]))' "$@" || true; }
  titles "found by the app:" all
  shot 60_editor 1
  for gi in $(seq 0 11); do launch --ei debug_graphic $gi; shot 61_title_$gi 2; done
  launch --es debug_panel none; sleep 1; launch --ei debug_seek 0; sleep 2
  frames_start; tap $((W / 2)) $((H * 30 / 100)); sleep 5; frames "playing with titles"; tap $((W / 2)) $((H * 30 / 100)); sleep 1
  launch --es debug_panel Brief; shot 62_brief 3; launch --es debug_panel none; sleep 1
  launch --es debug_panel Looks; shot 62b_looks 3; tap_text "Pop-ups"; sleep 2; titles "after the Pop-ups look:"; shot 62b2_looks_popups 1
  tap_text "Big titles"; sleep 2; titles "after the Big titles look:"; launch --es debug_panel none; sleep 1
  launch --es debug_panel Style; shot 62c_style 3; launch --es debug_panel none; sleep 1
  # Cut silences: off and on again, then only the long pauses.
  launch --es debug_panel Trim; shot 62d_trim 3; tap_text "Cut silences"; shot 62d2_trim_off 1.5; pauses | head -1
  tap_text "Cut silences"; sleep 2; pauses | head -1; tap_text "Tight pacing"; sleep 2; pauses | head -1; tap_text "Tight pacing"; sleep 1.5
  launch --es debug_panel none; sleep 1
  launch --es debug_panel Graphics; shot 63_graphics 3
  tap_text "Pop-ups"; sleep 2; titles "after Pop-ups:"; shot 63b_popups 1
  tap_text "Nothing"; sleep 2; titles "after Nothing:"
  tap_text "Titles"; sleep 2; titles "after Titles:"; shot 63c_titles 1
  launch --ei debug_graphic 1; sleep 2; launch --es debug_panel Graphics; shot 64_fields 3
  adb shell input swipe $((W / 2)) $((H * 90 / 100)) $((W / 2)) $((H * 68 / 100)) 300; shot 64b_fields 1.5
  adb shell input swipe $((W / 2)) $((H * 90 / 100)) $((W / 2)) $((H * 68 / 100)) 300; shot 64c_fields 1.5
  launch --es debug_panel none; sleep 1
  launch --es debug_add_graphic TITLE:0@900; shot 65_added 3; titles "after adding one:"
  n=0
  for q in "Add a title that says watch this until the end when the video starts" "Take the titles out" "Bring the titles back"; do
    n=$((n + 1)); launch --es debug_chat "'$q'"; sleep 25; shot 66q${n}_chat 0; back; shot 66q${n}_editor 2; titles "chat $n:" all
  done
  # A phone notification, on top of whatever is on screen at that moment.
  launch --es debug_chat "'Make it look like the viewer got a notification about their credit score at the start'"; sleep 28; shot 66r_chat 0; back; sleep 2
  AT=$(project_json | python3 -c '
import sys, json
gs = [g for g in json.load(sys.stdin)["graphics"] if g["type"] == "TEXT" and g.get("design") == 6]
print(gs[0]["atMs"] if gs else -1)' || echo -1)
  project_json | python3 -c '
import sys, json
for g in json.load(sys.stdin)["graphics"]:
    if g["type"] == "TEXT": print("NOTICE", g)' || true
  if [ "$AT" -ge 0 ]; then
    launch --ei debug_seek $((AT + 1500)); shot 66r_notice 3
    tap $((W / 2)) $((H * 15 / 100)); sleep 1; launch --es debug_panel Graphics; shot 66r_fields 3; launch --es debug_panel none; sleep 1
  else echo "NOTICE none was made"; fi
  launch --es debug_open export; sleep 5; tap $((W / 2)) $((H - NAV - $(dp 40)))
  for _ in $(seq 1 60); do project_json | grep -q '"status":"EXPORTED"' && { echo "export done"; break; }; sleep 5; done
  shot 67_export 2
  mkdir -p export; adb pull /sdcard/Movies/Edio/ export/ >/dev/null 2>&1 || true
  MP4=$(find export -name '*.mp4' | head -1)
  if [ -n "$MP4" ]; then
    ffprobe -v error -show_entries stream=codec_type,width,height,r_frame_rate:format=duration -of compact "$MP4" | sed 's/^/EXPORT /'
    ffmpeg -loglevel error -y -i "$MP4" -vf "scale=540:-2" -c:v libx264 -crf 28 -preset veryfast -c:a aac -b:a 64k "$OUT/titles_export.mp4" && echo "shot titles_export.mp4"
  else echo "EXPORT no file found"; fi
fi
if [ "$ONLY" = scenes ]; then
  echo "FOUND $(project_json | grep -o '"type":"[A-Z]*","atMs":[0-9]*,"durationMs":[0-9]*,"value":[0-9.]*\|"label":"[^"]*"\|"design":[0-9]*' | tr '\n' ' ' | cut -c1-3000)"
  auto_scenes() { project_json | grep -o '"type":"SCENE"' | wc -l; }
  echo "SCENES found by the app: $(auto_scenes)"
  launch --es debug_panel Brief; shot 70_brief 3; launch --es debug_panel none; sleep 1
  launch --es debug_panel Scenes; shot 71_scenes_sheet 3; shot 71b_scenes_sheet 1
  adb shell input swipe $((W * 85 / 100)) $((H * 55 / 100)) $((W * 15 / 100)) $((H * 55 / 100)) 300; shot 71c_scenes_more 1.5
  launch --es debug_panel none; sleep 1
  # What the app picked for this video, by itself.
  for gi in 0 1 2 3 4 5 6 7 8 9; do launch --ei debug_graphic $gi; shot 71d_auto_$gi 2.5; done
  launch --es debug_clear 1; sleep 1
  frames_start; tap $((W / 2)) $((H * 30 / 100)); sleep 4; frames "playing without a scene"; tap $((W / 2)) $((H * 30 / 100)); sleep 1
  # Every scene settled, then frames from inside its way in and out.
  for spec in SCENE:0@90 SCENE:0@200 SCENE:0@1900 SCENE:0@2650 SCENE:1@150 SCENE:1@600 SCENE:1@1900 SCENE:2@200 SCENE:2@900 SCENE:2@2200 \
      SCENE:3@700 SCENE:3@2400 SCENE:4@120 SCENE:4@700 SCENE:4@2000 SCENE:5@600 SCENE:5@2400 \
      SCENE:6@150 SCENE:6@300 SCENE:6@450 SCENE:6@1800 SCENE:6@3000 \
      SCENE:7@300 SCENE:7@700 SCENE:7@1150 SCENE:7@2000; do
    n=${spec/:/_}; launch --es debug_add_graphic "$spec"; shot "72_${n/@/_at}" 2.5
  done
  frames_start; tap $((W / 2)) $((H * 30 / 100)); sleep 4; frames "playing a scene with the speaker"; tap $((W / 2)) $((H * 30 / 100)); sleep 1
  # Off and on again: the app's own scenes come back, the one added by hand stays.
  launch --es debug_panel Scenes; sleep 3; echo "SCENES by hand: $(auto_scenes)"
  tap_text "Add them for me"; sleep 2; echo "SCENES after one tap: $(auto_scenes)"
  tap_text "Add them for me"; sleep 2; echo "SCENES after two taps: $(auto_scenes)"
  for _ in 1 2 3 4; do adb shell input swipe $((W / 2)) $((H * 90 / 100)) $((W / 2)) $((H * 68 / 100)) 300; sleep 0.5; tap_text "Coffee" && break; done
  shot 73_scene_fields 3
  adb shell input swipe $((W / 2)) $((H * 88 / 100)) $((W / 2)) $((H * 66 / 100)) 300; shot 73b_scene_fields 1.5
  launch --es debug_panel none; sleep 1; launch --es debug_clear 1; sleep 1
  # Brand new screens, drawn by the AI through the chat: one plain, one with the speaker inside it, then one changed.
  n=0; LAST=""
  for q in "Draw a new full-screen scene of a coffee cup being filled when I say every morning starts with coffee" \
      "Draw a new full-screen scene of me inside an old TV when I talk about my mother" \
      "Make the background of the coffee scene dark green"; do
    n=$((n + 1)); launch --es debug_chat "'$q'"; sleep 14; shot 76q${n}_drawing 0
    for _ in $(seq 1 12); do sleep 5; [ "$(project_json | grep -o '"art":"' | wc -l)" -ge $((n > 2 ? 2 : n)) ] && [ "$(project_json | grep -o '"art":"[^>]*>' | sort | cksum)" != "$LAST" ] && break; done
    LAST=$(project_json | grep -o '"art":"[^>]*>' | sort | cksum)
    sleep 3; shot 76q${n}_answer 0; back; shot 76q${n}_editor 2
    echo "DRAWN $n: $(project_json | grep -o '"art":"' | wc -l) scenes"
  done
  project_json | python3 -c '
import sys, json
gs = [g for g in json.load(sys.stdin)["graphics"] if g.get("art")]
for g in gs: print("ART", g["atMs"], g["durationMs"], g["label"], len(g["art"]), g["art"][:90])
open("drawn_at.txt", "w").write(" ".join(str(g["atMs"]) for g in gs))' || true
  for at in $(cat drawn_at.txt 2>/dev/null); do
    for d in 150 450 1000 1900 2700; do launch --ei debug_seek $((at + d)); shot "77_${at}_at$d" 1.5; done
  done
  launch --es debug_panel Scenes; shot 78_scenes_with_drawn 3
  for _ in 1 2 3 4; do adb shell input swipe $((W / 2)) $((H * 90 / 100)) $((W / 2)) $((H * 68 / 100)) 300; sleep 0.5; tap_text "[^\"]*Drawn for you[^\"]*" && break; done
  shot 78b_drawn_fields 3; launch --es debug_panel none; sleep 1
  launch --ez debug_dark true; sleep 2; launch --es debug_panel Scenes; shot 74_dark_scenes 3
  launch --es debug_panel none; launch --ez debug_dark false; sleep 1
  echo "SCENES saved: $(project_json | grep -o '{[^{}]*"type":"SCENE"[^{}]*}' | cut -c1-300 | tr '\n' ' ')"
  launch --es debug_open export; sleep 5; tap $((W / 2)) $((H - NAV - $(dp 40)))
  for _ in $(seq 1 60); do project_json | grep -q '"status":"EXPORTED"' && { echo "export done"; break; }; sleep 5; done
  shot 75_export 2
  mkdir -p export; adb pull /sdcard/Movies/Edio/ export/ >/dev/null 2>&1 || true
  MP4=$(find export -name '*.mp4' | head -1)
  if [ -n "$MP4" ]; then
    ffprobe -v error -show_entries stream=codec_type,width,height,r_frame_rate:format=duration -of compact "$MP4" | sed 's/^/EXPORT /'
    ffmpeg -loglevel error -y -i "$MP4" -vf "scale=540:-2" -c:v libx264 -crf 30 -preset veryfast -c:a aac -b:a 64k "$OUT/scenes_export.mp4" && echo "shot scenes_export.mp4"
  else echo "EXPORT no file found"; fi
fi
if [ "$ONLY" = editor ]; then
  tool() { launch --es debug_panel "$1"; }
  closetool() { launch --es debug_panel none; sleep 1; launch --es debug_clear 1; sleep 0.6; }
  # What the saved project says after a tool was used.
  edits() { sleep 1.2; project_json | python3 -c '
import sys, json
p = json.load(sys.stdin); k = p["keepSegments"]
print("EDITS", sys.argv[1], "| clips", len(k), "length", sum(int((s["endMs"] - s["startMs"]) / (s.get("speed") or 1)) for s in k), "splits", p.get("splits"),
  "looks", [{a: b for a, b in l.items() if a not in ("startMs", "endMs")} for l in p.get("looks", [])], "transitions", [t["kind"] for t in p.get("transitions", [])],
  "canvas", p.get("canvas"), "words on video", [(g["type"], g.get("label", "")[:16]) for g in p["graphics"] if g["type"] in ("TEXT", "STICKER") or "TEXT" in g["type"]],
  "words", sum(len(g["words"]) for g in p["groups"]))' "$1" || true; }
  launch --ez debug_simple true; shot e01_editor_simple 2; launch --ez debug_simple false; shot e01b_editor 2; edits start
  tool tools; shot e02_all_tools 2.5; scroll_down 45; shot e02b_all_tools 1.5; closetool
  launch --ei debug_seek 3500; sleep 1; tool Split; shot e03_split 2; edits split; launch --es debug_clear 1; sleep 1
  tool Volume; shot e04_volume 2.5; tap_text "Mute"; shot e04b_muted 1; edits muted; tap_text "Unmute"; edits unmuted; closetool
  tool Crop; shot e05_crop 2.5; tap_text "Mirror"; sleep 1; tap_text "Turn"; shot e05b_turned 2; edits turned; tap_text "Reset"; edits reset
  # Two fingers aren't possible here, one is: drag the video itself.
  adb shell input swipe $((W / 2)) $((H * 28 / 100)) $((W * 62 / 100)) $((H * 24 / 100)) 500; shot e05c_dragged 1.5; edits dragged; tap_text "Reset"; sleep 1; closetool
  tool Ratio; shot e06_ratio 2.5; tap_text "1:1"; shot e06b_square 2.5; edits square; tap_text "Show all of it"; shot e06c_fit 2; tap_text "16:9"; shot e06d_wide 2.5; tap_text "Fill the frame"; sleep 1; tap_text "9:16"; edits vertical; closetool
  tool Transitions; shot e07_transitions 3; tap_text "Zoom"; sleep 0.7; shot e07b_zoom_playing 0; shot e07c_after 2; edits transition; closetool
  tool Speed; shot e08_speed 2.5; tap_text "1.5x"; shot e08b_speed_set 2; edits speed; closetool
  # The fourth one of the first row.
  tool Stickers; shot e09_stickers 2.5; tap $((W * 44 / 100)) $((H * 626 / 1000)); shot e09c_sticker_on 2.5; edits sticker; scroll_down 60; shot e09b_stickers_scrolled 1.5; closetool
  tool Text; shot e10_text 2.5; launch --es debug_text "'Save this for later'"; shot e10b_text_added 3; scroll_down 60; shot e10c_text_scrolled 1.5; edits text; closetool
  for t in Captions Style Position Graphics Scenes BRoll Trim Color Zoom Effects Sounds Looks Brief; do
    tool $t; shot "e11_$t" 3; adb shell input swipe $((W / 2)) $((H * 88 / 100)) $((W / 2)) $((H * 66 / 100)) 300; shot "e11_${t}_down" 1.5; closetool
  done
  edits "after every tool"
  # Playing, stopping, full screen, undo and redo.
  tap_text "Play"; shot e12_playing 2; frames_start; sleep 4; frames "editor playing"; tap $((W / 2)) $((H * 518 / 1000)); sleep 1
  frames_start; for _ in 1 2 3 4; do adb shell input swipe $((W * 80 / 100)) $((H * 70 / 100)) $((W * 20 / 100)) $((H * 70 / 100)) 250; sleep 0.6; done; frames "scrolling the timeline"
  tap_text "Full screen"; shot e13_full 2; back; shot e13b_full_left 2
  for _ in 1 2 3; do tap_text "Undo"; sleep 0.8; done; edits "three undos"; for _ in 1 2 3; do tap_text "Redo"; sleep 0.8; done; edits "three redos"
  tool SaveFrame; shot e14_saved_frame 2; echo "PICTURES $(adb shell find /sdcard/Pictures /sdcard/DCIM -name '*dio*' 2>/dev/null | tr -d '\r' | tr '\n' ' ')"
  # A second video joins on the end.
  adb push talk.mp4 /data/local/tmp/clip2.mp4 >/dev/null; adb shell chmod 644 /data/local/tmp/clip2.mp4; adb shell "run-as $PKG cp /data/local/tmp/clip2.mp4 files/inbox/clip2.mp4"
  launch --es debug_add_clip "file:///data/user/0/$PKG/files/inbox/clip2.mp4"; shot e15_adding_clip 4
  LEN=$(project_json | grep -o '"durationMs":[0-9]*' | head -1)
  for _ in $(seq 1 40); do sleep 4; [ "$(project_json | grep -o '"durationMs":[0-9]*' | head -1)" != "$LEN" ] && { echo "clip added"; break; }; done
  # Its captions are written after that; the tools are free again when the message is gone.
  for _ in $(seq 1 60); do sleep 4; adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; adb shell cat /data/local/tmp/ui.xml 2>/dev/null | grep -q "Adding clip" || { echo "clip ready"; break; }; done
  shot e15b_clip_added 5; edits "second clip"
  tool Transitions; shot e15c_two_clips 3; closetool
  launch --ez debug_dark true; shot e16_dark_editor 2.5
  for t in Volume Crop Ratio Transitions Stickers Text tools; do tool $t; shot "e16_dark_$t" 2.5; closetool; done
  launch --ez debug_dark false; sleep 1
  # -------------------------------------------------------------- the screens around the editor
  # Out of the editor first: the tabs are under it.
  for _ in 1 2 3; do back; sleep 2; adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; adb shell cat /data/local/tmp/ui.xml 2>/dev/null | grep -q 'content-desc="Templates"' && { echo "left the editor"; break; }; done
  launch --es debug_tab projects; shot e20_projects 4
  NAME=$(project_json | python3 -c 'import sys, json; print(json.load(sys.stdin)["name"])' 2>/dev/null || true); MORE="More options for $NAME"
  tap_text "$MORE"; shot e20b_menu 1.5; tap_text "Duplicate"; shot e20c_two 4; tap_text "$MORE copy"; sleep 1; tap_text "Rename"; shot e20d_rename 1.5; back; sleep 0.6; back; sleep 1
  launch --es debug_tab projects; sleep 1.5; tap_text "$MORE copy"; sleep 1; tap_text "Delete"; shot e20e_deleted 1; tap_text "Undo"; shot e20f_undone 1.5
  launch --es debug_tab templates; shot e21_templates 4; tap_text "Bold Pop"; shot e21b_template_sheet 2.5; back; sleep 1; scroll_down 25; shot e21c_templates_more 2
  # The latest project is the copy now: open that one's export.
  launch --es debug_open export; shot e22_export 6; tap_text "1:1"; shot e22b_export_square 2; tap_text "9:16"; sleep 1; scroll_down 40; shot e22c_export_more 1.5
  launch --ez debug_dark true; shot e22d_dark_export 2; launch --ez debug_dark false; sleep 1
  adb shell rm -rf /sdcard/Movies/Edio >/dev/null 2>&1 || true
  tap_text "Export video" || tap $((W / 2)) $((H - NAV - $(dp 40))); shot e23_exporting 6
  # Leave while it exports: it must go on, and coming back must find it still there.
  adb shell input keyevent 3; sleep 8; adb shell cmd statusbar expand-notifications; shot e23b_away 4; adb shell cmd statusbar collapse; sleep 1; launch; shot e23c_back 3
  for _ in $(seq 1 90); do project_json | grep -q '"status":"EXPORTED"' && { echo "export done"; break; }; sleep 4; done
  shot e24_done 4
  mkdir -p export; adb pull /sdcard/Movies/Edio/ export/ >/dev/null 2>&1 || true
  MP4=$(find export -name '*.mp4' | head -1)
  if [ -n "$MP4" ]; then
    # The picture and the sound must be as long as each other, with a sped-up clip in between.
    ffprobe -v error -show_entries stream=codec_type,width,height,duration:format=duration -of compact "$MP4" | sed 's/^/EXPORT /'
    ffmpeg -loglevel error -y -i "$MP4" -vf "fps=1,scale=270:-2,tile=10x5" -frames:v 1 "$OUT/e25_export_frames.png" && echo "shot e25_export_frames"
  else echo "EXPORT no file found"; fi
  timeout 20 adb logcat -d -v brief '*:E' | grep -iE "edio|reelcap|AndroidRuntime" | tail -40 | sed 's/^/ERRLOG /' || true
fi
if [ "$ONLY" = front ]; then
  pic() { launch --es debug_picture "'$1'"; }
  made() { for _ in $(seq 1 150); do timeout 20 adb logcat -d -s EdioCutout:* EdioBackdrop:* | grep -q "EdioBackdrop" && break; sleep 2; done; timeout 20 adb logcat -d -s EdioCutout:* EdioBackdrop:* | grep "Edio" | tail -2 | cut -c1-200 | sed 's/^/FRONT made: /'; }
  player_log() {
    timeout 20 adb logcat -d -v time -s EdioPlayer:* EdioBackdrop:* | grep Edio | tail -14 | cut -c1-200 | sed "s/^/FRONT $1: /" || true
    timeout 20 adb logcat -d -v time '*:W' | grep -iE "audiotrack|audio_hw|MediaCodec|ExoPlayer|CCodec" | tail -8 | cut -c1-220 | sed "s/^/FRONT $1 phone: /" || true
  }
  # Plays from $2 for a while: four pictures, how many frames the screen drew, and what the player said.
  play_from() {
    launch --ei debug_seek "$2"; sleep 1.5; clear_log; frames_start; tap_text "Play"
    for k in 1 2 3 4; do shot "$1_$k" 0.5; done; sleep 2; frames "$1"; tap_text "Pause"; sleep 1.2; player_log "$1"
  }
  launch --es debug_clear 1; play_from f1_no_scene 300
  # The short scene is cut out. The longer ones each start a cut-out of their own that the next one stops halfway;
  # back at the short one there is nothing left to do, and Play comes right after.
  clear_log; launch --es debug_add_graphic SCENE:7@1900; sleep 1; pic front; made; shot f2_there 2; play_from f3_scene 300
  for n in 1 2 3 4 5; do
    for k in 3 5 6; do launch --es debug_add_graphic SCENE:$k@1900; sleep 0.8; pic front; sleep 3.5; done
    launch --es debug_add_graphic SCENE:7@1900; sleep 0.8; pic front; sleep 3; play_from "f4_after_stops_$n" 300
  done
  # Playing while one is being cut out.
  launch --es debug_add_graphic SCENE:3@1900; sleep 0.8; pic front; sleep 4; play_from f5_while_cutting 300
  timeout 20 adb logcat -d -v brief '*:E' | grep -iE "edio|reelcap|AndroidRuntime" | tail -30 | sed 's/^/ERRLOG /' || true
fi
if [ "$ONLY" = parts ]; then
  tool() { launch --es debug_panel "$1"; }
  closetool() { launch --es debug_panel none; sleep 1; launch --es debug_clear 1; sleep 0.6; }
  pic() { launch --es debug_picture "'$1'"; }
  at() { launch --ei debug_seek $1; shot "$2" 2.2; }
  # Until what was asked for is made, or it failed.
  made() {
    local t0; t0=$(date +%s)
    for _ in $(seq 1 120); do timeout 20 adb logcat -d -s EdioBackdrop:* | grep -q "EdioBackdrop" && break; sleep 2; done
    echo "BACKDROP $1 after $(($(date +%s) - t0))s: $(timeout 20 adb logcat -d -s EdioBackdrop:* EdioCutout:* | grep "EdioBackdrop\|EdioCutout" | tail -4 | cut -c1-240 | tr '\n' ' ')"
  }
  parts() { sleep 1.2; project_json | python3 -c '
import sys, json
p = json.load(sys.stdin)
print("PARTS", sys.argv[1], "| all", (p.get("backdrop") or {}).get("kind", "original") if p.get("backdrop") is not None else "original", "| parts", [(x["startMs"], x["endMs"], (x.get("backdrop") or {}).get("kind", "STUDIO") if x.get("backdrop") is not None else "original") for x in p.get("backdropParts", [])],
  "| scenes", [(g["atMs"], g["durationMs"], g.get("design", 0), "front" if g.get("front") else "") for g in p["graphics"] if g["type"] == "SCENE"])' "$1" || true; adb shell "run-as $PKG sh -c 'ls -l files/projects/*/'" 2>/dev/null | tr -d '\r' | grep "cutout\|backdrop" | awk '{print "PARTS   file", $5, $NF}'; }
  launch --es debug_clear 1; at 3000 p00_before
  # By hand: only a part, chosen in the tool, then a second one.
  tool Background; sleep 2; tap_text "Just a part"; shot p01_part 2; clear_log; tap_text "Removed"; shot p01b_making 2; made "a part removed"; shot p01c_part_made 2; closetool; parts "a part removed"
  at 2800 p02a_before; at 3300 p02b_inside; at 6600 p02c_inside; at 7300 p02d_after; at 9200 p02e_after
  launch --ei debug_seek 2000; sleep 1.5; frames_start; tap_text "Play"; sleep 7; frames "into the part and out again"; tap_text "Pause"; sleep 1
  clear_log; pic blur@9000-12000; made "a second part"; parts "two parts"; at 10000 p03_blurred
  tool Background; shot p03b_two_parts 2.5; adb shell input swipe $((W / 2)) $((H * 90 / 100)) $((W / 2)) $((H * 68 / 100)) 300; shot p03c_list 1.5
  launch --ez debug_dark true; shot p03d_dark 2; launch --ez debug_dark false; closetool
  # The speaker in front of every kind of scene. The cut-out is made once.
  launch --es debug_add_graphic SCENE:0@1900; sleep 1.5; clear_log; pic front; shot p04_cutting 1; made "the first scene"; shot p04b_front 3; parts "a scene with the speaker in front"
  for t in 150 350 2700; do launch --es debug_add_graphic SCENE:0@$t; sleep 0.8; pic front; shot p05_words_$t 3; done
  for k in 1 2 3 4 5 6 7; do launch --es debug_add_graphic SCENE:$k@1900; sleep 0.8; pic front; shot p06_kind_$k 3; done
  launch --ei debug_seek 300; sleep 1.5; frames_start; tap_text "Play"; for k in 1 2 3 4; do shot p07_playing_$k 0.4; done; sleep 1; frames "playing a scene with the speaker in front"; tap_text "Pause"; sleep 1
  # The switch in the tool.
  tool Scenes; shot p08_scenes 3; reach "Coffee"; sleep 1.5; adb shell input swipe $((W / 2)) $((H * 90 / 100)) $((W / 2)) $((H * 70 / 100)) 300; sleep 1
  shot p08b_switch 1; tap_text "You in front" tail; shot p08c_off 2; parts "switched off"; tap_text "You in front" tail; shot p08d_on 2; parts "switched on"; closetool
  # Through the chat, in the words people use.
  pic original; sleep 1
  ask() { launch --es debug_chat "'$1'"; for _ in $(seq 1 16); do sleep 4; adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; adb shell cat /data/local/tmp/ui.xml 2>/dev/null | grep -q "Thinking\|Reading\|Working\|Drawing" || break; done; }
  clear_log; ask "Remove my background from 9 to 12 seconds"; shot p10_chat_part 1; parts "chat, seconds"
  ask "Blur the background only when I say add bold captions"; shot p11_chat_words 1; parts "chat, words"
  ask "Make a screen with the three tips and put me on it like a green screen"; shot p12_chat_front 1; parts "chat, green screen"
  made "chat"; for _ in $(seq 1 40); do timeout 20 adb logcat -d -s EdioCutout:* | grep -q EdioCutout && break; sleep 3; done; back
  AT=$(project_json | python3 -c 'import sys, json; g = [x for x in json.load(sys.stdin)["graphics"] if x.get("front")]; print(g[-1]["atMs"] if g else 0)' || echo 0)
  launch --ei debug_seek $((AT + 1500)); shot p12b_editor 4
  ask "Draw a scene of a phone with hearts flying out when I say go viral, and put me in front of it"; shot p13_chat_drawn 1; parts "chat, drawn"; back; shot p13b_editor 3
  sleep 5; made "all of it"
  launch --es debug_open export; sleep 5; tap_text "Export video" || tap $((W / 2)) $((H - NAV - $(dp 40)))
  for _ in $(seq 1 80); do project_json | grep -q '"status":"EXPORTED"' && { echo "export done"; break; }; sleep 4; done
  shot p14_export 2; mkdir -p export; adb pull /sdcard/Movies/Edio/ export/ >/dev/null 2>&1 || true
  MP4=$(find export -name '*.mp4' | head -1)
  if [ -n "$MP4" ]; then
    ffprobe -v error -show_entries stream=codec_type,width,height,r_frame_rate,duration:format=duration -of compact "$MP4" | sed 's/^/EXPORT /'
    ffmpeg -loglevel error -y -i "$MP4" -vf "fps=2,scale=270:-2,tile=10x5" -frames:v 1 "$OUT/p15_export_frames.png" && echo "shot p15_export_frames"
  else echo "EXPORT no file found"; fi
  timeout 20 adb logcat -d -v brief '*:E' | grep -iE "edio|reelcap|AndroidRuntime" | tail -30 | sed 's/^/ERRLOG /' || true
fi
if [ "$ONLY" = pictures ]; then
  for f in logo.png photo.jpg red.jpg; do adb push $f /data/local/tmp/$f >/dev/null; adb shell chmod 644 /data/local/tmp/$f; adb shell "run-as $PKG cp /data/local/tmp/$f files/inbox/$f"; done
  IN="file:///data/user/0/$PKG/files/inbox"
  tool() { launch --es debug_panel "$1"; }
  closetool() { launch --es debug_panel none; sleep 1; launch --es debug_clear 1; sleep 0.6; }
  pic() { launch --es debug_picture "'$1'"; }
  # Until the new background is in the video, or it failed.
  backdrop() {
    local t0; t0=$(date +%s)
    for _ in $(seq 1 120); do timeout 20 adb logcat -d -s EdioBackdrop:* | grep -q "EdioBackdrop" && break; sleep 2; done
    echo "BACKDROP $1 after $(($(date +%s) - t0))s: $(timeout 20 adb logcat -d -s EdioBackdrop:* | grep EdioBackdrop | tail -3 | cut -c1-260)"
  }
  layers() { sleep 1.2; project_json | python3 -c '
import sys, json
p = json.load(sys.stdin)
print("PICTURES", sys.argv[1], "| background", p.get("backdrop"), "| given", [(x["width"], x["height"], x.get("seeThrough", False)) for x in p.get("pictures", [])],
  "| on it", [(g.get("design", 0), g["atMs"], g["durationMs"], g.get("always", False), round(g.get("x", -1), 2), round(g.get("y", -1), 2), g.get("scale", 1)) for g in p["graphics"] if g["type"] == "IMAGE"])' "$1" || true; }
  launch --es debug_clear 1; launch --ei debug_seek 1200; sleep 2; shot i00_before 1
  # The background, by hand: removed (with the one-time setup), a colour, blurred, a picture, and back.
  tool Background; shot i01_background 3; clear_log; tap_text "Removed"; shot i01b_setting_up 2.5; backdrop removed; shot i01c_removed_panel 2; closetool; shot i02_removed 2; layers removed
  clear_log; pic red; sleep 1.5; shot i03_pill 0; backdrop red; shot i03b_red 3
  clear_log; pic blur; backdrop blur; shot i04_blurred 3
  clear_log; pic "back $IN/photo.jpg"; backdrop picture; shot i05_picture 3; layers "picture behind"
  launch --ei debug_seek 6200; shot i05b_picture_later 2.5
  frames_start; tap_text "Play"; sleep 5; frames "playing with a new background"; shot i05c_playing 0; tap_text "Pause"; sleep 1
  tool Background; shot i05d_panel 2.5; tap_text "Original"; shot i05e_original 2; layers original; tap_text "Undo"; shot i05f_undone 2; layers "undone"; closetool
  clear_log; pic original; sleep 2
  # A logo and a photo, by hand.
  tool Pictures; shot i06_pictures 2.5; closetool
  pic "add $IN/logo.png"; shot i07_logo 3; tool Pictures; shot i07b_logo_panel 2.5; tap_text "Top left"; shot i07c_top_left 1.5; layers logo; closetool
  launch --ei debug_seek 4000; sleep 1.5; pic "add $IN/photo.jpg"; shot i08_photo 3; tool Pictures; shot i08b_photo_panel 2.5
  tap_text "Circle"; shot i08c_circle 1.5; tap_text "Full frame"; shot i08d_full 1.5; tap_text "Rounded"; sleep 1; tap_text "Whole video"; shot i08e_whole 1.5; tap_text "Whole video"; layers photo; closetool
  # Drag the photo itself with a finger.
  launch --ei debug_seek 5000; sleep 1.5; adb shell input swipe $((W / 2)) $((H * 28 / 100)) $((W * 60 / 100)) $((H * 22 / 100)) 500; shot i09_dragged 1.5; layers dragged; launch --es debug_clear 1; shot i09b_timeline 1
  tool Pictures; shot i09c_all 2.5; launch --ez debug_dark true; shot i09d_dark 2; tool Background; shot i09e_dark_background 2.5; launch --ez debug_dark false; closetool
  # Through the chat: it asks for the picture, gets it, and does the rest by itself.
  ask() { launch --es debug_chat "'$1'"; for _ in $(seq 1 14); do sleep 4; adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; adb shell cat /data/local/tmp/ui.xml 2>/dev/null | grep -q "Thinking\|Reading\|Working" || break; done; }
  ask "Remove my background"; shot i10_chat_remove 1; layers "chat remove"; clear_log
  ask "Now make the background a red image"; shot i11_chat_asks 1; layers "chat asks"
  clear_log; pic "give $IN/red.jpg"; shot i12_chat_given 2.5; backdrop "chat picture"; shot i12b_chat_done 2; back; launch --ei debug_seek 1200; shot i12c_editor 3; layers "chat gave"
  launch --es debug_panel Chat; sleep 2; pic "attach $IN/logo.png"; shot i13_attached 3; ask "Keep my logo in the bottom left for the whole video, small"; shot i13b_chat_logo 1; back; shot i13c_editor 2; layers "chat logo"
  launch --es debug_panel Chat; sleep 2; pic "attach $IN/photo.jpg"; sleep 2; ask "Show this when I say add bold captions"; shot i14_chat_photo 1; back; sleep 1; layers "chat photo"
  AT=$(project_json | python3 -c 'import sys, json; g = [x for x in json.load(sys.stdin)["graphics"] if x["type"] == "IMAGE" and not x.get("always")]; print(g[-1]["atMs"] if g else 0)' || echo 0)
  launch --ei debug_seek $((AT + 900)); shot i14b_editor 3
  launch --ez debug_dark true; launch --es debug_panel Chat; shot i15_dark_chat 3; back; launch --ez debug_dark false; sleep 1
  launch --es debug_open export; sleep 5; tap_text "Export video" || tap $((W / 2)) $((H - NAV - $(dp 40)))
  for _ in $(seq 1 80); do project_json | grep -q '"status":"EXPORTED"' && { echo "export done"; break; }; sleep 4; done
  shot i16_export 2; mkdir -p export; adb pull /sdcard/Movies/Edio/ export/ >/dev/null 2>&1 || true
  MP4=$(find export -name '*.mp4' | head -1)
  if [ -n "$MP4" ]; then
    ffprobe -v error -show_entries stream=codec_type,width,height,r_frame_rate,duration:format=duration -of compact "$MP4" | sed 's/^/EXPORT /'
    ffmpeg -loglevel error -y -i "$MP4" -vf "fps=1/2,scale=360:-2,tile=6x2" -frames:v 1 "$OUT/i17_export_frames.png" && echo "shot i17_export_frames"
  else echo "EXPORT no file found"; fi
  timeout 20 adb logcat -d -v brief '*:E' | grep -iE "edio|reelcap|AndroidRuntime" | tail -30 | sed 's/^/ERRLOG /' || true
fi
# ONLY=long: a 2 minute 1080p video in the editor, first playing the video itself, then its light copy, then an export.
if [ "$ONLY" = long ]; then
  play_log() { timeout 20 adb logcat -d -v time -s EdioPlayer:* | grep EdioPlayer | cut -c1-200 | sed "s/^/LONG $1: /"; }
  # Plays 40 seconds, then drags the timeline about: the log says how long the picture stood still and where it got to.
  play_test() {
    launch --es debug_tab projects; sleep 2; launch --es debug_open editor; sleep 9; launch --ez debug_close_ideas true; sleep 1; back; sleep 2
    launch --es debug_open editor; sleep 8; shot "$1_open" 0; clear_log
    frames_start; tap_text "Play"; shot "$1_play_a" 8; shot "$1_play_b" 14; shot "$1_play_c" 14; frames "$1 playing"
    tap_text "Pause"; sleep 1
    frames_start; for _ in 1 2 3 4 5 6; do adb shell input swipe $((W * 80 / 100)) $((H * 66 / 100)) $((W * 20 / 100)) $((H * 66 / 100)) 700; done; frames "$1 scrubbing"
    shot "$1_scrubbed" 2; play_log "$1"
    timeout 20 adb shell dumpsys meminfo $PKG 2>/dev/null | grep -E "Java Heap|Native Heap|TOTAL PSS" | sed "s/^ */LONG $1 memory: /"
  }
  launch --ez debug_onboarding_done true --ez debug_unlock true --ez debug_smooth false --es debug_model tiny --es debug_consent allow; sleep 4
  adb push long.mp4 /data/local/tmp/test.mp4 >/dev/null; adb shell chmod 644 /data/local/tmp/test.mp4
  adb shell "run-as $PKG sh -c 'mkdir -p files/inbox && cp /data/local/tmp/test.mp4 files/inbox/'"; T0=$(date +%s)
  launch -a android.intent.action.SEND -t video/mp4 --eu android.intent.extra.STREAM "file:///data/user/0/$PKG/files/inbox/test.mp4"
  for _ in $(seq 1 100); do
    project_json | grep -q '"stage":"READY"' && { echo "LONG captioned after $(($(date +%s) - T0))s"; break; }
    project_json | grep -q '"stage":"FAILED"' && { echo "processing failed, trying again"; tap_text "Try again" || tap_text "Retry"; }
    sleep 5
  done
  pauses | cut -c1-300
  play_test long1_video
  # Now with the copy: it is made in the background once the editor is open.
  launch --ez debug_smooth true; launch --es debug_tab projects; sleep 2; clear_log; launch --es debug_open editor; T0=$(date +%s)
  for _ in $(seq 1 120); do timeout 20 adb logcat -d -s EdioPlayer:* | grep -qE "copy of|No preview copy" && break; sleep 5; done
  echo "LONG copy after $(($(date +%s) - T0))s"; play_log copy; sleep 2
  play_test long2_copy
  # The export takes the video itself, in full quality.
  clear_log; launch --es debug_tab projects; sleep 1; launch --es debug_open export; sleep 5; tap_text "Export video"; T0=$(date +%s); shot long3_export 20
  for _ in $(seq 1 150); do project_json | grep -q '"status":"EXPORTED"' && { echo "LONG exported after $(($(date +%s) - T0))s"; break; }; sleep 5; done
  shot long3_export_done 3
  mkdir -p export; adb pull /sdcard/Movies/Edio/ export/ >/dev/null 2>&1 || true
  MP4=$(find export -name '*.mp4' | head -1)
  if [ -n "$MP4" ]; then ffprobe -v error -show_entries stream=codec_type,width,height,duration:format=duration,bit_rate -of compact "$MP4" | sed 's/^/EXPORT /'; else echo "EXPORT no file found"; fi
  timeout 20 adb logcat -d -v brief '*:E' | grep -iE "edio|reelcap|AndroidRuntime" | tail -30 | sed 's/^/ERRLOG /' || true
fi
# What the app waits for when an import doesn't move: every thread that is in our code or in the phone's media code.
stuck_report() {
  local PID; PID=$(adb shell pidof $PKG | tr -d '\r' | cut -d' ' -f1); echo "STUCK $1: app is process ${PID:-gone}"
  [ -n "$PID" ] && timeout 40 adb shell "su 0 debuggerd -j $PID" 2>/dev/null | awk '/^"/{name=$0; n=0} /^ +at (com\.reelcap|android\.media|androidx\.media3)/{if(n==0) print name; if(n<9) print; n++}' | head -80 | cut -c1-170 | sed "s/^/STUCK $1 | /"
  timeout 20 adb logcat -d -t 1500 | grep -E " ${PID:-none} |WM-|C2|Codec|Extractor|Retriever|lowmemory|ANR" | grep -vE "EdioVideo: (const|//)|Choreographer|gralloc|EGL_emu|WorkProgressUpdater" | tail -40 | cut -c1-230 | sed "s/^/STUCK $1 log /"
}
# ONLY=odd5: the same videos picked again and again, looking for an import that gets stuck.
if [ "$ONLY" = odd5 ]; then
  cp test.mp4 odd/normal.mp4
  for F in odd/*.mp4; do adb push "$F" /data/local/tmp/ >/dev/null; done; adb shell "chmod 644 /data/local/tmp/*.mp4"
  for I in $(seq 1 24); do
    case $((I % 3)) in 1) N=hdrok;; 2) N=sized;; *) N=normal;; esac
    adb shell am force-stop $PKG; adb shell "run-as $PKG sh -c 'rm -rf files/projects/* files/inbox cache/preview; mkdir -p files/inbox; cp /data/local/tmp/$N.mp4 files/inbox/$N.mp4'"
    clear_log; launch --ez debug_onboarding_done true --ez debug_unlock true --es debug_model tiny --es debug_consent allow; sleep 4; T0=$(date +%s)
    launch -a android.intent.action.SEND -t video/mp4 --eu android.intent.extra.STREAM "file:///data/user/0/$PKG/files/inbox/$N.mp4"
    for _ in $(seq 1 40); do project_json </dev/null | grep -qE '"stage":"(READY|FAILED)"' && break; sleep 3; done
    S=$(project_json </dev/null | grep -oE '"stage":"[^"]*"'); echo "AGAIN $I $N $S after $(($(date +%s) - T0))s"
    case "$S" in *READY*|*FAILED*) ;; *) shot odd_stuck_$I 1; stuck_report "$I $N"; sleep 45; echo "AGAIN $I $N 45 s later: $(project_json </dev/null | grep -oE '"stage":"[^"]*"')";; esac
    # Every other time the app is closed while the light copy is being made.
    [ $((I % 2)) = 0 ] && { launch --es debug_open editor; sleep 7; }
  done
fi
# ONLY=odd1, odd2, odd3, odd4: videos saved in awkward ways (see make_test_video.sh), each one captioned, played and exported.
if [[ "$ONLY" == odd[1-4] ]]; then
  for F in odd/*; do
    N=$(basename "$F"); N=${N%.*}; E=${F##*.}
    adb shell am force-stop $PKG; adb shell "run-as $PKG sh -c 'rm -rf files/projects/* files/inbox cache/preview cache/export; mkdir -p files/inbox'"
    adb shell "rm -rf /sdcard/Movies/Edio"; clear_log
    launch --ez debug_onboarding_done true --ez debug_unlock true --es debug_model tiny --es debug_consent allow; sleep 5
    adb push "$F" /data/local/tmp/odd.$E >/dev/null; adb shell chmod 644 /data/local/tmp/odd.$E
    adb shell "run-as $PKG sh -c 'cp /data/local/tmp/odd.$E files/inbox/$N.$E'"; T0=$(date +%s)
    launch -a android.intent.action.SEND -t video/mp4 --eu android.intent.extra.STREAM "file:///data/user/0/$PKG/files/inbox/$N.$E"
    for _ in $(seq 1 60); do project_json </dev/null | grep -qE '"stage":"(READY|FAILED)"' && break; sleep 3; done
    echo "ODD $N: $(project_json </dev/null | grep -oE '"(stage|errorMessage)":"[^"]*"' | tr '\n' ' ') after $(($(date +%s) - T0))s"
    timeout 20 adb logcat -d -s EdioVideo:* | grep -E "EdioVideo: .*(Opening|play|Not |but: |together)" | cut -c1-300 | head -16 | sed "s/^/ODDLOG $N import: /"
    echo "ODD $N import: the phone didn't answer $(timeout 20 adb logcat -d -s EdioVideo:* | grep -c "didn't answer") times"
    shot odd_${N}_a_made 2
    project_json </dev/null | grep -qE '"stage":"(READY|FAILED)"' || stuck_report "$N"
    if project_json </dev/null | grep -q '"stage":"READY"'; then
      launch --es debug_open editor; sleep 9; launch --ez debug_close_ideas true; sleep 1; back; sleep 1; launch --es debug_open editor; sleep 6
      tap_text "Play"; shot odd_${N}_b_plays 5; sleep 3
      echo "ODD $N preview: $(timeout 20 adb logcat -d -s EdioPlayer:* | grep -c 'Preview stopped') errors, played $(timeout 20 adb logcat -d -s EdioPlayer:* | grep -c 'EdioPlayer: plays') times"
      # Without the light copy too: that is what there is while the copy is being made, or when it can't be.
      launch --es debug_tab projects; sleep 1; launch --ez debug_smooth false; sleep 1; timeout 20 adb logcat -d -s EdioPlayer:* EdioVideo:* | grep -E "Edio(Player|Video)" | grep -E "EdioVideo: .*(Opening|play|Not |but: )|Preview stopped|preview copy|copy of|xception:" | grep -vE "\sat " | cut -c1-260 | head -30 | sed "s/^/ODDLOG $N copy: /"; clear_log
      launch --es debug_open editor; sleep 7; tap_text "Play"; shot odd_${N}_c_video_itself 5; sleep 3
      echo "ODD $N the video itself: $(timeout 20 adb logcat -d -s EdioPlayer:* | grep -c 'Preview stopped') errors, played $(timeout 20 adb logcat -d -s EdioPlayer:* | grep -c 'EdioPlayer: plays') times"
      timeout 20 adb logcat -d -s EdioPlayer:* | grep -E "EdioPlayer.*(Preview stopped|Caused by|Exception)" | cut -c1-260 | head -14 | sed "s/^/ODDLOG $N itself: /"
      launch --ez debug_smooth true; launch --es debug_tab projects; sleep 1; clear_log; launch --es debug_open export; sleep 5; tap_text "Export video"; T0=$(date +%s)
      for _ in $(seq 1 60); do
        project_json </dev/null | grep -q '"status":"EXPORTED"' && { echo "ODD $N exported after $(($(date +%s) - T0))s"; break; }
        timeout 20 adb logcat -d -s ReelCapExport:* | grep -q "Export failed" && { echo "ODD $N EXPORT FAILED after $(($(date +%s) - T0))s"; break; }
        sleep 4
      done
      shot odd_${N}_d_export 2
      echo "ODD $N export: the phone didn't answer $(timeout 20 adb logcat -d -s EdioVideo:* | grep -c "didn't answer") times, stuck pictures $(timeout 20 adb logcat -d | grep -c "consecutive failures")"
      timeout 20 adb logcat -d -s ReelCapExport:* EdioVideo:* | grep -E "ReelCapExport|EdioVideo" | grep -E "xception:|Export failed|ERROR_CODE|Drawing|now Opening|EdioVideo: .*(Opening|play|Not |but: )" | grep -vE "\sat " | cut -c1-260 | head -24 | sed "s/^/ODDLOG $N export: /"
      rm -rf export; mkdir -p export; adb pull /sdcard/Movies/Edio/ export/ >/dev/null 2>&1 || true
      MP4=$(find export -name '*.mp4' | head -1)
      if [ -n "$MP4" ]; then
        echo "ODD $N file: $(ffprobe -v error -show_entries stream=codec_name,pix_fmt,width,height,color_transfer,duration -of csv=p=0 "$MP4" | tr '\n' ' ')"
        ffmpeg -loglevel error -y -ss 4 -i "$MP4" -frames:v 1 "$OUT/odd_${N}_e_frame.png" || true
      else echo "ODD $N no file"; fi
    fi
  done
fi
# ONLY=odd4 goes on: a project from before videos were checked, with one inside that doesn't play. Opening it has to fix it,
# and so has exporting it straight away.
if [ "$ONLY" = odd4 ] && project_json </dev/null | grep -q '"stage":"READY"'; then
  adb push odd/sized.mp4 /data/local/tmp/odd.mp4 >/dev/null; adb shell chmod 644 /data/local/tmp/odd.mp4
  spoil() {
    adb shell am force-stop $PKG; sleep 1; adb shell "rm -rf /sdcard/Movies/Edio"
    adb shell "run-as $PKG sh -c 'rm -rf cache/preview; for d in files/projects/*/; do cp /data/local/tmp/odd.mp4 \$d/source.mp4; done; sed -i s/EXPORTED/DRAFT/ files/projects/*/project.json'"
    clear_log; launch --ez debug_onboarding_done true --ez debug_unlock true --es debug_model tiny --es debug_consent allow; sleep 5
  }
  heal_log() { timeout 20 adb logcat -d -s EdioPlayer:* EdioVideo:* ReelCapExport:* | grep -E "EdioVideo: .*(Opening|play|Not |but: )|Preview stopped|EdioPlayer: plays|copy of|Export failed" | grep -vE "\sat " | cut -c1-260 | tail -24 | sed "s/^/ODDLOG heal $1: /"; }
  # Without the light copy, as in the older builds: it would hide the trouble before anyone presses play.
  spoil; launch --ez debug_smooth false; sleep 1; launch --es debug_open editor; sleep 6; tap_text "Play"; T0=$(date +%s); shot odd_heal_a_opening 1
  for _ in $(seq 1 40); do timeout 20 adb logcat -d -s EdioVideo:* | grep -q "it plays now" && { echo "ODD heal: fixed in the editor after $(($(date +%s) - T0))s"; break; }; sleep 3; done
  shot odd_heal_b_fixed 1; sleep 4; tap_text "Play"; shot odd_heal_c_plays 5; heal_log editor
  spoil; launch --ez debug_smooth true; launch --es debug_open export; sleep 5; tap_text "Export video"; T0=$(date +%s); shot odd_heal_d_exporting 6
  for _ in $(seq 1 60); do
    project_json </dev/null | grep -q '"status":"EXPORTED"' && { echo "ODD heal: exported after $(($(date +%s) - T0))s"; break; }
    timeout 20 adb logcat -d -s ReelCapExport:* | grep -q "Export failed" && { echo "ODD heal: EXPORT FAILED"; break; }
    sleep 4
  done
  shot odd_heal_e_exported 2; heal_log export
  # From the editor to the export and back, twice: its player lets go of the phone's decoders meanwhile, and has to come back.
  clear_log; launch --es debug_tab projects; sleep 2; launch --es debug_open editor; sleep 8; tap_text "Play"; sleep 3
  for I in 1 2; do
    tap_text "Export"; shot odd_heal_f_export_$I 3; back; shot odd_heal_g_back_$I 3; tap_text "Play"; shot odd_heal_h_plays_$I 4
  done
  adb shell input keyevent KEYCODE_HOME; sleep 3; launch; shot odd_heal_i_after_home 3; tap_text "Play"; shot odd_heal_j_plays 4
  echo "ODD heal back and forth: $(timeout 20 adb logcat -d -s EdioPlayer:* | grep -c 'Preview stopped') errors, played $(timeout 20 adb logcat -d -s EdioPlayer:* | grep -c 'EdioPlayer: plays') times"
fi
# ONLY=home: the tabs, on the free plan and with everything on, then the usage page.
if [ "$ONLY" = home ]; then
  month=$(adb shell date +%Y-%m | tr -d '\r')
  launch --ez debug_onboarding_done true --es debug_model tiny --es debug_consent allow; sleep 5; back; sleep 1
  launch --es debug_tab home; shot h01_free_empty 10
  tap_text "Activity" && { shot h01b_activity 2; back; sleep 1; }
  launch --es debug_tab projects; shot h02_projects_empty 2
  launch --es debug_tab settings; shot h03_settings_free 3; tap_text "Usage"; shot h04_usage_free 2.5; back; sleep 1
  launch --es debug_tab home; sleep 2; adb push talk.mp4 /data/local/tmp/test.mp4 >/dev/null; adb shell chmod 644 /data/local/tmp/test.mp4
  adb shell "run-as $PKG sh -c 'mkdir -p files/inbox && cp /data/local/tmp/test.mp4 files/inbox/'"
  launch -a android.intent.action.SEND -t video/mp4 --eu android.intent.extra.STREAM "file:///data/user/0/$PKG/files/inbox/test.mp4"
  sleep 8; back; shot h05_home_working 3
  for _ in $(seq 1 50); do project_json | grep -q '"stage":"READY"' && { echo "processing ready"; break; }; sleep 5; done
  shot h06_home_one 2; scroll_down 25; shot h07_home_scrolled 2.5
  ID=$(adb shell "run-as $PKG ls files/projects" | tr -d '\r' | head -1); echo "PROJECT $ID"
  adb shell am force-stop $PKG; sleep 1
  adb shell "run-as $PKG sh -c 'echo \"{\\\"month\\\":\\\"$month\\\",\\\"videos\\\":{\\\"$ID\\\":7,\\\"gone\\\":3},\\\"drawn\\\":{\\\"$ID\\\":20,\\\"gone\\\":5}}\" > files/ai-usage.json'"
  echo "USAGE $(adb shell "run-as $PKG cat files/ai-usage.json")"
  launch --ez debug_onboarding_done true --ez debug_unlock true --es debug_model tiny; sleep 6
  launch --ez debug_unlock true --es debug_tab home; shot h08_home_pro 3
  launch --es debug_tab settings; shot h09_settings_pro 3; tap_text "Usage"; shot h10_usage_pro 2.5; scroll_down 40; shot h10b_usage_end 1.5; back; sleep 1
  launch --es debug_tab projects; shot h11_projects 2; launch --es debug_tab templates; shot h12_templates 3
  launch --ez debug_create_menu true; shot h13_create_menu 1.5; back; sleep 1
  adb shell "run-as $PKG sh -c 'cd files/projects && for n in 2 3; do cp -r $ID copy-\$n; sed -i s/$ID/copy-\$n/ copy-\$n/project.json; done'"
  adb shell am force-stop $PKG; sleep 1; launch --ez debug_unlock true --es debug_tab home; shot h14_home_three 10; scroll_down 15; sleep 1; scroll_down 15; shot h14b_home_end 2
  launch --ez debug_dark true --es debug_tab home; shot h15_dark_home 3; launch --es debug_tab settings; shot h16_dark_settings 2; tap_text "Usage"; shot h17_dark_usage 2.5; back; sleep 1
  launch --ez debug_dark false --es debug_tab home; sleep 2
  frames_start; for t in templates projects settings home; do launch --es debug_tab $t; sleep 1; done; frames "changing tabs"
  # Leave the app the way a person does, come back on the export screen, and export for real.
  launch --es debug_tab home; sleep 2; back; back; sleep 2; shot h18_left 0
  clear_log; T0=$(date +%s); launch --es debug_open export
  for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
    adb exec-out screencap -p > "$OUT/h19_open_$i.png"; echo "shot h19_open_$i"
    if tap_text "Export video"; then echo "EXPORTBTN pressed after $(($(date +%s) - T0))s"; break; fi
  done
  shot h20_exporting 4
  for _ in $(seq 1 50); do project_json | grep -q '"status":"EXPORTED"' && { echo "export done after $(($(date +%s) - T0))s"; break; }; sleep 4; done
  shot h21_export_done 2
  mkdir -p export; adb pull /sdcard/Movies/Edio/ export/ >/dev/null 2>&1 || true
  MP4=$(find export -name '*.mp4' | head -1)
  if [ -n "$MP4" ]; then ffprobe -v error -show_entries stream=codec_type,width,height:format=duration -of compact "$MP4" | sed 's/^/EXPORT /'; else echo "EXPORT no file found"; fi
  timeout 20 adb logcat -d -v brief '*:W' | grep -iE "edio|reelcap|Displayed|Choreographer" | tail -40 | sed 's/^/EXLOG /' || true
fi
if [ -z "$ONLY" ]; then
# ---------------------------------------------------------------- onboarding
launch; shot 01_onboarding_welcome 12
launch --ei debug_step 0; shot 01b_onboarding_welcome2 4.6
shot 01c_onboarding_welcome3 1.5
launch --ei debug_step 1; shot 02_onboarding_make 2
launch --ei debug_step 2; shot 03_onboarding_captions 2
shot 03a_onboarding_captions2 5
frames_start; sleep 3; frames "onboarding captions"
launch --ei debug_step 3; shot 03b_onboarding_language 2
tap_text "Another language"; shot 03b2_onboarding_languages 1.5
launch --ei debug_step 4; shot 03h_onboarding_chat 3.2
shot 03i_onboarding_chat2 2.5
frames_start; sleep 3; frames "onboarding chat"
launch --ei debug_step 5; shot 03c_onboarding_cuts 2.6
launch --ei debug_step 6; shot 03j_onboarding_platforms 2
launch --ei debug_step 7; shot 03d_onboarding_titles 3; tap_text "Pop-ups"; shot 03d2_onboarding_popups 2.4; tap_text "Big titles"; sleep 1
launch --ei debug_step 8; shot 03e_onboarding_broll 2.2
launch --ei debug_step 9; shot 03k_onboarding_time 2
launch --ei debug_step 10; shot 03g_onboarding_editor 3
launch --ei debug_step 11; shot 03l_onboarding_goal 2
launch --ei debug_step 12; shot 03f_onboarding_building 1.6
sleep 3; shot 04_onboarding_result 2
# Onboarding in dark.
launch --ez debug_dark true --ei debug_step 1; shot 51_dark_onboarding_question 4
launch --ei debug_step 3; shot 52_dark_onboarding_language 2
launch --ei debug_step 12; shot 53_dark_onboarding_building 1.6
launch --ei debug_step 13; shot 54_dark_onboarding_result 3
launch --ez debug_dark false; sleep 1

# ---------------------------------------------------------------- paywall
launch --ez debug_onboarding_done true --es debug_model tiny --es debug_consent allow --es debug_paywall open; shot 05_paywall 12
adb shell input swipe 540 1500 540 700 500; shot 05d_paywall_details 2
adb shell input swipe 540 1500 540 500 500; shot 05e_paywall_compare 2
for _ in 1 2 3; do adb shell input swipe 540 600 540 1500 250; sleep 0.4; done
launch --ez debug_dark true --es debug_paywall open; shot 55_dark_paywall 3
launch --ez debug_dark false; sleep 1
launch --es debug_live_ui demo --es debug_paywall open; shot 05b_paywall_live_ui 3
launch --es debug_live_ui off --es debug_paywall limit; shot 05c_paywall_limit 3
launch --es debug_live_ui off; sleep 1

# ---------------------------------------------------------------- tabs
launch --ez debug_unlock true --es debug_consent reset; shot 06a_usage_consent 4
launch --es debug_consent allow; sleep 1
launch --ez debug_unlock true; shot 06_home_empty 6
launch --ez debug_create_menu true; shot 06b_create_menu 1.5
back; sleep 1
launch --es debug_tab templates; shot 07_templates 5
launch --es debug_live_ui demo; sleep 1; for _ in 1 2 3 4 5 6 7 8; do adb shell input swipe $((W / 2)) $((H * 80 / 100)) $((W / 2)) $((H * 25 / 100)) 300; sleep 0.5; done; shot 07b_templates_new 2
frames_start; adb shell input swipe $((W / 2)) $((H * 30 / 100)) $((W / 2)) $((H * 75 / 100)) 400; sleep 2; frames "templates scroll"
launch --es debug_live_ui off; sleep 1
launch --es debug_tab settings; shot 08_settings 3
tap_text "Usage"; shot 08t_usage 2.5; back; sleep 1
# Every choice in Settings: open it, change it, see the change.
tap_text "Editing style"; shot 08f0_settings_style 3; tap_text "Pop-ups"; shot 08f_settings_popups 2; tap_text "Big titles"; shot 08f2_settings_titles 2; tap_text "Editing style"; sleep 1.5
reach "Automatic edits"; sleep 1.5; shot 08k_settings_open 1
reach "Auto zoom"; sleep 1; tap_text "Auto zoom"; sleep 1; reach "Export quality"; sleep 1.5
reach "4K"; sleep 1; tap_text "1080p"; sleep 1; reach "24 fps"; sleep 1; tap_text "30 fps"; shot 08k2_settings_export 1
reach "Change"; shot 08g_settings_style 3; tap_text "Bold Pop" || back; sleep 1.5; shot 08g2_settings_style_set 1
tap_text "Change"; sleep 4; tap_text "Creator" || back; sleep 1.5
reach "Language"; shot 08h_settings_language 1.5; tap_text "Hindi" || back; sleep 1
reach "Caption letters"; shot 08i_settings_letters 1.5; tap_text "Original" || back; sleep 1
tap_text "Caption letters"; sleep 1.5; tap_text "A to Z" || back; sleep 1
tap_text "Language"; sleep 1.5; tap_text "Auto" || back; sleep 1
reach "Caption quality"; shot 08j_settings_quality 1.5; back; sleep 1
scroll_down 25; shot 08l_settings_theme 1.5
launch --ez debug_theme_setting true; sleep 1; tap_text "Dark"; shot 08m_settings_dark_picked 3; tap_text "Light"; sleep 1.5; launch --ez debug_dark false; sleep 1
scroll_down 20; shot 08n_settings_end 1.5
reach "Restore purchases"; shot 08o_settings_restore 5; back; sleep 1
# The reviewers' code: a wrong one, then the right one (a test code; the hash is the same one the unit test uses).
launch --es debug_review_hash 9cd837615707eed7d0a31b61d962021fb45034a2861df3d2ba16f4dd28b5ffa4; sleep 1
tap_text "Enter code"; sleep 1.5; adb shell input text "EDIO-NOPE-0000"; shot 08p_code_typed 1; tap_text "Unlock"; shot 08q_code_wrong 10; back; sleep 1
tap_text "Enter code"; sleep 1.5; adb shell input text "edio-test-2345"; sleep 1; tap_text "Unlock"; shot 08r_code_right 2; tap_text "Got it"; sleep 1
for _ in 1 2 3 4 5; do adb shell input swipe $((W / 2)) $((H * 30 / 100)) $((W / 2)) $((H * 85 / 100)) 250; sleep 0.4; done; shot 08s_code_plan 1.5
launch --es debug_review_hash off; sleep 1

# ---------------------------------------------------------------- over-the-air: announcement, update popup, settings row, forced update
launch --es debug_tab home --es debug_announce "New\\ caption\\ looks\\ are\\ here"; shot 08a_home_announcement 3
launch --es debug_update available; shot 08b_update_available 2.5
back; sleep 1
launch --es debug_tab settings; sleep 1.5
adb shell input swipe $((W / 2)) $((H * 80 / 100)) $((W / 2)) $((H * 30 / 100)) 300; shot 08c_settings_updates 1.5
launch --es debug_legal privacy; sleep 1.5; for _ in 1 2 3 4 5 6 7 8 9 10; do adb shell input swipe $((W / 2)) $((H * 85 / 100)) $((W / 2)) $((H * 15 / 100)) 200; sleep 0.4; done; shot 08f_privacy_end 1
back; sleep 1
launch --es debug_tab home --es debug_live_ui demo; shot 08e_home_live_ui 3
launch --es debug_live_ui off; sleep 1
launch --es debug_intro hold; shot 00_splash_intro 2.5
launch --es debug_intro off; sleep 1
launch --es debug_announce required; shot 08d_update_required 2.5
launch --es debug_announce off --es debug_update off --es debug_tab home; sleep 1.5

# ---------------------------------------------------------------- import + processing
if [ -f test.mp4 ]; then
  adb push test.mp4 /data/local/tmp/test.mp4 >/dev/null
  adb shell chmod 644 /data/local/tmp/test.mp4
  for f in broll.mp4 photo.jpg; do [ -f "$f" ] && adb push "$f" /data/local/tmp/"$f" >/dev/null && adb shell chmod 644 /data/local/tmp/"$f"; done
  adb shell "run-as $PKG sh -c 'mkdir -p files/inbox && cp /data/local/tmp/test.mp4 /data/local/tmp/broll.mp4 /data/local/tmp/photo.jpg files/inbox/'"
  adb shell am start -n "$ACT" -a android.intent.action.SEND -t video/mp4 \
    --eu android.intent.extra.STREAM "file:///data/user/0/$PKG/files/inbox/test.mp4" >/dev/null
  shot 09_new_project 5
  shot 10_processing 15
  for _ in $(seq 1 60); do
    j=$(project_json)
    if echo "$j" | grep -q '"stage":"READY"'; then echo "processing ready"; break; fi
    if echo "$j" | grep -q '"stage":"FAILED"'; then echo "processing FAILED"; echo "$j" | grep -o '"errorMessage":"[^"]*"'; break; fi
    sleep 5
  done
  pauses
  shot 11_new_project_done 2

  # ---------------------------------------------------------------- editor
  # First open: the edit brief opens by itself, over the simple editor.
  launch --ez debug_simple true; sleep 1
  launch --es debug_open editor; shot 12a_brief 6
  launch --ez debug_close_ideas true; shot 12_editor 2
  # Every tool from here on (the screenshots below tap tools by position).
  launch --ez debug_simple false; sleep 1.5
  frames_start; sleep 4; frames "editor paused"
  frames_start
  tap $((W / 2)) $((H * 30 / 100)); shot 13_editor_playing 2.2
  sleep 3; frames "editor playing"
  tap $((W / 2)) $((H * 30 / 100)); sleep 1

  # B-roll: a clip at the current playhead, then a photo a few seconds later.
  INBOX="file:///data/user/0/$PKG/files/inbox"
  launch --es debug_broll "$INBOX/broll.mp4"; shot 13b_broll_clip 4
  tap $((W / 2)) $((H * 30 / 100)); sleep 4.5; tap $((W / 2)) $((H * 30 / 100)); sleep 1
  launch --es debug_broll "$INBOX/photo.jpg"; shot 13c_broll_photo 4
  # Auto B-roll: the app picks the spots.
  adb shell "run-as $PKG sh -c 'cp files/inbox/photo.jpg files/inbox/photo2.jpg; cp files/inbox/broll.mp4 files/inbox/broll2.mp4'"
  launch --es debug_auto_broll "$INBOX/photo2.jpg,$INBOX/broll2.mp4"; shot 13e_auto_broll 6
  # Opens an editor tool by its name, wherever it is in the toolbar ("none" closes the open one).
  tool() { launch --es debug_panel "$1"; }
  closetool() { launch --es debug_panel none; sleep 1; }
  launch --es debug_clear 1; sleep 1
  shot 12b_toolbar 1
  frames_start
  for _ in 1 2 3; do
    adb shell input swipe $((W * 80 / 100)) $((H * 62 / 100)) $((W * 20 / 100)) $((H * 62 / 100)) 300
    adb shell input swipe $((W * 20 / 100)) $((H * 62 / 100)) $((W * 80 / 100)) $((H * 62 / 100)) 300
  done
  frames "timeline scrub"
  tool Brief; shot 12c_brief_full 3; closetool
  tool Chat; shot 13b_ai_chat 3; closetool
  tool Looks; shot 13c_looks_sheet 3; closetool
  tool BRoll; shot 13d_broll_sheet 3; closetool
  # Motion graphics detected from speech: jump to each and capture it.
  for gi in 0 1 2 3 4 5 6 7; do launch --ei debug_graphic $gi; shot 13g_graphic_$gi 3; done
  launch --es debug_clear 1; sleep 1
  tool Graphics; shot 13h_graphics_sheet 3; closetool
  tool Style; shot 14_style_sheet 3; closetool
  tool Captions; shot 15_captions_sheet 3; closetool
  tool Zoom; shot 15b_zoom_sheet 3; closetool
  tool Trim; shot 16_trim_sheet 3; closetool
  tool Effects; shot 17_effects_sheet 3; closetool
  # Manual editing: split at the playhead, then a clip's speeds.
  tool Split; shot 17m_clip_split 2; launch --es debug_clear 1; sleep 1
  tool Speed; shot 17n_clip_speed 2; launch --es debug_clear 1; sleep 1
  tool Sounds; shot 17t_sounds_sheet 3; closetool
  # Caption placement: all captions at once, then just one, then back to normal.
  tool Position; shot 17p_position 3
  launch --es debug_place all:0.5,0.3,1.15; shot 17q_position_all 2
  launch --es debug_place one:0.32,0.8,0.85; shot 17r_position_one 2
  back; sleep 1; shot 17s_position_after 1
  launch --es debug_place reset; sleep 1
  tool Text; shot 17b_text_dialog 2; closetool
  launch --es debug_text "'Save this for later'"; shot 17c_text_overlay 3
  launch --es debug_clear 1; sleep 1
  # The sheets above can leave the editor: open it again for the grade shots and the clean export.
  launch --es debug_open editor; sleep 5; launch --ez debug_close_ideas true; sleep 1
  launch --es debug_grade golden; sleep 1
  tool Color; shot 17d_color_sheet 3; closetool
  launch --es debug_grade noir; shot 17e_color_noir 2
  launch --es debug_grade none; sleep 1
  # Export the speaker edit itself (B-roll and the test text overlay off).
  launch --ez debug_clear_broll true; sleep 2
  shot 17f_speaker_only 1
  # Camera follow: find the speaker, then export with it on.
  clear_log
  launch --ez debug_follow true; sleep 2; shot 17g_follow_running 0
  for _ in $(seq 1 40); do adb logcat -d -s EdioFollow:* | grep -q "found" && break; sleep 3; done
  timeout 20 adb logcat -d -s EdioFollow:* -v raw | sed 's/^/FOLLOW /'
  tool Effects; shot 17h_effects_follow 3; closetool

  # ---------------------------------------------------------------- home with a project
  back; sleep 1.5; back; sleep 1.5
  launch --es debug_tab home; shot 18_home 4
  launch --es debug_tab projects; shot 19_projects 3

  # ---------------------------------------------------------------- export
  launch --es debug_open export; shot 20_export 5
  # Back pressed twice in a hurry must stop at Home, never on an empty screen.
  back; back; sleep 2; shot 20b_double_back 1
  if adb shell pidof "$PKG" >/dev/null; then echo "double back: app still open"; else echo "double back: app closed"; launch; sleep 5; fi
  launch --es debug_open export; sleep 5
  # The splash can still be up on a slow phone: tap once the button is really there.
  for _ in 1 2 3 4 5 6; do tap_text "Export video" && break; sleep 3; done
  shot 21_exporting 6
  for _ in $(seq 1 40); do
    if project_json | grep -q '"status":"EXPORTED"'; then echo "export done"; break; fi
    sleep 5
  done
  shot 22_export_done 3

  # Pull the exported file and grab frames from it to check the real output.
  mkdir -p export
  adb pull /sdcard/Movies/Edio/ export/ >/dev/null 2>&1 || adb pull /sdcard/Movies/ReelCap/ export/ >/dev/null 2>&1 || true
  MP4=$(find export -name '*.mp4' | head -1)
  if [ -n "$MP4" ]; then
    ffprobe -v error -show_entries stream=codec_type,codec_name,width,height,r_frame_rate:format=duration -of compact "$MP4" | sed 's/^/EXPORT /'
    for t in 1 3 5 8 11 14 16 18 20; do
      ffmpeg -loglevel error -y -ss "$t" -i "$MP4" -frames:v 1 "$OUT/30_export_frame_${t}s.png" && echo "shot 30_export_frame_${t}s"
    done
    # A small copy of the whole export, to watch the edit itself.
    ffmpeg -loglevel error -y -i "$MP4" -vf "scale=540:-2" -c:v libx264 -crf 30 -preset veryfast -c:a aac -b:a 64k "$OUT/export_preview.mp4" && echo "shot export_preview.mp4"
  else
    echo "EXPORT no file found"
  fi

  # ---------------------------------------------------------------- newer graphic types, every design
  back; sleep 1.5
  launch --es debug_open editor; sleep 5; launch --ez debug_close_ideas true; sleep 1
  # Every topic design, then frames from inside the motion: the soft blur-in, rows arriving, the blur-out.
  for spec in TOPIC:0 TOPIC:1 TOPIC:2 TOPIC:3 TOPIC:4 TOPIC:5 TOPIC:6 TOPIC:6@60 TOPIC:6@150 TOPIC:6@300 TOPIC:6@650 TOPIC:6@2680 \
      TOPIC:5@90 TOPIC:4@90 STEP:0@90 COUNTER:0@120 LIST:1@500 LIST:0@700 QUOTE:0 CTA:1; do
    n=${spec/:/_}; launch --es debug_add_graphic "$spec"; shot "60_gfx_${n/@/_at}" 2.5
  done
  # Topic pop-ups across kinds of reels: the white Stack with each topic's own notes, then single cards and tags.
  for t in Gaming Cooking Travel Pets Gym Skincare; do
    launch --es debug_add_graphic "TOPIC:6@1600#$t"; shot "61_topic_$t" 2.5
  done
  for t in Baby Crypto; do
    launch --es debug_add_graphic "TOPIC:5@900#$t"; shot "62_card_$t" 2.5
  done
  for t in Podcast Plants; do
    launch --es debug_add_graphic "TOPIC:4@900#$t"; shot "62_tag_$t" 2.5
  done

  # Pop-up designs that arrive over the air: each example, one mid-motion, then the list to pick from.
  launch --es debug_live_popups "$(python3 -c 'import json,base64;print(base64.b64encode(json.dumps(json.load(open("ota/examples/popups.json")),separators=(",",":")).encode()).decode())')"; sleep 1
  for spec in TOPIC:100 TOPIC:101 TOPIC:102 TOPIC:103@1700 LIST:100 PERCENT:100 QUOTE:100 TOPIC:101@140 QUOTE:100@700; do
    n=${spec/:/_}; launch --es debug_add_graphic "$spec"; shot "63_live_${n/@/_at}" 2.5
  done

  # ---------------------------------------------------------------- dark mode
  back; sleep 1.5
  launch --ez debug_dark true --es debug_tab home; shot 40_dark_home 4
  launch --es debug_tab projects; shot 41_dark_projects 2.5
  launch --es debug_tab templates; shot 42_dark_templates 3
  launch --es debug_tab settings; shot 43_dark_settings 2.5
  launch --es debug_open editor; sleep 5; launch --ez debug_close_ideas true; shot 44_dark_editor 2
  launch --es debug_add_graphic QUOTE:2; shot 45_dark_editor_graphic 3
  launch --es debug_clear 1; sleep 1
  tool Style; shot 46_dark_style 3; closetool
  tool Color; shot 47_dark_color 3; closetool
  tool Effects; shot 48_dark_effects 3; closetool
  tool Brief; shot 48b_dark_brief 3; closetool
  tool Chat; shot 48c_dark_chat 3; closetool
  launch --es debug_open export; shot 49_dark_export 5
  launch --ez debug_dark false; sleep 1

  # ---------------------------------------------------------------- Spark: a real request, its answer and the model menu
  back; sleep 1
  launch --es debug_open editor; sleep 5; launch --ez debug_close_ideas true; sleep 1
  launch --es debug_chat "'Add an ending screen that says Follow for part two and make it blue. Also zoom in when I say fifty thousand dollars'"
  shot 85_chat_thinking 4
  sleep 40; shot 86_chat_answer 0  # reading the video, then thinking
  launch --ez debug_chat_models true; shot 87_chat_models 2
  back; sleep 1
  launch --es debug_chat "'Add a claude icon at the corner of the whole video'"
  sleep 40; shot 88_chat_badge 0
  back; sleep 2; shot 88b_badge_editor 2
  launch --es debug_chat "'Add a bot pop-up when I say captions'"
  sleep 35; shot 88c_chat_popup 0
  back; sleep 1; back; sleep 1

  # ---------------------------------------------------------------- a video with music is refused
  if [ -f music.mp4 ]; then
    adb push music.mp4 /data/local/tmp/music.mp4 >/dev/null && adb shell chmod 644 /data/local/tmp/music.mp4
    adb shell "run-as $PKG sh -c 'cp /data/local/tmp/music.mp4 files/inbox/'"
    adb shell am start -n "$ACT" -a android.intent.action.SEND -t video/mp4 \
      --eu android.intent.extra.STREAM "file:///data/user/0/$PKG/files/inbox/music.mp4" >/dev/null
    for _ in $(seq 1 40); do
      if project_json | grep -q '"musicBlocked":true'; then echo "MUSIC blocked"; break; fi
      sleep 3
    done
    project_json | grep -q '"musicBlocked":true' || echo "MUSIC not blocked"
    shot 80_music_blocked 2
    # Remove the music in the app, then it captions as usual.
    launch --ez debug_remove_music true
    shot 81_music_removing 8
    for _ in $(seq 1 100); do
      st=$(adb shell "run-as $PKG sh -c 'for f in files/projects/*/project.json; do cat \$f; echo; done'" 2>/dev/null | grep '"musicRemoved":true' | head -1)
      if echo "$st" | grep -q '"stage":"READY"'; then echo "MUSIC removed and captioned"; break; fi
      if echo "$st" | grep -q '"musicBlocked":true'; then echo "MUSIC still there after removal"; break; fi
      sleep 4
    done
    [ -z "$st" ] && echo "MUSIC removal did not finish"
    timeout 20 adb logcat -d -s EdioMusic:* | tail -20 || true
    shot 82_music_removed 3
    back; sleep 1
  fi

  # ---------------------------------------------------------------- the main pages with real projects in them
  # The editor may still be open on top: go back to the tabs first.
  for _ in 1 2 3; do adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; adb shell cat /data/local/tmp/ui.xml | grep -q 'text="Templates"' && break; back; sleep 2; done
  launch --es debug_tab home; shot 83_home_projects 3
  launch --es debug_tab projects; shot 83b_projects_list 3
  adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1
  MORE=$(adb shell cat /data/local/tmp/ui.xml | grep -o 'content-desc="More options for [^"]*"' | head -1 | cut -d'"' -f2)
  if [ -n "$MORE" ]; then
    tap_text "$MORE"; shot 83c_project_menu 1.5; tap_text "Duplicate"; shot 83d_project_duplicated 4
    tap_text "$MORE copy"; sleep 1; tap_text "Rename"; shot 83e_project_rename 1.5; back; sleep 0.6; back; sleep 1
    launch --es debug_tab projects; sleep 1.5
    tap_text "$MORE copy"; sleep 1; tap_text "Delete"; shot 83f_project_deleted 1; tap_text "Undo"; shot 83g_project_undone 1.5
    tap_text "$MORE copy"; sleep 1; tap_text "Delete"; sleep 8; shot 83h_project_gone 0
  fi
  launch --es debug_tab settings; shot 84_settings_usage 3
else
  echo "no test.mp4, skipping project screens"
fi

fi # ONLY

# ---------------------------------------------------------------- optimised preview build smoke test
# R8-shrunk build: make sure it starts and gets through onboarding to the plans without crashing.
PREVIEW_APK=app/build/outputs/apk/preview/app-preview.apk
if [ -f "$PREVIEW_APK" ] && [[ "$ONLY" != odd* ]] && [ "$ONLY" != game ]; then
  PPKG=com.reelcap.app.preview
  adb install -r -g "$PREVIEW_APK" >/dev/null
  clear_log
  pstart() { adb shell am start -n "$PPKG/com.reelcap.app.MainActivity" "$@" >/dev/null; }
  pstart; shot 90_preview_launch 6
  pstart --ei debug_step 7; shot 91_preview_onboarding 3
  pstart --ez debug_onboarding_done true --es debug_model tiny --es debug_consent allow --es debug_paywall open; shot 92_preview_paywall 5
  if adb shell pidof "$PPKG" >/dev/null; then echo "preview build: running"; else echo "preview build: NOT RUNNING"; fi
  # A whole run in the shrunk build (import, captions, editor): what R8 breaks only shows up when it's used.
  adb shell input keyevent 4; sleep 1
  VID=$(adb shell content query --uri content://media/external/video/media --projection _id 2>/dev/null | grep -o '_id=[0-9]*' | tail -1 | cut -d= -f2)
  if [ -n "$VID" ]; then
    V="content://media/external/video/media/$VID"
    adb shell am start -n "$PPKG/com.reelcap.app.MainActivity" -a android.intent.action.SEND -d "$V" -t video/mp4 \
      --grant-read-uri-permission --eu android.intent.extra.STREAM "$V" | sed 's/^/PREVIEW /'
    shot 93_preview_import 8
    # Its button reads "Open in editor" once the captions are done: opening sooner would show none.
    for _ in $(seq 1 24); do
      sleep 8; adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1
      adb shell cat /data/local/tmp/ui.xml 2>/dev/null | grep -q "Open in editor" && { echo "PREVIEW captions ready"; break; }
    done
    shot 94_preview_processing 0
    pstart --es debug_open editor; shot 95_preview_editor 8
    pstart --ez debug_close_ideas true; sleep 1; pstart --es debug_panel Style; shot 96_preview_style 3
    # The person finder is native code called from Kotlin, like the music remover.
    pstart --es debug_panel none; sleep 1; pstart --es debug_picture studio
    for _ in $(seq 1 100); do timeout 20 adb logcat -d -s EdioBackdrop:* | grep -q "EdioBackdrop" && break; sleep 3; done
    timeout 20 adb logcat -d -s EdioBackdrop:* | grep EdioBackdrop | tail -12 | cut -c1-240 | sed 's/^/PREVIEW /'; shot 96b_preview_background 3
  fi
  # The music remover: its engine is the part of the app that broke in the shrunk build only.
  MUSIC=music.mp4; [ "$ONLY" = long ] && MUSIC=long_music.mp4; [ "$ONLY" = urdu ] && MUSIC=urdu_music.mp4
  if [ -f $MUSIC ]; then
    adb push $MUSIC /sdcard/Movies/withmusic.mp4 >/dev/null
    adb shell content call --uri content://media --method scan_file --arg /sdcard/Movies/withmusic.mp4 >/dev/null 2>&1 || true; sleep 2
    VID=$(adb shell "content query --uri content://media/external/video/media --projection _id --where \"_display_name='withmusic.mp4'\"" 2>/dev/null | grep -o '_id=[0-9]*' | tail -1 | cut -d= -f2)
    V="content://media/external/video/media/$VID"; echo "PREVIEW music video $VID"
    pstart --es debug_tab home; sleep 2; clear_log
    adb shell am start -n "$PPKG/com.reelcap.app.MainActivity" -a android.intent.action.SEND -d "$V" -t video/mp4 \
      --grant-read-uri-permission --eu android.intent.extra.STREAM "$V" >/dev/null
    ui() { adb shell uiautomator dump /data/local/tmp/ui.xml >/dev/null 2>&1; adb shell cat /data/local/tmp/ui.xml 2>/dev/null | grep -q "$1"; }
    for _ in $(seq 1 40); do ui "Remove music" && { echo "PREVIEW music found"; break; }; sleep 4; done
    shot 97_preview_music 1; tap_text "Remove music"; T0=$(date +%s); shot 97b_preview_removing 15
    for _ in $(seq 1 150); do
      adb shell pidof "$PPKG" >/dev/null || { echo "PREVIEW closed while removing the music"; break; }
      ui "Open in editor" && { echo "PREVIEW music removed and captioned after $(($(date +%s) - T0))s"; break; }
      sleep 5
    done
    shot 98_preview_music_removed 1; timeout 20 adb logcat -d -s EdioMusic:* | grep EdioMusic | tail -8 | sed 's/^/PREVIEW /'
    pstart --es debug_open editor; sleep 8; tap_text "Edit summary" >/dev/null; back; sleep 1; pstart --es debug_open editor; sleep 6
    tap_text "Play"; shot 99_preview_music_editor 6; timeout 20 adb logcat -d -v time -s EdioPlayer:* | grep EdioPlayer | cut -c1-200 | tail -20 | sed 's/^/PREVIEW /'
  fi
  timeout 20 adb logcat -d -b crash > "$OUT/preview-crash-log.txt" || true
  echo "CRASHES preview: $(grep -c 'Process: com\.reelcap\|Fatal signal.*cap\.app' "$OUT/preview-crash-log.txt" || true)"
  sed 's/^/CRASH preview /' "$OUT/preview-crash-log.txt" | head -120
fi

keep_crashes
# Only Edio's own: the tool that reads the screen can fall over too.
echo "CRASHES debug: $(grep -c 'Process: com\.reelcap\|Fatal signal.*cap\.app' "$OUT/crash-log.txt" || true)"
sed 's/^/CRASH /' "$OUT/crash-log.txt" | head -120
timeout 20 adb logcat -d -t 3000 > "$OUT/logcat.txt" || true
timeout 20 adb logcat -d -s EdioPlayer:W | grep EdioPlayer | sed 's/^/PLAYER /' | head -40 || true
echo "done: $(ls "$OUT" | wc -l) files"
