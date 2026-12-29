#!/usr/bin/env bash
# Builds a short vertical test clip with synthetic speech (and a pause to cut) for CI screenshots.
set -euo pipefail
OUT=${1:-test.mp4}
TMP=$(mktemp -d)
espeak-ng -s 150 -w "$TMP/a.wav" "Hey everyone, today I will show you three simple tricks to make your videos go viral."
espeak-ng -s 150 -w "$TMP/b.wav" "First, always hook your viewers in the first three seconds. Second, add bold captions. Third, cut every awkward pause."
# The room is never silent: a fan hums all through, louder than the old "-40 dB is silence" rule. The pauses
# (1.6 s after the first sentence, 0.9 s before the last) must be cut anyway.
espeak-ng -s 150 -w "$TMP/c.wav" "Last year our revenue grew from ten thousand to fifty thousand dollars, and eighty percent of it came from short videos."
ffmpeg -y -loglevel error -i "$TMP/a.wav" -f lavfi -t 1.6 -i anullsrc=r=22050:cl=mono -i "$TMP/b.wav" \
  -f lavfi -t 0.9 -i anullsrc=r=22050:cl=mono -i "$TMP/c.wav" -f lavfi -i "anoisesrc=r=22050:c=pink:a=0.06:s=7" \
  -filter_complex "[0:a][1:a][2:a][3:a][4:a]concat=n=5:v=0:a=1[v];[v][5:a]amix=2:duration=first:normalize=0[a]" -map "[a]" "$TMP/speech.wav"
DUR=$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$TMP/speech.wav")
# A stock-photo speaker, framed waist-up (with a little grain) so camera moves are visible in the export.
# The speaker drifts left and right, so camera follow has someone to follow.
ffmpeg -y -loglevel error \
  -loop 1 -framerate 30 -i "$(dirname "$0")/speaker.jpg" \
  -i "$TMP/speech.wav" -t "$DUR" \
  -vf "scale=768:1365,crop=720:1280:'24+24*sin(2*PI*t/9)':40,noise=alls=4:allf=t+u,format=yuv420p" \
  -c:v libx264 -preset veryfast -c:a aac -b:a 128k -shortest "$OUT"
echo "made $OUT ($DUR s)"

# The same speaker talking about things rather than numbers, for the scenes the app picks by itself.
espeak-ng -s 145 -w "$TMP/d.wav" "Last summer I moved to Dubai with my dog. Everything was new, and a little scary. My mother told me, just keep going every day."
espeak-ng -s 145 -w "$TMP/e.wav" "So every morning I drink coffee and write a plan. All you need is water, protein, and sleep. It's not about motivation, it's about discipline."
espeak-ng -s 145 -w "$TMP/f.wav" "I use an app called Notion for everything. Now I film my life with a small camera. We made twenty thousand dollars this year. Follow me for more."
ffmpeg -y -loglevel error -i "$TMP/d.wav" -i "$TMP/e.wav" -i "$TMP/f.wav" -filter_complex "[0:a][1:a][2:a]concat=n=3:v=0:a=1[a]" -map "[a]" "$TMP/talk.wav"
ffmpeg -y -loglevel error -loop 1 -framerate 30 -i "$(dirname "$0")/speaker.jpg" -i "$TMP/talk.wav" \
  -vf "scale=768:1365,crop=720:1280:'24+24*sin(2*PI*t/9)':40,format=yuv420p" \
  -c:v libx264 -preset veryfast -c:a aac -b:a 128k -shortest "$(dirname "$OUT")/talk.mp4"

# B-roll samples: a short muted clip and a photo.
DIR=$(dirname "$OUT")
ffmpeg -y -loglevel error -f lavfi -i "gradients=s=1080x1920:c0=0x0f4c5c:c1=0xc6ff3d:c2=0x1a1411:n=3:speed=0.03:r=30" -t 4 \
  -c:v libx264 -pix_fmt yuv420p -preset veryfast "$DIR/broll.mp4"
ffmpeg -y -loglevel error -f lavfi -i "gradients=s=1600x1200:c0=0xffd23d:c1=0xff6a3d:c2=0x3dd6ff:n=3:type=radial" -frames:v 1 "$DIR/photo.jpg"
# A white logo cut out of nothing, and a red picture for behind the speaker.
ffmpeg -y -loglevel error -f lavfi -i "nullsrc=s=600x240,format=rgba,geq=r=255:g=255:b=255:a='if(lt(hypot(X-120,Y-120),100)+between(X,260,580)*between(Y,75,165),255,0)'" -frames:v 1 "$DIR/logo.png"
ffmpeg -y -loglevel error -f lavfi -i "gradients=s=1080x1920:c0=0xff5a4d:c1=0xb3121d:c2=0x5e0610:n=3:type=radial:x0=540:y0=700:x1=1080:y1=1900" -frames:v 1 "$DIR/red.jpg"
echo "made b-roll samples"

