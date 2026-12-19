<div align="center">

<img src="assets/banner.png" alt="StayLinked" width="100%" />

# StayLinked

**Never leave home without what matters.**

Two Android apps that keep you linked to your home — a spare phone watches the house,
your phone gets reminded, alerted and in control.

[![Release](https://img.shields.io/github/v/release/Shishir-ip/StayLinked?style=flat-square&color=black)](https://github.com/Shishir-ip/StayLinked/releases)
[![Platform](https://img.shields.io/badge/platform-Android%208%2B-black?style=flat-square)](https://github.com/Shishir-ip/StayLinked/releases)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-000000?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-000000?style=flat-square&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![Firebase](https://img.shields.io/badge/Firebase-Auth%20%C2%B7%20Firestore%20%C2%B7%20Storage-000000?style=flat-square&logo=firebase&logoColor=white)](https://firebase.google.com)
[![License](https://img.shields.io/badge/license-MIT-black?style=flat-square)](LICENSE)

[Download](#-download) · [Features](#-features) · [Setup](#-setup) · [Build](#-build-from-source) · [Admin](#-admin-dashboard)

</div>

---

## What is StayLinked?

You keep a **spare Android phone at home** running **StayLinked Main**. Your daily phone runs
**StayLinked Companion**. Sign in with the **same account** on both and they link automatically
through your own Firebase project.

When you walk out of the room, the home phone notices your Bluetooth signal fading and asks your
phone: *"Did you take your wallet, keys, charger?"* — with a **Yes** button and an optional
re-ask interval. Meanwhile the home camera watches for motion, records short clips straight to
your phone, and lets you see and control everything live.

## 📱 Download

Grab the latest APKs from **[Releases](https://github.com/Shishir-ip/StayLinked/releases)**:

| App | Install on | APK |
|---|---|---|
| **StayLinked Main** | The spare phone that stays home | `StayLinked-Main-vX.Y.Z.apk` |
| **StayLinked** (Companion) | The phone you carry | `StayLinked-Companion-vX.Y.Z.apk` |

Both apps update themselves: **Settings → Check for updates** (or the automatic update prompt)
downloads with a progress bar and opens the system installer.

## ✨ Features

### 🔔 Leave-home reminders
- Bluetooth **RSSI (dBm) range detection** — set your own threshold, calibrated live on the home phone
- Grace period + hysteresis so brief signal dips don't false-trigger
- Custom checklists (*wallet, keys, ID…*) with a **Yes, I took them** action
- **Re-ask (snooze) interval** — keeps asking until you confirm; set 0 to ask once
- **Weather-aware tips** appended to the reminder: umbrella, water, jacket, sunscreen, wind & storm advisories

### 🎥 Motion camera (home phone)
- Records only when a **person/movement is detected** — adjustable sensitivity & cooldown
- **10-second clips** (5–60 s configurable), sent to your phone and playable in-app
- **Continuous mode** for back-to-back recording while motion persists
- Aspect ratios: **16:9 · 9:16 · 1:1 · 4:3** · 30 fps · quality **Auto / 480p / 720p / 1080p** (never above Full HD)
- Auto quality adapts to network conditions
- Works with the **display off** (foreground service + wake lock), plus a black standby clock face
- Clips live in your private Firebase Storage and **auto-delete after 3 days**

### 📡 Live view & remote control (your phone)
- Real-time **WebRTC** feed from the home camera (Firestore signaling, STUN/TURN)
- **Flash** on/off · **Loud alarm** siren · **Hold-to-talk** (your voice plays on the home phone)
- **Record** the live feed straight to your gallery (`Movies/StayLinked`)
- Feed quality selectable from your phone, in real time

### 💻 Wake-on-LAN
- Turn your **Windows laptop on** from anywhere in the house — the home phone sends the magic packet
- Multiple laptops, custom broadcast IP/port, reachability check
- Complete in-app **setup guide** (BIOS, adapter settings, fast startup, MAC address)

### 🌦 Personalized weather notifications
- **Open-Meteo** built in (free, no API key) or **OpenWeatherMap** (your free key)
- City search, per-rule toggles: umbrella / heat / cold / UV / wind / storm

### 🔗 Multi-device, your rules
- One account, many phones — every device shows up automatically
- Choose **which companion phones can control which home phones** (default: all)
- Device status: online, battery, last seen, app version · rename devices

### 🎨 Premium, minimal design
- Monochrome **black & white** theme with restrained accents
- **Light / Dark / Auto** (follows device)
- Smooth animations & transitions, interactive cards, phone **and tablet** layouts
- Update checker with release notes, download progress and one-tap install
- About screen with project & developer links

## 🛠 Setup

### 1. Firebase (one time)
1. Create a project at [console.firebase.google.com](https://console.firebase.google.com) (Spark/free plan works; Cloud Storage may ask for the Blaze plan on new projects — it still has a free allowance).
2. Add **two Android apps**: `com.shishir.staylinked.main` and `com.shishir.staylinked.companion`.
3. Enable **Authentication → Google** and **Email/Password**.
4. Create **Firestore** and **Storage** (Storage → Get started → production mode; projects created before Oct 2024 can stay on the free Spark plan), then deploy the rules from this repo:
   ```bash
   firebase deploy --only firestore,storage
   ```
5. For belt-and-braces 3-day clip deletion, add a bucket lifecycle rule (Delete, age = 3 days) in Google Cloud Console → Storage → your bucket → Lifecycle. The apps also run a cleanup worker that deletes expired clips, so deletion works even without the lifecycle rule. (Firestore TTL on `clips.expiresAt` is optional and requires the Blaze plan.)
6. Download `google-services.json` into `app/` (it must contain both package names).

### 2. Phones
1. Install **StayLinked Main** on the spare phone, **StayLinked** on your phone.
2. Sign in with the **same Google account** (or email account) on both.
3. On the home phone: grant permissions, keep it charged and on Wi-Fi, enable **Camera watch**.
4. On your phone: create a checklist, calibrate the dBm threshold while standing at your door.
5. Optional: add your laptop in **Wake laptop** and follow the in-app guide; set your city in **Weather tips**.

> The home phone keeps working with the screen off. For best reliability disable battery
> optimization for StayLinked Main in Android settings.

## 🧱 Build from source

Requirements: JDK 17+ (Android Studio JBR works), Android SDK 35, `google-services.json` in `app/`.

```bash
git clone https://github.com/Shishir-ip/StayLinked.git
cd StayLinked
# point local.properties at your SDK, set org.gradle.java.home if needed
./gradlew assembleHubRelease        # StayLinked Main
./gradlew assembleCompanionRelease  # StayLinked Companion
```

Release signing uses `keystore.properties` (not committed). Tech: Kotlin 2.0, Jetpack Compose
(Material 3), CameraX, WebRTC, Firebase Auth/Firestore/Storage/FCM, WorkManager, Media3.

```
app/src/main/java/com/shishir/staylinked/
├── auth/        Google + email authentication
├── ble/         BLE advertising (companion) & RSSI scanning (hub)
├── camera/      CameraX engine, motion detection, clip upload
├── rtc/         WebRTC live feed, signaling, local recording
├── service/     Foreground services (hub / companion)
├── reminder/    Checklist notifications, Yes/snooze actions
├── weather/     Open-Meteo / OpenWeatherMap + rule engine
├── wol/         Wake-on-LAN magic packets
├── update/      GitHub-release update checker & installer
├── ui/          Compose screens, theme, navigation
└── work/        Clip cleanup & update workers
```

## 🛡 Admin dashboard

A separate **private** companion web app — [`staylinked-admin`](https://github.com/Shishir-ip/staylinked-admin) —
deployed on Vercel. Sign in with the same Google account that owns the Firebase project to:

- See all users & devices, usage and storage consumption (free-tier friendly)
- **Broadcast notifications** to every user (FCM topic) or a single user
- **Ban / unban / delete** abusive accounts (Firebase Auth disable + data purge)
- Browse and remove cloud clips

## 👤 Developer

**Shohidul Islam (Shishir)** · [@Shishir-ip](https://github.com/Shishir-ip)

## 📄 License

[MIT](LICENSE) — free to use, modify and share.