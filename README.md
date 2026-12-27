# LIGHT-Flow — Smooth 60Hz Engine

APK non-root (via **Shizuku**) buat bikin HP & game lebih mulus di 60Hz/60fps. Dibuat dengan fokus OPPO A53 (CPH2139 / Snapdragon 460 / ColorOS 12.1), tetap jalan di Android 7+ (API 24).

> Non-root Android app (powered by **Shizuku**) to make your phone and games smoother at 60Hz/60fps. Tuned for OPPO A53 (CPH2139 / Snapdragon 460 / ColorOS 12.1), works on Android 7+ (API 24).

📦 Download APK: [GitHub Releases](../../releases) · 📱 Package: `com.lightkrusher.flow` · Versi terbaru: **v1.1.0**

---

## 🇮🇩 Bahasa Indonesia

### Fitur / Fungsi
- **Bottom tab bar** — 4 tab: **Beranda**, **Game**, **Tuning**, **Info**.
- **SMOOTH 60 (1 tap)** — kunci refresh rate 60Hz, animasi 0.5x, matikan blur, kurangi scan Wi-Fi/Bluetooth, matikan hemat baterai, **Surface Pacing & Anti-Stutter** (`setprop debug.sf.latch_unsignaled 1`, `debug.sf.disable_backpressure 1`, `debug.sf.enable_hwc_vds 1`, `debug.hwui.renderer opengl`, `cmd thermalservice override-status 0`, `cmd content set-master-sync-automatically false`, matikan heads-up), Game Mode performance + `am set-standby-bucket <game> active` + doze whitelist, **soft-freeze** aplikasi pihak ketiga lain ke `restricted` (tanpa `am force-stop`, tanpa `pm trim-caches`, tanpa `am kill-all`), dan menyalakan **Smart Thermal Guard**.
- **Refresh Rate** — pilih Auto / 60 / 90 / 120Hz, menyesuaikan mode layar yang terdeteksi (`dumpsys display`).
- **Game Boost** — deteksi game terpasang otomatis, tambah game manual, toggle per game, **OS Downscale** 0.9x–0.3x (`cmd game downscale`), **Terapkan Game Mode**, **Compile AOT**, plus tombol **EXTREME 60**.
- **Auto Mode + Profil per Game** — tiap game punya profil sendiri (SMOOTH/EXTREME 60 + downscale). Saat game dicentang dibuka, profil diterapin otomatis; pas keluar, Restore Defaults jalan dan toggle manual dibalikin. Pakai UsageStats (izin via Shizuku).
- **Fine Tuning** — toggle animasi cepat, blur off, scan Wi-Fi/Bluetooth off, **Monitor FPS Asli, Suhu & CPU (Overlay)** (default off, minta izin `SYSTEM_ALERT_WINDOW`), dan Fixed Performance Mode (default off).
- **Smart Thermal Guard** — foreground service ringan yang cek suhu baterai tiap 10 detik via `ACTION_BATTERY_CHANGED` selama SMOOTH 60 aktif. Peringatan 2 tahap dengan cooldown 3 menit: >=42°C kasih saran lepas casing/kipas; >=44°C getar 200ms + otomatis `cmd thermalservice reset`; kalau suhu turun <40°C otomatis nyalain lagi `cmd thermalservice override-status 0`. Berhenti saat Restore Defaults.
- **Overlay FPS Asli 2.0 · Suhu · CPU (Touch-Through)** — cuma tampil di dalam game yang dicentang. Pill `[60 FPS | 38°C | CPU 42%]` (bisa `[60 FPS | 38°C]`), posisi 4 sudut, background hitam 50%, monospace 11sp, warna FPS dinamis (hijau >=55, kuning 40–54, merah <40). FPS = frame asli game yang di-present (bukan Hz): `dumpsys SurfaceFlinger --latency` dengan pemilihan layer yang benar (`<pkg>/<activity>#0` / `SurfaceView`, buang `InputSink`), deteksi fokus via `dumpsys window displays`/UsageStats, fallback `dumpsys gfxinfo <pkg> framestats`. CPU dari delta `/proc/stat`. Flag `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE`.
- **Laporan Sesi** — setiap keluar dari game terpilih, overlay nyimpen ringkasan di tab Tuning: rata-rata/min FPS, suhu maks, durasi, dan penurunan baterai.
- **Monitor Live CPU/GPU** — load CPU, frekuensi rata-rata/maks, suhu CPU/GPU, model GPU; update tiap 1 detik di tab Tuning (sebagian file GPU dibatasi SELinux di ColorOS).
- **Update in-app 1 tap** — cek GitHub Releases → tap **Download + Install (1 tap)** → APK di-download → otomatis di-install via Shizuku (`cp` ke `/data/local/tmp` + `pm install -r`), tanpa buka browser/Download.
- **Tile Quick Settings** — 3 tile: **SMOOTH 60**, **Restore Defaults**, dan **Overlay FPS**.
- **Ringkasan Kondisi** — refresh rate aktif, suhu & level baterai, RAM bebas, jumlah game aktif, dan dukungan `cmd game` di ROM.
- **Tips CODM Anti-Patah** — saran grafis & suhu buat HP kelas Snapdragon 460.
- **Notifikasi Update (in-app)** — cek otomatis ke GitHub Releases tiap app dibuka + tombol **Cek Update** manual di tab Info; fallback install lewat installer Android kalau Shizuku nggak aktif.
- **Push Notification (FCM)** — notifikasi update rilis/announcement dikirim ke topic khusus `flow_updates` (channel `flow_updates`, nggak nyampur sama LIGHT-Zenith), teks judul/isi otomatis ikut bahasa HP, jadi tetap masuk walau app lagi ditutup; Android 13+ minta izin notifikasi sekali.
- **Bahasa otomatis ikut sistem HP** — kalau bahasa HP Indonesia (`in`/`id`) UI pakai Bahasa Indonesia; kalau bahasa HP negara lain UI otomatis pakai English.
- **Log Aktivitas** — hasil tiap perintah (✓ / ✗ / –) bisa dilihat detailnya.
- **Backup & Restore Defaults** — setelan asli disimpan sebelum diubah; Restore Defaults mengembalikan surface pacing (`debug.sf.*` ke 0), `cmd thermalservice reset`, master sync ON, heads-up ON, standby bucket aplikasi lain ke `working_set`, game mode ke `standard`, dan menghentikan Thermal Guard.
- **Tanpa root** — semua perintah sistem lewat Shizuku (ADB shell, uid 2000).

