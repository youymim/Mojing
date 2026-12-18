#!/usr/bin/env bash
# Install-free PdfRenderer spot check on a disposable Android 10 emulator.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME and use JDK 17}"
device=${1:-emulator-5554}
[[ "$device" =~ ^emulator-[0-9]+$ ]] || { echo "请使用独立模拟器"; exit 2; }
api="$ANDROID_HOME/platforms/android-35/android.jar"
work=app/build/verification/probe
app=app/build/outputs/apk/debug/app-debug.apk
mkdir -p "$work"
javac --release 17 -classpath "$api:app/build/tmp/kotlin-classes/debug:core/build/libs/core.jar" \
    -d "$work" tools/PageProbe.java
"$ANDROID_HOME/build-tools/35.0.0/d8" --lib "$api" --min-api 29 \
    --output "$work/probe.jar" "$work/PageProbe.class"
tablet() { "$ANDROID_HOME/platform-tools/adb" -s "$device" "$@"; }
dir=$(tablet shell mktemp -d /data/local/tmp/mojing-probe-XXXXXX | tr -d '\r')
[[ "$dir" =~ ^/data/local/tmp/mojing-probe-[a-zA-Z0-9]+$ ]]
cleanup() {
    tablet shell "rm -f $dir/probe.jar $dir/notes.apk $dir/geometry.pdf $dir/reading.pdf && rmdir $dir" || true
}
trap cleanup EXIT
tablet push "$work/probe.jar" "$dir/probe.jar"
tablet push app/src/androidTest/assets/geometry.pdf "$dir/geometry.pdf"
tablet push app/src/androidTest/assets/reading.pdf "$dir/reading.pdf"
tablet push "$app" "$dir/notes.apk"
tablet shell "CLASSPATH=$dir/probe.jar:$dir/notes.apk app_process /system/bin PageProbe $dir/geometry.pdf $dir/reading.pdf" \
    | tee "$work/results.log"
grep -q MOJING_RENDER_PASS "$work/results.log"
