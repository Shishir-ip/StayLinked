# StayLinked — HANDOFF

## Goal
Two Android apps from one codebase (flavors): **StayLinked Main** (spare/home phone: BLE departure detection, motion camera + 10s clips, WebRTC live feed, WOL, weather reminders) and **StayLinked Companion** (carried phone: checklist notifications w/ snooze, live view + controls, clip playback). Firebase backend (Auth/Firestore/Storage/FCM), 3-day clip auto-delete, GitHub release + private admin dashboard on Vercel.

## Done so far (session 2)
- Firebase login completed (sishishir182@gmail.com). NOTE: CLI config lives at `$XDG_CONFIG_HOME/configstore/firebase-tools.json` (QwenWork shell sets XDG per session) — NOT ~/.config or APPDATA.
- Project quota full → repurposed EMPTY old project `engaged-diode-431410-q0` (created 2024-08, pre-policy; was "My Project 14296", no data). Firebase added; display-name rename to "StayLinked" pending (PATCH 404, retry with updateMask).
- Android apps registered: main `1:969044253352:android:190011d4745f0c72b1009d`, companion `1:969044253352:android:a6fd862350d7258eb1009d`; SHA1 BD4A4E52… registered on both.
- Real `app/google-services.json` merged (both clients + web oauth client 969044253352-dn9b29k7lholsblvl64v954hj8b93q9k…).
- Auth: Email/Password + Google ENABLED via console UI (browser automation). Identity Toolkit admin/v2 REST does NOT work on Firebase-Auth (non-Identity-Platform) projects → use console for auth config/authorized domains.
- APIs enabled via serviceusage REST: firestore, firebasestorage, storage, iamcredentials.
- Firestore (default) created asia-south1; `firebase deploy --only firestore` OK (rules + sessions composite index). TTL fieldOverrides REMOVED (Blaze-only on Spark).
- Admin SA `staylinked-admin@engaged-diode-431410-q0.iam.gserviceaccount.com` created + key at `admin-service-account.json` (gitignored) + IAM roles (firebase.admin, firebaseauth.admin, datastore.owner, firebasestorage.admin, iam.serviceAccountTokenCreator).
- **RELEASE v1.0.0 PUBLISHED**: https://github.com/Shishir-ip/StayLinked/releases/tag/v1.0.0 with StayLinked-Main-v1.0.0.apk + StayLinked-Companion-v1.0.0.apk (dist/ copies). apksigner verified CN=StayLinked SHA-1 bd4a4e52….
- **PENDING USER BROWSER CLICK**: Storage → Get started → production mode → asia-south1 at console.firebase.google.com/project/engaged-diode-431410-q0/storage (bucket 404 until then). After: `firebase deploy --only storage` + GCS PATCH lifecycle age=3.
- **PENDING**: Vercel deploy of admin-dashboard (needs `vercel login` by user) + env vars + authorized domain add.

## Next steps (in order)
1. User clicks Storage Get started (or reports Blaze prompt). Then deploy storage rules + lifecycle PATCH.
2. Retry project rename: PATCH cloudresourcemanager v1/projects/engaged-diode-431410-q0?updateMask=name {name:"StayLinked"}.
3. Admin: write .env.local from admin-service-account.json + web config (create WEB app via `firebase apps:create WEB`), `vercel login` (user), `vercel --prod`, env vars, add Vercel domain to Auth authorized domains (console).
4. Runtime test on user's phones (he tests; no emulator per his rule).
5. Keep HANDOFF updated + commit each milestone.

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