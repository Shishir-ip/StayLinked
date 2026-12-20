# StayLinked — HANDOFF

## Goal
ONE Android app (`com.shishir.staylinked`) with **Host mode** (spare/home phone: BLE departure detection, motion camera + 10s clips, WebRTC live feed source, WOL, weather tips) and **Companion mode** (carried phone: checklist notifications w/ snooze, live view + controls, clip playback), selectable at first launch and switchable in Settings. Firebase backend (Auth/Firestore/FCM), 3-day clip auto-delete, GitHub releases + private admin dashboard on Vercel.

## Done so far (session 7 — v1.3.1, verified on host via adb)
- **Black live feed FIXED (root cause from logcat)**: `FrameConverter.copyPlane` threw `newPosition > limit` on EVERY frame with the 9:16 crop (padded chroma row strides + per-column position restore overshoot). `fed=0` while analyzer ran → black screen. Rewrote copy to be bounds-safe (explicit position before each write, no per-column restore; chroma x-offset scaled by pixelStride for interleaved planes). **Verified: frames fed 1→150→…→1350 at ~30 fps**, clean start/stop, no crash.
- **Camera HAL crash loop FIXED**: Qualcomm HAL `ubsan: add-overflow` SIGABRT on FHD+9:16+1080p-analysis config → CameraX kept reopening → battery drain + ANR. Added: lighter analysis stream, fatal-error backoff (`onFatalError` → unbind + 60 s cooldown + safe-mode retry), bounded torch calls (`setTorch().get()` no longer blocks forever when HAL dead), auto HD fallback. Camera now closes cleanly after a session.
- **Flash + talk + End-cleanup**: torch re-applied after camera rebind (was dropped); mic transceiver created on demand (hold-to-talk works even if permission granted mid-session); **End button turns off torch + alarm on host** (`onLiveSessionEnd`). Flash verified TORCH/FIRED during live session, off after End.
- **False notifications at home FIXED (user: spam while home)**: motion gate + `motionWatchActive()` now require **sustained** away (`isPersonAwaySustained(key, 30 s)`), not instant verdict — brief signal flaps no longer open camera / fire motion alerts. Heartbeat calls `reconcileCamera()` every 30 s so the threshold is re-evaluated without a state flip. Departure still requires confirmed-home ≥60 s + 10-min cooldown. **Verified: zero new events since install** (last false event predates the fix).
- **Motion noise hardened (user: noise detected as movement)**: `MotionDetector` now requires motion to persist ~3 consecutive frames, ignores whole-frame exposure/white-balance shifts, 1% changed-pixel floor even at max sensitivity.
- **Battery/CPU**: BLE scan LOW_LATENCY→BALANCED (24/7 foreground scan); advertiser BALANCED + medium TX power. Motion already downsampled.
- **Companion advertiser diagnostics (OPPO advertising=false is the CURRENT blocker)**: `CompanionAdvertiser` re-acquires a fresh advertiser instance each retry, 6 s callback-timeout detects OEM silent kills, exposes `lastError` (named errorCode). Watchdog reports `advertising`/`advertiseError`/`locationOn` to Firestore device doc. **Companion (CPH2791) is on v1.3.0 with advertising=false → host receives no BLE signal → presence can't confirm. OPPO MUST update to v1.3.1**; if still false, read `advertiseError` (likely ColorOS battery optimization / location off → user must allow autostart + disable battery optimization for StayLinked on the OPPO).
- **Live view reconnect after network switch FIXED (user: worked once on same Wi-Fi, then "is the phone online?" error after Wi-Fi→data→Wi-Fi)**:
  - Root causes: (a) hub NEVER closed a session on ICE failure — relied on companion writing "ended", but a companion that lost network CAN'T write it → dead pc + camera stuck open accumulated; (b) hub didn't clear a companion's old session on a new offer → retry stacked onto the dead one; (c) companion hard-blocked Start on the lagging `hub.online` flag and never auto-reconnected.
  - `RtcHub`: tracks `sessionCompanion`; on a new offer closes any prior session from the SAME companion (clean slate); ICE FAILED → close + endSession; DISCONNECTED >20 s → close. `close()` cleans the new maps.
  - `RtcCompanion`: DISCONNECTED starts a 12 s timer → if not recovered, stop + "failed" (fresh offer reconnects); full state reset on stop/start.
  - `LiveScreen`: auto-retry failed connection up to 3× (2.5 s apart); ConnectivityManager network callback re-offers when network regains (only from "failed", never an intentionally-ended session); Start no longer hard-disabled by `hub.online` (soft warning instead); clearer "Reconnecting…" message.
  - **Verified on host via synthetic retry test (test-retry.mjs)**: session A answered (693-char SDP, 2 ICE) + frames fed; session B from same companion → hub closed A (status→ended) + answered B + frames resumed. PASS. Camera closes after End, torch off, crash buffer empty.
  - Note: user's Metered key returns HTTP 401 = wrong product (Realtime Messaging, NOT TURN). Same-Wi-Fi works via direct LAN candidates regardless; cross-network needs a real Metered **TURN** key (Settings → Live view).
