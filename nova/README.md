# Nova Panel · 0.3 test

An independent, single-APK companion for Nova Launcher. No root, debugging or Shizuku setup on the phone. The standalone Gradle module does not compile the upstream relay. It uses the Gradle wrapper in the parent repository and the MIT-licensed community [overlay interfaces](https://github.com/FrontLines/nova-rediscovery-companion/tree/3c342674060db7048b00f4c678bc81c6a7a45673/app/src/main/aidl/com/google/android/libraries/launcherclient). See [licence](LICENSE-overlay.txt).

### Which feed?

| Setting | What you see |
| --- | --- |
| Google app (default) | The swipe opens Google's app on release. Your account stays with Google. The app can resume its last screen. There are no live native cards during a partial swipe. |
| Discover on the web | The mobile google.com homepage in a sliding panel. You may only see search. This session is separate from Chrome and the Google app. |
| Google News UK | A sliding UK news page. This is a different product, only used if selected. |

If all you want is a shortcut, Nova can also open Google on a right swipe without installing this APK. Choose None on the Feed page, then assign the gesture in Nova if your version supports it.

### Setup

1. Save the old companion installer before changing anything. Multiple companions use the same package ID. Uninstall only the old companion if needed. Never uninstall Nova Launcher or clear its data. Revoke previous Shizuku approvals you no longer use.
2. Install the test APK, open Nova Panel, and choose your source. The Google app option can be tested immediately. Web sources have a Preview button once overlay permission is granted.
3. The swipe panel needs **Appear on top** (display over other apps). This is a powerful permission. Grant it only if you trust this test build. To remove it, use Android Settings → Apps → Special access → Appear on top.
4. In Nova Settings select Google under Feed page. Restart Nova. Swipe right from the first page. With infinite scrolling, try Edge swipe. If a swipe gesture was mapped directly to Google, remove that conflicting mapping to test the companion.
5. Confirm an aborted swipe stays home. Try ten full swipes, rotation, screen lock and returning from an article. After switching sources, the next swipe loads your choice. Nova Panel shows local counts and status. A connected window does not prove the feed loaded.

### Privacy and performance

No background polling, boot receiver, accessibility service, analytics, microphone or Google credentials. The enabled web option can contact Google to warm the selected page on attachment. The browser keeps its own site data, which can be removed with Android's Clear storage for Nova Panel. Authentication and articles belong in an external app. No account session is transferred into the panel. Do not enter your Google password in the overlay.

The gesture path coalesces updates through Choreographer, translates a hardware-accelerated view, and uses recent velocity to settle a swipe. Android chooses the actual refresh rate. Counts of long intervals between animation callbacks include gaps in input. They are not an FPS benchmark. A closed web page can retain its scroll position for three minutes unless detached or trimmed by Android. A new window may start at the top.

### Build and test

From the repository root use JDK 17 and SDK 36 with `bash relay/gradlew -p nova assembleDebug assembleDebugAndroidTest`. The [CI job](../.github/workflows/nova.yml) runs plain Java tests, verifies signing, checks the permission list, and runs a window test on a disposable Android emulator. The emulator script is for a fresh CI runner only. It exercises the companion, not Nova's proprietary launcher, Google personalisation or Samsung hardware. Each CI build uses a disposable debug key. This is an unofficial prototype and has no affiliation with Nova or Google.
