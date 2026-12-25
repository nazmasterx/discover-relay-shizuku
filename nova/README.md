# Nova Native 0.4

Experimental launcher client for Google's own Discover overlay. Neither build starts a Google activity, displays web content, simulates stories or uses a privileged service. No permissions requested. If Google declines to provide the panel, the app stops. A current retail phone may well decline it, even when Discover works in the Google app.

The original Relay code lives separately under [relay](../relay). Only its Gradle wrapper is used. The two launcher overlay AIDL files are from [Nova Rediscovery Companion](https://github.com/FrontLines/nova-rediscovery-companion/tree/3c342674060db7048b00f4c678bc81c6a7a45673/app/src/main/aidl/com/google/android/libraries/launcherclient), under the [MIT licence](LICENSE-overlay.txt). Protocol reference [Lawnchair LauncherClient](https://github.com/LawnchairLauncher/lawnchair/blob/1ca9f981d8a37955118801e244d944262ae44274/lawnchair/src/com/google/android/libraries/launcherclient/LauncherClient.java). Independent project with no Google or Nova endorsement.

## Start here

Install **Nova Native Check** alone. It can coexist with an existing companion. Open it, tap **Run check** and leave it in the foreground for up to 15 seconds. It uses its own Android package, UID and window. If Google reports an attached panel, tap **Preview Discover**. Only seeing live, scrollable stories confirms the preview. The checker reads no story contents and stores no account data. It can be uninstalled after testing.

| Result | Meaning |
| --- | --- |
| Google declined the connection | The Google service returned an empty binding. Keep your current setup. |
| Native service unavailable or connection denied | Android could not bind the Google service. Keep your current setup. |
| No panel response | The service connected but did not confirm attachment in time. |
| Native panel attached | Google indicated the test window is attached. Verify by previewing stories. |

The two apps have distinct identities. Even a successful preview does not guarantee Nova will receive a panel. The widget list is for information only.

## Optional Nova test after a successful preview

**Nova Native** is the companion, and works independently of the checker. It occupies Nova's required companion package slot. Each CI run has a fresh debug signing key. Keep the old installer before removing the old companion if Android requires it. Never uninstall Nova Launcher or Prime, or clear their data. To revert, remove only Nova Native, reinstall the prior companion and restart Nova.

1. Select Google on the Feed page in Nova Settings and restart Nova. Swipe right from the leftmost page. If using infinite scroll, test with Edge swipe.
2. Check that live cards track the finger, reverse a partial swipe, scroll through stories, open one and go back. Repeat after locking and rotating. The companion's own test checks the service connection only. Nova's existing session takes precedence.
3. If the feed stays blank, check the Google version, diagnostic and Nova session status. A sent window or swipe count does not establish that stories rendered. No personal feed screenshot or account logs needed.

Nova's UID is checked before accepting overlay calls. The client uses its own UID for Google's exported service. Nova's window and callback are passed through unchanged. Only the latest window and activity state are replayed after connection. Gestures are never replayed. A rejected connection stays closed until Nova unbinds. No search or microphone actions.

## Build and test

Run from the repository root with JDK 17 and Android SDK 36.

```sh
bash relay/gradlew -p nova assembleDebug
```

The [workflow](../.github/workflows/nova.yml) tests window lifecycle, verifies APK signatures and zero permissions, and exercises both apps on fresh Android 15 and 17 Google Play emulators. It initiates a preview only if Google reports an attached test window. These checks can pass when access is declined. See the diagnostic output and emulator screenshots for actual results. They do not run Nova, use a signed-in account or measure frame times on a physical phone.