- Build v1.3.1 (versionCode 8) SUCCESS; installed on host ZY22FMW7XM; clean start, camera closed at home, crash buffer empty, frames flow on live session, clean-slate retry PASS.

## Done so far (session 6 — v1.3.0)
- **Disconnect detection mode** (user request): `PresencePrefs.disconnectMode` (Models.kt); `HubScanner.disconnectMode` — any sighting = PRESENT (confirm 10 s), departure only on signal loss via the screen-aware no-signal timeout (the strong-last-RSSI guard is range-mode-only now). `HubService.applyPresence` sets it + restarts scanner on mode change (mode key suffix `:disconnect`/`:range`). PresenceScreen: "Detection mode" chips (Signal range / Disconnect); dBm slider + calibrate hidden in disconnect mode.
  - **Bug fixed**: mode-string parsing used `substringBefore(":")` which truncated MAC addresses (contain colons) → "invalid device address 9C" crash. Now `removeSuffix(":disconnect").removeSuffix(":range")`. Verified scanner starts with full MAC `9C:AA:5D:27:98:28`, no crash.
- **Motion-detection toggle** (HubHome): camera only opens for Live view when motion watch off; camera stays closed while home/in-range. `HubService.reconcileCamera` gates on live sessions + `isPersonAway()`.
- **Camera HAL hang/ANR fix**: minimum-runtime + restart-gap guards in HubService camera lifecycle (rapid bind/unbind hung the Motorola camera HAL → main-thread ANR).
- **gofile.io clip storage**: `data/GofileClient.kt` (servers→upload→directlinks; guest tokens blocked from directlinks → needs registered account token). `ClipUploader` routes gofile w/ Firebase fallback; `ClipStore` integrity check (missing chunks reported, not hung). Settings → Clip storage (token + firebase/gofile). ClipsScreen download button.
- **TURN relay**: old `openrelay.metered.ca` is DEAD (resolves to 192.0.2.1 placeholder). `TurnPrefs` + Settings → Live view Metered API key setup (free 50 GB/mo, no card; API confirmed). RtcCore builds ICE servers from prefs.
- **Live view**: companion timeout/offline logic hardened; same-Wi-Fi direct P2P, cross-network via configured TURN.
- Build v1.3.0 (versionCode 7) SUCCESS; installed on host ZY22FMW7XM; disconnect-mode scanner start verified, crash buffer empty. Restored user's range mode after test.
- Helper scripts (admin-dashboard/, private repo): set-disconnect.mjs, check-state.mjs, check-events.mjs, inspect-rtc.mjs, toggle-watch.mjs.

## Done so far (session 5 — v1.2.2, verified on host phone via adb)
- **Crash fixes (from real logcat + R8 mapping deobfuscation)**:
  - `HubService$...onDeparture` called ITSELF (Kotlin scope resolution) → StackOverflow on every departure. Fixed with explicit `this@HubService.onDeparture(...)`.
  - WebRTC native abort: `setLocalDescription` inside `onCreateSuccess` callback = re-entrancy. All SDP/ICE ops now posted to the dedicated signaling thread (RtcHub/RtcCompanion rewritten).
  - `core/CrashReporter.kt` added (writes crashes to Firestore `crashes` collection for remote diagnosis).
