# Nova Check 0.5

Independent, foreground-only diagnostic for Android 13 or newer. This is a separate app with its own signing identity and package, dev.novaclient.routecheck. It installs alongside existing Nova companions and the 0.4 checker. It cannot replace Nova or supply a missing feed. The APK requests no permissions.

## On your phone

1. Download **NovaCheck-0.5.apk** from the GitHub Actions run or extract that APK from the backup ZIP. Leave your existing apps in place.
2. Open **Nova Check 0.5** and tap **Run all checks**. Keep the app in front for up to 16 seconds.
3. Tap any result to see details. Use **Copy report** to share only a plain-text diagnostic. If **Preview Discover** appears, you can separately check for real, scrollable stories in the test window. A preview cannot establish whether the Nova companion will be accepted.
4. Pausing cancels in-flight tests and detaches the panel. Completed results stay on screen for review. Use **Run again** to request a new session. Uninstalling the checker does not remove Nova or your companion.

## What the eight results mean

| Test | What the app does |
|---|---|
| Google Discover | Requests the normal Google overlay using its own package and UID. Checks for an attachment callback to its own activity. Google's null binding is reported as declined, separately from no service, timeout or Android denial. |
| Google service | Checks the Google app's public launcher service listing. A listing alone does not imply acceptance. |
| Samsung Media page | Looks for an enabled, exported standard launcher panel advertised by One UI Home. Does not read Samsung's settings or test private interfaces. |
| Other panels | Checks Chrome, Samsung News and Google News. Counts any additional apps advertising the same launcher interface without storing their names or contacting them. |
| Home widgets | Reads picker-visible home widget labels for the five named apps in the current user profile. No widget content, binding or impersonation. A matching label may be unrelated. |
| Activity embedding | Checks public Google and Chrome launcher entries and the Google app's handler for a /discover URL without launching them. Uses Android's declared embedding options, including trusted hosts. Treats unreadable declarations as inconclusive. A match is not proof of a feed. |
| Local surface | Draws our own marker using SurfaceControlViewHost. Does not ask Samsung or Google for a surface. |
| Private display | Creates a temporary private, non-mirroring display without an output surface. Asks Android for launch policy for our activity and Google's public launcher activity. Releases the display. No activity is launched and no input is sent. |

A negative result covers only these public tests and the current profile. It cannot rule out unpublished or partner-only integrations. Google, Samsung or another provider must supply actual interactive content. No web fallback, Shizuku, root, ADB, accessibility service or modified Google app is required on the phone. Android package visibility and split resources can make metadata unavailable.

## Data handling

The report includes model, Android version, selected app versions, widget labels and findings. It contains no account details, device serial number or stories. The app writes it to the system clipboard only when requested. Standard Android clipboard sharing settings still apply. Only short outcome labels go to local debug logs. No analytics, remote uploads or network permission. Google's own service controls its own content and network activity.

## Build

From the repository root, use JDK 17 and Android SDK 36.

```sh
bash relay/gradlew --no-daemon -p diagnostics assembleDebug
```

The project reuses the Gradle wrapper, the icon and MIT-licensed launcher AIDL from this fork. No companion or privileged service code is built. CI checks outcome classification, manifest permissions, package identity, signatures and checksums. It installs the same debug-signed APK on clean Android 15 and 17 Play emulators and exercises the interface twice. See the separate test reports for the actual outcomes, including unavailable or declined providers. Those are valid results of the diagnostic. Emulators do not replace testing on One UI. Each CI build uses a disposable signing key, so a later rebuild may require removal of this checker alone.
