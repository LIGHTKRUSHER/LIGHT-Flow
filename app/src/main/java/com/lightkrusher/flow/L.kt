package com.lightkrusher.flow

import java.util.Locale

/**
 * Runtime localization that follows the phone's system language automatically.
 * Indonesian (in/id) -> Bahasa Indonesia, every other locale -> English.
 */
object L {

    val isEnglish: Boolean
        get() {
            val lang = Locale.getDefault().language.lowercase(Locale.ROOT)
            return lang != "in" && lang != "id"
        }

    /** Inline pair: Indonesian when system is Indonesian, English otherwise. */
    fun t(id: String, en: String): String = if (isEnglish) en else id

    /** Looks up a static UI string in the English dictionary when needed. */
    fun tr(s: String): String {
        if (!isEnglish) return s
        return EN[s] ?: s
    }

    private val EN: Map<String, String> = mapOf(
        // Header / hero / tabs
        "Beranda" to "Home",
        "Surface pacing • Game Mode performa • soft-freeze latar • Thermal Guard" to
            "Surface pacing • Performance Game Mode • background soft-freeze • Thermal Guard",
        "Kunci 60Hz • Game Mode performa • animasi cepat • anti-blur • bebas RAM" to
            "Lock 60Hz • Performance Game Mode • fast animations • anti-blur • free RAM",
        "Paksa performa maksimal — HP lebih panas & boros. Default off." to
            "Force maximum performance — phone gets hotter & drains faster. Default off.",
        "Izin Shizuku diberikan ✓" to "Shizuku permission granted ✓",
        "Izin Shizuku ditolak" to "Shizuku permission denied",
        "Shizuku mati — aktifkan lagi buat cek dukungan cmd game." to
            "Shizuku is stopped — start it again to check cmd game support.",
        "Shizuku mati — status sistem nggak kebaca." to
            "Shizuku is stopped — system status unavailable.",

        // Status card
        "Ringkasan Kondisi" to "Live Summary",
        "Live dari HP & Shizuku" to "Live from device & Shizuku",
        "SUHU BATERAI" to "BATTERY TEMP",
        "RAM BEBAS" to "FREE RAM",
        "GAME AKTIF" to "ACTIVE GAMES",
        "Baca status sistem…" to "Reading system status…",
        "Aktifkan Shizuku buat baca status sistem." to "Enable Shizuku to read system status.",
        "Aktif" to "Active",
        "Bebas" to "Auto",
        "Baterai —" to "Battery —",
        "Status sistem: default." to "System status: default.",

        // Refresh card
        "Kunci target Hz layar lewat Shizuku" to "Lock the display target Hz through Shizuku",
        "Pilih target refresh rate. Di layar 60Hz, 60Hz biasanya paling stabil buat game 60fps." to
            "Pick a target refresh rate. On a 60Hz screen, 60Hz is usually the most stable for 60fps games.",
        "Buka setelan layar ›" to "Open display settings ›",
        "Nggak bisa buka setelan layar" to "Couldn't open display settings",
        "Aktifkan Shizuku buat deteksi mode layar otomatis." to
            "Enable Shizuku to auto-detect display modes.",
        "Mode layar nggak kebaca otomatis — pilih target manual." to
            "Display modes couldn't be read automatically — pick a target manually.",

        // Game card
        "Game yang dicentang bakal dapat Game Mode performance, FPS override 60 (kalau didukung), prioritas aktif, dan doze whitelist waktu SMOOTH 60 ditekan." to
            "Checked games get performance Game Mode, FPS override 60 (if supported), active priority, and doze whitelist when SMOOTH 60 is pressed.",
        "Aktifkan Shizuku buat cek dukungan cmd game." to
            "Enable Shizuku to check cmd game support.",
        "cmd game nggak tersedia di ROM ini." to "cmd game is not available on this ROM.",
        "+ Tambah game manual" to "+ Add game manually",
        "Numpuk di atas downscale internal game. Makin kecil = makin ringan & makin blur." to
            "Stacks on top of the game's internal downscale. Lower = lighter & blurrier.",
        "Terapkan Game Mode" to "Apply Game Mode",
        "Belum ada game terdeteksi di HP ini. Tap \"Tambah game manual\" buat masukin package name game." to
            "No games detected on this phone yet. Tap \"Add game manually\" to enter a game's package name.",
        "Belum ada game terpilih / terpasang" to "No game selected / installed",

        // Tune card
        "Toggle langsung diterapkan via Shizuku" to "Toggles apply directly through Shizuku",
        "Animasi cepat 0.5x" to "Fast animations 0.5x",
        "Transisi UI kerasa lebih ngebut." to "UI transitions feel much snappier.",
        "Matikan blur jendela" to "Disable window blur",
        "Ngurangi beban GPU buat efek blur." to "Reduces GPU load from blur effects.",
        "Kurangi scan Wi-Fi/Bluetooth" to "Reduce Wi-Fi/Bluetooth scanning",
        "Scan latar sering bikin ping naik-turun waktu main online." to
            "Background scans often make ping fluctuate while playing online.",
        "Monitor FPS Asli & Suhu (Overlay)" to "Real Game FPS & Temp Monitor (Overlay)",
        "Pill real FPS + suhu di atas game, tembus sentuhan. Butuh izin overlay." to
            "Real FPS + temp pill over games, touch-through. Needs overlay permission.",
        "Nggak didukung ROM ini." to "Not supported by this ROM.",
        "Fine tune" to "Fine tune",

        // Tips
        "Tips CODM Anti-Patah" to "CODM Anti-Stutter Tips",
        "Khusus OPPO A53 / ColorOS 12.1 & HP sekelas" to "For OPPO A53 / ColorOS 12.1 & similar phones",
        "Di CODM: Graphics Quality Low/Smooth, Frame Rate High/60, matikan Depth of Field, Bloom, Shadow, dan Anti-Aliasing." to
            "In CODM: Graphics Quality Low/Smooth, Frame Rate High/60, turn off Depth of Field, Bloom, Shadow, and Anti-Aliasing.",
        "Downscale 60% udah bantu; kalau masih patah, coba turunin lagi ke level paling ringan atau pakai OS Downscale 0.8x–0.7x di atas." to
            "60% downscale helps; if it still stutters, try the lightest preset or stack OS Downscale 0.8x–0.7x on top.",
        "Main di ruangan sejuk / dekat kipas dan jangan sambil ngecas. Kalau suhu baterai 40°C+, HP bakal throttle dan FPS drop." to
            "Play in a cool room / near a fan and don't play while charging. At 40°C+ battery temp, the phone throttles and FPS drops.",
        "Tutup chat/aplikasi lain sebelum main, dan pastikan Wi-Fi stabil — sinyal naik-turun bikin gerakan rubber-band, bukan FPS drop." to
            "Close chat/other apps before playing and keep Wi-Fi stable — unstable signal causes rubber-banding, not FPS drops.",
        "Fixed Performance Mode bikin panas lebih cepat di Snapdragon 460, jadi default-nya off. Nyalain cuma kalau HP adem dan lagi butuh dorongan ekstra." to
            "Fixed Performance Mode heats up faster on Snapdragon 460, so it's off by default. Only enable it when the phone is cool and you need extra push.",
        "Drop pas war / lihat musuh biasanya beban efek & partikel (CPU/GPU), bukan cuma resolusi. Di CODM matikan juga Real-time Shadows, Ragdoll, dan efek tambahan; di ColorOS nyalain Battery › High performance mode + Game Assistant › Performance/Esports mode." to
            "FPS drops during a fight / seeing enemies are usually effects & particle load (CPU/GPU), not just resolution. In CODM also turn off Real-time Shadows, Ragdoll, and extra effects; on ColorOS enable Battery › High performance mode + Game Assistant › Performance/Esports mode.",
        "Catatan jujur" to "Honest note",
        "OPPO A53 (Snapdragon 460, RAM 4/6 GB) emang bukan kelas 60fps stabil buat CODM. Shizuku nggak bisa ubah governor CPU/GPU kayak root. LIGHT-Flow bantu kurangi stutter: frame pacing, RAM, Game Mode, blur, animasi, dan downscale OS. Hasil tiap HP bisa beda." to
            "OPPO A53 (Snapdragon 460, 4/6 GB RAM) isn't a stable-60fps CODM device. Shizuku can't change CPU/GPU governors like root. LIGHT-Flow helps reduce stutter: frame pacing, RAM, Game Mode, blur, animations, and OS downscale. Results vary by phone.",

        // Last activity
        "Aktivitas Terakhir" to "Last Activity",
        "Log hasil perintah Shizuku" to "Shizuku command result log",
        "Belum ada aktivitas" to "No activity yet",
        "Tekan SMOOTH 60 buat mulai." to "Press SMOOTH 60 to start.",
        "Lihat detail perintah ›" to "View command details ›",

        // About / update
        "Update & Tentang" to "Update & About",
        "Cek rilis terbaru langsung dari GitHub" to "Check the latest release straight from GitHub",
        "Cek Update" to "Check Update",
        "Buka GitHub Releases ›" to "Open GitHub Releases ›",
        "Mengecek update…" to "Checking for updates…",
        "Tunggu sebentar, request sebelumnya masih jalan." to "Hold on, the previous request is still running.",
        "Menghubungi GitHub Releases LIGHT-Flow." to "Contacting LIGHT-Flow GitHub Releases.",
        "Gagal cek update" to "Update check failed",
        "LIGHT-Flow udah terbaru" to "LIGHT-Flow is up to date",
        "Nanti" to "Later",
        "Tutup" to "Close",
        "Update gagal" to "Update failed",
        "Update lagi di-download" to "Update is downloading",
        "Download update dimulai" to "Update download started",
        "Download gagal" to "Download failed",
        "Download update gagal" to "Update download failed",
        "Coba lagi dari tab Info › Cek Update" to "Try again from Info tab › Check Update",
        "Update siap di-install" to "Update ready to install",
        "Izin diperlukan" to "Permission needed",
        "Install gagal" to "Install failed",

        // Shizuku status
        "● Shizuku siap" to "● Shizuku ready",
        "● Minta izin" to "● Grant permission",
        "Setujui permintaan izin Shizuku…" to "Approve the Shizuku permission request…",
        "Shizuku aktif (root)" to "Shizuku active (root)",
        "Shizuku aktif (ADB shell · uid 2000)" to "Shizuku active (ADB shell · uid 2000)",
        "Masih ada proses jalan, tunggu sebentar…" to "A process is still running, wait a moment…",

        // Dialogs
        "Compile AOT game?" to "Compile game AOT?",
        "Mulai" to "Start",
        "Batal" to "Cancel",
        "Restore" to "Restore",
        "Restore Defaults?" to "Restore Defaults?",
        "Detail Perintah" to "Command Details",
        "Aktifkan Shizuku dulu" to "Enable Shizuku first",
        "Buka Shizuku" to "Open Shizuku",
        "Minta Izin" to "Grant Permission",
        "Shizuku belum jalan. Start dulu di app Shizuku." to
            "Shizuku isn't running. Start it in the Shizuku app first.",
        "Tambah game manual" to "Add game manually",
        "Masukin package name game (bisa dicek di URL Play Store: id=...)." to
            "Enter the game's package name (you can find it in the Play Store URL: id=...).",
        "Tambah" to "Add",
        "Format package name nggak valid" to "Invalid package name format",
        "Game nggak terpasang di HP ini" to "Game isn't installed on this phone",

        // Command log misc
        "Tidak ada perintah yang dijalankan." to "No commands were run.",

        // Update dialog static bits
        "Download Update" to "Download Update",
        "GitHub" to "GitHub",
        "Install" to "Install",

        // v1.1.0: Auto Mode, Overlay 2.0, session summary, live monitor
        "Auto Mode + Profil per Game" to "Auto Mode + Per-Game Profile",
        "Pas game dicentang dibuka, profilnya otomatis diterapin; dibalikin pas keluar. Butuh izin Usage Access (dikasih via Shizuku)." to
            "When a checked game opens its profile is applied automatically; restored when you leave. Needs Usage Access (granted via Shizuku).",
        "Monitor FPS Asli, Suhu & CPU (Overlay)" to "Real FPS, Temp & CPU Monitor (Overlay)",
        "Muncul cuma di dalam game yang dicentang: [60 FPS | 38°C | CPU 42%]. Tembus sentuhan, butuh izin overlay." to
            "Only shows inside checked games: [60 FPS | 38°C | CPU 42%]. Touch-through, needs overlay permission.",
        "Posisi overlay" to "Overlay position",
        "Isi overlay" to "Overlay content",
        "Kanan Atas" to "Top Right",
        "Kiri Atas" to "Top Left",
        "Kanan Bawah" to "Bottom Right",
        "Kiri Bawah" to "Bottom Left",
        "FPS + Suhu" to "FPS + Temp",
        "FPS + Suhu + CPU" to "FPS + Temp + CPU",
        "Simpan" to "Save",
        "Off" to "Off",
        "Baca monitor…" to "Reading monitor…",
        "Baca monitor… " to "Reading monitor… "
    )
}
