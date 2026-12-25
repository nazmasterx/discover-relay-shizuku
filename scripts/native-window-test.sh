#!/usr/bin/env bash
# Isolated integration fixture. Only the test environment gets this pair of apps.
# Two different UIDs, the normal companion binder and Google's own overlay.
# No Nova package or personal account is present. Never publish fixture APKs.
set -euo pipefail
test "${GITHUB_ACTIONS:-}" = true
test "${RUNNER_ENVIRONMENT:-}" = github-hosted
fixture=$(mktemp -d)
trap 'rm -rf -- "$fixture"' EXIT
cp -R nova LICENSE "$fixture/"
(
cd "$fixture"
python3 - <<'PY'
from pathlib import Path
java = Path("nova/src/main/java/dev/novaclient")
def change(path, old, new):
    src = path.read_text()
    if src.count(old) != 1:
        raise ValueError(f"Incompatible test source in {path}")
    path.write_text(src.replace(old, new))

# The test companion accepts only the checker as its client. It uses its own
# package and UID when talking to Google. No changes to NovaService itself.
change(java/"Provider.java", 'NOVA = "com.teslacoilsw.launcher"',
       'NOVA = "dev.novaclient.check"')
change(Path("nova/src/main/AndroidManifest.xml"), '<package android:name="com.teslacoilsw.launcher" />',
       '<package android:name="dev.novaclient.check" /><package android:name="com.teslacoilsw.launcherclientproxy" />')
link = java/"NativeLink.java"
change(link, '    private int api = 1;', '''    private int api = 1;
    private boolean testHost() { return "dev.novaclient.check".equals(context.getPackageName()); }
    private static final String PROXY = "com.teslacoilsw.launcherclientproxy";''')
change(link, '        main.postDelayed(timeout, 6500);', '''        if (testHost()) {
            request.setPackage(PROXY).setComponent(new ComponentName(PROXY, PROXY + ".GoogleOverlayProxyService"));
        }
        main.postDelayed(timeout, 6500);''')
change(link, '!Provider.GOOGLE.equals(name.getPackageName())',
       '!(testHost() ? PROXY : Provider.GOOGLE).equals(name.getPackageName())')
change(link, 'int apiVersion() { return api; }', 'int apiVersion() { return testHost() ? 7 : api; }')

# Exercise manual scroll, partial reversal and open through the test connection.
# Hold at each step long enough to take independent screenshots in the emulator.
screen = java/"StatusActivity.java"
change(screen, '            panel.openOverlay(1);', '''            panel.startScroll();
            for (int i = 1; i <= 30; i++) {
                final int step = i;
                main.postDelayed(() -> drag(step * 0.016f, false), 12L * i);
                main.postDelayed(() -> drag((30 - step) * 0.016f, step == 30), 3400L + 12L * i);
            }
            main.postDelayed(() -> {
                try {
                    if (panel != null) panel.openOverlay(1);
                } catch (RemoteException e) { throw new IllegalStateException(e); }
            }, 6700);''')
change(screen, '            main.postDelayed(noScroll, 4500);','            main.postDelayed(noScroll, 10500);')
change(screen, '    private void preview() {', '''    private void drag(float progress, boolean end) {
        if (panel == null) return;
        try {
            panel.onScroll(progress);
            if (end) panel.endScroll();
        } catch (RemoteException e) { throw new IllegalStateException(e); }
    }
    private void preview() {''')
change(screen, '                if (Binder.getCallingUid() != googleUid || !Float.isFinite(progress)) return;', '''
                if (Binder.getCallingUid() != googleUid || !Float.isFinite(progress)) return;
                Log.i("NovaNative", "Google progress " + progress);''')

# Keep the exact UI tests, adding a positive assertion for the cross-app path.
test = Path("nova/test.sh")
# The system splash window can have the correct package and an empty FrameLayout.
# Wait for the first real UI hierarchy before locating a control.
change(test, 'if tree.find("node") is not None and tree.find("node").get("package") == package:',
       'if tree.find("node") is not None and tree.find("node").get("package") == package and any(n.get("text") for n in tree.iter("node")):')
change(test,'        time.sleep(5)', '''        for phase, wait in [("partial", 1.35), ("reversed", 3.2), ("full", 3.2)]:
            time.sleep(wait)
            focused(package)
            prefix.with_suffix("." + phase + ".png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
        time.sleep(2.5)
        events = adb("logcat", "-d", "-v", "raw", "--pid=" + pid, "-s", "NovaNative:V")
        progress = [float(line.split()[-1]) for line in events.splitlines() if line.startswith("Google progress ")]
        print("Google callback range", min(progress, default=None), max(progress, default=None))
        print(adb("logcat", "-d", "-v", "raw", "-s", "NovaNative:V"))
        peak = next((i for i, value in enumerate(progress) if 0.46 <= value <= 0.51), None)
        reset = next((i for i, value in enumerate(progress) if peak is not None and i > peak and value <= .02), None)
        if reset is None or "Panel moved" not in events or max(progress[reset:], default=0) < .98:
            raise RuntimeError("Missing a partial swipe, reversal or completed native opening")
        print("Verified Google progress through companion", progress[peak], progress[reset], max(progress[reset:]))''')
change(test,'    if flavor == "check" and logs[-1] == "RESULT: Native panel attached":',
'''    if flavor == "check" and logs[-1] != "RESULT: Native panel attached":
        raise RuntimeError("No native panel available through the companion")
    if flavor == "check":''')
compile(test.read_text().split("<<'PY'\n")[1].rsplit("\nPY", 1)[0], "test.sh", "exec")
PY
)
bash relay/gradlew --no-daemon -p "$fixture/nova" assembleDebug
(
cd "$fixture"
bash nova/test.sh
) || { if [[ -d $fixture/test-results ]]; then cp -R "$fixture/test-results" .; fi; exit 1; }
cp -R "$fixture/test-results" .
