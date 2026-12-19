# StayLinked — HANDOFF

## Goal
Two Android apps from one codebase (flavors): **StayLinked Main** (spare/home phone: BLE departure detection, motion camera + 10s clips, WebRTC live feed, WOL, weather reminders) and **StayLinked Companion** (carried phone: checklist notifications w/ snooze, live view + controls, clip playback). Firebase backend (Auth/Firestore/Storage/FCM), 3-day clip auto-delete, GitHub release + private admin dashboard on Vercel.

## Done so far
- Environment verified: JDK 23, Android Studio JBR 21 (`D:\Android Studio\jbr`), SDK `D:\Android\SDK`, Firebase CLI 15.39.0 (**login STILL pending — user must complete browser auth in the visible `firebase login` cmd window**), node 24, git (Shishir-ip creds in Credential Manager). No gh CLI.
- Full app written & compiling (commit 6fc2b9e): flavors `hub` (com.shishir.staylinked.main, "StayLinked Main") + `companion` (com.shishir.staylinked.companion, "StayLinked"). All features: BLE RSSI departure + checklists/snooze, CameraX motion clips (aspects/quality/30fps), WebRTC live + flash/alarm/talk/record/quality, WOL+guide, weather rules, update checker, standby, monochrome M3 theme, tablet rail, About.
- Keystore: `C:\Users\SHISHIR\.staylinked\release.jks` (alias staylinked, CN=StayLinked). SHA1: BD:4A:4E:52:A4:EF:D4:8C:C7:32:2C:CF:8D:DD:01:CC:88:47:D2:79
- `assembleHubDebug` + `assembleCompanionDebug` BUILD SUCCESSFUL (code-verified, not runtime-tested).
- Brand assets generated & QA-passed: `assets/logo.png` (B/W links mark), `assets/banner.png` (wordmark+tagline).
- README (full), LICENSE (MIT), firestore.rules, storage.rules, firestore.indexes.json (incl. TTL fieldOverride on clips.expiresAt), firebase.json.
- **GitHub repo LIVE: https://github.com/Shishir-ip/StayLinked** (public, main branch, topics set).
- **Admin dashboard built & pushed: https://github.com/Shishir-ip/staylinked-admin** (PRIVATE). Next.js 14 + firebase-admin, `npm run build` passes. Local: `admin-dashboard/` (own git repo, ignored by outer). Features: overview+free-tier headroom, users list/ban/unban/delete(+data purge), clips browser/delete, FCM broadcast (topic all_users or single uid). Login: Google, server-verified ADMIN_EMAIL.
- `scripts/firebase-setup.mjs` ready: enables Email+Google auth, creates default GCS bucket (asia-south1) + 3-day lifecycle, creates admin SA key → admin-service-account.json, authorized domains. Uses firebase-tools OAuth session from configstore.
- Placeholder `app/google-services.json` — MUST replace before release builds.

## Next steps (in order) — ALL need `firebase login` first
1. `firebase projects:create staylinked-home --display-name "StayLinked"` (try other IDs if taken).
2. `firebase apps:create ANDROID "StayLinked Main" --package-name com.shishir.staylinked.main -P <id>`; same for companion. Register SHA1 above: `firebase apps:android:sha:create <appId> BD4A4E52A4EFD48CC7322CCF8DDD01CC8847D279 -P <id>`.
3. `firebase apps:sdkconfig ANDROID <appId> -P <id>` for both → merge client arrays into app/google-services.json (keep project_info). Extract web oauth client_id (client_type 3).
4. `firebase firestore:databases:create "(default)" --location asia-south1 -P <id>`; `firebase deploy --only firestore,storage -P <id>` (TTL via fieldOverrides).
5. `node scripts/firebase-setup.mjs <projectId> <webClientId>` (auth providers, bucket+lifecycle, SA key).
6. Release builds: `.\gradlew.bat assembleHubRelease assembleCompanionRelease` → copy APKs to `StayLinked-Main-v1.0.0.apk` / `StayLinked-Companion-v1.0.0.apk`; verify cert CN=StayLinked.
7. GitHub release v1.0.0 (API, PAT via git credential fill) with both APKs + notes; set repo social preview to banner (upload via API not supported — skip or use logo as release asset).
8. Admin: create WEB app `firebase apps:create WEB "StayLinked Admin"`, get config → admin-dashboard/.env.local (SA key from admin-service-account.json, ADMIN_EMAIL=sishishir182@gmail.com). `vercel login` (USER AUTH) → `vercel --prod` in admin-dashboard; set env vars via `vercel env add`; add Vercel domain to authorizedDomains (REST PATCH).
9. Update HANDOFF + commit each milestone.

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