- **Live view verified end-to-end**: synthetic Firestore offer → hub answered (923-char SDP) + **2 ICE candidates** (host + STUN) + clean teardown. Camera auto-starts on live session.
- **Flash verified at system level** (`dumpsys media.camera`): TORCH/FIRED with camera running AND camera closed (CameraManager fallback in `CameraEngine.setTorch`, real result reporting, retry right after bind).
- **Departure verified end-to-end**: scanner matched OPPO −78 dBm → grace → departure event with real checklist → companion notified. Root cause of earlier silence: **Location was OFF on host** (Android gates BLE scan results on location; OEM quirk despite `neverForLocation`). Enabled via adb; app now warns in Presence setup + notification when location off (`Utils.locationEnabled`).
- **False-notification fixes (user: notified at home + on return)**:
  - Scanner state machine UNKNOWN→PRESENT→AWAY: departure ONLY from confirmed PRESENT (sustained signal > threshold+6 for 20 s). Return-home approach can never depart. UNKNOWN+silence → silent AWAY (motion works, NO reminder).
  - No-signal backstop is screen-aware (90 s screen-on / 240 s screen-off) and stays PRESENT if last RSSI was strong (throttling ≠ departure).
  - Motion alerts + auto-clips gated on `isPersonAway()` — camera silent while person home/unconfirmed.
  - `isPersonAway()` combines MAC key + companion key (phone BLE address rotates; live signal may arrive under companion key).
  - 10-min departure cooldown; calibration margin widened to −12 dB.
  - Companion advertiser watchdog (30 s check, restart if dead, refresh every 5 min) — ColorOS silently kills advertising; **companion phone MUST update to v1.2.2** (still on v1.2.0, its ads are currently dead → host receives no signal).
- **Checklist scheduling**: `Reminder.scheduleEnabled/days/startMinute/endMinute` + `activeNow()`; editor UI with day chips + time pickers in RemindersScreen (e.g. class days 08:00–14:00 → student ID/glasses). Hub filters `reminders.filter { it.enabled && it.activeNow() }`.
- **Registration no longer resets state**: `Repo.registerDevice` writes identity fields only (was merging full POJO → reset cameraEnabled/allowAll/allowed on every launch).
- `DeviceInfo.bleMac` field added (silences Firestore mapper warning).
- **Verified on host (ZY22FMW7XM, moto g stylus 5G 2022, Android 13)**: v1.2.2 installed, service+camera+scanner start clean, watch persists across restart, zero false events since install, crash buffer empty.
- Android 10 install question: minSdk=26 → Android 10 IS supported; failure likely "install unknown apps" permission or old package conflict — needs the exact error text.

## Done so far (session 4 — v1.2.0 SHIPPED)
- **Live view fixed**: root cause from Firestore session inspection — hub answered SDP but sent ZERO ICE candidates because PeerConnection calls ran on a thread pool. `rtc/RtcCore.kt` now has a dedicated signaling HandlerThread; `RtcHub.kt`/`RtcCompanion.kt` marshal all PC calls onto it. Companion has connect timeout + retry UI. HubService starts camera on-demand when a live session is requested.
- **Presence setup (Host)**: new `ui/screens/PresenceScreen.kt` — scan ANY BLE device (companion phone or other), live RSSI + one-tap calibrate, dBm threshold + grace period stored in settings (`Models.kt` Presence fields). `ble/Ble.kt` generic scan. HubHome + MainScaffold nav wired; RemindersScreen threshold moved here.
- **WOL split**: config + guide only in Host mode; Companion shows wake button only → `vm.sendCommand(hub.id,"wol",targetId)` → HubService sends magic packet on its LAN (`WolScreen.kt` rewritten).
- **Admin link scrubbed**: removed from README (now generic "Owner controls"), HANDOFF, and ALL release bodies (v1.0.0/v1.0.1/v1.1.0 PATCHed via API). Admin URL/repo must NEVER appear in committed files or releases.
- **Firebase project renamed** to "StayLinked" via CRM **v3** PATCH `?updateMask=displayName` body `{displayName}` (v1 has no patch; v3 `name` is the resource path — use displayName). Verified.
- **Release v1.2.0 published**: https://github.com/Shishir-ip/StayLinked/releases/tag/v1.2.0 — `StayLinked-v1.2.0.apk` (48,319,363 bytes), versionCode 4, apksigner verified CN=StayLinked SHA-1 BD4A4E52...D279. Updates in place over v1.1.0.