### Kekurangan / Keterbatasan
- **Butuh Shizuku aktif** — tanpa itu app cuma bisa baca info dasar; semua tweak nggak jalan. Overlay tetap bisa tampil suhu, tapi FPS `--` kalau Shizuku mati.
- **Bukan akses root** — nggak bisa ubah governor CPU/GPU, overclock, atau nambah FPS di luar kemampuan chipset.
- **Properti `debug.sf.*` / `debug.hwui.renderer` bisa dibatasi SELinux ColorOS** — kalau gagal, perintah dicatat sebagai "dilewati" (bukan error) dan SMOOTH 60 tetap lanjut. `cmd thermalservice` / `cmd content set-master-sync-automatically` juga bisa dilewati kalau ROM nggak dukung.
- **Soft-freeze bikin notifikasi/background app lain nggak jalan** — aplikasi pihak ketiga (kecuali Shizuku, LIGHT-Flow, dan game yang dicentang) masuk bucket `restricted`; bukan force-stop, jadi tetap bisa dibuka lagi. Game yang dicek dapat bucket `active`.
- **Thermal Guard, overlay & Auto Mode pakai foreground service** — muncul notifikasi ongoing; overlay butuh izin "Tampilkan di atas aplikasi lain" (`SYSTEM_ALERT_WINDOW`), Auto Mode butuh Usage Access (dikasih via Shizuku). Di Android 13+ notifikasi butuh izin `POST_NOTIFICATIONS`.
- **OPPO A53 layarnya cuma 60Hz** — ngunci 60Hz nggak nambah apa-apa di HP ini; untungnya ada di Game Mode, downscale, blur off, soft-freeze, dan scan off.
- **Snapdragon 460 + RAM 4/6 GB bukan kelas 60fps stabil buat CODM** — app cuma bantu ngurangin stutter/frame pacing, bukan sulap. Override thermal (`override-status 0`) itu agresif; Thermal Guard otomatis reset di >=44°C.
- **`cmd game fps` nggak didukung ColorOS 12.1 di OPPO A53** — fitur FPS override cuma jalan kalau ROM-nya mendukung (`cmd game help`).
- **Fixed Performance Mode bikin HP cepat panas** → throttle; makanya default off.
- **Akurasi overlay FPS tergantung SurfaceFlinger/GFXInfo ROM** — kalau layer game nggak ketemu, fallback ke `gfxinfo`; bisa `--` sesaat kalau data belum tersedia. Overlay cuma muncul di game yang dicentang.
- **Auto Mode butuh Shizuku tetap aktif** — kalau Shizuku mati di tengah sesi, profil yang lagi aktif nggak bisa dibalikin otomatis sampai Shizuku hidup lagi.
- **Update check butuh internet** — kalau GitHub nggak bisa diakses, cek update manual bakal gagal. Push notification FCM butuh Google Play Services + koneksi internet dan izin notifikasi (Android 13+).
- **Update in-app 1 tap butuh Shizuku aktif** — download ke folder `Download` publik lalu `pm install -r` via Shizuku; kalau Shizuku mati, fallback ke installer Android (butuh izin "Install unknown apps").
- **Hasil bisa beda tiap HP/ROM** — dukungan `cmd game`, `cmd power`, `cmd thermalservice`, `debug.sf.*`, dan mode refresh rate tergantung vendor.
- **Bahasa UI cuma Indonesia & English** — locale negara lain otomatis fallback ke English (belum ada terjemahan bahasa lain atau pilihan bahasa manual di dalam app).
- **Belum ada proteksi/anti-brick** — semua perubahan setting sistem jadi tanggung jawab pengguna (untungnya ada Restore Defaults).

