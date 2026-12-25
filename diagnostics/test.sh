#!/usr/bin/env bash
# Run from the checkout after placing the release candidate in out/.
set -euo pipefail

# Only configure the disposable hosted runner. Use GitHub's documented KVM
# group and stay unprivileged for all SDK, emulator and application operations.
if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    if [[ ${1:-} != --in-kvm && -c /dev/kvm && ${RUNNER_ENVIRONMENT:-} == github-hosted && ${GITHUB_ACTIONS:-} == true ]]; then
        if ! id -nG "$(id -un)" | grep -qw kvm; then
            sudo -n usermod -aG kvm "$(id -un)"
        fi
        exec sg kvm -c 'bash diagnostics/test.sh --in-kvm'
    fi
    echo "No emulator acceleration available on this runner." >&2
    exit 1
fi

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK missing}}
export PATH="$sdk/cmdline-tools/latest/bin:$sdk/platform-tools:$sdk/emulator:$PATH"
case "${NOVA_TEST_API:-35}" in
    35) image='system-images;android-35;google_apis_playstore;x86_64' ;;
    37) image='system-images;android-37.0;google_apis_playstore;x86_64' ;;
    *) exit 2 ;;
esac
echo "Testing on $image"
timeout 420 sdkmanager --install emulator platform-tools "$image" >/dev/null
tmp=$(mktemp -d)
export ANDROID_AVD_HOME="$tmp/avd"
avd="novacheck-$$"
device=(adb -s emulator-5580)
pid=
owned=false
cleanup() {
    local rc=$?
    set +e
    if (( rc != 0 )); then
        tail -n 25 "$tmp/emulator.log" 2>/dev/null
        if $owned; then
            timeout 8 "${device[@]}" logcat -d -s AndroidRuntime:E NovaCheck:V | tail -n 60
        fi
    fi
    if $owned; then timeout 8 "${device[@]}" emu kill; fi
    if [[ -n "$pid" ]]; then
        kill "$pid" 2>/dev/null
        timeout 10 tail --pid="$pid" -f /dev/null || kill -KILL "$pid" 2>/dev/null
        wait "$pid" 2>/dev/null
    fi
    rm -rf -- "$tmp"
    exit "$rc"
}
trap cleanup EXIT
mkdir -p "$ANDROID_AVD_HOME"
echo no | avdmanager create avd -n "$avd" -k "$image" -d pixel_6
adb start-server
emulator -avd "$avd" -port 5580 -accel on -gpu swiftshader -no-window \
    -no-audio -no-snapshot -no-boot-anim -camera-back none -camera-front none \
    >"$tmp/emulator.log" 2>&1 &
pid=$!
deadline=$((SECONDS + 240))
until timeout 5 "${device[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' | grep -Fx 1; do
    if ! kill -0 "$pid" 2>/dev/null || (( SECONDS >= deadline )); then
        echo "Play emulator failed to boot within four minutes." >&2
        exit 1
    fi
    sleep 2
done
# Never install an APK on an unrelated device.
timeout 10 "${device[@]}" emu avd name | tr -d '\r' | grep -Fx "$avd"
owned=true
timeout 10 "${device[@]}" shell getprop ro.build.version.sdk | tr -d '\r' | grep -Fx "${NOVA_TEST_API:-35}"
timeout 10 "${device[@]}" shell wm dismiss-keyguard
# No test instrumentation, permissions, app-ops, accounts or launcher setup.
if [[ ${NOVA_TEST_API:-35} == 37 ]]; then
    timeout 10 "${device[@]}" shell cmd uimode night yes
fi
python3 -B - "${NOVA_TEST_API:-35}" "${device[2]}" <<'PY'
from pathlib import Path
import re
import subprocess
import sys
import time

import xml.etree.ElementTree as ET

api, serial = sys.argv[1:]
out = Path("test-results")
out.mkdir(exist_ok=True)
activity = "dev.novaclient.StatusActivity"

def adb(*args, binary=False, timeout=20):
    result = subprocess.run(["adb", "-s", serial, *args], check=True,
                            stdout=subprocess.PIPE, timeout=timeout)
    return result.stdout if binary else result.stdout.decode().strip()

