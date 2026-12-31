#!/bin/bash
# full check of Edit on the virtual phone (edit_check.py); report and pictures go to branch emu-edit
set -x
mkdir -p shots; PKG=io.github.beatreelapp.twa.test
adb install -r BeatReel-test.apk || exit 1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
for p in READ_MEDIA_VIDEO READ_MEDIA_IMAGES READ_MEDIA_AUDIO; do adb shell pm grant $PKG android.permission.$p || true; done
bash .github/emu/mkvideos.sh; ls -la ec.mp4 ec2.mp4 test-song.mp3
run() { adb shell am force-stop $PKG; adb shell am start -n $PKG/io.github.beatreelapp.twa.MainActivity; sleep 20
  for f in ec.mp4 ec2.mp4 test-song.mp3; do adb push $f /data/local/tmp/$f; adb shell run-as $PKG cp /data/local/tmp/$f /data/user/0/$PKG/cache/$f; done
  ONLY="$1" timeout $2 python3 .github/emu/edit_check.py 2>&1 | tee -a shots/report.txt; adb exec-out screencap -p > shots/end_$3.png; }
# three parts, the app is opened fresh for each: a crash in one part does not hide the others
sleep 150
run "open video|music: add|music for|edit parts|edit: (hunter|negbeat|matchcut|moonwalk|lightrush|goal|blackout|neonwake|cinecut|mangalife)" 4800 1
grep -E "^SUMMARY|^BROKEN" shots/report.txt
adb logcat -d -b main,system,crash | grep -iE "FATAL|OutOfMemory|has died|Fatal signal|lowmemorykiller|surfaceflinger|GL error|gpu|tombstone|backtrace|Abort" | tail -160 > shots/crash.txt || true
exit 0
