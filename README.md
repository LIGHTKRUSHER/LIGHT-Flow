# LIGHT-Flow — Smooth 60Hz Engine

APK non-root (via **Shizuku**) buat bikin HP & game lebih mulus di 60Hz/60fps. Dibuat dengan fokus OPPO A53 (CPH2139 / Snapdragon 460 / ColorOS 12.1), tetap jalan di Android 7+ (API 24).

> Non-root Android app (powered by **Shizuku**) to make your phone and games smoother at 60Hz/60fps. Tuned for OPPO A53 (CPH2139 / Snapdragon 460 / ColorOS 12.1), works on Android 7+ (API 24).

📦 Download APK: [GitHub Releases](../../releases) · 📱 Package: `com.lightkrusher.flow` · Versi terbaru: **v1.0.6**

---

## 🇮🇩 Bahasa Indonesia

### Fitur / Fungsi
- **Bottom tab bar** — 4 tab: **Beranda**, **Game**, **Tuning**, **Info**.
- **SMOOTH 60 (1 tap)** — kunci refresh rate 60Hz, animasi 0.5x, matikan blur, kurangi scan Wi-Fi/Bluetooth, matikan hemat baterai, Game Mode performance, prioritas aktif + doze whitelist, dan bebas RAM.
- **Refresh Rate** — pilih Auto / 60 / 90 / 120Hz, menyesuaikan mode layar yang terdeteksi (`dumpsys display`).
- **Game Boost** — deteksi game terpasang otomatis (CODM global, Garena, VNG, Warzone, CN; PUBG, MLBB, FF, dll), tambah game manual lewat package name, toggle per game, **OS Downscale** 0.9x–0.3x (`cmd game downscale`), **Terapkan Game Mode**, **Compile AOT** (`cmd package compile -m speed`), plus tombol **EXTREME 60** (downscale 0.3x + Fixed Performance Mode ON + Game Mode + bebas RAM sekaligus, khusus Android 12+).
- **Fine Tuning** — toggle animasi cepat, blur off, scan Wi-Fi/Bluetooth off, dan Fixed Performance Mode (default off).
- **Ringkasan Kondisi** — refresh rate aktif, suhu & level baterai, RAM bebas, jumlah game aktif, dan dukungan `cmd game` di ROM.
- **Tips CODM Anti-Patah** — saran grafis & suhu buat HP kelas Snapdragon 460.
- **Notifikasi Update (in-app)** — cek otomatis ke GitHub Releases tiap app dibuka + tombol **Cek Update** manual di tab Info; dialog update, download APK lewat DownloadManager, dan install langsung dari app.
- **Push Notification (FCM)** — notifikasi update rilis/announcement dikirim ke topic khusus `flow_updates` (channel `flow_updates`, nggak nyampur sama LIGHT-Zenith), teks judul/isi otomatis ikut bahasa HP, jadi tetap masuk walau app lagi ditutup; Android 13+ minta izin notifikasi sekali.
- **Bahasa otomatis ikut sistem HP** — kalau bahasa HP Indonesia (`in`/`id`) UI pakai Bahasa Indonesia; kalau bahasa HP negara lain UI otomatis pakai English.
- **Log Aktivitas** — hasil tiap perintah (✓ / ✗ / –) bisa dilihat detailnya.
- **Backup & Restore Defaults** — setelan asli disimpan sebelum diubah dan bisa dikembalikan.
- **Tanpa root** — semua perintah sistem lewat Shizuku (ADB shell, uid 2000).

### Kekurangan / Keterbatasan
- **Butuh Shizuku aktif** — tanpa itu app cuma bisa baca info dasar; semua tweak nggak jalan.
- **Bukan akses root** — nggak bisa ubah governor CPU/GPU, overclock, atau nambah FPS di luar kemampuan chipset.
- **OPPO A53 layarnya cuma 60Hz** — ngunci 60Hz nggak nambah apa-apa di HP ini; untungnya ada di Game Mode, downscale, blur off, bebas RAM, dan scan off.
- **Snapdragon 460 + RAM 4/6 GB bukan kelas 60fps stabil buat CODM** — app cuma bantu ngurangin stutter/frame pacing, bukan sulap.
- **`cmd game fps` nggak didukung ColorOS 12.1 di OPPO A53** — fitur FPS override cuma jalan kalau ROM-nya mendukung (`cmd game help`).
- **Fixed Performance Mode bikin HP cepat panas** → throttle; makanya default off.
- **Update check butuh internet** — kalau GitHub nggak bisa diakses, cek update manual bakal gagal. Push notification FCM butuh Google Play Services + koneksi internet dan izin notifikasi (Android 13+).
- **Install update dari app butuh izin "Install unknown apps"** dan download pakai DownloadManager (nggak ada auto-install diam-diam).
- **Hasil bisa beda tiap HP/ROM** — dukungan `cmd game`, `cmd power`, dan mode refresh rate tergantung vendor.
- **Bahasa UI cuma Indonesia & English** — locale negara lain otomatis fallback ke English (belum ada terjemahan bahasa lain atau pilihan bahasa manual di dalam app).
- **Belum ada proteksi/anti-brick** — semua perubahan setting sistem jadi tanggung jawab pengguna (untungnya ada Restore Defaults).