# The same speaker talking over background music: Edio must refuse it.
ffmpeg -y -loglevel error \
  -loop 1 -framerate 30 -i "$(dirname "$0")/speaker.jpg" \
  -i "$TMP/a.wav" -stream_loop -1 -i "$(dirname "$0")/test_music.m4a" \
  -filter_complex "[1:a]aresample=16000[s];[2:a]aresample=16000,volume=0.3[m];[s][m]amix=2:duration=first[a]" \
  -map 0:v -map "[a]" -vf "scale=720:1280,format=yuv420p" -t 6 \
  -c:v libx264 -preset veryfast -c:a aac -b:a 128k -shortest "$DIR/music.mp4"
echo "made music sample"

# LONG=1: two minutes of the same talk the way a phone saves it (1080p, a lot of data) but with a frame to start from only
# every ten seconds, as many apps export. Once as it is, and once with music under the voice.
if [ -n "${LONG:-}" ]; then
  ffmpeg -y -loglevel error -loop 1 -framerate 30 -i "$(dirname "$0")/speaker.jpg" -stream_loop -1 -i "$TMP/speech.wav" \
    -vf "scale=1152:2048,crop=1080:1920:'36+36*sin(2*PI*t/9)':60,noise=alls=7:allf=t+u,format=yuv420p" -t 125 \
    -c:v libx264 -preset ultrafast -b:v 14M -maxrate 18M -bufsize 18M -g 300 -keyint_min 300 -sc_threshold 0 -c:a aac -b:a 128k "$DIR/long.mp4"
  ffmpeg -y -loglevel error -i "$DIR/long.mp4" -stream_loop -1 -i "$(dirname "$0")/test_music.m4a" \
    -filter_complex "[1:a]volume=0.35[m];[0:a]aresample=44100[s];[s][m]amix=2:duration=first:normalize=0[a]" -map 0:v -map "[a]" -t 125 \
    -c:v copy -c:a aac -b:a 128k "$DIR/long_music.mp4"
  ls -la "$DIR/long.mp4" "$DIR/long_music.mp4"
fi

# URDU=1: the speaker in Urdu, once as it is and once over music, for captions in English letters after the music is out.
if [ -n "${URDU:-}" ]; then
  espeak-ng -v ur -s 135 -w "$TMP/u.wav" "السلام علیکم دوستو۔ آج میں آپ کو ایک اچھی بات بتاتا ہوں۔ محنت کرنے والے لوگ ہمیشہ کامیاب ہوتے ہیں۔ میرا چینل سبسکرائب کریں، شکریہ۔"
  ffmpeg -y -loglevel error -loop 1 -framerate 30 -i "$(dirname "$0")/speaker.jpg" -i "$TMP/u.wav" \
    -vf "scale=720:1280,format=yuv420p" -c:v libx264 -preset veryfast -c:a aac -b:a 128k -shortest "$DIR/urdu.mp4"
  ffmpeg -y -loglevel error -i "$DIR/urdu.mp4" -stream_loop -1 -i "$(dirname "$0")/test_music.m4a" \
    -filter_complex "[1:a]volume=0.35[m];[0:a]aresample=44100[s];[s][m]amix=2:duration=first:normalize=0[a]" -map 0:v -map "[a]" \
    -c:v copy -c:a aac -b:a 128k -shortest "$DIR/urdu_music.mp4"
  ls -la "$DIR/urdu.mp4" "$DIR/urdu_music.mp4"
fi

# GAME=1: a game with a word now and then (nobody to be seen, bangs and shots all through), and the speaker in Italian with
# two real pauses. The game has to stay whole, the pauses have to go.
if [ -n "${GAME:-}" ]; then
  espeak-ng -s 150 -w "$TMP/g1.wav" "Okay, here we go, watch this jump."
  espeak-ng -s 150 -w "$TMP/g2.wav" "There are two of them behind the wall, I will go around."
  espeak-ng -s 150 -w "$TMP/g3.wav" "Yes, that was the last one. We won."
  ffmpeg -y -loglevel error -i "$TMP/g1.wav" -i "$TMP/g2.wav" -i "$TMP/g3.wav" -f lavfi -t 38 \
    -i "aevalsrc='0.5*(random(0)-0.5)*exp(-7*mod(t,2.31))+0.4*(random(1)-0.5)*exp(-3*mod(t+1.1,5.3))+0.3*(random(2)-0.5)*exp(-11*mod(t,1.47))+0.01*(random(3)-0.5)':s=22050" \
    -filter_complex "[0:a]adelay=2500[a];[1:a]adelay=14000[b];[2:a]adelay=31000[c];[a][b][c][3:a]amix=4:duration=longest:normalize=0[o]" -map "[o]" "$TMP/game.wav"
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=s=720x1280:r=30" -i "$TMP/game.wav" -t 38 -pix_fmt yuv420p \
    -c:v libx264 -preset veryfast -c:a aac -b:a 128k "$DIR/game.mp4"
  espeak-ng -v it -s 145 -w "$TMP/i1.wav" "Ciao ragazzi, se hai un negozio online, smetti di fare questo errore."
  espeak-ng -v it -s 145 -w "$TMP/i2.wav" "Il segreto è semplice: rispondi subito ai tuoi clienti. Ho perso tremila euro in un mese."
  espeak-ng -v it -s 145 -w "$TMP/i3.wav" "Adesso le vendite crescono ogni settimana. Seguimi per altri consigli."
  ffmpeg -y -loglevel error -i "$TMP/i1.wav" -f lavfi -t 1.8 -i anullsrc=r=22050:cl=mono -i "$TMP/i2.wav" -f lavfi -t 2.2 -i anullsrc=r=22050:cl=mono -i "$TMP/i3.wav" \
    -filter_complex "[0:a][1:a][2:a][3:a][4:a]concat=n=5:v=0:a=1[a]" -map "[a]" "$TMP/italian.wav"
  ffmpeg -y -loglevel error -loop 1 -framerate 30 -i "$(dirname "$0")/speaker.jpg" -i "$TMP/italian.wav" \
    -vf "scale=768:1365,crop=720:1280:'24+24*sin(2*PI*t/9)':40,format=yuv420p" -c:v libx264 -preset veryfast -c:a aac -b:a 128k -shortest "$DIR/italian.mp4"
  ls -la "$DIR/game.mp4" "$DIR/italian.mp4"
