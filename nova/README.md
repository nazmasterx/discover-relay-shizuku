# Nova client for Discover Relay

Experimental Android companion for Nova Launcher. This is an independent compatibility project. It is not endorsed by Nova, Google or Shizuku.

The client connects Nova's direct launcher overlay interface to the two-stage AIDL Bridge interface of a separately installed Discover Relay. It does not need internet, display-over-apps or Shizuku permission. The provider remains a separate trust decision. It runs with the access you have granted it. Review the provider before authorising it.

The stock Relay project stays in [relay](../relay). Build the client separately. The package identity required by Nova occupies the same installation slot as other Nova companions. Android cannot update a differently signed app in place. Keep a copy of your current companion installer before testing. Leave the launcher and its data intact.

## What this build tests

This is a debug companion. Its Android package is `com.teslacoilsw.launcherclientproxy` because Nova binds an explicit component. A fresh CI run uses a new debug signing key. Android will generally require uninstalling a previous test companion first. This has no bearing on Nova Launcher or Prime.

The client accepts overlay transactions from the installed Nova UID only. It connects explicitly to the separately installed provider and checks the SHA-256 of the installed base APK against the [upstream 0.1.0 release](https://github.com/Galgofrit/discover-relay-shizuku/releases/tag/v0.1.0). A rebuilt, split or newer Relay will be rejected. A matching digest identifies the published APK, it does not prove safety. Relay itself exports its bridge independently of this client. This client cannot restrict other callers of that separate service.

The in-memory session keeps only the latest window and activity state while connecting. It never replays a swipe. Voice and search requests are deliberately unsupported. The two overlay AIDL files come from [Nova Rediscovery Companion](https://github.com/FrontLines/nova-rediscovery-companion/tree/3c342674060db7048b00f4c678bc81c6a7a45673/app/src/main/aidl/com/google/android/libraries/launcherclient), see [MIT licence](LICENSE-overlay.txt). The provider-side interface comes from this fork's original relay tree.

## Building

From the repository root with JDK 17 and Android SDK 36 installed:

```sh
bash relay/gradlew -p nova assembleDebug
```

The client is in `nova/build/outputs/apk/debug/`. The [workflow](../.github/workflows/nova.yml) also runs standalone JVM tests, checks signing and permissions and outputs a checksum. It does not run Nova or a physical phone.

## Galaxy verification

1. Confirm that Nova is the default home app. Save the current companion installer. Only remove the old **companion** if you choose to replace it. Keep Nova Launcher, its settings and Prime.
2. With a trusted, already configured provider, install the client. Open **Nova Relay Client (test)** and confirm both apps are recognised. This APK should never ask for Shizuku access or a Google login.
3. In Nova Settings select Google on the Feed page and restart Nova. Infinite scroll requires Edge swipe. Swipe right from the leftmost page. Confirm actual stories load and a partial swipe reverses cleanly.
4. Complete ten swipes, open a story and return, rotate, lock and unlock, then check reconnection after the provider restarts. Record the first failing step, app versions and the client status and counts. No account screenshots or broad logs are needed.
5. **Waiting for Nova** means no accepted overlay request in this process. **Relay bound** means the external bridge was contacted but has not delivered an overlay. **Overlay connected** means a handle arrived, not that Google rendered the feed. Window and swipe counters show requests received from Nova only.
6. To revert, uninstall Nova Relay Client (test), reinstall your prior companion from its trusted source and restart Nova. If you no longer use Relay, revoke its Shizuku authorisation.

The original companion integration, Android lifecycle and third-party feed are not guaranteed by this prototype.
