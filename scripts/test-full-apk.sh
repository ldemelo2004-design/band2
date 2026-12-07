#!/usr/bin/env bash
set -euo pipefail
# The complete embedded-model APK is intentionally tested, not an asset-stripped surrogate.
report=app/build/reports/androidTests/direct
mkdir -p "$report"
app=app/build/outputs/apk/debug/app-debug.apk
test=app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
remote=/data/local/tmp/band2-acceptance.apk
cleanup(){
  local code=$?
  trap - EXIT
  timeout 30 adb logcat -d -v threadtime > "$report/logcat.txt" 2>&1 || true
  timeout 20 adb shell rm -f "$remote" || true
  exit "$code"
}
trap cleanup EXIT
test -s "$app"
test -s "$test"
adb wait-for-device
adb devices -l | tee "$report/devices.txt"
df -h | tee "$report/host-storage.txt"
adb shell df -k /data | tee "$report/device-storage.txt"
bytes=$(stat -c%s "$app")
free_kb=$(adb shell df -k /data | tr -d '\r' | tail -1 | awk '{print $4}')
[[ "$free_kb" =~ ^[0-9]+$ ]]
# Staged APK + installed APK + extracted model + reserve.
if (( free_kb * 1024 < bytes * 3 + 536870912 )); then
  echo "Insufficient device storage for full APK and extracted model: $free_kb KiB" >&2
  exit 1
fi
sha256sum "$app" "$test" | tee "$report/apk-sha256.txt"
install_staged(){
  local apk="$1" label="$2"
  echo "Staging $label ($(stat -c%s "$apk") bytes)"
  timeout 900 adb push -Z "$apk" "$remote" 2>&1 | tee "$report/$label-transfer.txt"
  local local_hash remote_hash
  local_hash=$(sha256sum "$apk" | awk '{print $1}')
  remote_hash=$(timeout 180 adb shell sha256sum "$remote" | tr -d '\r' | awk '{print $1}')
  [[ "$local_hash" == "$remote_hash" ]] || { echo "APK transfer checksum mismatch"; exit 1; }
  timeout 600 adb shell pm install -r -t "$remote" 2>&1 | tee "$report/$label-install.txt"
  grep -q '^Success' "$report/$label-install.txt"
  adb shell rm -f "$remote"
}
install_staged "$app" app
install_staged "$test" test
adb shell pm path br.band2.studio | tee "$report/installed-app.txt"
grep -q '^package:' "$report/installed-app.txt"
adb shell pm list instrumentation | tee "$report/instrumentation.txt"
grep -Fq 'br.band2.studio.test/androidx.test.runner.AndroidJUnitRunner' "$report/instrumentation.txt"
# Run all tests. Android instrumentation can exit zero even if JUnit fails.
timeout 1200 adb shell am instrument -w -r br.band2.studio.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | tee "$report/results.txt"
python3 - "$report/results.txt" <<'PY'
import re,sys
s=open(sys.argv[1],encoding="utf-8",errors="replace").read()
required=["parsesRealModelPlan","rejectsOutOfRange","measuredPlanWorksWithoutModel","bundledModelStreamsAndAnswersTwice"]
for name in required:
    if not re.search(r"INSTRUMENTATION_STATUS: test="+re.escape(name)+r"\s*$",s,re.M):
        raise SystemExit("Required test not executed: "+name)
m=re.search(r"\bOK\s*\((\d+) tests?\)",s)
if not m or int(m.group(1))<len(required) or re.search(r"FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_STATUS_CODE:\s*-[23]\b|Process crashed",s):
    raise SystemExit("Android acceptance did not pass")
if not re.search(r"INSTRUMENTATION_CODE:\s*-1\s*$",s,re.M):
    raise SystemExit("Instrumentation did not terminate normally")
print("PASS: complete embedded model APK installed and all required Android tests passed")
PY