fi

# ODD=odd1|odd2|odd3|odd4|odd5: the same talk, saved the ways that players trip over. Edio has to caption, play and export each one.
if [ -n "${ODD:-}" ]; then
  mkdir -p "$DIR/odd"
  HLG=(-c:v libx265 -preset ultrafast -pix_fmt yuv420p10le -tag:v hvc1 -color_primaries bt2020 -color_trc arib-std-b67 -colorspace bt2020nc
    -x265-params "log-level=error:colorprim=bt2020:transfer=arib-std-b67:colormatrix=bt2020nc")
  case "$ODD" in
    odd1)
      # In pieces with no list of where they are: recorders and downloads save like this, and nothing can jump in it.
      ffmpeg -y -loglevel error -i "$OUT" -c copy -movflags frag_keyframe+empty_moov+default_base_moof "$DIR/odd/pieces.mp4"
      # HDR, as iPhones and many Samsung phones record.
      ffmpeg -y -loglevel error -i "$OUT" "${HLG[@]}" -c:a copy "$DIR/odd/hdr.mp4" ;;
    odd2)
      # 10 bit H.264, which no phone plays: that has to be said when it is picked, not after the captions.
      ffmpeg -y -loglevel error -i "$OUT" -c:v libx264 -preset ultrafast -pix_fmt yuv422p10le -c:a copy "$DIR/odd/tenbit.mp4"
      # 4K at a phone's bitrate.
      ffmpeg -y -loglevel error -i "$OUT" -t 14 -vf "scale=2160:3840,noise=alls=5:allf=t" -c:v libx265 -preset ultrafast -x265-params log-level=error -b:v 40M -tag:v hvc1 -c:a copy "$DIR/odd/uhd.mp4" ;;
    odd3)
      # The sound goes on for four seconds after the picture, and the picture starts late.
      ffmpeg -y -loglevel error -i "$OUT" -t 15 -an -c:v copy "$TMP/short.mp4"
      ffmpeg -y -loglevel error -itsoffset 0.4 -i "$TMP/short.mp4" -i "$OUT" -map 0:v -map 1:a -c copy "$DIR/odd/uneven.mp4"
      # Filmed lying down with a note to turn it, 60 frames a second, uncompressed sound, in a .mov.
      ffmpeg -y -loglevel error -i "$OUT" -vf "transpose=2,fps=60" -c:v libx265 -preset ultrafast -x265-params log-level=error -tag:v hvc1 -c:a pcm_s16le "$TMP/lying.mov"
      ffmpeg -y -loglevel error -display_rotation -90 -i "$TMP/lying.mov" -c copy "$DIR/odd/turned.mov" ;;
    odd4|odd5)
      # In pieces like the one in odd1, but it does say how long it is: captions work, and then neither the preview nor the export.
      ffmpeg -y -loglevel error -i "$OUT" -c copy -movflags frag_keyframe+empty_moov+default_base_moof "$DIR/odd/sized.mp4"
      python3 "$(dirname "$0")/say_length.py" "$DIR/odd/sized.mp4" "$(ffprobe -v error -show_entries format=duration -of csv=p=0 "$OUT")"
      # HDR in a form that the test phone can play: 8 bits (it can't draw 10: its decoders crash, or scramble the picture).
      ffmpeg -y -loglevel error -i "$OUT" -vf "setparams=range=tv:color_primaries=bt2020:color_trc=arib-std-b67:colorspace=bt2020nc" \
        -c:v libx264 -preset ultrafast -pix_fmt yuv420p -x264-params "colorprim=bt2020:transfer=arib-std-b67:colormatrix=bt2020nc" \
        -color_primaries bt2020 -color_trc arib-std-b67 -colorspace bt2020nc -c:a copy "$DIR/odd/hdrok.mp4" ;;
  esac
  for f in "$DIR"/odd/*; do echo "ODD $(basename "$f") $(stat -c %s "$f") $(ffprobe -v error -show_entries stream=codec_name,pix_fmt,width,height,color_transfer,duration -of csv=p=0 "$f" | tr '\n' ' ')"; done
fi
