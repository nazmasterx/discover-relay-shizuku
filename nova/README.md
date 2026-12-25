# Nova Panel · 0.6.1 test

An independent, single-APK companion for Nova Launcher. No root, debugging or Shizuku setup on the phone. The standalone Gradle module does not compile the upstream relay. It uses the Gradle wrapper in the parent repository and the MIT-licensed community [overlay interfaces](https://github.com/FrontLines/nova-rediscovery-companion/tree/3c342674060db7048b00f4c678bc81c6a7a45673/app/src/main/aidl/com/google/android/libraries/launcherclient). See [licence](LICENSE-overlay.txt).

### Which feed?

| Setting | What you see |
| --- | --- |
| Google app (default) | A loading preview tracks the drag. The panel settles to full width, then opens Google’s app. Your account stays with Google. The app can resume its last screen. There are no live native cards during a partial swipe. |
| Discover on the web | The mobile google.com homepage in a sliding panel. You may only see search. This session is separate from Chrome and the Google app. |
| Google News UK | A sliding UK news page. This is a different product, only used if selected. |

### The slide

On the Google app setting, a noninteractive light or dark loading preview follows your finger. Reverse your swipe before releasing to cancel. The final motion uses remaining distance and recent velocity, and respects disabled system animators. There are no captured screens or cached stories. The preview is drawn locally using Android graphics and the installed app icon.

Google opens only after a committed swipe reaches full width. The companion asks Android to skip a second opening animation and use a plain starting window on Android 13 or later. The OS and Google control the actual transition, the screen that resumes and the subsequent Back gesture. A cold launch can still show a splash screen or delay. The Google app runs in its own task.

### After release

Keep **Google app** selected. Set **After release** to **Standard** first. The preview stays opaque as the slide settles. Nova Panel requests a frame submission callback on its own window before launching Google, with a short fallback if that callback is unavailable. Android gives this companion no signal for Google's first drawn frame, so the reveal runs on a timer after the launch request. It continues through an ordinary Nova pause. Lock, detach or a new press dismiss the panel.

| Setting | Opaque hold | Fade | Use |
| --- | ---: | ---: | --- |
| Quick | 24 ms | 72 ms | Google is usually already open |
| Standard | 84 ms | 96 ms | Start here |
| Longer | 150 ms | 108 ms | A flash is still visible when Google starts cold |

The timer changes the time that the preview stays visible. Google starts at the same point in the swipe in each mode. With Android animations disabled the preview clears after 52 ms without fading. A very slow cold launch or an early window detach can still show an interruption. No Google screen or account information is sampled.

### Setup

1. Save the old companion installer and remember your feed choice. These builds share an application ID and have different test keys. Upgrading from v0.6 requires removing just the old companion, which also removes that companion’s preferences and web data. Leave Nova Check installed if you like. To go back, remove only Nova Panel 0.6.1 and reinstall the saved v0.6 APK. Never uninstall Nova Launcher or clear its data. Revoke previous Shizuku approvals you no longer use.
2. Install the test APK, open Nova Panel, and choose your source. After granting the permission below, drag the green practice button from the left. Tap it to test a full launch.
3. The swipe panel needs **Appear on top** (display over other apps). This is a powerful permission. Grant it only if you trust this test build. To remove it, use Android Settings → Apps → Special access → Appear on top.
4. In Nova Settings select Google under Feed page. Restart Nova. Swipe right from the first page. With infinite scrolling, try Edge swipe. If a swipe gesture was mapped directly to Google, remove that conflicting mapping to test the companion.
5. Confirm an aborted swipe stays home. Try ten full swipes, rotation, screen lock and returning from an article. After switching sources, the next swipe loads your choice. Nova Panel shows local counts and status. A connected window does not prove the feed loaded.

### Privacy and performance

No background polling, boot receiver, accessibility service, analytics, microphone or Google credentials. The enabled web option can contact Google to warm the selected page on attachment. The browser keeps its own site data, which can be removed with Android's Clear storage for Nova Panel. Authentication and articles belong in an external app. No account session is transferred into the panel. Do not enter your Google password in the overlay.

The gesture path coalesces updates through Choreographer, translates a hardware-accelerated view, and uses recent velocity to settle a swipe. Android chooses the actual refresh rate. Counts of long intervals between animation callbacks include gaps in input. They are not an FPS benchmark. A closed web page can retain its scroll position for three minutes unless detached or trimmed by Android. A new window may start at the top.

### Build and test

From the repository root use JDK 17 and SDK 36 with `bash relay/gradlew -p nova assembleDebug assembleDebugAndroidTest`. The [CI job](../.github/workflows/nova.yml) runs plain Java tests, verifies signing, checks the permission list and exercises the same signed APK on disposable Android 15 and 17 Play emulators. The test-only APK captures the setup and intermediate swipe over the local settings screen. It checks the Google foreground app by package name. No test code is in the regular APK. The emulator script is for a fresh CI runner only. It exercises the companion, not Nova's proprietary launcher, Google personalisation or Samsung hardware. Each CI build uses a disposable debug key. This is an unofficial prototype and has no affiliation with Nova or Google.
