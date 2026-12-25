#!/usr/bin/env bash
# Run from the checkout after assembling the companion and check debug APKs.
set -euo pipefail

# Only configure the disposable hosted runner. Use GitHub's documented KVM
# group and stay unprivileged for all SDK, emulator and application operations.
if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    if [[ ${1:-} != --in-kvm && -c /dev/kvm && ${RUNNER_ENVIRONMENT:-} == github-hosted && ${GITHUB_ACTIONS:-} == true ]]; then
        if ! id -nG "$(id -un)" | grep -qw kvm; then
            sudo -n usermod -aG kvm "$(id -un)"
        fi
        exec sg kvm -c 'bash nova/test.sh --in-kvm'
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
avd="nova-play-$$"
device=(adb -s emulator-5580)
pid=
owned=false
cleanup() {
    local rc=$?
    set +e
    if (( rc != 0 )); then
        tail -n 25 "$tmp/emulator.log" 2>/dev/null
        if $owned; then
            timeout 8 "${device[@]}" logcat -d -s AndroidRuntime:E NovaNative:V | tail -n 60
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
python3 -B - "${NOVA_TEST_API:-35}" "${device[2]}" <<'PY'
from pathlib import Path
import re
import subprocess
import sys
import time
import traceback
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
            if tree.find("node") is not None and tree.find("node").get("package") == package:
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

def run(flavor, package):
    prefix = out / f"api{api}-{flavor}"
    apk, = Path(f"nova/build/outputs/apk/{flavor}/debug").glob("*.apk")
    print(f"\n[{api} {flavor}] {apk}", flush=True)
    print(adb("install", "-t", str(apk), timeout=60))
    print(adb("shell", "am", "start", "-W", "-n", f"{package}/{activity}"))
    pid = adb("shell", "pidof", package)
    if not pid.isdigit():
        raise RuntimeError("Missing status app process")
    nodes = examine(package, prefix.with_suffix(".before.xml"))
    for node in nodes:
        label = node.get("text") or node.get("content-desc") or ""
        if label.strip().casefold() not in {"run check", "check again"}:
            continue
        if node.get("enabled") != "true" or node.get("clickable") != "true":
            continue
        left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds", "")))
        if left >= 0 and top >= 0 and right > left and bottom > top:
            break
    else:
        raise RuntimeError("Visible, enabled Run check button missing")

    def results():
        logs = adb("logcat", "-d", "-v", "raw", "--pid=" + pid, "-s", "NovaNative:V")
        return [line for line in logs.splitlines() if re.match(r"^RESULT:\s+\S", line)]

    prior = len(results())
    focused(package)
    adb("shell", "input", "tap", str((left + right)//2), str((top + bottom)//2))
    deadline = time.monotonic() + 45
    while time.monotonic() < deadline:
        logs = results()
        if len(logs) > prior:
            break
        time.sleep(0.6)
    else:
        raise RuntimeError("No new NovaNative RESULT after tapping Run check")

    # A declined handshake is a valid diagnostic outcome, never proof of a working feed.
    print(logs[-1], flush=True)
    nodes = examine(package, prefix.with_suffix(".after.xml"))
    text = "\n".join(node.get("text") for node in nodes if node.get("text"))
    if not text:
        raise RuntimeError("Status screen has no readable text")
    print(text, flush=True)
    prefix.with_suffix(".txt").write_text(logs[-1] + "\n" + text + "\n")
    image = adb("exec-out", "screencap", "-p", binary=True)
    focused(package)
    if not image.startswith(b"\x89PNG\r\n\x1a\n"):
        raise RuntimeError("Invalid screen capture")
    prefix.with_suffix(".png").write_bytes(image)
    print(adb("logcat", "-d", "-v", "raw", "--pid=" + pid, "-s", "NovaNative:V"))
    if logs[-1].split(": ", 1)[1] not in text:
        raise RuntimeError("Diagnostic does not match the displayed text")
    if flavor == "check" and logs[-1] == "RESULT: Native panel attached":
        button = next(n for n in nodes if n.get("text") == "Preview Discover")
        x, y, r, b = map(int, re.findall(r"-?\d+", button.get("bounds")))
        adb("shell", "input", "tap", str((x+r)//2), str((y+b)//2))
        time.sleep(5)
        focused(package)
        print("After preview request:", adb("logcat", "-d", "-v", "raw", "--pid=" + pid, "-s", "NovaNative:V"))
        prefix.with_suffix(".preview.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))

print("Google app", next((l.strip() for l in adb("shell", "dumpsys", "package",
      "com.google.android.googlequicksearchbox").splitlines() if "versionName=" in l), "missing"))
failures = []
for flavor, package in [("companion", "com.teslacoilsw.launcherclientproxy"),
                        ("check", "dev.novaclient.check")]:
    try:
        run(flavor, package)
    except Exception:
        traceback.print_exc()
        failures.append(flavor)
    finally:
        adb("shell", "am", "force-stop", package)
if failures:
    sys.exit("Failed capability test: " + ", ".join(failures))
PY
