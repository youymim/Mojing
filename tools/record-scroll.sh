#!/usr/bin/env bash
# Run on an isolated, unlocked debug AVD. Never install or clear an app here.
set -euo pipefail
device=${1:?emulator serial}
dest=${2:?output directory}
tag=${3:?old or new}
[[ "$device" =~ ^emulator-[0-9]+$ && ( "$tag" == old || "$tag" == new ) ]] || exit 2
tablet() { adb -s "$device" "$@"; }
[[ "$(tablet shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
tablet shell run-as cn.mojing id >/dev/null
mkdir -p -- "$dest"
set -C
tablet shell 'sha256sum "$(pm path cn.mojing |cut -d: -f2)" "$(pm path cn.mojing.test |cut -d: -f2)"' |
    tr -d '\r' | cut -d' ' -f1 > "$dest/$tag-finger.txt"
[[ "$(grep -cE '^[a-f0-9]{64}$' "$dest/$tag-finger.txt")" == 2 ]]
if [[ "$tag" == new ]]; then
    cmp <(tail -1 "$dest/old-finger.txt") <(tail -1 "$dest/new-finger.txt")
fi
for i in 1 2 3; do
    prefix="$dest/$tag$i"
    echo "$tag $i $(date)"
    tablet shell 'dumpsys window | grep mCurrentFocus'
    start=$(tablet shell 'date "+%m-%d %H:%M:%S.000"' | tr -d '\r')
    tablet shell am instrument -w -r -e class cn.mojing.ScrollDeviceTest \
        cn.mojing.test/androidx.test.runner.AndroidJUnitRunner > "$prefix-run.txt"
    grep -F 'OK (1 test)' "$prefix-run.txt"
    logs=$(tablet logcat -d -T "$start" -s MojingScroll:I MojingMemory:I)
    grep 'I MojingScroll:' <<< "$logs" > "$prefix-metrics.txt"
    if grep -q 'I MojingMemory:' <<< "$logs"; then
        grep 'I MojingMemory:' <<< "$logs" > "$prefix-memory.txt"
        cat "$prefix-memory.txt"
    fi
    cat "$prefix-metrics.txt"
    grep -q 'mode=DOWN' "$prefix-metrics.txt"
    grep -q 'mode=RIGHT' "$prefix-metrics.txt"
done
