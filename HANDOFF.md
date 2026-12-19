# StayLinked — HANDOFF

## Goal
Two Android apps from one codebase (flavors): **StayLinked Main** (spare/home phone: BLE departure detection, motion camera + 10s clips, WebRTC live feed, WOL, weather reminders) and **StayLinked Companion** (carried phone: checklist notifications w/ snooze, live view + controls, clip playback). Firebase backend (Auth/Firestore/Storage/FCM), 3-day clip auto-delete, GitHub release + private admin dashboard on Vercel.

## Done so far
- Environment verified: JDK 23 (`C:\Program Files\Java\jdk-23`), Android Studio JBR (`D:\Android Studio\jbr`), SDK `D:\Android\SDK` (platforms 33–36, build-tools 36), Firebase CLI 15.39.0 (NOT logged in), node 24, git 2.54 (credential manager has Shishir-ip GitHub creds). No gh CLI.

## Next steps (in order)
1. Scaffold Gradle project (AGP 8.7.3 / Kotlin 2.0.21 / Gradle 8.11.1 / Compose, flavors `main` + `companion`), git init + commit.
2. Core app: theme/design system, auth (Google + email), Firestore device registry & pairing, navigation.
3. BLE departure detection + reminders/snooze + FCM.
4. Camera service: motion detect, 10s clips, Storage upload, aspect ratios, quality auto.
5. WebRTC live feed + remote controls (flash/alarm/talk/record/quality).
6. WOL + setup guide; weather reminders (Open-Meteo default, OWM key optional).
7. Update checker (GitHub releases), About, settings, standby screen-off mode.
8. Firebase setup (user runs `firebase login`): project, google-services.json, rules, indexes, TTL, bucket lifecycle 3-day delete.
9. Keystore `C:\Users\SHISHIR\.staylinked\`, signed APKs both flavors, code-verify.
10. Logo/banner, README, GitHub repo create+push, Release with APKs.
11. Private repo `staylinked-admin` (Next.js + Firebase Admin), Vercel deploy (user auth).

## Exact paths / commands / versions
- Project: `C:\Users\SHISHIR\Downloads\StayLinked`
- SDK: `D:\Android\SDK` (local.properties: `sdk.dir=D:\\Android\\SDK`)
- Build: `.\gradlew.bat assembleMainRelease assembleCompanionRelease` with `org.gradle.java.home=D:\\Android Studio\\jbr` (JDK 23 may be too new for AGP 8.7 — use JBR 21)
- Git identity: Shishir-ip <184026365+Shishir-ip@users.noreply.github.com> (repo-local config)
- GitHub API auth: `git credential fill` (url=https://github.com) → PAT for Shishir-ip; never print it.
- Firebase CLI: `firebase login` (opens browser; user authenticates as sishishir182@gmail.com)

## Gotchas
- Firebase Cloud Storage on NEW projects may require Blaze (post-Oct-2024 policy). If blocked, ask user: reuse existing project `studio-5268264207-b21c5` or add card. Free alternative: bucket lifecycle rule (age=3d) handles clip deletion without Cloud Functions.
- Firestore TTL policy on `expiresAt` = free auto-delete of clip metadata.
- PowerShell mangles inline JS/regex — write script files instead.
- Port 5173 reserved on this machine; use 5300+ for dev servers.
- Never run emulator/UI tests unless user asks (token-cost rule). Code-verify + let user test on phone.
- BLE: companion advertises service UUID w/ hashed uid; main scans + smoothed RSSI threshold.
- WebRTC lib: io.github.webrtc-sdk:android (maintained fork), Firestore signaling.