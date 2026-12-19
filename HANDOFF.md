# StayLinked — HANDOFF

## Goal
Two Android apps from one codebase (flavors): **StayLinked Main** (spare/home phone: BLE departure detection, motion camera + 10s clips, WebRTC live feed, WOL, weather reminders) and **StayLinked Companion** (carried phone: checklist notifications w/ snooze, live view + controls, clip playback). Firebase backend (Auth/Firestore/Storage/FCM), 3-day clip auto-delete, GitHub release + private admin dashboard on Vercel.

## Done so far
- Environment verified: JDK 23, Android Studio JBR 21 (`D:\Android Studio\jbr`), SDK `D:\Android\SDK`, Firebase CLI 15.39.0 (**login pending — user must complete browser auth**), node 24, git (Shishir-ip creds in Credential Manager). No gh CLI.
- Full app written & compiling (commit 6fc2b9e, 67 files): Gradle 8.11.1/AGP 8.7.3/Kotlin 2.0.21/Compose; flavors `hub` (com.shishir.staylinked.main, label "StayLinked Main") + `companion` (com.shishir.staylinked.companion, label "StayLinked").
- Features implemented: Google+email auth, Firestore device registry/grants, BLE RSSI departure detection (companion advertises UUID 53544159-4c49-4e4b-4544-000000000001 + uid hash; hub scans, EMA smoothing, hysteresis), checklist reminders w/ Yes + auto re-ask snooze, CameraX motion clips (10s default, aspects 16:9/9:16/1:1/4:3, quality auto/SD/HD/FHD, 30fps), Storage upload + 3-day expiry, WebRTC live feed (io.github.webrtc-sdk:android:125.6422.07, Firestore signaling, STUN+openrelay TURN), controls flash/alarm(synth siren)/hold-to-talk/record-to-gallery(MediaCodec NV12)/quality, WOL + guide, Open-Meteo/OWM weather rules, GitHub-release update checker w/ DownloadManager progress+install, standby black clock, monochrome M3 theme light/dark/auto, tablet NavigationRail, About.
- Keystore created: `C:\Users\SHISHIR\.staylinked\release.jks` (alias staylinked, CN=StayLinked); props in repo `keystore.properties` (gitignored).
- `assembleHubDebug` + `assembleCompanionDebug` BUILD SUCCESSFUL (code-verified, not runtime-tested).
- Placeholder `app/google-services.json` (dummy) — MUST be replaced with real config before release builds.

## Next steps (in order)
1. **User completes `firebase login`** (browser, sishishir182@gmail.com).
2. Firebase setup: create project `staylinked` (or reuse existing if Storage needs Blaze), add 2 Android apps (com.shishir.staylinked.main / .companion), download real google-services.json, enable Auth (Google + Email/Password), deploy firestore.rules + indexes, TTL policy on clips.expiresAt, bucket lifecycle age=3d delete, FCM topic all_users.
3. Release builds: `.\gradlew.bat assembleHubRelease assembleCompanionRelease` → rename APKs StayLinked-Main-v1.0.0.apk / StayLinked-Companion-v1.0.0.apk.
4. Logo (B/W) + banner via image gen; full README; GitHub repo Shishir-ip/StayLinked create via API (PAT from `git credential fill`), push, Release v1.0.0 with both APKs.
5. Admin dashboard: private repo Shishir-ip/staylinked-admin (Next.js + Firebase Admin), Vercel deploy (user auth), features: users list/ban/delete, broadcast FCM, storage usage, clips browser, stats.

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