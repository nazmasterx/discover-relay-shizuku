#!/usr/bin/env bash
# Run from the checkout after assembleDebug and assembleDebugAndroidTest.
set -euo pipefail

if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    # An account may already belong to kvm without the current shell having picked it up.
    if [[ ${1:-} != --in-kvm ]] && id -nG "$(id -un)" | grep -qw kvm; then
        exec sg kvm -c "bash nova/smoke.sh --in-kvm"
    fi
    # Run as the same ephemeral CI user in the device group without changing KVM permissions.
    if [[ ${GITHUB_ACTIONS:-} == true && ${1:-} != --in-kvm && -c /dev/kvm && $(stat -c %G /dev/kvm) == kvm ]]; then
        exec sudo -n -u "$(id -un)" -g kvm env ANDROID_HOME="$ANDROID_HOME" JAVA_HOME="$JAVA_HOME" PATH="$PATH" bash nova/smoke.sh --in-kvm
    fi
    echo "Smoke test requires read/write access to /dev/kvm for the runner account." >&2
    exit 1
fi

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:?Android SDK missing}}
export PATH="$sdk/cmdline-tools/latest/bin:$sdk/platform-tools:$sdk/emulator:$PATH"
image='system-images;android-35;google_apis;x86_64'
pkg=com.teslacoilsw.launcherclientproxy
timeout 420 sdkmanager --install emulator platform-tools "$image"
tmp=$(mktemp -d)
export ANDROID_AVD_HOME="$tmp/avd"
avd="nova-smoke-$$"
device=(adb -s emulator-5580)
pid=
owned=false
cleanup() {
    local rc=$?
    set +e
    if (( rc != 0 )); then
        tail -n 25 "$tmp/emulator.log" 2>/dev/null
        if $owned; then
            timeout 8 "${device[@]}" logcat -d -t 60 '*:E' | tail -n 60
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
        echo "API 35 emulator failed to boot within four minutes." >&2
        exit 1
    fi
    sleep 2
done
# Never install an APK or grant an app-op to an unrelated device.
timeout 10 "${device[@]}" emu avd name | tr -d '\r' | grep -Fx "$avd"
owned=true
timeout 10 "${device[@]}" shell wm dismiss-keyguard
timeout 60 "${device[@]}" install -t nova/build/outputs/apk/debug/*.apk
timeout 60 "${device[@]}" install -t nova/build/outputs/apk/androidTest/debug/*.apk
timeout 10 "${device[@]}" shell appops set "$pkg" SYSTEM_ALERT_WINDOW allow
timeout 120 "${device[@]}" shell am instrument -w "$pkg.test/dev.novaclient.Smoke" | tee "$tmp/result"
grep -Fq 'NOVA_SMOKE_PASS' "$tmp/result" || { echo "Smoke success marker missing." >&2; exit 1; }
