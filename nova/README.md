# Nova Relay 0.2 · integrated test build

One companion APK bundles the existing Discover Relay implementation. No separate Discover Relay installation is used. This is independent experimental software, unaffiliated with Nova, Google and Shizuku. A successful build does not establish phone compatibility.

## Choose your experience

**No Shizuku.** The easiest route requires no companion. In Nova select Feed page → None and, if available, Gestures & inputs → Swipe right → Apps → Google. This opens Google's app, which can resume the last screen. The companion also offers an Open Google button that does not require permission. Neither option embeds the native panel. The companion does not initiate background app launches or ask for a Google login.

**Native panel.** On a stock Galaxy this mode still requires a running, separately installed Shizuku service. It grants broad access to this debug build. Only authorise software you trust. No access is requested on startup. The app uses Shizuku only for the relay mode. After a reboot, the service normally needs starting again.

1. Save the old companion installer. This app occupies the same package slot as other Nova companions, including 0.1. A different signing key requires removing only the old companion. Leave Nova Launcher, Prime and launcher data intact.
2. Install the test APK and open **Nova Relay (test)**. For native mode only, check the status and choose **Request Shizuku access** if you accept the permission. You can revoke access through Shizuku. The separate old Discover Relay is redundant. Revoke its access and remove it if nothing else needs it.
3. In Nova select Google on the Feed page. Restart Nova and swipe right from the first page. With infinite scroll, use Edge swipe.
4. Check for actual stories. Try a cancelled swipe and ten full swipes, open an article, return, rotate and lock/unlock. Check recovery after Shizuku restarts. The connection status and counts only show what reached this process. They reset on process exit. If it fails, report the first failure, status and app versions without personal content.
5. Revert by revoking access, removing this companion, and restoring your previous companion or gesture. Do not reset the launcher.

## Design and verification

The client receives the Nova overlay interface, checks the calling UID and uses the original relay manager in-process. There is no exported general bridge or external provider APK check. Only the current callback can supply the session. It replays the latest window and activity state after a reconnect. It never replays gestures. Voice and search are unsupported.

From the repo root with JDK 17 and Android SDK 36, run `bash relay/gradlew -p nova assembleDebug`. The [workflow](../.github/workflows/nova.yml) runs standalone JVM lifecycle tests, builds the APK, checks its manifest and signature, and outputs a SHA-256 digest. CI uses disposable debug signing keys.

The [original Relay sources](../relay) are unchanged. See [notices](NOTICE.txt), [Apache 2.0](../LICENSE) and [MIT](LICENSE-overlay.txt). The two overlay AIDL files are from [Nova Rediscovery Companion](https://github.com/FrontLines/nova-rediscovery-companion/tree/3c342674060db7048b00f4c678bc81c6a7a45673/app/src/main/aidl/com/google/android/libraries/launcherclient).
