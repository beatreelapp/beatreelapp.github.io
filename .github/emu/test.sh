#!/bin/bash
# Runs inside the virtual phone job. Everything is printed to the log; screenshots go to shots/.
set -x
mkdir -p shots
PKG=io.github.beatreelapp.twa.test
adb install -r BeatReel-test.apk || exit 1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
adb push test-song.mp3 /sdcard/Download/test-song.mp3
# gallery test files: 2 videos and 2 photos (v88)
for k in 1 2; do
  ffmpeg -loglevel error -y -f lavfi -i "testsrc=s=360x640:d=3" -f lavfi -i "sine=f=$((300*k)):d=3" -c:v libx264 -pix_fmt yuv420p -shortest gal_v$k.mp4
  ffmpeg -loglevel error -y -f lavfi -i "color=c=0x3a6b8c:s=480x640" -vf "drawbox=x=40:y=40:w=$((100*k)):h=200:color=white:t=fill" -frames:v 1 gal_p$k.jpg
  adb push gal_v$k.mp4 /sdcard/DCIM/gal_v$k.mp4; adb push gal_p$k.jpg /sdcard/Pictures/gal_p$k.jpg
done
adb shell content call --method scan_volume --uri content://media --arg external_primary || true
sleep 5
ID=$(adb shell content query --uri content://media/external/audio/media --projection _id:_display_name | grep test-song | sed -E 's/.*_id=([0-9]+).*/\1/' | head -1)
echo "song id: $ID"
# Auto split test videos (v93): cuts at 2.0, 4.5 and 6.0 s, a one-picture white flash at 3.0 s (not a cut); copied into the app's own cache
ffmpeg -loglevel error -y -f lavfi -i testsrc2=s=640x360:r=30:d=2 -f lavfi -i smptebars=s=640x360:r=30:d=2.5 -f lavfi -t 1.5 -i mandelbrot=s=640x360:r=30 -f lavfi -i "color=c=0x224466:s=640x360:r=30:d=2" -filter_complex "[0][1][2][3]concat=n=4:v=1:a=0,format=yuv420p,drawbox=enable='eq(n\,90)':x=0:y=0:w=640:h=360:color=white@1:t=fill[v]" -map "[v]" -c:v libx264 -preset veryfast as_h264.mp4
ffmpeg -loglevel error -y -i as_h264.mp4 -vf "scale=720:1280,setsar=1,fps=60" -c:v libx265 -tag:v hvc1 -preset ultrafast as_hevc.mp4 || true
for f in as_h264.mp4 as_hevc.mp4; do [ -f $f ] && adb push $f /data/local/tmp/$f && adb shell run-as $PKG cp /data/local/tmp/$f /data/user/0/$PKG/cache/$f; done
adb shell run-as $PKG ls -la cache || true
adb logcat -c
adb shell am start -n $PKG/io.github.beatreelapp.twa.MainActivity
sleep 20
adb exec-out screencap -p > shots/0_open.png
export SONG_ID=$ID
python3 .github/emu/drive.py 2>&1 | tee shots/drive.log
# the virtual phone's Google services sometimes die right after start and take the app with them ("NO DEVTOOLS SOCKET"):
# open the app again once and run the checks again
if grep -q "NO DEVTOOLS SOCKET" shots/drive.log; then
  echo "RETRY after an emulator flake"
  sleep 15
  adb shell am start -n $PKG/io.github.beatreelapp.twa.MainActivity
  sleep 20
  python3 .github/emu/drive.py 2>&1 | tee shots/drive.log
fi
# v107: the Media3 video made in step 7: size, frames, how many different pictures, sound
adb exec-out run-as $PKG cat cache/m3/m3_out.mp4 > shots/m3_out.mp4 || true
if [ -s shots/m3_out.mp4 ]; then
  echo "M3FILE $(ffprobe -v error -show_entries stream=codec_type,width,height,nb_frames,duration:stream_side_data=rotation -of csv=p=0 shots/m3_out.mp4 | tr '\n' ' ')"
  echo "M3FILE unique pictures $(ffmpeg -v error -i shots/m3_out.mp4 -vf scale=90:160 -f framemd5 - | grep -v '^#' | awk -F, '$1==0{print $6}' | uniq | wc -l)"
  ffmpeg -v error -y -i shots/m3_out.mp4 -vf "select='not(mod(n\,20))',scale=180:-1,tile=6x1" -frames:v 1 shots/m3_sheet.jpg || true
else echo "M3FILE missing"; fi
# v110: the same project saved the old way (reference for the Media3 look/effect/transition)
adb exec-out run-as $PKG cat cache/m3/ref.mp4 > shots/ref.mp4 || true
if [ -s shots/ref.mp4 ]; then
  echo "REFFILE $(ffprobe -v error -show_entries stream=codec_type,width,height,nb_frames,duration -of csv=p=0 shots/ref.mp4 | tr '\n' ' ')"
  ffmpeg -v error -y -i shots/ref.mp4 -vf "select='not(mod(n\,20))',scale=180:-1,tile=6x1" -frames:v 1 shots/ref_sheet.jpg || true
  # v130: Media3 file vs the old way, picture by picture at fixed times (the last Media3 save is the keyframe one)
  if [ -s shots/m3_out.mp4 ]; then for t in 0.4 1.5 2.6 3.6 4.3 5.5; do
    echo "KFCMP $t $(ffmpeg -v info -ss $t -i shots/m3_out.mp4 -ss $t -i shots/ref.mp4 -frames:v 1 -lavfi '[0:v]scale=240:135[a];[1:v]scale=240:135[b];[a][b]psnr' -f null - 2>&1 | grep -o 'average:[0-9.inf]*')"
  done; fi
fi
echo "=== gallery ==="; adb shell ls -l /sdcard/Movies/BeatReel/ 2>&1 | tee shots/gallery.txt
echo "=== notifications ==="; adb shell dumpsys notification --noredact | grep -i -A3 "beatreel" | head -40 | tee shots/notif.txt
adb logcat -d | grep -iE "Capacitor/Console|chromium|AndroidRuntime|FATAL" | tail -150 > shots/logcat.txt
# full log of the app's process (crash, native signal, ANR) for the cases where the app does not start
adb logcat -d -b main,system,crash | grep -iE "beatreel|AndroidRuntime|FATAL|DEBUG|libc|ActivityManager|Media3|MediaCodec" | tail -400 > shots/logcat_full.txt || true
exit 0
