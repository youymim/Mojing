#!/usr/bin/env bash
# Standalone comparison for a disposable Android emulator with no launcher dependency.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME and use JDK 17}"
device=${1:-emulator-5554}
[[ "$device" =~ ^emulator-[0-9]+$ ]] || { echo "请使用独立模拟器"; exit 2; }
api="$ANDROID_HOME/platforms/android-35/android.jar"
work=app/build/verification/rows
app=app/build/outputs/apk/debug/app-debug.apk
cpfile=app/build/verification/host-classpath.txt
mkdir -p "$work"
[[ -f "$cpfile" && -f "$app" ]] || { echo "先运行 ./gradlew :app:assembleDebug :app:recoveryClasspath"; exit 2; }
stdlib=$(tr ':' '\n' <"$cpfile" | grep -E '/kotlin-stdlib-[0-9][^/]*\.jar$' | head -1)
javac --release 17 -classpath "$api:app/build/tmp/kotlin-classes/debug:core/build/libs/core.jar:$stdlib" \
    -d "$work" tools/RowProbe.java
"$ANDROID_HOME/build-tools/35.0.0/d8" --lib "$api" --classpath "$stdlib" --min-api 29 \
    --output "$work/probe.jar" "$work/RowProbe.class"
tablet() { "$ANDROID_HOME/platform-tools/adb" -s "$device" "$@"; }
dir=$(tablet shell mktemp -d /data/local/tmp/mojing-rows-XXXXXX | tr -d '\r')
[[ "$dir" =~ ^/data/local/tmp/mojing-rows-[a-zA-Z0-9]+$ ]]
cleanup() {
    tablet shell "rm -f $dir/probe.jar $dir/notes.apk $dir/reading.pdf && rmdir $dir" || true
}
trap cleanup EXIT
tablet push "$work/probe.jar" "$dir/probe.jar"
tablet push app/src/androidTest/assets/reading.pdf "$dir/reading.pdf"
tablet push "$app" "$dir/notes.apk"
tablet shell "CLASSPATH=$dir/probe.jar:$dir/notes.apk app_process /system/bin RowProbe $dir/reading.pdf" \
    | tee "$work/results.log"
grep -q MOJING_ROWS_PASS "$work/results.log"
