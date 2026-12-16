#!/usr/bin/env bash
# Run with the dashboard unlocked. Set ANDROID_SERIAL if several devices are attached.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-/tmp/kidguard-$(date +%Y%m%d-%H%M%S).perfetto-trace}
remote=/data/misc/perfetto-traces/kidguard-$$.perfetto-trace
adb get-state
echo 'Waiting for KidGuard to be in the foreground. Unlock it and scroll for 30 seconds.'
until adb shell dumpsys window | grep 'mCurrentFocus.*com.kidguard.app' >/dev/null; do
    adb get-state >/dev/null
    sleep 1
done
echo 'Recording now'
adb shell perfetto -c - --txt -o "$remote" < "$here/config"
adb pull "$remote" "$out"
echo "Saved $out"
"${TRACE_PROCESSOR:-trace_processor}" query -f "$here/summary.sql" "$out" | tee "$out.txt"