### Cara Pakai Singkat
1. Install & start **Shizuku** (Wireless Debugging / ADB).
2. Install APK LIGHT-Flow dari halaman Releases.
3. Buka app → izinkan permintaan Shizuku.
4. Tab **Beranda** → tekan **SMOOTH 60**. Tab **Game** → pilih game, atur **OS Downscale**, tap baris "Auto: ..." buat atur profil per game, atau nyalain **Auto Mode** biar diterapin otomatis pas game dibuka. Tab **Tuning** → nyalain **Monitor FPS Asli, Suhu & CPU (Overlay)** (kasih izin overlay) — pill cuma muncul di game tercentang. Tile Quick Settings **SMOOTH 60 / Restore Defaults / Overlay FPS** bisa ditambah dari panel edit tile.

---

## 🇬🇧 English

### Features / Functions
- **Bottom tab bar** — 4 tabs: **Home**, **Game**, **Tuning**, **Info**.
- **One-tap SMOOTH 60** — locks refresh rate to 60Hz, 0.5x animations, disables window blur, reduces Wi-Fi/Bluetooth scans, turns off battery saver, **Surface Pacing & Anti-Stutter** (`setprop debug.sf.latch_unsignaled 1`, `debug.sf.disable_backpressure 1`, `debug.sf.enable_hwc_vds 1`, `debug.hwui.renderer opengl`, `cmd thermalservice override-status 0`, `cmd content set-master-sync-automatically false`, heads-up off), performance Game Mode + `am set-standby-bucket <game> active` + doze whitelist, **soft-freezes** other third-party apps to `restricted` (no `am force-stop`, no `pm trim-caches`, no `am kill-all`), and starts **Smart Thermal Guard**.
- **Refresh Rate** — pick Auto / 60 / 90 / 120Hz based on the display modes detected (`dumpsys display`).
- **Game Boost** — auto-detects installed games, add custom games by package name, per-game toggles, **OS Downscale** 0.9x–0.3x (`cmd game downscale`), **Apply Game Mode**, **AOT Compile**, plus an **EXTREME 60** button.
- **Auto Mode + Per-Game Profiles** — each game has its own profile (SMOOTH/EXTREME 60 + downscale). When a checked game opens the profile is applied automatically; when you leave, Restore Defaults runs and your manual toggles are put back. Uses UsageStats (granted via Shizuku).
- **Fine Tuning** — toggles for fast animations, blur off, Wi-Fi/Bluetooth scan off, **Real FPS, Temp & CPU Monitor (Overlay)** (off by default, requests `SYSTEM_ALERT_WINDOW`), and Fixed Performance Mode (off by default).
- **Smart Thermal Guard** — lightweight foreground service reading battery temperature every 10s via `ACTION_BATTERY_CHANGED` while SMOOTH 60 is active. Two-stage alerts with a 3-minute cooldown: >=42°C suggests removing the case / using a fan; >=44°C vibrates 200ms + automatically runs `cmd thermalservice reset`; when temp drops <40°C it automatically re-applies `cmd thermalservice override-status 0`. Stops on Restore Defaults.
- **Real FPS · Temp · CPU Overlay 2.0 (Touch-Through)** — only visible inside checked games. Pill `[60 FPS | 38°C | CPU 42%]` (or compact `[60 FPS | 38°C]`), 4 corner positions, 50% black background, 11sp monospace, dynamic FPS color (green >=55, yellow 40–54, red <40). FPS counts real presented game frames (not display Hz): `dumpsys SurfaceFlinger --latency` with fixed layer ranking (`<pkg>/<activity>#0` / `SurfaceView`, dropping `InputSink`), focus detected via `dumpsys window displays`/UsageStats, fallback `dumpsys gfxinfo <pkg> framestats`. CPU from `/proc/stat` delta. Uses `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE`.
- **Session Report** — leaving a checked game saves a summary in the Tuning tab: avg/min FPS, max temp, duration, and battery drop.
- **Live CPU/GPU Monitor** — CPU load, avg/max frequency, CPU/GPU temps, GPU model; updates every second in the Tuning tab (some GPU sysfs files are SELinux-restricted on ColorOS).
- **One-tap In-App Update** — check GitHub Releases → tap **Download + Install (1 tap)** → APK downloads → installs automatically via Shizuku (`cp` to `/data/local/tmp` + `pm install -r`).
- **Quick Settings Tiles** — 3 tiles: **SMOOTH 60**, **Restore Defaults**, and **FPS Overlay**.
- **Live Summary** — active refresh rate, battery temperature & level, free RAM, active game count, and `cmd game` support on the ROM.
- **Anti-Stutter CODM Tips** — graphics and thermal advice for Snapdragon 460-class phones.
- **In-app Update Notification** — auto-checks GitHub Releases on every launch plus a manual **Check Update** button in the Info tab; falls back to the Android installer when Shizuku is off.
- **Push Notifications (FCM)** — release/announcement pushes go to LIGHT-Flow's own `flow_updates` topic (channel `flow_updates`, separate from LIGHT-Zenith); notification title/body follow the phone's system language and arrive even when the app is closed; Android 13+ asks for notification permission once.
- **Automatic language following the phone** — Indonesian system language (`in`/`id`) shows Bahasa Indonesia; every other country/locale automatically gets English.
- **Activity Log** — every command result (✓ / ✗ / –) with expandable details.
- **Backup & Restore Defaults** — original settings are snapshotted first; Restore Defaults restores surface pacing (`debug.sf.*` back to 0), `cmd thermalservice reset`, master sync ON, heads-up ON, other apps' standby buckets to `working_set`, game mode to `standard`, and stops Thermal Guard.
- **No root** — all system commands run through Shizuku (ADB shell, uid 2000).

