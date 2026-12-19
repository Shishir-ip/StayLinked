# StayLinked — HANDOFF

## Goal
ONE Android app (`com.shishir.staylinked`) with **Host mode** (spare/home phone: BLE departure detection, motion camera + 10s clips, WebRTC live feed source, WOL, weather tips) and **Companion mode** (carried phone: checklist notifications w/ snooze, live view + controls, clip playback), selectable at first launch and switchable in Settings. Firebase backend (Auth/Firestore/FCM), 3-day clip auto-delete, GitHub releases + private admin dashboard on Vercel.

## Done so far (session 3 — v1.1.0 SHIPPED)
- **Single-app merge complete**: flavors removed; `core/DeviceRole.kt` (reactive role store), `ui/ModeSelectScreen.kt` (first-launch Host/Companion picker), Settings → Device mode switch (services restart on change). All role consumers (MainScaffold, PermissionGate, screens, BootReceiver, Workers, UpdateChecker) use reactive role.
- **Google login fixed (error 28444)**: root cause was wrong OAuth web client ID in google-services.json. Unified app registered in Firebase (`1:969044253352:android:...` for `com.shishir.staylinked`), SHA-1 `BD4A4E52A4EFD48CC7322CCF8DDD01CC8847D279` registered, config now has correct web client `969044253352-gu15ko4cusbqeqa2svldhvdesognars6.apps.googleusercontent.com`.
- **Admin dashboard login fixed**: `NEXT_PUBLIC_FIREBASE_API_KEY` was missing from Vercel production env (new CLI needs `--type config --value "..." --yes`); added + redeployed; verified key present in live JS bundle. Authorized domain `staylinked-admin.vercel.app` added via Identity Toolkit admin/v2 REST PATCH (worked with SA token — earlier CONFIGURATION_NOT_FOUND was a different endpoint/param issue). **No user console clicks remain.**
- **Release v1.1.0 published**: https://github.com/Shishir-ip/StayLinked/releases/tag/v1.1.0 with `StayLinked-v1.1.0.apk` (48,319,363 bytes). apksigner verified CN=StayLinked, package `com.shishir.staylinked`, versionCode 3, versionName 1.1.0. UpdateChecker picks unified asset (skips legacy Main/Companion names).
- v1.0.x users must uninstall old apps (different package names) then install v1.1.0 on each phone.
- Backend (unchanged): project `engaged-diode-431410-q0` (repurposed empty 2024 project; quota full). Firestore asia-south1 + rules + indexes; Google + Email/Password auth enabled; clips in Firestore chunks (`data/ClipStore.kt`) w/ 800 MB quota guard + 3-day CleanupWorker (Cloud Storage/TTL need Blaze — avoided). Admin SA key `admin-service-account.json` (gitignored). Admin live: https://staylinked-admin.vercel.app (Vercel account githubaccshishir).

## Remaining
1. **User device test**: install v1.1.0 on both phones → same account → Host on spare, Companion on daily → grant permissions → calibrate dBm at door → walk out → expect checklist notification. Report bugs with screenshots.
2. Optional cosmetic: rename GCP project display name to "StayLinked" (console → Project settings; REST PATCH 404 earlier).
3. If user later gets a card: Blaze unlocks Cloud Storage + TTL; ClipStore can be swapped back (not needed).

## Gotchas
- Firebase CLI config lives at `$XDG_CONFIG_HOME/configstore/firebase-tools.json` (QwenWork shell sets XDG per session) — NOT %APPDATA%.
- `vercel env add NAME --environment production --type config --value "<val>" --yes` (new CLI; piping stdin fails with a JSON prompt).
- Identity Toolkit `admin/v2/projects/{id}/config` GET/PATCH `authorizedDomains` WORKS with admin SA OAuth token (scope cloud-platform). Script: `C:\Users\SHISHIR\AppData\Local\Temp\qwenwork\add-auth-domain.mjs`.
- Credential-protected lines: when copying old scripts from tool output, `[REDACTED]` placeholders are NOT real code — rewrite the actual expression (e.g. git credential fill token extraction).
- Firestore TTL + GCS bucket creation + Cloud Storage all require Blaze → avoided entirely.
- Console browser automation: QwenWork window steals focus; prefer REST APIs over console clicks.
- PowerShell mangles inline JS/regex — write script files instead.
- Never run emulator/UI tests unless user asks. Code-verify + let user test on phone.
- BLE: companion advertises service UUID w/ hashed uid; host scans + smoothed RSSI threshold.
- WebRTC lib: io.github.webrtc-sdk:android (maintained fork), Firestore signaling.

## Exact paths / commands / versions
- Project: `C:\Users\SHISHIR\Downloads\StayLinked` (admin: `admin-dashboard/`, separate private repo `Shishir-ip/staylinked-admin`)
- SDK: `D:\Android\SDK` (local.properties: `sdk.dir=D:\\Android\\SDK`); build-tools 36.0.0 (apksigner/aapt2)
- Build: `.\gradlew.bat assembleRelease` with `org.gradle.java.home=D:\\Android Studio\\jbr` (JBR 21; JDK 23 too new for AGP 8.7)
- APK out: `app\build\outputs\apk\release\app-release.apk` → copy to `dist\StayLinked-vX.Y.Z.apk`
- Git identity: Shishir-ip <184026365+Shishir-ip@users.noreply.github.com> (repo-local)
- GitHub API auth: `git credential fill` (url=https://github.com) → PAT; never print it. Release script template: `C:\Users\SHISHIR\AppData\Local\Temp\qwenwork\publish-release-110.ps1`
- Firebase project: `engaged-diode-431410-q0`, number 969044253352; owner sishishir182@gmail.com
- Signing: `C:\Users\SHISHIR\.staylinked\release.jks` alias staylinked, props in `keystore.properties` (gitignored)