## Done so far (session 3 — v1.1.0)
- **Single-app merge complete**: flavors removed; `core/DeviceRole.kt` (reactive role store), `ui/ModeSelectScreen.kt` (first-launch Host/Companion picker), Settings → Device mode switch (services restart on change). All role consumers (MainScaffold, PermissionGate, screens, BootReceiver, Workers, UpdateChecker) use reactive role.
- **Google login fixed (error 28444)**: root cause was wrong OAuth web client ID in google-services.json. Unified app registered in Firebase (`1:969044253352:android:...` for `com.shishir.staylinked`), SHA-1 `BD4A4E52A4EFD48CC7322CCF8DDD01CC8847D279` registered, config now has correct web client `969044253352-gu15ko4cusbqeqa2svldhvdesognars6.apps.googleusercontent.com`.
- **Admin dashboard login fixed**: `NEXT_PUBLIC_FIREBASE_API_KEY` was missing from Vercel production env (new CLI needs `--type config --value "..." --yes`); added + redeployed; verified key present in live JS bundle. Authorized domain added via Identity Toolkit admin/v2 REST PATCH (worked with SA token — earlier CONFIGURATION_NOT_FOUND was a different endpoint/param issue). **No user console clicks remain.** Admin URL is PRIVATE — never put it in README, releases, or any committed file.
- **Release v1.1.0 published**: https://github.com/Shishir-ip/StayLinked/releases/tag/v1.1.0 with `StayLinked-v1.1.0.apk` (48,319,363 bytes). apksigner verified CN=StayLinked, package `com.shishir.staylinked`, versionCode 3, versionName 1.1.0. UpdateChecker picks unified asset (skips legacy Main/Companion names).
- v1.0.x users must uninstall old apps (different package names) then install v1.1.0 on each phone.
- Backend (unchanged): project `engaged-diode-431410-q0` (repurposed empty 2024 project; quota full). Firestore asia-south1 + rules + indexes; Google + Email/Password auth enabled; clips in Firestore chunks (`data/ClipStore.kt`) w/ 800 MB quota guard + 3-day CleanupWorker (Cloud Storage/TTL need Blaze — avoided). Admin SA key `admin-service-account.json` (gitignored). Admin deployed on Vercel (account githubaccshishir); live URL kept private — do not commit it.

## Remaining
1. **Release v1.3.0 PUBLISHED**: https://github.com/Shishir-ip/StayLinked/releases/tag/v1.3.0 — `StayLinked-v1.3.0.apk` (48,411,071 bytes), versionCode 7, apksigner verified CN=StayLinked.
2. **User: update BOTH phones to v1.3.0.** Companion still on v1.2.2 (fine). For cross-network live view add a free Metered TURN key (Settings → Live view); for gofile clips add a registered gofile token (Settings → Clip storage).
3. **User test needed**: disconnect-mode walk-out (tracked OPPO Find X9 Pro by address wasn't advertising nearby during automated test, so presence confirmation couldn't be observed live — logic + clean start verified). Note: tracking a phone by BLE address is unreliable (address rotates); companion-app signal mode is recommended.
4. Android 10 phone: get exact install error text from user.
5. If user later gets a card: Blaze unlocks Cloud Storage + TTL; ClipStore can be swapped back (not needed).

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
- Project: `C:\Users\SHISHIR\Downloads\StayLinked` (admin: `admin-dashboard/`, separate PRIVATE repo — name/URL kept out of public files)
- SDK: `D:\Android\SDK` (local.properties: `sdk.dir=D:\\Android\\SDK`); build-tools 36.0.0 (apksigner/aapt2)
- Build: `.\gradlew.bat assembleRelease` with `org.gradle.java.home=D:\\Android Studio\\jbr` (JBR 21; JDK 23 too new for AGP 8.7)
- APK out: `app\build\outputs\apk\release\app-release.apk` → copy to `dist\StayLinked-vX.Y.Z.apk`
- Git identity: Shishir-ip <184026365+Shishir-ip@users.noreply.github.com> (repo-local)
- GitHub API auth: `git credential fill` (url=https://github.com) → PAT; never print it. Release script template: `C:\Users\SHISHIR\AppData\Local\Temp\qwenwork\publish-release-110.ps1`
- Firebase project: `engaged-diode-431410-q0`, number 969044253352; owner sishishir182@gmail.com
- Signing: `C:\Users\SHISHIR\.staylinked\release.jks` alias staylinked, props in `keystore.properties` (gitignored)
