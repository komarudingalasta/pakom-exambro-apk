# APK–Web integration v1
Code: six uppercase ASCII letters/digits, generated with Web Crypto.
Entry: https://komarudingalasta.github.io/pakkom-exambro/apk-entry.html#CODE
The entry page authenticates with Firebase and performs a server-only document get on apkAccessCodes/{CODE}. No list for students. Rules must enforce active and server-time window. HTTPS destination only, no credentials in URL. Never put destination in APK configuration.
Admin creates codes with transaction collision protection and can revoke. Existing exam collections untouched.
This is a convenience access mechanism, not a secret URL guarantee. Six-character codes require rate limiting for adversarial use; production rollout blocked until abuse controls and rules are verified. No paid services without approval.
APK must not claim successful validation before server response. Existing Link and Web modes unchanged. Test expired, disabled, unknown, offline, collision, unauthorized list and admin writes.

### Native v1 candidate (supersedes RC1 entry)

The native client opens apk-entry.html?native=1#CODE in a cancellable dialog before recording or pinning a session. Only this exact HTTPS document is polled for window.pakkomValidation with version 1, status login, pending, error or ok. Only ok with a valid HTTPS url starts the exam. Server-side rules and a provisioned student account are required. RC1 and missing portals time out without locking. Never deploy the app ahead of the portal.

Web mode is scoped to the official project path. Link and Code restrict main navigation to the exam origin with a forms.gle to docs.google.com/forms/ exception. Test external login and redirection chains individually. This is a WebView navigation guard, not a firewall. External URLs remain extractable. Native JavaScript exit was removed because the bundled web source has no caller and subframes could call the legacy interface. Use the teacher menu to confirm completion. The inherited static teacher PIN remains a release blocker even with local cooldown. Test pinning refusal, offline restore, rotation and supervised exit on hardware. Device Owner is required for managed kiosk guarantees.

Run from the repository root with a JDK

    javac -d /tmp/nav app/src/main/java/id/pakkom/exambro/ExamNavigation.java tests/ExamNavigationTest.java
    java -ea -cp /tmp/nav id.pakkom.exambro.ExamNavigationTest