def focused(package):
    for attempt in range(5):
        data = adb("shell", "dumpsys", "activity", "activities")
        resumed = [line for line in data.splitlines() if re.search(
            "topResumedActivity|mResumedActivity|ResumedActivity|mFocusedApp", line)]
        if any(f"{package}/{activity}" in line for line in resumed):
            return
        time.sleep(0.5)
    raise RuntimeError(f"Expected our activity to be in the foreground. Found {resumed[:4]}")

def examine(package, path):
    remote = "/sdcard/nova-check.xml"
    for attempt in range(3):
        try:
            adb("shell", "rm", "-f", remote)
            adb("shell", "uiautomator", "dump", remote)
            xml = adb("exec-out", "cat", remote, binary=True)
            tree = ET.fromstring(xml)
            if tree.find("node") is not None and tree.find("node").get("package") == package and any(n.get("text") for n in tree.iter("node")):
                break
        except (ET.ParseError, subprocess.SubprocessError):
            pass
        time.sleep(0.7)
    else:
        raise RuntimeError("Status screen absent from UI tree")
    nodes = [node for node in tree.iter("node") if node.get("package") == package]
    focused(package)
    path.write_bytes(xml)
    return nodes

package = "dev.novaclient.routecheck"
prefix = out / ("api" + api)
apk = Path("out/NovaCheck-0.5.apk")
print(adb("install", "-t", str(apk), timeout=60))
print(adb("shell", "am", "start", "-W", "-n", f"{package}/{activity}"))
pid = adb("shell", "pidof", package)
if not pid.isdigit():
    raise RuntimeError("No checker process")
def logs():
    return adb("logcat", "-d", "-v", "raw", "--pid=" + pid, "-s", "NovaCheck:V")
def wait_for(result, count=1):
    deadline = time.monotonic() + 38
    while time.monotonic() < deadline:
        if logs().count(result) >= count:
            return
        time.sleep(.5)
    raise RuntimeError("Missing app result " + result + " in " + logs())
def tap_button(nodes, expected):
    for node in nodes:
        if node.get("text","").lower() != expected.lower() or node.get("clickable")!="true":
            continue
        x,y,r,b = map(int, re.findall(r"-?\d+",node.get("bounds")))
        if x >= 0 and y >= 0 and r > x and b > y and node.get("enabled")=="true":
            focused(package)
            adb("shell", "input", "tap", str((x+r)//2), str((y+b)//2))
            return
    raise RuntimeError("Missing control " + expected)
def capture(suffix):
    focused(package)
    png = adb("exec-out","screencap","-p",binary=True)
    if not png.startswith(b"\x89PNG"):
        raise RuntimeError("Invalid screenshot")
    prefix.with_suffix(suffix + ".png").write_bytes(png)

before=examine(package, prefix.with_suffix(".start.xml"))
capture(".start")
tap_button(before, "Run all checks")
wait_for("COMPLETE 8 ")
after=examine(package, prefix.with_suffix(".result.xml"))
capture(".result")
print(logs(), flush=True)
expected=["Google Discover", "Google service", "Samsung Media page", "Other panels",
          "Home widgets","Activity embedding","Local surface","Private display"]
for i,title in enumerate(expected, start=1):
    if f"CHECK {i} {title} / " not in logs():
        raise RuntimeError("Missing diagnostic " + title)
tap_button(after,"Copy report")
wait_for("COPIED 8")
# Let Android's standard clipboard notice disappear.
time.sleep(3)
tap_button(after,"Run again")
wait_for("COMPLETE 8 ",2)
again=examine(package,prefix.with_suffix(".again.xml"))
tap_button(again,"Copy report")
wait_for("COPIED 8",2)
time.sleep(3)
adb("shell","input","swipe","520","1820","520","525","460")
time.sleep(1)
capture(".detail")
focused(package)
text = "\n".join(node.get("text") for node in after if node.get("text"))
print(text,flush=True)
prefix.with_suffix(".txt").write_text(logs() + "\n" +text)
print("Verified eight results, repeat run, foreground identity and two clipboard writes")
PY
