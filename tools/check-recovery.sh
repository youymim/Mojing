#!/usr/bin/env bash
# Run only against an isolated emulator. Leaves the sample notes for inspection.
set -eu
cd "$(dirname "$0")/.."
serial=${1:?Pass a disposable emulator serial}
case "$serial" in emulator-[0-9]*) ;; *) echo "仅支持独立模拟器" >&2; exit 2 ;; esac
adb_session() { adb -s "$serial" "$@"; }
runner=cn.mojing.test/androidx.test.runner.AndroidJUnitRunner
test=cn.mojing.RecoveryDeviceTest
logdir=${2:-build/recovery}
mkdir -p "$logdir"
adb_session shell am instrument -w -r -e class "$test" -e mojingRecovery seed "$runner" > "$logdir/seed.txt" 2>&1 &
job=$!
while ! grep -q MOJING_COMMITTED "$logdir/seed.txt"; do
    if ! kill -0 "$job" 2>/dev/null; then
        cat "$logdir/seed.txt"
        exit 1
    fi
    sleep 1
done
echo "已确认两侧编辑提交，正在停止测试进程"
adb_session shell am force-stop cn.mojing
wait "$job" || true
adb_session shell am instrument -w -r -e class "$test" -e mojingRecovery verify "$runner" | tee "$logdir/reopened.txt"
grep -q 'OK (1 test)' "$logdir/reopened.txt"
echo "重开后已核对文档、页码、视口、笔迹和摘录"