### Limitations / Shortcomings
- **Requires Shizuku running** — without it the app only shows basic info and tweaks won't work. The overlay can still show temperature, but FPS stays `--` while Shizuku is off.
- **Not root** — cannot change CPU/GPU governors, overclock, or add FPS beyond the chipset's capability.
- **`debug.sf.*` / `debug.hwui.renderer` props may be restricted by ColorOS SELinux** — if they fail they are logged as "skipped" (not an error) and SMOOTH 60 continues. `cmd thermalservice` / `cmd content set-master-sync-automatically` may also be skipped on ROMs that don't support them.
- **Soft-freeze pauses background apps** — third-party apps (except Shizuku, LIGHT-Flow, and checked games) go to the `restricted` standby bucket; this is not force-stop, so they can still be opened again. Checked games get the `active` bucket.
- **Thermal Guard, overlay & Auto Mode use foreground services** — an ongoing notification is shown; the overlay needs "Display over other apps" (`SYSTEM_ALERT_WINDOW`), Auto Mode needs Usage Access (granted via Shizuku). Android 13+ also needs `POST_NOTIFICATIONS`.
- **OPPO A53 has a 60Hz display only** — locking to 60Hz changes nothing on this phone; the benefit comes from Game Mode, downscaling, blur off, soft-freeze, and scan off.
- **Snapdragon 460 + 4/6 GB RAM is not a stable-60fps CODM device** — the app only helps reduce stutter/frame pacing; it is not magic. Thermal override (`override-status 0`) is aggressive; Thermal Guard automatically resets it at >=44°C.
- **`cmd game fps` is not supported on ColorOS 12.1 (OPPO A53)** — FPS override only works on ROMs that expose it (`cmd game help`).
- **Fixed Performance Mode heats up the phone faster** → throttling; it is off by default.
- **Overlay FPS accuracy depends on the ROM's SurfaceFlinger/GFXInfo** — if the game layer isn't found it falls back to `gfxinfo`; it can show `--` briefly while data is unavailable. The overlay only appears in checked games.
- **Auto Mode needs Shizuku running** — if Shizuku dies mid-session, the applied profile can't be restored automatically until Shizuku is back.
- **Update check needs internet** — if GitHub is unreachable the check fails. FCM push needs Google Play Services, an internet connection, and notification permission (Android 13+).
- **One-tap in-app update needs Shizuku running** — downloads to public `Download` then runs `pm install -r` via Shizuku; without Shizuku it falls back to the Android installer (needs "Install unknown apps" permission).
- **Results vary by phone/ROM** — support for `cmd game`, `cmd power`, `cmd thermalservice`, `debug.sf.*`, and refresh rate modes depends on the vendor.
- **UI languages are Indonesian & English only** — other locales automatically fall back to English (no other translations or manual in-app language picker yet).
- **No extra safety net** — all system setting changes are at your own risk (Restore Defaults is provided).

### Quick Start
1. Install & start **Shizuku** (Wireless Debugging / ADB).
2. Install the LIGHT-Flow APK from the Releases page.
3. Open the app → allow the Shizuku permission request.
4. **Home** tab → tap **SMOOTH 60**. **Game** tab → pick your game, set **OS Downscale**, tap the "Auto: ..." row to edit its profile, or turn on **Auto Mode** to apply it automatically when the game opens. **Tuning** tab → enable **Real FPS, Temp & CPU Monitor (Overlay)** (grant overlay permission) — the pill only shows inside checked games. The **SMOOTH 60 / Restore Defaults / FPS Overlay** Quick Settings tiles can be added from the tile edit panel.

---

Developer: **LIGHTKRUSHER** · [github.com/LIGHTKRUSHER/LIGHT-Flow](https://github.com/LIGHTKRUSHER/LIGHT-Flow)
