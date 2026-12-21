#!/bin/bash
set -x
mkdir -p shots; PKG=io.github.beatreelapp.twa.test
adb install -r BeatReel-test.apk || exit 1
ffmpeg -v error -y -f lavfi -i "color=black:s=640x360:r=30:d=8" -vf "format=gray,geq=lum='if(mod(floor(N/pow(2,floor(X/64))),2),235,16)',format=yuv420p" -c:v libx264 -preset veryfast cvn.mp4
adb push cvn.mp4 /data/local/tmp/; adb shell am start -n $PKG/io.github.beatreelapp.twa.MainActivity; sleep 20
adb shell run-as $PKG cp /data/local/tmp/cvn.mp4 /data/user/0/$PKG/cache/cvn.mp4
python3 .github/emu/drive_cv.py 2>&1 | tee shots/drive.log
adb logcat -d | grep -iE "Media3|FATAL|GlUtil|BeatReel" | tail -100
exit 0