### Cara Pakai Singkat
1. Install & start **Shizuku** (Wireless Debugging / ADB).
2. Install APK LIGHT-Flow dari halaman Releases.
3. Buka app → izinkan permintaan Shizuku.
4. Tab **Beranda** → tekan **SMOOTH 60**. Tab **Game** → pilih game & atur **OS Downscale** kalau perlu.

---

## 🇬🇧 English

### Features / Functions
- **Bottom tab bar** — 4 tabs: **Home**, **Game**, **Tuning**, **Info**.
- **One-tap SMOOTH 60** — locks refresh rate to 60Hz, 0.5x animations, disables window blur, reduces Wi-Fi/Bluetooth background scans, turns off battery saver, enables performance Game Mode, active standby bucket + doze whitelist, and frees RAM.
- **Refresh Rate** — pick Auto / 60 / 90 / 120Hz based on the display modes detected (`dumpsys display`).
- **Game Boost** — auto-detects installed games (CODM global, Garena, VNG, Warzone, CN; PUBG, MLBB, FF, etc.), add custom games by package name, per-game toggles, **OS Downscale** 0.9x–0.3x (`cmd game downscale`), **Apply Game Mode**, **AOT Compile** (`cmd package compile -m speed`), plus an **EXTREME 60** button (0.3x downscale + Fixed Performance Mode ON + Game Mode + free RAM in one tap, Android 12+ only).
- **Fine Tuning** — direct toggles for fast animations, blur off, Wi-Fi/Bluetooth scan off, and Fixed Performance Mode (off by default).
- **Live Summary** — active refresh rate, battery temperature & level, free RAM, active game count, and `cmd game` support on the ROM.
- **Anti-Stutter CODM Tips** — graphics and thermal advice for Snapdragon 460-class phones.
- **In-app Update Notification** — auto-checks GitHub Releases on every launch plus a manual **Check Update** button in the Info tab; shows an update dialog, downloads the APK via DownloadManager, and installs it from the app.
- **Push Notifications (FCM)** — release/announcement pushes go to LIGHT-Flow's own `flow_updates` topic (channel `flow_updates`, separate from LIGHT-Zenith); notification title/body follow the phone's system language and arrive even when the app is closed; Android 13+ asks for notification permission once.
- **Automatic language following the phone** — Indonesian system language (`in`/`id`) shows Bahasa Indonesia; every other country/locale automatically gets English.
- **Activity Log** — every command result (✓ / ✗ / –) with expandable details.
- **Backup & Restore Defaults** — original settings are saved before any change and can be restored.
- **No root** — all system commands run through Shizuku (ADB shell, uid 2000).

### Limitations / Shortcomings
- **Requires Shizuku running** — without it the app only shows basic info; tweaks won't work.
- **Not root** — cannot change CPU/GPU governors, overclock, or add FPS beyond the chipset's capability.
- **OPPO A53 has a 60Hz display only** — locking to 60Hz changes nothing on this phone; the benefit comes from Game Mode, downscaling, blur off, free RAM, and scan off.
- **Snapdragon 460 + 4/6 GB RAM is not a stable-60fps CODM device** — the app only helps reduce stutter/frame pacing; it is not magic.
- **`cmd game fps` is not supported on ColorOS 12.1 (OPPO A53)** — FPS override only works on ROMs that expose it (`cmd game help`).
- **Fixed Performance Mode heats up the phone faster** → throttling; it is off by default.
- **Update check needs internet** — if GitHub is unreachable the check fails. FCM push needs Google Play Services, an internet connection, and notification permission (Android 13+).
- **In-app update install needs "Install unknown apps" permission** and uses DownloadManager (no silent auto-install).
- **Results vary by phone/ROM** — support for `cmd game`, `cmd power`, and refresh rate modes depends on the vendor.
- **UI languages are Indonesian & English only** — other locales automatically fall back to English (no other translations or manual in-app language picker yet).
- **No extra safety net** — all system setting changes are at your own risk (Restore Defaults is provided).

### Quick Start
1. Install & start **Shizuku** (Wireless Debugging / ADB).
2. Install the LIGHT-Flow APK from the Releases page.
3. Open the app → allow the Shizuku permission request.
4. **Home** tab → tap **SMOOTH 60**. **Game** tab → pick your game and set **OS Downscale** if needed.

---

Developer: **LIGHTKRUSHER** · [github.com/LIGHTKRUSHER/LIGHT-Flow](https://github.com/LIGHTKRUSHER/LIGHT-Flow)
