# StayLinked — HANDOFF

## Goal
Two Android apps from one codebase (flavors): **StayLinked Main** (spare/home phone: BLE departure detection, motion camera + 10s clips, WebRTC live feed, WOL, weather reminders) and **StayLinked Companion** (carried phone: checklist notifications w/ snooze, live view + controls, clip playback). Firebase backend (Auth/Firestore/Storage/FCM), 3-day clip auto-delete, GitHub release + private admin dashboard on Vercel.

## Done so far (session 2 — COMPLETE except 1 console click)
- Firebase login done. CLI config at `$XDG_CONFIG_HOME/configstore/firebase-tools.json` (QwenWork shell sets XDG per session).
- Project: repurposed EMPTY `engaged-diode-431410-q0` (quota full; zero prior data). Apps: main `1:969044253352:android:190011d4745f0c72b1009d`, companion `1:969044253352:android:a6fd862350d7258eb1009d`, web `1:969044253352:web:7b0d90400fbebebcb1009d`; SHA1 registered both Android apps.
- Auth Google + Email/Password ENABLED (console). Firestore (default, asia-south1) + rules + sessions index deployed.
- **Cloud Storage impossible on Spark (Blaze/card gate, confirmed by user screenshot)** → clips now stored as base64 chunks in Firestore (`data/ClipStore.kt`): upload/download/delete + 800 MB quota guard; CleanupWorker deletes expired (3 days) + enforces quota. firebase-storage dependency removed; storage.rules deleted; firebase.json firestore-only.
- Admin SA `staylinked-admin@engaged-diode-431410-q0.iam.gserviceaccount.com` + key `admin-service-account.json` (gitignored) + IAM roles. Admin `.env.local` written; **Vercel deployed: https://staylinked-admin.vercel.app** (account githubaccshishir; all 8 env vars set incl. NEXT_PUBLIC_FIREBASE_API_KEY; /api/overview returns 401 unauth = server healthy).
- **Releases published**: v1.0.0 (Storage-based, superseded) and **v1.0.1 (current, Firestore clips)** with both signed APKs; apksigner CN=StayLinked SHA-1 bd4a4e52… verified. dist/ has v1.0.1 APKs.
- Admin dashboard updated for Firestore clips (overview headroom vs 1 GiB, recursiveDelete clips).

## Remaining (only these)
1. **USER console click**: Firebase console → Authentication → **Settings** tab → Authorized domains → **Add domain** → `staylinked-admin.vercel.app` (needed for admin Google login; console automation kept losing window focus).
2. User installs v1.0.1 APKs on both phones, signs in same account, tests; report bugs with screenshots.
3. Optional cosmetic: rename project display name to "StayLinked" (console → Project settings → General; REST PATCH returned 404).
4. If user later gets a card: Blaze unlocks Cloud Storage + TTL; ClipStore can be swapped back (not needed).

## Gotchas
- `vercel env add NAME --environment production` (new CLI syntax; old positional args fail).
- Identity Toolkit admin/v2 REST = CONFIGURATION_NOT_FOUND on Firebase-Auth projects → use console UI for auth settings.
- Firestore TTL + GCS bucket creation + Cloud Storage all require Blaze → avoided entirely.
- Console browser automation: QwenWork window steals focus between clicks; re-focus Brave (EnumWindows title *Brave*) immediately before each click.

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