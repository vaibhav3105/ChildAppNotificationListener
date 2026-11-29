# Child App (Notification Listener) — v2

Runs on a child's phone. When a notification arrives from an app the parent has a rule for
(e.g. Google Messages) and its text contains one of the rule's keywords, the message is saved to
Firebase, where the **Parent app** shows it.

## How it works
- **Flutter** draws the screens: sign in, status card, Notification Access, battery, device
  name, reload, log out.
- **Native Android code** does the capturing (`android/app/src/main/kotlin/com/example/forground_app/`):
  - `CaptureListener` — a `NotificationListenerService`. Android keeps it running after the app
    is closed and after reboot, once Notification Access is granted.
  - `RulesSync` — keeps the parent's rules (`users/{uid}.rules`) live, so parent changes apply
    instantly. Follows the Firebase sign-in.
  - `MessageWriter` — saves matches to `data/{uid}/messages` in the format the parent app reads.
  - `StatusStore` — records every step; shown on the status card and in logcat (tag `ChildCapture`).

### Matching
A rule matches when the notification's app equals the rule's `packageName`, the sender contains
the rule's "Message From" (`title`, optional), and the text contains any of the `keys` (empty keys
= everything from that app). Matching ignores upper/lower case. Dismissed notifications, group
summaries and ongoing "working in background" notices are ignored. Each message gets a fixed
document id, so the same notification is never saved twice.

## Firebase data (unchanged from v1, so the existing Parent app works)
- `users/{uid}`: `rules: [{packageName, appName, title, keys[], time}]`,
  `children: [{deviceId, childName}]`
- `data/{uid}/messages/{id}`: `package`, `title`, `content` (base64 text), `time`
  (`yyyy-MM-dd HH:mm:ss.SSSSSS`), `child` (the phone's Device ID)

## Setting up a phone
1. Install the APK and open **Child**.
2. Sign in with the **parent's** account.
3. Turn on **Notification Access**, allow **Battery unrestricted**, set the **Device Name**.
4. The status card turns green: **Capturing · N rules active**.

## Building
- Flutter 3.50.1 (Dart 3.14), Android SDK 36. `android/app/google-services.json` is the Firebase
  config for project `finalnotificationlisterner`.
- `flutter build apk --release --split-per-abi --target-platform android-arm64`
- **Signing:** release builds use the build machine's debug keystore
  (`%USERPROFILE%\.android\debug.keystore`). Updates only install over an existing copy if signed
  with the **same** key — and the key also determines each phone's Device ID. Back it up; never
  commit it.

## Known limit
On Android 15+, the system hides the text of **SMS OTP/verification-code** notifications from
notification-listener apps ("Sensitive notification content hidden"). Those can't be captured by
any app except the default SMS app. Other messages (transfers, debits, balances) work.

## History
v1 (2023) captured inside a Flutter background isolate (`flutter_foreground_task` +
`notification_listener_service`). It stopped silently when the phone lost its Firebase sign-in:
the app trusted a locally saved "logged in" flag, so the background task crashed on a null user
without any visible error. v2 checks the real sign-in state and moved capture to native code.
