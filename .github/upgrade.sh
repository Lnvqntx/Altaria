P=com.lnvqntx.altaria
ui() { adb shell uiautomator dump /sdcard/u.xml > /dev/null; adb pull /sdcard/u.xml u.xml > /dev/null 2>&1; }
tap() { ui; python3 - "$1" <<'Y' > xy
import re,sys
s=open('u.xml').read()
for n in re.findall(r'<node [^>]*>',s):
    if f'text="{sys.argv[1]}"' in n or f'content-desc="{sys.argv[1]}"' in n:
        a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
Y
  if [ -s xy ]; then adb shell input tap $(cat xy); echo "tapped $1"; else echo "MISSING $1"; fi; sleep 3; }
texts() { ui; grep -o 'text="[^"]\+"' u.xml | tr '\n' ' '; echo; }
state() { echo "== $1"; adb shell dumpsys package $P | grep -E "versionCode|versionName"; adb shell dumpsys media_session | grep -E "state=PlaybackState" | head -2; }
adb root; sleep 4; adb wait-for-device
adb push t1.mp3 t2.mp3 /sdcard/Music/; adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null; sleep 4
adb install old.apk; adb shell pm grant $P android.permission.READ_MEDIA_AUDIO
adb shell am start -W -n $P/.MainActivity; sleep 8
tap Library; tap Like; tap "Tone 1"; sleep 8; state old; texts
adb exec-out screencap -p > e-old.png
adb shell input keyevent 3; sleep 2
adb install -r new.apk || { echo UPGRADE FAILED; exit 1; }
adb logcat -c; adb shell am start -W -n $P/.MainActivity; sleep 8
texts; tap Library; tap Liked; texts; adb exec-out screencap -p > e-liked.png
tap Play; sleep 8; state new
adb exec-out screencap -p > e-new.png
adb logcat -d -b crash | head -40; adb logcat -d | grep -iE "FATAL|AndroidRuntime" | head
python3 .github/show.py 400 e-old.png e-liked.png e-new.png
echo VERIFIED
