# LIGHT-Flow — Smooth 60Hz Engine

> APK non-root berbasis **Shizuku** buat bikin HP & game lebih mulus di 60Hz/60fps.
> Fokus awal: **OPPO A53 (CPH2139) — Snapdragon 460, ColorOS 12.1, layar 60Hz**, tapi tetap jalan di HP Android lain (min. Android 7 / API 24).

<p align="center">
  <img src="icon.png" width="160" alt="LIGHT-Flow icon" />
</p>

## Buat apa?

CODM di HP kelas Snapdragon 460 memang gampang patah-patah, apalagi kalau ColorOS lagi banyak proses latar, blur, animasi, dan Game Mode nggak aktif. **LIGHT-Flow** ngumpulin tweak-tweak aman lewat Shizuku (ADB shell) jadi satu tombol:

**Tekan `SMOOTH 60`** → app jalanin semua ini berurutan dan nunjukin log tiap perintah:

1. **Kunci refresh rate 60Hz** — `settings put system min_refresh_rate 60.0` & `peak_refresh_rate 60.0`
2. **Animasi 0.5x** — `window_animation_scale`, `transition_animation_scale`, `animator_duration_scale`
3. **Matikan blur jendela** — `disable_window_blur 1`
4. **Kurangi scan latar Wi-Fi/Bluetooth** — `wifi_scan_always_enabled 0`, `ble_scan_always_enabled 0` (biar ping nggak naik-turun)
5. **Matikan hemat baterai** — `low_power 0`
6. **Game Mode performance** — `cmd game mode performance <paket>` (kalau didukung ROM)
7. **FPS override 60** — `cmd game fps 60 <paket>` (kalau didukung ROM; ColorOS 12.1 OPPO A53 belum punya)
8. **OS Downscale** — `cmd game downscale 0.8 <paket>` (opsional dari chip OS Downscale)
9. **Prioritas aktif** — `cmd activity set-standby-bucket <paket> active`
10. **Doze whitelist** — `cmd deviceidle whitelist +<paket>`
11. **Bebas RAM** — `am kill-all`

Plus opsional **Fixed Performance Mode** (`cmd power set-fixed-performance-mode-enabled true`), **Compile AOT** (`cmd package compile -m speed -f <paket>`), dan **Restore Defaults** (balikin semua setting ke snapshot sebelum diapa-apain).

## Fitur di dalam app

- **Status pill Shizuku** (off / minta izin / siap / root) + dialog panduan + tombol buka app Shizuku / halaman unduh.
- **Ringkasan Kondisi** langsung: refresh rate, suhu baterai, RAM bebas, jumlah game aktif, ringkasan setting sistem.
- **Game Boost**: daftar game terpasang (CODM global `com.activision.callofduty.shooter` paling atas), toggle per game, tambah game manual lewat package name, chip **OS Downscale** (Off / 0.9x / 0.8x / 0.7x / 0.6x), tombol **Terapkan Game Mode** dan **Compile AOT**.
- **Fine Tuning** toggle langsung diterapkan via Shizuku: animasi 0.5x, blur off, scan Wi-Fi/BT off, Fixed Performance Mode (otomatis dinonaktifkan kalau ROM nggak dukung).
- **Refresh Rate** chip Auto/60/90/120Hz (mengikuti mode layar yang terdeteksi `dumpsys display`) dan info kalau layar cuma 60Hz.
- **Tips CODM Anti-Patah** + **Catatan jujur** khusus OPPO A53.
- **Aktivitas Terakhir**: log perintah terakhir (✓ berhasil / ✗ gagal / – dilewati), bisa lihat detail kapan aja.
- **Restore Defaults**: balikin setting dari backup, `cmd game mode standard`, `cmd game downscale disable`, lepas doze whitelist, matiin fixed perf.

## Yang perlu disiapin

1. **Install Shizuku** — [Play Store](https://play.google.com/store/apps/details?id=moe.shizuku.privileged.api) atau [GitHub Releases](https://github.com/RikkaApps/Shizuku/releases/latest).
2. **Start Shizuku** — lewat Wireless Debugging (Android 11+, tanpa PC) atau ADB dari PC.
3. **Install APK LIGHT-Flow** dari halaman [Releases](../../releases).
4. Buka app → tap pill status / tombol aksi → **Allow** permintaan Shizuku.
5. Pilih game → tekan **SMOOTH 60** → buka CODM.

## Catatan jujur (khusus OPPO A53 / CPH2139)

- Layar OPPO A53 cuma **60Hz** — kunci 60Hz nggak bakal nambah apa-apa di layar ini (app tetap jujur nampilin info ini). Gunanya app ini ada di **Game Mode performance, OS Downscale, bebas RAM, matiin blur/animasi, scan off, dan doze whitelist**.
- ColorOS 12.1 di HP ini cuma punya `cmd game mode` & `cmd game downscale`; **`cmd game fps` nggak didukung** dan app nggak maksain.
- Snapdragon 460 + RAM 4/6 GB emang bukan kelas 60fps stabil buat CODM. Shizuku **nggak bisa** ubah governor CPU/GPU, overclock, atau nambah FPS di luar kemampuan chipset. LIGHT-Flow bantu **ngurangin stutter & frame pacing**; ekspektasi realistis aja.
- **Fixed Performance Mode** bikin panas lebih cepat → throttle. Default off; nyalain cuma kalau HP adem.
- Buat hasil maksimal di CODM: Graphics Quality **Low/Smooth**, Frame Rate **High/60**, matikan Depth of Field/Bloom/Shadow/Anti-Aliasing, main di ruangan sejuk, jangan sambil ngecas, dan tutup chat/app lain.
- Kalau HP lagi panas (40°C+), turunin dulu sebelum main — di HP ini throttle lebih ngefek daripada setting apa pun.

## Build sendiri

Butuh JDK 17 + Android SDK (platform 35, build-tools 35.0.0). CI pakai GitHub Actions:

```bash
./gradlew assembleDebug        # APK debug
./gradlew assembleRelease \
  -PRELEASE_KEYSTORE=/path/release.jks \
  -PRELEASE_KEYSTORE_PASSWORD=*** \
  -PRELEASE_KEY_ALIAS=lightrelease \
  -PRELEASE_KEY_PASSWORD=***
```

Workflow:
- `.github/workflows/build.yml` — build debug APK tiap push ke `main`, upload artifact.
- `.github/workflows/release.yml` — push tag `v*` → build release signed dari secret `RELEASE_KEYSTORE` (base64), `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` → upload ke GitHub Release + catat ukuran & SHA-256.

## Struktur

```
app/src/main/java/com/lightkrusher/flow/
├── MainActivity.kt   # UI, alur Shizuku, dialog hasil, game list
├── FlowEngine.kt     # semua perintah, backup/restore, parser state
├── Shell.kt          # jembatan Shizuku (ADB shell process)
├── Games.kt          # katalog game + deteksi terpasang
├── Prefs.kt          # state lokal + backup setting
└── Ui.kt             # helper tampilan (drawable, text, chip, switch)
tools/make_icons.py   # generator launcher PNG legacy
```

## Developer

**LIGHTKRUSHER** — [GitHub](https://github.com/LIGHTKRUSHER)

Dibuat buat komunitas LIGHT. Gunakan dengan bijak; semua perubahan setting sistem adalah tanggung jawab masing-masing.
