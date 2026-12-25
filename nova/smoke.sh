#!/usr/bin/env bash
# Run from the checkout after assembleDebug and assembleDebugAndroidTest.
set -euo pipefail

# Only configure the disposable hosted runner. Use GitHub's documented KVM
# group and stay unprivileged for all SDK, emulator and application operations.
if [[ ! -r /dev/kvm || ! -w /dev/kvm ]]; then
    if [[ ${1:-} != --in-kvm && -c /dev/kvm && ${RUNNER_ENVIRONMENT:-} == github-hosted && ${GITHUB_ACTIONS:-} == true ]]; then
        if ! id -nG "$(id -un)" | grep -qw kvm; then
            sudo -n usermod -aG kvm "$(id -un)"
        fi
        exec sg kvm -c 'bash nova/smoke.sh --in-kvm'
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
pkg=com.teslacoilsw.launcherclientproxy
timeout 420 sdkmanager --install emulator platform-tools "$image" >/dev/null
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
            timeout 8 "${device[@]}" logcat -d -s AndroidRuntime:E ActivityManager:W | tail -n 90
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
# Never install an APK or grant an app-op to an unrelated device.
timeout 10 "${device[@]}" emu avd name | tr -d '\r' | grep -Fx "$avd"
owned=true
timeout 10 "${device[@]}" shell getprop ro.build.version.sdk | tr -d '\r' | grep -Fx "${NOVA_TEST_API:-35}"
timeout 10 "${device[@]}" shell wm dismiss-keyguard
if [[ ${NOVA_TEST_API:-35} == 37 ]]; then
    timeout 10 "${device[@]}" shell cmd uimode night yes
fi
mkdir -p test-results
timeout 60 "${device[@]}" install -t nova/build/outputs/apk/debug/*.apk
timeout 60 "${device[@]}" install -t nova/build/outputs/apk/androidTest/debug/*.apk
timeout 10 "${device[@]}" shell am start -W -n "$pkg/dev.novaclient.StatusActivity"
# Verify that the first-launch UI is present before starting instrumentation.
timeout 20 "${device[@]}" shell uiautomator dump /sdcard/nova-ui.xml
timeout 10 "${device[@]}" exec-out cat /sdcard/nova-ui.xml > "$tmp/ui.xml"
timeout 10 "${device[@]}" exec-out screencap -p > "test-results/setup-${NOVA_TEST_API}.png"
grep -q 'Swipe right'  "$tmp/ui.xml"
grep -q 'Google app' "$tmp/ui.xml"
timeout 10 "${device[@]}" shell am force-stop "$pkg"
# Finish checking the unprivileged setup screen before granting the temporary
# test permission. The regular APK still requires the user's system approval.
timeout 10 "${device[@]}" shell appops set "$pkg" SYSTEM_ALERT_WINDOW allow
timeout 10 "${device[@]}" shell appops get "$pkg" SYSTEM_ALERT_WINDOW | tee "$tmp/overlay.txt"
grep -q 'allow' "$tmp/overlay.txt"
timeout 120 "${device[@]}" shell am instrument -w "$pkg.test/dev.novaclient.Smoke" | tee "$tmp/result"
grep -Fq 'NOVA_SMOKE_PASS' "$tmp/result" || { echo "Smoke success marker missing." >&2; exit 1; }

grep -Fq 'Google app foreground verified, one launch after full-width settle' "$tmp/result"
timeout 10 "${device[@]}" exec-out run-as "$pkg" cat files/swipe.png > "test-results/swipe-${NOVA_TEST_API}.png"
for png in test-results/*.png; do
    file "$png" | grep -F 'PNG image data'
done
