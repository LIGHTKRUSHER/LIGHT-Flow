package com.lightkrusher.flow

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.messaging.FirebaseMessaging
import rikka.shizuku.Shizuku
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQ_SHIZUKU = 4242
        private const val FCM_NOTIFICATION_REQUEST = 4343
        private const val PACKAGE_SHIZUKU = "moe.shizuku.privileged.api"
    }

    private lateinit var prefs: Prefs
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "flow-worker").apply { isDaemon = true }
    }

    private var busy = false
    private var pendingAction: (() -> Unit)? = null
    private var lastState: DeviceState? = null
    private var lastModes: List<Int> = emptyList()
    private var suppressSwitch = false
    private val switches = HashMap<String, SwitchCompat>()
    private val switchRows = HashMap<String, LinearLayout>()

    private lateinit var scroll: ScrollView
    private lateinit var statusPill: TextView
    private lateinit var heroCard: LinearLayout
    private lateinit var heroSubtitle: TextView
    private lateinit var heroMeta: TextView
    private lateinit var refreshChipsHost: LinearLayout
    private lateinit var refreshNote: TextView
    private lateinit var gamesHost: LinearLayout
    private lateinit var capsText: TextView
    private lateinit var downscaleHost: LinearLayout
    private lateinit var sysStateText: TextView
    private lateinit var lastTitle: TextView
    private lateinit var lastMeta: TextView
    private lateinit var lastDetailBtn: TextView
    private lateinit var fixedPerfSub: TextView
    private lateinit var statRefreshValue: TextView
    private lateinit var statRefreshSub: TextView
    private lateinit var statTempValue: TextView
    private lateinit var statTempSub: TextView
    private lateinit var statRamValue: TextView
    private lateinit var statRamSub: TextView
    private lateinit var statGameValue: TextView
    private lateinit var statGameSub: TextView

    private val heroSubtitleDefault: String
        get() = L.t(
            "Surface pacing • Game Mode performa • soft-freeze latar • Thermal Guard",
            "Surface pacing • Performance Game Mode • background soft-freeze • Thermal Guard"
        )
    private val fixedPerfDesc: String
        get() = L.t(
            "Paksa performa maksimal — HP lebih panas & boros. Default off.",
            "Force maximum performance — phone gets hotter & drains faster. Default off."
        )

    // Bottom tabs
    private lateinit var bannerHost: FrameLayout
    private lateinit var tabHost: LinearLayout
    private lateinit var pageHome: LinearLayout
    private lateinit var pageGames: LinearLayout
    private lateinit var pageTune: LinearLayout
    private lateinit var pageInfo: LinearLayout
    private val tabViews = ArrayList<TabItem>()
    private var currentTab = 0

    private class TabItem(
        val root: LinearLayout,
        val indicator: View,
        val icon: ImageView,
        val label: TextView
    )

    // Update checker / in-app banner
    private lateinit var updateStatusText: TextView
    private var updateAvailableVersion: String? = null
    private var updateChecking = false
    private var inForeground = false
    private var installAfterPermission = false
    private var pendingOverlayStart = false
    private var bannerView: View? = null
    private val bannerHandler = Handler(Looper.getMainLooper())
    private val bannerHideRunnable = Runnable { hideBanner() }

    // v1.1.0: overlay preferences, session summary, live CPU/GPU monitor
    private lateinit var overlayCornerHost: LinearLayout
    private lateinit var overlayContentHost: LinearLayout
    private lateinit var sessionText: TextView
    private lateinit var liveMonitorText: TextView
    private var liveStream: Shell.Stream? = null
    private var liveBusy = false
    private var prevLiveTotal = -1L
    private var prevLiveIdle = -1L
    private var liveTickPosted = false

    private data class LiveInfo(
        val cpuPct: Int?,
        val cpuAvgMhz: Int?,
        val cpuMaxMhz: Int?,
        val cpuTempC: Float?,
        val gpuTempC: Float?,
        val gpuModel: String?,
        val gpuBusy: Int?,
        val gpuMhz: Int?
    )

    private val liveTick = object : Runnable {
        override fun run() {
            liveTickPosted = false
            if (!inForeground) return
            if (currentTab != 2) return
            if (!liveBusy) {
                liveBusy = true
                executor.execute {
                    val info = try {
                        collectLiveInfo()
                    } catch (_: Throwable) {
                        LiveInfo(null, null, null, null, null, null, null, null)
                    }
                    runOnUiThread {
                        liveBusy = false
                        if (!isFinishing && !isDestroyed) updateLiveMonitorView(info)
                    }
                }
            }
            postLiveTick(1000L)
        }
    }

    private fun postLiveTick(delayMs: Long) {
        if (liveTickPosted) return
        liveTickPosted = true
        bannerHandler.postDelayed(liveTick, delayMs)
    }

    private fun startLiveMonitor() {
        prevLiveTotal = -1L
        prevLiveIdle = -1L
        postLiveTick(300L)
    }

    private fun stopLiveMonitor() {
        bannerHandler.removeCallbacks(liveTick)
        liveTickPosted = false
    }

    private val downloadReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id <= 0L || id != prefs.updateDownloadId) return
            handleDownloadFinished(id)
        }
    }

    // ---------------------------------------------------------------- Shizuku listeners

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQ_SHIZUKU) {
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            runOnUiThread {
                refreshStatusPill()
                val action = pendingAction
                pendingAction = null
                if (granted) {
                    toast("Izin Shizuku diberikan ✓")
                    action?.invoke()
                } else {
                    toast("Izin Shizuku ditolak")
                    syncControls()
                }
                ensureAutoModeService()
                refreshStatusAsync()
            }
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread {
            refreshStatusPill()
            ensureAutoModeService()
            refreshStatusAsync()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        runOnUiThread {
            lastState = null
            refreshStatusPill()
            applyFixedPerfAvailability()
            capsText.text = L.t(
                "Shizuku mati — aktifkan lagi buat cek dukungan cmd game.",
                "Shizuku is stopped — start it again to check cmd game support."
            )
            sysStateText.text = L.t(
                "Shizuku mati — status sistem nggak kebaca.",
                "Shizuku is stopped — system status unavailable."
            )
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        setupWindow()
        buildUi()
        registerShizuku()
        initFcm()
        refreshStatusPill()
        syncControls()
        renderGames()
        updateLastCard()
        try {
            ContextCompat.registerReceiver(
                this,
                downloadReceiver,
                IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (_: Throwable) {
        }
        window.decorView.postDelayed({
            if (!isFinishing && !isDestroyed) checkForUpdates(false)
        }, 1500L)
    }

    override fun onResume() {
        super.onResume()
        inForeground = true
        refreshStatusPill()
        updateLastCard()
        if (installAfterPermission) {
            installAfterPermission = false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()) {
                installUpdateApk()
            }
        }
        checkPendingUpdateDownload()
        if (prefs.updateReadyPending) showUpdateReadyDialog()
        handleOverlayOnResume()
        ensureAutoModeService()
        if (prefs.smoothActive) ThermalGuardService.start(applicationContext)
        updateSessionCard()
        startLiveMonitor()
        refreshStatusAsync()
    }

    private fun ensureAutoModeService() {
        if (prefs.autoModeEnabled && Shell.granted()) {
            AutoModeService.start(applicationContext)
            executor.execute {
                try {
                    FlowEngine.applyAutoDownscales(applicationContext)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun handleOverlayOnResume() {
        if (pendingOverlayStart) {
            pendingOverlayStart = false
            if (Settings.canDrawOverlays(this)) {
                prefs.overlayEnabled = true
                FpsOverlayService.start(applicationContext)
                toast(L.t("Overlay FPS aktif", "FPS overlay enabled"))
            } else {
                prefs.overlayEnabled = false
                FpsOverlayService.stop(applicationContext)
                toast(L.t("Izin overlay ditolak", "Overlay permission denied"))
            }
            syncControls()
        } else if (prefs.overlayEnabled) {
            if (Settings.canDrawOverlays(this)) {
                FpsOverlayService.start(applicationContext)
            } else {
                prefs.overlayEnabled = false
                FpsOverlayService.stop(applicationContext)
                syncControls()
            }
        }
    }

    override fun onPause() {
        inForeground = false
        stopLiveMonitor()
        super.onPause()
    }

    override fun onDestroy() {
        stopLiveMonitor()
        try {
            liveStream?.close()
        } catch (_: Throwable) {
        }
        liveStream = null
        bannerHandler.removeCallbacks(bannerHideRunnable)
        try {
            unregisterReceiver(downloadReceiver)
        } catch (_: Throwable) {
        }
        try {
            Shizuku.removeRequestPermissionResultListener(permissionListener)
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
        } catch (_: Throwable) {
        }
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun setupWindow() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
            if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        } else {
            @Suppress("DEPRECATION")
            window.statusBarColor = color(R.color.flow_bg)
            @Suppress("DEPRECATION")
            window.navigationBarColor = color(R.color.flow_bg)
        }
    }

    private fun registerShizuku() {
        try {
            Shizuku.addRequestPermissionResultListener(permissionListener)
            Shizuku.addBinderReceivedListener(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
        } catch (_: Throwable) {
        }
    }

    private fun initFcm() {
        try {
            FlowMessagingService.ensureChannel(this)
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED &&
                !prefs.fcmPermissionAsked
            ) {
                prefs.fcmPermissionAsked = true
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                    FCM_NOTIFICATION_REQUEST
                )
            }
            val messaging = FirebaseMessaging.getInstance()
            // v1.0.2 used the shared "updates" topic (also used by LIGHT-Zenith).
            // Move this device to LIGHT-Flow's own topic so notifications don't cross apps.
            messaging.unsubscribeFromTopic(FlowMessagingService.LEGACY_TOPIC)
            messaging.subscribeToTopic(FlowMessagingService.TOPIC_UPDATES)
            messaging.token.addOnSuccessListener { token ->
                if (token.isNotBlank() && prefs.fcmToken != token) {
                    prefs.fcmToken = token
                }
            }
        } catch (_: Throwable) {
            // Firebase / Google Play services unavailable.
        }
    }

    // ---------------------------------------------------------------- UI construction

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundResource(R.drawable.bg_flow_root) }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        root.addView(
            scroll,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        scroll.addView(
            content,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        content.addView(buildHeader())
        content.addView(
            makeText(deviceSummary(), 11.5f, color(R.color.flow_text_muted)).apply {
                setPadding(0, dp(10), 0, dp(14))
            }
        )

        pageHome = page()
        pageHome.addView(buildHero())
        pageHome.addView(buildStatusCard())
        pageHome.addView(buildLastCard())
        pageHome.addView(buildRestoreButton())

        pageGames = page()
        pageGames.addView(buildGamesCard())

        pageTune = page()
        pageTune.addView(buildRefreshCard())
        pageTune.addView(buildTuneCard())
        pageTune.addView(buildLiveCard())

        pageInfo = page()
        pageInfo.addView(buildAboutCard())
        pageInfo.addView(buildTipsCard())
        pageInfo.addView(
            makeText(
                "LIGHT-Flow v${BuildConfig.VERSION_NAME} · by LIGHTKRUSHER · Shizuku 13.1.5",
                10.5f,
                color(R.color.flow_text_muted)
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(4))
            }
        )

        for (p in listOf(pageHome, pageGames, pageTune, pageInfo)) content.addView(p)

        bannerHost = FrameLayout(this)
        root.addView(
            bannerHost,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        )

        tabHost = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                val r = dp(20).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setColor(color(R.color.flow_surface))
                setStroke(dp(1), color(R.color.flow_border))
            }
            elevation = dp(12).toFloat()
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        addTab(R.drawable.ic_bolt, "Beranda") { selectTab(0) }
        addTab(R.drawable.ic_game, "Game") { selectTab(1) }
        addTab(R.drawable.ic_tune, "Tuning") { selectTab(2) }
        addTab(R.drawable.ic_tips, "Info") { selectTab(3) }
        root.addView(
            tabHost,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        )

        if (Build.VERSION.SDK_INT >= 30) {
            ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                scroll.setPadding(0, bars.top, 0, bars.bottom + dp(86))
                tabHost.setPadding(dp(6), dp(6), dp(6), dp(6) + bars.bottom)
                bannerHost.setPadding(dp(18), bars.top + dp(8), dp(18), 0)
                insets
            }
            ViewCompat.requestApplyInsets(root)
        } else {
            scroll.setPadding(0, 0, 0, dp(86))
        }

        setContentView(root)
        selectTab(0)
    }

    private fun page(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        visibility = View.GONE
    }

    private fun addTab(iconRes: Int, label: String, onClick: () -> Unit) {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(4), dp(7), dp(4), dp(5))
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            background = ripple(
                shapeBg(this@MainActivity, Color.TRANSPARENT, 14),
                withAlpha(color(R.color.flow_cyan), 0.10f)
            )
            setOnClickListener { onClick() }
        }
        val indicator = View(this).apply {
            background = shapeBg(this@MainActivity, Color.TRANSPARENT, 50)
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(3)).apply { bottomMargin = dp(5) }
        }
        val icon = ImageView(this).apply {
            setImageResource(iconRes)
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
        }
        val labelView = makeText(label, 10f, color(R.color.flow_text_muted), bold = false).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(3), 0, 0)
        }
        item.addView(indicator)
        item.addView(icon)
        item.addView(labelView)
        tabHost.addView(item)
        tabViews.add(TabItem(item, indicator, icon, labelView))
    }

    private fun selectTab(index: Int) {
        val pages = listOf(pageHome, pageGames, pageTune, pageInfo)
        if (index !in pages.indices) return
        currentTab = index
        for ((i, p) in pages.withIndex()) {
            p.visibility = if (i == index) View.VISIBLE else View.GONE
        }
        for ((i, t) in tabViews.withIndex()) {
            val active = i == index
            val c = color(if (active) R.color.flow_cyan else R.color.flow_text_muted)
            t.icon.setColorFilter(c)
            t.label.setTextColor(c)
            t.label.typeface = Typeface.create("sans-serif", if (active) Typeface.BOLD else Typeface.NORMAL)
            t.indicator.background = shapeBg(this, if (active) color(R.color.flow_cyan) else Color.TRANSPARENT, 50)
        }
        scroll.scrollTo(0, 0)
        if (index == 2 && inForeground) {
            bannerHandler.removeCallbacks(liveTick)
            liveTickPosted = false
            postLiveTick(50L)
        }
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = shapeBg(this@MainActivity, color(R.color.flow_surface), 20, color(R.color.flow_border), 1)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(14) }
    }

    private fun space(w: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(w, 1)
    }

    private fun sectionHeader(iconRes: Int, title: String, subtitle: String? = null): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconBox = FrameLayout(this).apply {
            background = shapeBg(
                this@MainActivity,
                withAlpha(color(R.color.flow_cyan), 0.12f),
                10,
                withAlpha(color(R.color.flow_cyan), 0.30f),
                1
            )
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
        }
        iconBox.addView(
            ImageView(this).apply {
                setImageResource(iconRes)
                setColorFilter(color(R.color.flow_cyan))
                layoutParams = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
            }
        )
        row.addView(iconBox)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(10)
            }
        }
        col.addView(makeText(title, 15f, color(R.color.flow_text), bold = true))
        if (subtitle != null) {
            col.addView(
                makeText(subtitle, 11f, color(R.color.flow_text_muted)).apply {
                    setPadding(0, dp(2), 0, 0)
                }
            )
        }
        row.addView(col)
        return row
    }

    private fun buildHeader(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_logo_mark)
            background = shapeBg(
                this@MainActivity,
                withAlpha(color(R.color.flow_cyan), 0.10f),
                14,
                withAlpha(color(R.color.flow_cyan), 0.45f),
                1
            )
            setPadding(dp(7), dp(7), dp(7), dp(7))
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }
        row.addView(logo)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(11)
            }
        }
        col.addView(
            makeText("LIGHT-FLOW", 20f, color(R.color.flow_text), bold = true).apply {
                letterSpacing = 0.05f
            }
        )
        col.addView(
            makeText("SMOOTH 60Hz ENGINE", 9.5f, color(R.color.flow_cyan), bold = true).apply {
                letterSpacing = 0.16f
                setPadding(0, dp(3), 0, 0)
            }
        )
        row.addView(col)
        statusPill = makeText("", 11f, color(R.color.flow_text), bold = true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { onStatusPillClick() }
        }
        row.addView(statusPill)
        return row
    }

    private fun deviceSummary(): String {
        val model = when (Build.MODEL) {
            "CPH2139" -> "OPPO A53 (CPH2139)"
            else -> "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
        }
        val soc = if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL.isNotBlank()) " · ${Build.SOC_MODEL}" else ""
        return "$model · Android ${Build.VERSION.RELEASE} · ${Runtime.getRuntime().availableProcessors()} core$soc"
    }

    private fun buildHero(): View {
        heroCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
            background = ripple(
                gradientBg(
                    this@MainActivity,
                    intArrayOf(
                        color(R.color.flow_hero_start),
                        color(R.color.flow_hero_mid),
                        color(R.color.flow_hero_end)
                    ),
                    24,
                    strokeColor = withAlpha(color(R.color.flow_cyan_soft), 0.45f),
                    strokeDp = 1
                ),
                Color.argb(60, 255, 255, 255)
            )
            setOnClickListener { onHeroClick() }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val boltBox = FrameLayout(this).apply {
            background = shapeBg(this@MainActivity, Color.argb(52, 255, 255, 255), 50)
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        }
        boltBox.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_bolt)
                setColorFilter(Color.WHITE)
                layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
            }
        )
        top.addView(boltBox)
        top.addView(
            makeText("SMOOTH 60", 24f, Color.WHITE, bold = true).apply {
                letterSpacing = 0.04f
                setPadding(dp(11), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        val tag = makeText("1 TAP", 9.5f, Color.WHITE, bold = true).apply {
            letterSpacing = 0.12f
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = shapeBg(
                this@MainActivity,
                Color.argb(46, 255, 255, 255),
                50,
                Color.argb(80, 255, 255, 255),
                1
            )
        }
        top.addView(tag)
        heroCard.addView(top)
        heroSubtitle = makeText(heroSubtitleDefault, 12.5f, Color.argb(235, 255, 255, 255)).apply {
            setPadding(0, dp(12), 0, 0)
        }
        heroCard.addView(heroSubtitle)
        heroMeta = makeText("", 10.5f, Color.argb(190, 255, 255, 255)).apply {
            setPadding(0, dp(9), 0, 0)
        }
        heroCard.addView(heroMeta)
        return heroCard
    }

    private inner class StatCell(val root: LinearLayout, val value: TextView, val sub: TextView)

    private fun statCell(label: String): StatCell {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(11), dp(10), dp(11), dp(10))
            background = shapeBg(this@MainActivity, color(R.color.flow_cell), 14, color(R.color.flow_border), 1)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        root.addView(
            makeText(label, 9.5f, color(R.color.flow_text_muted), bold = true).apply {
                letterSpacing = 0.06f
            }
        )
        val value = makeText("—", 17f, color(R.color.flow_text), bold = true).apply {
            setPadding(0, dp(5), 0, 0)
        }
        val sub = makeText("", 10f, color(R.color.flow_text_muted)).apply {
            setPadding(0, dp(2), 0, 0)
        }
        root.addView(value)
        root.addView(sub)
        return StatCell(root, value, sub)
    }

    private fun buildStatusCard(): View {
        val card = card()
        card.addView(sectionHeader(R.drawable.ic_shield, "Ringkasan Kondisi", "Live dari HP & Shizuku"))
        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        val c1 = statCell("REFRESH")
        val c2 = statCell("SUHU BATERAI")
        row1.addView(c1.root)
        row1.addView(space(dp(10)))
        row1.addView(c2.root)
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val c3 = statCell("RAM BEBAS")
        val c4 = statCell("GAME AKTIF")
        row2.addView(c3.root)
        row2.addView(space(dp(10)))
        row2.addView(c4.root)
        card.addView(row1)
        card.addView(row2)
        statRefreshValue = c1.value
        statRefreshSub = c1.sub
        statTempValue = c2.value
        statTempSub = c2.sub
        statRamValue = c3.value
        statRamSub = c3.sub
        statGameValue = c4.value
        statGameSub = c4.sub
        sysStateText = makeText("Baca status sistem…", 11.5f, color(R.color.flow_text_dim)).apply {
            setPadding(0, dp(12), 0, 0)
        }
        card.addView(sysStateText)
        return card
    }

    private fun buildRefreshCard(): View {
        val card = card()
        card.addView(sectionHeader(R.drawable.ic_speed, "Refresh Rate", "Kunci target Hz layar lewat Shizuku"))
        card.addView(
            makeText(
                "Pilih target refresh rate. Di layar 60Hz, 60Hz biasanya paling stabil buat game 60fps.",
                12f,
                color(R.color.flow_text_dim)
            ).apply { setPadding(0, dp(11), 0, 0) }
        )
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(11) }
        }
        refreshChipsHost = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        hsv.addView(
            refreshChipsHost,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        card.addView(hsv)
        refreshNote = makeText("", 11.5f, color(R.color.flow_text_muted)).apply {
            setPadding(0, dp(10), 0, 0)
        }
        card.addView(refreshNote)
        card.addView(
            makeText("Buka setelan layar ›", 12f, color(R.color.flow_cyan), bold = true).apply {
                setPadding(0, dp(10), 0, 0)
                setOnClickListener {
                    try {
                        startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
                    } catch (t: Throwable) {
                        toast("Nggak bisa buka setelan layar")
                    }
                }
            }
        )
        return card
    }

    private fun buildGamesCard(): View {
        val card = card()
        card.addView(sectionHeader(R.drawable.ic_game, "Game Boost", "Game Mode • OS Downscale • AOT compile"))
        card.addView(
            makeText(
                "Game yang dicentang bakal dapat Game Mode performance, FPS override 60 (kalau didukung), prioritas aktif, dan doze whitelist waktu SMOOTH 60 ditekan.",
                12f,
                color(R.color.flow_text_dim)
            ).apply { setPadding(0, dp(11), 0, 0) }
        )
        addSwitchRow(
            card,
            "auto_mode",
            "Auto Mode + Profil per Game",
            "Pas game dicentang dibuka, profilnya otomatis diterapin; dibalikin pas keluar. Butuh izin Usage Access (dikasih via Shizuku)."
        )
        capsText = makeText("Aktifkan Shizuku buat cek dukungan cmd game.", 11f, color(R.color.flow_cyan_soft)).apply {
            setPadding(0, dp(8), 0, 0)
        }
        card.addView(capsText)
        gamesHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        card.addView(gamesHost)
        card.addView(
            makeText("+ Tambah game manual", 12f, color(R.color.flow_cyan), bold = true).apply {
                setPadding(0, dp(6), 0, dp(2))
                setOnClickListener { showAddGameDialog() }
            }
        )
        card.addView(
            makeText("OS Downscale (cmd game)", 12.5f, color(R.color.flow_text), bold = true).apply {
                setPadding(0, dp(14), 0, 0)
            }
        )
        card.addView(
            makeText(
                L.t(
                    "Numpuk di atas downscale internal game. Makin kecil = makin ringan & makin pixel. 0.3x paling ekstrem (khusus Android 12+).",
                    "Stacks on top of the game's internal downscale. Lower = lighter & more pixelated. 0.3x is the most extreme (Android 12+ only)."
                ),
                11f,
                color(R.color.flow_text_muted)
            ).apply { setPadding(0, dp(4), 0, 0) }
        )
        val ds = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(9) }
        }
        downscaleHost = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ds.addView(
            downscaleHost,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        card.addView(ds)
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        }
        val b1 = outlineButton("Terapkan Game Mode", R.drawable.ic_bolt) { onGameModeClick() }
        val b2 = outlineButton("Compile AOT", R.drawable.ic_code) { onCompileClick() }
        btnRow.addView(
            b1,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        btnRow.addView(b2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(btnRow)
        val extreme = outlineButton("EXTREME 60 · 0.3x + Fixed Perf", R.drawable.ic_bolt) { onExtremeClick() }
        card.addView(
            extreme,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )
        return card
    }

    private fun outlineButton(label: String, iconRes: Int, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(11), dp(10), dp(11))
            background = ripple(
                shapeBg(this@MainActivity, color(R.color.flow_cell), 14, color(R.color.flow_border_glow), 1),
                withAlpha(color(R.color.flow_cyan), 0.18f)
            )
            addView(
                ImageView(this@MainActivity).apply {
                    setImageResource(iconRes)
                    setColorFilter(color(R.color.flow_cyan))
                    layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply { marginEnd = dp(6) }
                }
            )
            addView(makeText(label, 12f, color(R.color.flow_text), bold = true))
            setOnClickListener { onClick() }
        }
    }

    private fun buildTuneCard(): View {
        val card = card()
        card.addView(sectionHeader(R.drawable.ic_tune, "Fine Tuning", "Toggle langsung diterapkan via Shizuku"))
        addSwitchRow(card, "anim_fast", "Animasi cepat 0.5x", "Transisi UI kerasa lebih ngebut.")
        addSwitchRow(card, "blur_off", "Matikan blur jendela", "Ngurangi beban GPU buat efek blur.")
        addSwitchRow(card, "scan_off", "Kurangi scan Wi-Fi/Bluetooth", "Scan latar sering bikin ping naik-turun waktu main online.")
        addSwitchRow(
            card,
            "overlay_monitor",
            "Monitor FPS Asli, Suhu & CPU (Overlay)",
            "Muncul cuma di dalam game yang dicentang: [60 FPS | 38°C | CPU 42%]. Tembus sentuhan, butuh izin overlay."
        )
        val posLabel = makeText("Posisi overlay", 11.5f, color(R.color.flow_text_dim), bold = true).apply {
            setPadding(0, dp(10), 0, dp(7))
        }
        card.addView(posLabel)
        val posScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        overlayCornerHost = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        posScroll.addView(
            overlayCornerHost,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        card.addView(posScroll)
        card.addView(
            makeText("Isi overlay", 11.5f, color(R.color.flow_text_dim), bold = true).apply {
                setPadding(0, dp(12), 0, dp(7))
            }
        )
        val contentScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        overlayContentHost = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        contentScroll.addView(
            overlayContentHost,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        card.addView(contentScroll)
        sessionText = makeText("", 11.5f, color(R.color.flow_text_muted)).apply {
            setPadding(0, dp(12), 0, dp(4))
        }
        card.addView(sessionText)
        card.addView(
            View(this).apply {
                setBackgroundColor(withAlpha(color(R.color.flow_border), 0.6f))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
            }
        )
        addSwitchRow(card, "fixed_perf", "Fixed Performance Mode", fixedPerfDesc, last = true)
        card.addView(
            makeText(
                L.t(
                    "Buka setelan baterai (High performance mode) ›",
                    "Open battery settings (High performance mode) ›"
                ),
                12f,
                color(R.color.flow_cyan),
                bold = true
            ).apply {
                setPadding(0, dp(10), 0, 0)
                setOnClickListener {
                    try {
                        startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                    } catch (t: Throwable) {
                        toast(L.t("Nggak bisa buka setelan baterai", "Couldn't open battery settings"))
                    }
                }
            }
        )
        return card
    }

    private fun buildLiveCard(): View {
        val card = card()
        card.addView(
            sectionHeader(
                R.drawable.ic_speed,
                L.t("Monitor Live CPU/GPU", "Live CPU/GPU Monitor"),
                L.t("Update tiap 1 detik via Shizuku + sysfs", "Updates every second via Shizuku + sysfs")
            )
        )
        liveMonitorText = makeText("Baca monitor…", 12.5f, color(R.color.flow_text_dim)).apply {
            setPadding(0, dp(12), 0, 0)
            setLineSpacing(dp(4).toFloat(), 1.1f)
        }
        card.addView(liveMonitorText)
        card.addView(
            makeText(
                L.t(
                    "Di ColorOS beberapa file GPU (load/frekuensi) dibatasi SELinux; model & suhu GPU tetap kebaca kalau sysfs ngizinin.",
                    "On ColorOS some GPU files (load/frequency) are restricted by SELinux; GPU model & temp still show when sysfs allows it."
                ),
                10.5f,
                color(R.color.flow_text_muted)
            ).apply { setPadding(0, dp(9), 0, 0) }
        )
        return card
    }

    private fun renderOverlayChips() {
        if (!::overlayCornerHost.isInitialized || !::overlayContentHost.isInitialized) return
        overlayCornerHost.removeAllViews()
        val corners = listOf("Kanan Atas" to 0, "Kiri Atas" to 1, "Kanan Bawah" to 2, "Kiri Bawah" to 3)
        val corner = prefs.overlayCorner
        for ((label, idx) in corners) {
            val tv = chipView(L.tr(label), idx == corner) {
                prefs.overlayCorner = idx
                renderOverlayChips()
            }
            overlayCornerHost.addView(
                tv,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            )
        }
        overlayContentHost.removeAllViews()
        val compact = chipView(L.tr("FPS + Suhu"), !prefs.overlayShowCpu) {
            prefs.overlayShowCpu = false
            renderOverlayChips()
        }
        val full = chipView(L.tr("FPS + Suhu + CPU"), prefs.overlayShowCpu) {
            prefs.overlayShowCpu = true
            renderOverlayChips()
        }
        overlayContentHost.addView(
            compact,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
        )
        overlayContentHost.addView(
            full,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun updateSessionCard() {
        if (!::sessionText.isInitialized) return
        val s = SessionSummary.decode(prefs.lastSession)
        if (s == null) {
            sessionText.setTextColor(color(R.color.flow_text_muted))
            sessionText.text = L.t(
                "Belum ada sesi game. Nyalain overlay, buka game tercentang, nanti ringkasan sesi muncul di sini.",
                "No game session yet. Turn on the overlay, open a checked game, and the summary will show up here."
            )
            return
        }
        val name = try {
            Games.appLabel(this, s.pkg)
        } catch (_: Throwable) {
            s.pkg
        }
        val mins = s.durationSec / 60
        val secs = s.durationSec % 60
        val dur = if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
        val temp = if (s.maxTempTenths > 0) String.format(Locale.US, "%.1f°C", s.maxTempTenths / 10f) else "--"
        val batt = if (s.batteryStart >= 0 && s.batteryEnd >= 0) {
            val drop = s.batteryStart - s.batteryEnd
            val sign = if (drop >= 0) "-" else "+"
            L.t(
                "Baterai ${s.batteryStart}% → ${s.batteryEnd}% ($sign${kotlin.math.abs(drop)}%)",
                "Battery ${s.batteryStart}% → ${s.batteryEnd}% ($sign${kotlin.math.abs(drop)}%)"
            )
        } else {
            L.t("Baterai —", "Battery —")
        }
        sessionText.setTextColor(color(R.color.flow_text_dim))
        sessionText.text = L.t(
            "Sesi terakhir · $name ($dur)\nAvg ${s.avgFps} FPS · Min ${s.minFps} FPS · Suhu maks $temp\n$batt",
            "Last session · $name ($dur)\nAvg ${s.avgFps} FPS · Min ${s.minFps} FPS · Max temp $temp\n$batt"
        )
    }

    private fun liveShell(): Shell.Stream {
        val existing = liveStream
        if (existing != null) return existing
        val s = Shell.Stream()
        liveStream = s
        return s
    }

    private fun readSysText(path: String): String? = try {
        File(path).readText().trim()
    } catch (_: Throwable) {
        null
    }

    private fun collectLiveInfo(): LiveInfo {
        var cpuPct: Int? = null
        if (Shell.granted()) {
            try {
                val r = liveShell().exec("head -1 /proc/stat", 1500L)
                if (r.ok) {
                    val parts = r.output.lines().firstOrNull()?.trim()?.split(Regex("\\s+")) ?: emptyList()
                    if (parts.size >= 5 && parts[0] == "cpu") {
                        var total = 0L
                        var idle = 0L
                        val upto = minOf(parts.size, 9)
                        for (i in 1 until upto) {
                            val v = parts[i].toLongOrNull() ?: continue
                            total += v
                            if (i == 4 || i == 5) idle += v
                        }
                        if (total > 0L) {
                            val pTotal = prevLiveTotal
                            val pIdle = prevLiveIdle
                            prevLiveTotal = total
                            prevLiveIdle = idle
                            if (pTotal >= 0L && total > pTotal) {
                                val dTotal = total - pTotal
                                val dIdle = (idle - pIdle).coerceAtLeast(0L)
                                cpuPct = ((dTotal - dIdle) * 100.0 / dTotal).toInt().coerceIn(0, 100)
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }
        var sumKhz = 0L
        var maxKhz = 0L
        var coreCount = 0
        for (i in 0 until 16) {
            val khz = readSysText("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")?.toLongOrNull() ?: continue
            sumKhz += khz
            if (khz > maxKhz) maxKhz = khz
            coreCount++
        }
        val cpuAvgMhz = if (coreCount > 0) (sumKhz / coreCount / 1000L).toInt() else null
        val cpuMaxMhz = if (coreCount > 0) (maxKhz / 1000L).toInt() else null
        var cpuTemp = -1f
        var gpuTemp = -1f
        try {
            val zones = File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") } ?: emptyArray()
            for (z in zones) {
                val type = readSysText(File(z, "type").absolutePath)?.lowercase(Locale.US) ?: continue
                val raw = readSysText(File(z, "temp").absolutePath)?.toFloatOrNull() ?: continue
                val c = if (raw > 1000f) raw / 1000f else raw
                if (type.contains("gpu")) {
                    if (c > gpuTemp) gpuTemp = c
                } else if (type.contains("cpu") || type.contains("cpuss")) {
                    if (type.contains("usr") || type.contains("cpuss")) {
                        if (c > cpuTemp) cpuTemp = c
                    }
                }
            }
        } catch (_: Throwable) {
        }
        val gpuModel = readSysText("/sys/kernel/gpu/gpu_model")
            ?.takeIf { it.isNotBlank() && !it.contains("No such") }
        var gpuBusy: Int? = null
        for (path in listOf(
            "/sys/kernel/gpu/gpu_busy",
            "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
            "/sys/class/kgsl/kgsl-3d0/gpubusy"
        )) {
            val raw = readSysText(path) ?: continue
            val nums = Regex("\\d+").findAll(raw).map { it.value }.toList()
            if (nums.isEmpty()) continue
            if (path.endsWith("gpubusy") && nums.size >= 2) {
                val busy = nums[0].toLongOrNull() ?: continue
                val all = nums[1].toLongOrNull() ?: continue
                if (all > 0L) {
                    gpuBusy = (busy * 100.0 / all).toInt().coerceIn(0, 100)
                    break
                }
            } else {
                gpuBusy = nums[0].toIntOrNull()?.coerceIn(0, 100)
                if (gpuBusy != null) break
            }
        }
        var gpuMhz: Int? = null
        for (path in listOf(
            "/sys/class/kgsl/kgsl-3d0/clock_mhz",
            "/sys/class/kgsl/kgsl-3d0/gpuclk",
            "/sys/kernel/gpu/gpu_clock"
        )) {
            val v = readSysText(path)?.toLongOrNull() ?: continue
            if (v <= 0L) continue
            gpuMhz = when {
                v > 1_000_000L -> (v / 1_000_000L).toInt()
                v > 10_000L -> (v / 1000L).toInt()
                else -> v.toInt()
            }
            break
        }
        return LiveInfo(
            cpuPct = cpuPct,
            cpuAvgMhz = cpuAvgMhz,
            cpuMaxMhz = cpuMaxMhz,
            cpuTempC = if (cpuTemp > 0f) cpuTemp else null,
            gpuTempC = if (gpuTemp > 0f) gpuTemp else null,
            gpuModel = gpuModel,
            gpuBusy = gpuBusy,
            gpuMhz = gpuMhz
        )
    }

    private fun updateLiveMonitorView(info: LiveInfo) {
        if (!::liveMonitorText.isInitialized) return
        val load = info.cpuPct?.let { "$it%" } ?: "--"
        val freq = if (info.cpuAvgMhz != null) {
            val max = if (info.cpuMaxMhz != null) " (max ${info.cpuMaxMhz})" else ""
            "${info.cpuAvgMhz} MHz$max"
        } else "--"
        val cTemp = info.cpuTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "--"
        val gTemp = info.gpuTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "--"
        val model = info.gpuModel?.takeIf { it.isNotBlank() } ?: "--"
        val parts = ArrayList<String>()
        info.gpuBusy?.let { parts.add("$it%") }
        info.gpuMhz?.let { parts.add("$it MHz") }
        val gLive = if (parts.isEmpty()) L.t("load/freq —", "load/freq —") else parts.joinToString(" · ")
        liveMonitorText.text = L.t(
            "CPU  : $load · $freq\nSuhu : CPU $cTemp · GPU $gTemp\nGPU  : $model · $gLive",
            "CPU  : $load · $freq\nTemp : CPU $cTemp · GPU $gTemp\nGPU  : $model · $gLive"
        )
    }

    private fun addSwitchRow(card: LinearLayout, key: String, title: String, subtitle: String, last: Boolean = false) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(12))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(makeText(title, 13.5f, color(R.color.flow_text), bold = true))
        val sub = makeText(subtitle, 11f, color(R.color.flow_text_muted)).apply {
            setPadding(0, dp(3), dp(10), 0)
        }
        col.addView(sub)
        row.addView(col)
        val sw = styledSwitch(false)
        sw.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSwitch) return@setOnCheckedChangeListener
            onToggle(key, isChecked)
        }
        row.addView(sw)
        row.setOnClickListener { if (sw.isEnabled) sw.toggle() }
        switches[key] = sw
        switchRows[key] = row
        if (key == "fixed_perf") fixedPerfSub = sub
        card.addView(row)
        if (!last) {
            card.addView(
                View(this).apply {
                    setBackgroundColor(withAlpha(color(R.color.flow_border), 0.6f))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                }
            )
        }
    }

    private fun buildTipsCard(): View {
        val card = card()
        card.addView(sectionHeader(R.drawable.ic_tips, "Tips CODM Anti-Patah", "Khusus OPPO A53 / ColorOS 12.1 & HP sekelas"))
        val tips = listOf(
            "Di CODM: Graphics Quality Low/Smooth, Frame Rate High/60, matikan Depth of Field, Bloom, Shadow, dan Anti-Aliasing.",
            "Downscale 60% udah bantu; kalau masih patah, coba turunin lagi ke level paling ringan atau pakai OS Downscale 0.8x–0.7x di atas.",
            "Main di ruangan sejuk / dekat kipas dan jangan sambil ngecas. Kalau suhu baterai 40°C+, HP bakal throttle dan FPS drop.",
            "Tutup chat/aplikasi lain sebelum main, dan pastikan Wi-Fi stabil — sinyal naik-turun bikin gerakan rubber-band, bukan FPS drop.",
            "Fixed Performance Mode bikin panas lebih cepat di Snapdragon 460, jadi default-nya off. Nyalain cuma kalau HP adem dan lagi butuh dorongan ekstra.",
            "Drop pas war / lihat musuh biasanya beban efek & partikel (CPU/GPU), bukan cuma resolusi. Di CODM matikan juga Real-time Shadows, Ragdoll, dan efek tambahan; di ColorOS nyalain Battery › High performance mode + Game Assistant › Performance/Esports mode."
        )
        for (t in tips) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }
            row.addView(makeText("•", 12f, color(R.color.flow_cyan), bold = true).apply { setPadding(0, 0, dp(8), 0) })
            row.addView(
                makeText(t, 12f, color(R.color.flow_text_dim)),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            card.addView(row)
        }
        val note = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = shapeBg(
                this@MainActivity,
                withAlpha(color(R.color.flow_amber), 0.08f),
                12,
                withAlpha(color(R.color.flow_amber), 0.35f),
                1
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(13) }
        }
        note.addView(makeText("Catatan jujur", 11.5f, color(R.color.flow_amber), bold = true))
        note.addView(
            makeText(
                "OPPO A53 (Snapdragon 460, RAM 4/6 GB) emang bukan kelas 60fps stabil buat CODM. Shizuku nggak bisa ubah governor CPU/GPU kayak root. LIGHT-Flow bantu kurangi stutter: frame pacing, RAM, Game Mode, blur, animasi, dan downscale OS. Hasil tiap HP bisa beda.",
                11.5f,
                color(R.color.flow_text_dim)
            ).apply { setPadding(0, dp(5), 0, 0) }
        )
        card.addView(note)
        return card
    }

    private fun buildLastCard(): View {
        val card = card()
        card.addView(sectionHeader(R.drawable.ic_code, "Aktivitas Terakhir", "Log hasil perintah Shizuku"))
        lastTitle = makeText("Belum ada aktivitas", 13.5f, color(R.color.flow_text), bold = true).apply {
            setPadding(0, dp(12), 0, 0)
        }
        lastMeta = makeText("Tekan SMOOTH 60 buat mulai.", 11.5f, color(R.color.flow_text_muted)).apply {
            setPadding(0, dp(4), 0, 0)
        }
        lastDetailBtn = makeText("Lihat detail perintah ›", 12f, color(R.color.flow_cyan), bold = true).apply {
            setPadding(0, dp(10), 0, 0)
            visibility = View.GONE
        }
        card.addView(lastTitle)
        card.addView(lastMeta)
        card.addView(lastDetailBtn)
        return card
    }

    private fun buildRestoreButton(): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            background = ripple(
                shapeBg(
                    this@MainActivity,
                    withAlpha(color(R.color.flow_red), 0.08f),
                    16,
                    withAlpha(color(R.color.flow_red), 0.45f),
                    1
                ),
                withAlpha(color(R.color.flow_red), 0.22f)
            )
            addView(
                ImageView(this@MainActivity).apply {
                    setImageResource(R.drawable.ic_restore)
                    setColorFilter(color(R.color.flow_red))
                    layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
                }
            )
            addView(makeText("Restore Defaults", 13.5f, color(R.color.flow_red), bold = true))
            setOnClickListener { onRestoreClick() }
        }
    }

    private fun buildAboutCard(): View {
        val card = card()
        card.addView(sectionHeader(R.drawable.ic_shield, "Update & Tentang", "Cek rilis terbaru langsung dari GitHub"))
        updateStatusText = makeText("", 12f, color(R.color.flow_text_dim)).apply {
            setPadding(0, dp(12), 0, 0)
        }
        card.addView(updateStatusText)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        val btn = outlineButton("Cek Update", R.drawable.ic_restore) { checkForUpdates(true) }
        row.addView(btn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(row)
        card.addView(
            makeText("Buka GitHub Releases ›", 12f, color(R.color.flow_cyan), bold = true).apply {
                setPadding(0, dp(10), 0, 0)
                setOnClickListener { openUrl("https://github.com/LIGHTKRUSHER/LIGHT-Flow/releases") }
            }
        )
        refreshUpdateCard()
        return card
    }

    // ---------------------------------------------------------------- rendering

    private fun refreshStatusPill() {
        val ping = Shell.ping()
        val granted = Shell.granted()
        when {
            granted -> stylePill(
                if (Shell.isRoot()) "● Shizuku root" else "● Shizuku siap",
                color(R.color.flow_green_soft),
                withAlpha(color(R.color.flow_green), 0.14f),
                withAlpha(color(R.color.flow_green), 0.45f)
            )
            ping -> stylePill(
                "● Minta izin",
                color(R.color.flow_amber),
                withAlpha(color(R.color.flow_amber), 0.14f),
                withAlpha(color(R.color.flow_amber), 0.45f)
            )
            else -> stylePill(
                "● Shizuku off",
                color(R.color.flow_red),
                withAlpha(color(R.color.flow_red), 0.14f),
                withAlpha(color(R.color.flow_red), 0.45f)
            )
        }
    }

    private fun stylePill(text: String, fg: Int, bg: Int, stroke: Int) {
        statusPill.text = L.tr(text)
        statusPill.setTextColor(fg)
        statusPill.background = ripple(shapeBg(this, bg, 50, stroke, 1), withAlpha(fg, 0.25f))
    }

    private fun syncControls() {
        suppressSwitch = true
        switches["anim_fast"]?.isChecked = prefs.animFast
        switches["blur_off"]?.isChecked = prefs.blurOff
        switches["scan_off"]?.isChecked = prefs.scanOff
        switches["overlay_monitor"]?.isChecked = prefs.overlayEnabled
        switches["auto_mode"]?.isChecked = prefs.autoModeEnabled
        switches["fixed_perf"]?.isChecked = prefs.fixedPerf
        suppressSwitch = false
        applyFixedPerfAvailability()
        renderRefreshChips()
        renderDownscaleChips()
        renderOverlayChips()
        updateSessionCard()
        updateHeroMeta()
        updateGameCountCell()
    }

    private fun applyFixedPerfAvailability() {
        if (!::fixedPerfSub.isInitialized) return
        val known = Shell.granted() && lastState != null
        val supported = if (known) lastState!!.fixedPerfSupported else true
        val sw = switches["fixed_perf"] ?: return
        sw.isEnabled = supported
        sw.alpha = if (supported) 1f else 0.4f
        switchRows["fixed_perf"]?.alpha = if (supported) 1f else 0.55f
        fixedPerfSub.text = if (known && !supported) L.t("Nggak didukung ROM ini.", "Not supported by this ROM.") else fixedPerfDesc
    }

    private fun renderRefreshChips() {
        refreshChipsHost.removeAllViews()
        val target = prefs.refreshTarget
        val list = ArrayList<Int>()
        list.add(0)
        val base = if (lastModes.isNotEmpty()) lastModes else listOf(60, 90, 120)
        for (hz in base) if (!list.contains(hz)) list.add(hz)
        if (target > 0 && !list.contains(target)) list.add(target)
        for (hz in list) {
            val tv = chipView(if (hz == 0) "Auto" else "${hz}Hz", hz == target) { onRefreshChip(hz) }
            refreshChipsHost.addView(
                tv,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            )
        }
    }

    private fun renderDownscaleChips() {
        downscaleHost.removeAllViews()
        val sel = prefs.gameDownscale
        for (p in FlowEngine.DOWNSCALE_OPTIONS) {
            val label = if (p == 0) "Off" else FlowEngine.ratioString(p) + "x"
            val tv = chipView(label, p == sel) { onDownscaleChip(p) }
            downscaleHost.addView(
                tv,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            )
        }
    }

    private fun renderGames() {
        gamesHost.removeAllViews()
        val installed = Games.installedGames(this, prefs.customGames)
        if (installed.isEmpty()) {
            gamesHost.addView(
                makeText(
                    "Belum ada game terdeteksi di HP ini. Tap \"Tambah game manual\" buat masukin package name game.",
                    12f,
                    color(R.color.flow_text_muted)
                ).apply { setPadding(0, dp(10), 0, dp(4)) }
            )
            updateGameCountCell()
            return
        }
        val enabledSet = prefs.enabledGames()
        for (g in installed) {
            val checked = enabledSet == null || enabledSet.contains(g.pkg)
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(makeText(g.name, 13.5f, color(R.color.flow_text), bold = true))
            val sub = if (g.tag.isNotBlank()) "${g.pkg} · ${g.tag}" else g.pkg
            col.addView(
                makeText(sub, 10.5f, color(R.color.flow_text_muted)).apply {
                    setPadding(0, dp(2), 0, 0)
                }
            )
            val prof = prefs.gameProfile(g.pkg)
            val profLabel = buildString {
                append("Auto: ")
                append(if (prof.isExtreme) "EXTREME 60" else "SMOOTH 60")
                append(" · downscale ")
                append(if (prof.downscale > 0) FlowEngine.ratioString(prof.downscale) + "x" else L.t("off", "off"))
                append(" · ")
                append(L.t("atur", "edit"))
                append(" ›")
            }
            col.addView(
                makeText(profLabel, 10.5f, color(R.color.flow_cyan), bold = true).apply {
                    setPadding(0, dp(4), 0, 0)
                    setOnClickListener { showGameProfileDialog(g) }
                }
            )
            row.addView(col)
            val sw = styledSwitch(checked)
            sw.setOnCheckedChangeListener { _, isChecked ->
                if (suppressSwitch) return@setOnCheckedChangeListener
                setGameEnabled(g.pkg, isChecked)
            }
            row.addView(sw)
            row.setOnClickListener { sw.toggle() }
            gamesHost.addView(row)
            gamesHost.addView(
                View(this).apply {
                    setBackgroundColor(withAlpha(color(R.color.flow_border), 0.45f))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
                }
            )
        }
        updateGameCountCell()
    }

    private fun updateHeroMeta() {
        if (!::heroMeta.isInitialized) return
        val parts = ArrayList<String>()
        parts.add(
            if (prefs.refreshTarget > 0) L.t("Target ${prefs.refreshTarget}Hz", "Target ${prefs.refreshTarget}Hz")
            else L.t("Refresh Auto", "Auto Refresh")
        )
        parts.add(
            if (prefs.animFast) L.t("Animasi 0.5x", "Animations 0.5x")
            else L.t("Animasi normal", "Normal animations")
        )
        parts.add(if (prefs.blurOff) "Blur OFF" else "Blur ON")
        parts.add(if (prefs.scanOff) "Scan OFF" else "Scan ON")
        if (prefs.fixedPerf) parts.add("Fixed perf ON")
        if (prefs.gameDownscale > 0) {
            parts.add("OS downscale " + FlowEngine.ratioString(prefs.gameDownscale) + "x")
        }
        val n = selectedGames().size
        parts.add(
            if (n > 0) L.t("$n game", if (n == 1) "1 game" else "$n games")
            else L.t("0 game", "0 games")
        )
        heroMeta.text = parts.joinToString(" · ")
    }

    private fun updateGameCountCell() {
        if (!::statGameValue.isInitialized) return
        val n = selectedGames().size
        statGameValue.text = n.toString()
        statGameSub.text = if (n == 0) L.t("belum ada terpilih", "none selected yet")
        else L.t("game terpilih", "games selected")
    }

    private fun selectedGames(): List<GameInfo> {
        val installed = Games.installedGames(this, prefs.customGames)
        val enabled = prefs.enabledGames() ?: return installed
        return installed.filter { enabled.contains(it.pkg) }
    }

    private fun setGameEnabled(pkg: String, enabled: Boolean) {
        val installed = Games.installedGames(this, prefs.customGames).map { it.pkg }
        val current = prefs.enabledGames()?.toMutableSet() ?: installed.toMutableSet()
        if (enabled) current.add(pkg) else current.remove(pkg)
        prefs.saveEnabledGames(current)
        updateGameCountCell()
        updateHeroMeta()
    }

    private fun updateLastCard() {
        val body = prefs.lastBody
        if (prefs.lastTime == 0L || prefs.lastTitle.isBlank()) {
            lastTitle.text = L.tr("Belum ada aktivitas")
            lastMeta.text = L.tr("Tekan SMOOTH 60 buat mulai.")
            lastMeta.setTextColor(color(R.color.flow_text_muted))
            lastDetailBtn.visibility = View.GONE
            return
        }
        lastTitle.text = L.tr(prefs.lastTitle)
        val time = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()).format(Date(prefs.lastTime))
        lastMeta.text = L.t(
            "$time · ${prefs.lastOk} berhasil, ${prefs.lastFail} gagal, ${prefs.lastSkipped} dilewati",
            "$time · ${prefs.lastOk} succeeded, ${prefs.lastFail} failed, ${prefs.lastSkipped} skipped"
        )
        lastMeta.setTextColor(if (prefs.lastFail > 0) color(R.color.flow_amber) else color(R.color.flow_text_dim))
        lastDetailBtn.visibility = if (body.isBlank()) View.GONE else View.VISIBLE
        lastDetailBtn.setOnClickListener { showTextDialog(prefs.lastTitle, body) }
    }

    // ---------------------------------------------------------------- status refresh

    private fun refreshStatusAsync() {
        refreshStatusPill()
        val granted = Shell.granted()
        if (!granted) {
            capsText.text = L.tr("Aktifkan Shizuku buat cek dukungan cmd game.")
            sysStateText.text = L.tr("Aktifkan Shizuku buat baca status sistem.")
            if (lastState != null) {
                lastState = null
                applyFixedPerfAvailability()
                syncControls()
            }
        }
        executor.execute {
            val state = FlowEngine.readState(applicationContext)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                applyState(state)
            }
        }
    }

    private fun applyState(state: DeviceState) {
        lastState = state
        lastModes = state.modes

        val temp = state.batteryTempC
        if (temp != null) {
            statTempValue.text = String.format(Locale.US, "%.0f°C", temp)
            statTempValue.setTextColor(
                when {
                    temp >= 42f -> color(R.color.flow_red)
                    temp >= 38f -> color(R.color.flow_amber)
                    else -> color(R.color.flow_text)
                }
            )
        } else {
            statTempValue.text = "—"
            statTempValue.setTextColor(color(R.color.flow_text))
        }
        statTempSub.text = state.batteryLevel?.let { L.t("Baterai $it%", "Battery $it%") } ?: L.tr("Baterai —")

        statRamValue.text = formatRam(state.freeRamMb)
        statRamSub.text = L.t("dari ", "of ") + formatRam(state.totalRamMb)

        val peak = state.settings["system|peak_refresh_rate"]?.toFloatOrNull()?.toInt()
        val active = state.activeHz
        when {
            active != null -> {
                statRefreshValue.text = "${active}Hz"
                statRefreshSub.text = L.tr("Aktif")
            }
            peak != null && peak > 0 -> {
                statRefreshValue.text = "${peak}Hz"
                statRefreshSub.text = L.t("Target (setelan)", "Target (setting)")
            }
            prefs.refreshTarget > 0 -> {
                statRefreshValue.text = "${prefs.refreshTarget}Hz"
                statRefreshSub.text = L.t("Target", "Target")
            }
            else -> {
                statRefreshValue.text = "Auto"
                statRefreshSub.text = L.tr("Bebas")
            }
        }

        updateGameCountCell()

        val granted = Shell.granted()
        val s = state.settings
        if (s.isEmpty()) {
            sysStateText.text = L.tr("Aktifkan Shizuku buat baca status sistem.")
        } else {
            val parts = ArrayList<String>()
            val anim = s["global|animator_duration_scale"]?.takeIf { it.isNotBlank() && it != "null" }
                ?: s["global|window_animation_scale"]?.takeIf { it.isNotBlank() && it != "null" }
            if (!anim.isNullOrBlank()) parts.add(L.t("Animasi ${anim}x", "Animations ${anim}x"))
            s["global|disable_window_blur"]?.let {
                if (it == "1") parts.add("Blur OFF") else if (it == "0") parts.add("Blur ON")
            }
            s["global|low_power"]?.let {
                if (it == "1") parts.add(L.t("Hemat baterai ON", "Battery saver ON"))
                else if (it == "0") parts.add(L.t("Hemat baterai OFF", "Battery saver OFF"))
            }
            s["global|wifi_scan_always_enabled"]?.let {
                if (it == "0") parts.add(L.t("Scan Wi-Fi OFF", "Wi-Fi scan OFF"))
            }
            sysStateText.text = if (parts.isEmpty()) L.tr("Status sistem: default.") else parts.joinToString(" · ")
        }

        capsText.text = when {
            !granted -> L.tr("Aktifkan Shizuku buat cek dukungan cmd game.")
            state.gameCaps.isEmpty() -> L.tr("cmd game nggak tersedia di ROM ini.")
            else -> L.t("Dukungan cmd game: ", "cmd game support: ") + listOf("mode", "fps", "downscale").joinToString(" · ") { k ->
                "$k ${if (state.gameCaps.contains(k)) "✓" else "✗"}"
            }
        }

        val modes = state.modes
        refreshNote.text = when {
            !granted -> L.tr("Aktifkan Shizuku buat deteksi mode layar otomatis.")
            modes.isEmpty() -> L.tr("Mode layar nggak kebaca otomatis — pilih target manual.")
            modes.max() <= 60 -> L.t(
                "Layar terdeteksi ${modes.joinToString(" / ")}Hz (maksimal ${modes.max()}Hz — udah mentok). Kunci 60Hz nggak ngubah apa-apa di HP ini.",
                "Display detected at ${modes.joinToString(" / ")}Hz (max ${modes.max()}Hz — already maxed). Locking to 60Hz changes nothing on this phone."
            )
            else -> L.t(
                "Mode layar didukung: ${modes.joinToString(" / ")}Hz.",
                "Supported display modes: ${modes.joinToString(" / ")}Hz."
            )
        }

        renderRefreshChips()
        applyFixedPerfAvailability()
        updateHeroMeta()
    }

    private fun formatRam(mb: Long): String =
        if (mb >= 1024L) String.format(Locale.US, "%.1f GB", mb / 1024f) else "$mb MB"

    // ---------------------------------------------------------------- actions

    private fun runWithPermission(action: () -> Unit) {
        if (Shell.granted()) {
            action()
            return
        }
        pendingAction = action
        if (!Shell.ping()) {
            syncControls()
            showShizukuDialog()
            return
        }
        try {
            Shizuku.requestPermission(REQ_SHIZUKU)
            toast("Setujui permintaan izin Shizuku…")
        } catch (t: Throwable) {
            pendingAction = null
            toast(L.t("Gagal minta izin: ${t.message}", "Permission request failed: ${t.message}"))
        }
        syncControls()
    }

    private fun onStatusPillClick() {
        when {
            Shell.granted() -> {
                toast(if (Shell.isRoot()) "Shizuku aktif (root)" else "Shizuku aktif (ADB shell · uid 2000)")
                refreshStatusAsync()
            }
            Shell.ping() -> runWithPermission { refreshStatusAsync() }
            else -> showShizukuDialog()
        }
    }

    private fun onHeroClick() {
        if (busy) {
            toast("Masih ada proses jalan, tunggu sebentar…")
            return
        }
        runWithPermission { doHero() }
    }

    private fun doHero() {
        val games = selectedGames()
        runReport("SMOOTH 60", true) { prog -> FlowEngine.applySmooth(applicationContext, games, prog) }
    }

    private fun onRefreshChip(hz: Int) {
        if (busy) {
            toast("Masih ada proses jalan, tunggu sebentar…")
            return
        }
        runWithPermission {
            val title = if (hz == 0) "Refresh rate: Auto" else "Refresh rate: ${hz}Hz"
            runReport(title, false) { prog -> FlowEngine.setRefresh(applicationContext, hz, prog) }
        }
    }

    private fun onDownscaleChip(percent: Int) {
        if (busy) {
            toast("Masih ada proses jalan, tunggu sebentar…")
            return
        }
        runWithPermission {
            val games = selectedGames()
            val title = if (percent == 0) "OS Downscale: Off" else "OS Downscale: " + FlowEngine.ratioString(percent) + "x"
            runReport(title, false) { prog -> FlowEngine.setGameDownscale(applicationContext, games, percent, prog) }
        }
    }

    private fun onToggle(key: String, checked: Boolean) {
        if (key == "overlay_monitor") {
            handleOverlayToggle(checked)
            return
        }
        if (key == "auto_mode") {
            handleAutoModeToggle(checked)
            return
        }
        if (busy) {
            toast("Masih ada proses jalan, tunggu sebentar…")
            syncControls()
            return
        }
        runWithPermission {
            runReport(toggleTitle(key, checked), false) { prog ->
                FlowEngine.applyToggle(applicationContext, key, checked, prog)
            }
        }
    }

    private fun handleOverlayToggle(on: Boolean) {
        if (on) {
            if (!Settings.canDrawOverlays(this)) {
                pendingOverlayStart = true
                prefs.overlayEnabled = false
                syncControls()
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                    toast(
                        L.t(
                            "Izinkan 'Tampilkan di atas aplikasi lain' buat overlay FPS.",
                            "Allow 'Display over other apps' for the FPS overlay."
                        )
                    )
                } catch (t: Throwable) {
                    pendingOverlayStart = false
                    toast(L.t("Nggak bisa buka setelan overlay", "Couldn't open overlay settings"))
                }
                return
            }
            prefs.overlayEnabled = true
            FpsOverlayService.start(applicationContext)
            toast(L.t("Overlay FPS aktif", "FPS overlay enabled"))
        } else {
            pendingOverlayStart = false
            prefs.overlayEnabled = false
            FpsOverlayService.stop(applicationContext)
            toast(L.t("Overlay FPS nonaktif", "FPS overlay disabled"))
        }
        syncControls()
    }

    private fun handleAutoModeToggle(on: Boolean) {
        if (!on) {
            prefs.autoModeEnabled = false
            AutoModeService.disable(applicationContext)
            syncControls()
            toast(L.t("Auto Mode nonaktif", "Auto Mode off"))
            return
        }
        if (!Shell.granted()) {
            syncControls()
            runWithPermission { enableAutoMode() }
            return
        }
        enableAutoMode()
    }

    private fun enableAutoMode() {
        prefs.autoModeEnabled = true
        AutoModeService.start(applicationContext)
        executor.execute {
            try {
                Foreground.ensureUsageAccess(applicationContext)
                // Pre-apply each game's profile downscale while no game is on screen;
                // applying it while the game runs makes ColorOS kill the game.
                FlowEngine.applyAutoDownscales(applicationContext)
            } catch (_: Throwable) {
            }
        }
        syncControls()
        toast(L.t("Auto Mode aktif — buka game tercentang", "Auto Mode on — open a checked game"))
    }

    private fun showGameProfileDialog(g: GameInfo) {
        var profile = prefs.gameProfile(g.pkg)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(4))
        }
        val desc = makeText("", 11.5f, color(R.color.flow_text_dim)).apply {
            text = L.t(
                "Profil ini dipakai Auto Mode pas ${g.name} dibuka, dan dibalikin pas keluar.",
                "This profile is applied by Auto Mode when ${g.name} opens, and restored when you leave."
            )
            setPadding(0, 0, 0, dp(4))
        }
        box.addView(desc)
        box.addView(
            makeText("Mode", 11.5f, color(R.color.flow_text_dim), bold = true).apply {
                setPadding(0, dp(8), 0, dp(7))
            }
        )
        val modeHost = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        box.addView(modeHost)
        box.addView(
            makeText("OS Downscale", 11.5f, color(R.color.flow_text_dim), bold = true).apply {
                setPadding(0, dp(12), 0, dp(7))
            }
        )
        val dsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val dsHost = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        dsScroll.addView(
            dsHost,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        box.addView(dsScroll)
        fun render() {
            modeHost.removeAllViews()
            for ((m, label) in listOf("smooth" to "SMOOTH 60", "extreme" to "EXTREME 60")) {
                val tv = chipView(label, profile.mode == m) {
                    profile = profile.copy(mode = m)
                    render()
                }
                modeHost.addView(
                    tv,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(8) }
                )
            }
            dsHost.removeAllViews()
            for (p in FlowEngine.DOWNSCALE_OPTIONS) {
                val label = if (p == 0) L.t("Off", "Off") else FlowEngine.ratioString(p) + "x"
                val tv = chipView(label, profile.downscale == p) {
                    profile = profile.copy(downscale = p)
                    render()
                }
                dsHost.addView(
                    tv,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(8) }
                )
            }
        }
        render()
        val d = AlertDialog.Builder(this)
            .setTitle(L.t("Profil Auto · ${g.name}", "Auto profile · ${g.name}"))
            .setView(box)
            .setPositiveButton(L.tr("Simpan")) { _, _ ->
                prefs.saveGameProfile(g.pkg, profile)
                renderGames()
                if (prefs.autoModeEnabled && Shell.granted()) {
                    executor.execute {
                        try {
                            FlowEngine.applyAutoDownscales(applicationContext)
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
            .setNegativeButton(L.tr("Batal"), null)
            .create()
        d.show()
        styleDialog(d)
    }

    private fun toggleTitle(key: String, on: Boolean): String = when (key) {
        "anim_fast" -> L.t(
            "Animasi cepat ${if (on) "ON" else "OFF"}",
            "Fast animations ${if (on) "ON" else "OFF"}"
        )
        "blur_off" -> L.t(
            "Blur jendela ${if (on) "OFF" else "ON"}",
            "Window blur ${if (on) "OFF" else "ON"}"
        )
        "scan_off" -> L.t(
            "Scan Wi-Fi/Bluetooth ${if (on) "OFF" else "ON"}",
            "Wi-Fi/Bluetooth scan ${if (on) "OFF" else "ON"}"
        )
        "fixed_perf" -> "Fixed Performance Mode ${if (on) "ON" else "OFF"}"
        else -> L.t("Fine tune", "Fine tune")
    }

    private fun onExtremeClick() {
        if (busy) {
            toast("Masih ada proses jalan, tunggu sebentar…")
            return
        }
        runWithPermission {
            val games = selectedGames()
            if (games.isEmpty()) {
                toast("Belum ada game terpilih / terpasang")
                return@runWithPermission
            }
            val names = games.joinToString(", ") { it.name }
            val d = AlertDialog.Builder(this)
                .setTitle("EXTREME 60")
                .setMessage(
                    L.t(
                        "Buat: $names\n\n• OS Downscale 0.3x (paling pixel, paling ringan GPU)\n• Fixed Performance Mode ON\n• Surface pacing + thermal override + blokir heads-up\n• Game Mode performance + prioritas aktif + doze whitelist\n• Soft-freeze aplikasi latar (restricted bucket, tanpa force-stop)\n• Animasi 0.5x, blur off, scan off, kunci layar 60Hz, Thermal Guard ON\n\nBisa bikin HP lebih panas/boros. FPS tetap tergantung CODM & thermal HP. Lanjut?",
                        "For: $names\n\n• OS Downscale 0.3x (most pixelated, lightest GPU load)\n• Fixed Performance Mode ON\n• Surface pacing + thermal override + heads-up off\n• Performance Game Mode + active priority + doze whitelist\n• Soft-freeze background apps (restricted bucket, no force-stop)\n• Animations 0.5x, blur off, scan off, 60Hz lock, Thermal Guard ON\n\nMight make the phone hotter / drain faster. FPS still depends on CODM & phone thermals. Continue?"
                    )
                )
                .setPositiveButton(L.tr("Mulai")) { _, _ ->
                    runReport("EXTREME 60", true) { prog ->
                        FlowEngine.applyExtreme(applicationContext, games, prog)
                    }
                }
                .setNegativeButton(L.tr("Batal"), null)
                .create()
            d.show()
            styleDialog(d)
        }
    }

    private fun onGameModeClick() {
        if (busy) {
            toast("Masih ada proses jalan, tunggu sebentar…")
            return
        }
        runWithPermission {
            val games = selectedGames()
            if (games.isEmpty()) {
                toast("Belum ada game terpilih / terpasang")
                return@runWithPermission
            }
            runReport("Game Mode", true) { prog -> FlowEngine.applyGameMode(applicationContext, games, prog) }
        }
    }

    private fun onCompileClick() {
        if (busy) {
            toast("Masih ada proses jalan, tunggu sebentar…")
            return
        }
        runWithPermission {
            val games = selectedGames()
            if (games.isEmpty()) {
                toast("Belum ada game terpilih / terpasang")
                return@runWithPermission
            }
            val names = games.joinToString(", ") { it.name }
            val d = AlertDialog.Builder(this)
                .setTitle(L.tr("Compile AOT game?"))
                .setMessage(
                    L.t(
                        "Dexopt AOT (speed) buat: $names.\n\nBisa makan waktu 1–3 menit per game dan HP bakal agak berat. Jangan tutup app selama proses.",
                        "AOT dexopt (speed) for: $names.\n\nThis can take 1–3 minutes per game and the phone will be under heavy load. Don't close the app during the process."
                    )
                )
                .setPositiveButton(L.tr("Mulai")) { _, _ ->
                    runReport("Compile AOT", true) { prog -> FlowEngine.compileGames(applicationContext, games, prog) }
                }
                .setNegativeButton(L.tr("Batal"), null)
                .create()
            d.show()
            styleDialog(d)
        }
    }

    private fun onRestoreClick() {
        if (busy) {
            toast("Masih ada proses jalan, tunggu sebentar…")
            return
        }
        runWithPermission {
            val d = AlertDialog.Builder(this)
                .setTitle(L.tr("Restore Defaults?"))
                .setMessage(
                    L.t(
                        "Setelan yang diubah LIGHT-Flow (refresh rate, animasi, blur, scan, game mode, OS downscale, doze whitelist, fixed performance, surface pacing, thermal override, heads-up, soft-freeze standby bucket) dikembalikan ke kondisi normal. Thermal Guard & Auto Mode juga dimatikan.",
                        "Settings changed by LIGHT-Flow (refresh rate, animations, blur, scanning, game mode, OS downscale, doze whitelist, fixed performance, surface pacing, thermal override, heads-up, soft-freeze standby buckets) will be restored to normal. Thermal Guard & Auto Mode are stopped as well."
                    )
                )
                .setPositiveButton(L.tr("Restore")) { _, _ ->
                    if (prefs.autoModeEnabled) {
                        prefs.autoModeEnabled = false
                        AutoModeService.disable(applicationContext)
                    }
                    val games = selectedGames()
                    runReport("Restore Defaults", true) { prog -> FlowEngine.restoreDefaults(applicationContext, games, prog) }
                }
                .setNegativeButton(L.tr("Batal"), null)
                .create()
            d.show()
            styleDialog(d)
        }
    }

    private fun runReport(title: String, dialogMode: Boolean, task: (onProgress: (String) -> Unit) -> RunReport) {
        if (busy) {
            toast("Masih ada proses jalan, tunggu sebentar…")
            return
        }
        busy = true
        heroCard.alpha = 0.82f
        heroCard.isEnabled = false
        heroSubtitle.text = L.t("Menyiapkan perintah…", "Preparing commands…")
        executor.execute {
            val report = try {
                task { msg ->
                    runOnUiThread {
                        if (busy) heroSubtitle.text = L.t("Memproses: $msg", "Running: $msg")
                    }
                }
            } catch (t: Throwable) {
                RunReport(title, listOf(CmdResult("Error", "-", false, t.message ?: t.javaClass.simpleName)))
            }
            saveLast(report)
            runOnUiThread {
                busy = false
                heroCard.alpha = 1f
                heroCard.isEnabled = true
                heroSubtitle.text = heroSubtitleDefault
                syncControls()
                updateLastCard()
                if (prefs.smoothActive) {
                    ThermalGuardService.start(applicationContext)
                } else {
                    ThermalGuardService.stop(applicationContext)
                }
                if (dialogMode || report.failCount > 0) {
                    showResultDialog(report)
                } else {
                    toast(summaryLine(report))
                }
                refreshStatusAsync()
            }
        }
    }

    private fun summaryLine(r: RunReport): String {
        val parts = ArrayList<String>()
        parts.add(L.t("${r.okCount} berhasil", "${r.okCount} succeeded"))
        if (r.failCount > 0) parts.add(L.t("${r.failCount} gagal", "${r.failCount} failed"))
        if (r.skippedCount > 0) parts.add(L.t("${r.skippedCount} dilewati", "${r.skippedCount} skipped"))
        return r.title + " · " + parts.joinToString(", ")
    }

    private fun saveLast(report: RunReport) {
        val p = Prefs(applicationContext)
        p.lastTitle = report.title
        p.lastBody = plainReportBody(report)
        p.lastOk = report.okCount
        p.lastFail = report.failCount
        p.lastSkipped = report.skippedCount
        p.lastTime = System.currentTimeMillis()
    }

    private fun plainReportBody(report: RunReport): String {
        val sb = StringBuilder()
        for (r in report.results) {
            val mark = when {
                r.skipped -> "[–]"
                r.ok -> "[✓]"
                else -> "[✗]"
            }
            sb.append(mark).append(' ').append(r.label).append('\n')
            sb.append("    $ ").append(r.cmd).append('\n')
            sb.append("    ").append(r.output).append('\n')
        }
        if (sb.isEmpty()) sb.append(L.tr("Tidak ada perintah yang dijalankan."))
        return sb.toString().trim()
    }

    private fun formatReport(report: RunReport): CharSequence {
        val sb = SpannableStringBuilder()
        if (report.results.isEmpty()) {
            sb.append(L.tr("Tidak ada perintah yang dijalankan."))
            return sb
        }
        for ((idx, r) in report.results.withIndex()) {
            val mark: String
            val markColor: Int
            when {
                r.skipped -> {
                    mark = "–"
                    markColor = color(R.color.flow_amber)
                }
                r.ok -> {
                    mark = "✓"
                    markColor = color(R.color.flow_green_soft)
                }
                else -> {
                    mark = "✗"
                    markColor = color(R.color.flow_red)
                }
            }
            appendSpan(sb, "$mark ${r.label}\n", markColor, bold = true)
            appendSpan(sb, "  $ ${r.cmd}\n", color(R.color.flow_text_muted), small = true)
            appendSpan(
                sb,
                "  ${r.output}\n",
                if (r.ok && !r.skipped) color(R.color.flow_text_dim) else markColor,
                small = true
            )
            if (idx != report.results.lastIndex) sb.append("\n")
        }
        return sb
    }

    private fun appendSpan(
        sb: SpannableStringBuilder,
        text: String,
        fg: Int,
        bold: Boolean = false,
        small: Boolean = false
    ) {
        val start = sb.length
        sb.append(text)
        val end = sb.length
        sb.setSpan(ForegroundColorSpan(fg), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (bold) sb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (small) sb.setSpan(RelativeSizeSpan(0.92f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    // ---------------------------------------------------------------- dialogs

    private fun styleDialog(dialog: AlertDialog) {
        val w = dialog.window ?: return
        w.setBackgroundDrawable(shapeBg(this, color(R.color.flow_surface_high), 22, color(R.color.flow_border_glow), 1))
        val dm = resources.displayMetrics
        w.setLayout((dm.widthPixels * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun showResultDialog(report: RunReport) {
        val summary = makeText(
            L.t(
                "${report.okCount} berhasil · ${report.failCount} gagal · ${report.skippedCount} dilewati",
                "${report.okCount} succeeded · ${report.failCount} failed · ${report.skippedCount} skipped"
            ),
            11.5f,
            color(R.color.flow_text_dim)
        ).apply { setPadding(dp(20), dp(12), dp(20), dp(4)) }
        val tv = TextView(this).apply {
            text = formatReport(report)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setLineSpacing(0f, 1.18f)
            setTextColor(color(R.color.flow_text))
            setTextIsSelectable(true)
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        val scroll = ScrollView(this).apply {
            addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(summary)
        box.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.48f).toInt()
            )
        )
        val dialog = AlertDialog.Builder(this)
            .setTitle(L.tr(report.title))
            .setView(box)
            .setPositiveButton(L.tr("Tutup"), null)
            .create()
        dialog.show()
        styleDialog(dialog)
    }

    private fun showTextDialog(title: String, body: String) {
        if (body.isBlank()) return
        val tv = TextView(this).apply {
            text = body
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTextColor(color(R.color.flow_text_dim))
            typeface = Typeface.MONOSPACE
            setLineSpacing(0f, 1.2f)
            setTextIsSelectable(true)
            setPadding(dp(20), dp(10), dp(20), dp(10))
        }
        val scroll = ScrollView(this).apply {
            addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val wrap = FrameLayout(this).apply {
            addView(
                scroll,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (resources.displayMetrics.heightPixels * 0.52f).toInt()
                )
            )
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (title.isBlank()) L.tr("Detail Perintah") else L.tr(title))
            .setView(wrap)
            .setPositiveButton(L.tr("Tutup"), null)
            .create()
        dialog.show()
        styleDialog(dialog)
    }

    private fun showShizukuDialog() {
        val dialog = AlertDialog.Builder(this)
            .setTitle(L.tr("Aktifkan Shizuku dulu"))
            .setMessage(
                L.t(
                    "LIGHT-Flow jalanin perintah ADB lewat Shizuku, tanpa root.\n\n" +
                        "1. Install Shizuku (Play Store / GitHub).\n" +
                        "2. Buka Shizuku → mulai lewat Wireless Debugging (Android 11+) atau ADB.\n" +
                        "3. Balik ke sini, tap \"Minta Izin\" lalu pilih Allow.\n\n" +
                        "Kalau Shizuku belum jalan, tombol \"Buka Shizuku\" bakal buka app-nya (atau halaman unduh kalau belum terpasang).",
                    "LIGHT-Flow runs ADB commands through Shizuku, no root required.\n\n" +
                        "1. Install Shizuku (Play Store / GitHub).\n" +
                        "2. Open Shizuku → start via Wireless Debugging (Android 11+) or ADB.\n" +
                        "3. Come back here, tap \"Grant Permission\" and choose Allow.\n\n" +
                        "If Shizuku isn't running, the \"Open Shizuku\" button opens the app (or the download page if it isn't installed)."
                )
            )
            .setPositiveButton(L.tr("Buka Shizuku")) { _, _ -> openShizuku() }
            .setNeutralButton(L.tr("Minta Izin")) { _, _ ->
                if (Shell.ping()) {
                    runWithPermission { refreshStatusAsync() }
                } else {
                    toast("Shizuku belum jalan. Start dulu di app Shizuku.")
                    openShizuku()
                }
            }
            .setNegativeButton(L.tr("Tutup"), null)
            .create()
        dialog.show()
        styleDialog(dialog)
    }

    private fun openShizuku() {
        val launch = packageManager.getLaunchIntentForPackage(PACKAGE_SHIZUKU)
        if (launch != null) {
            try {
                startActivity(launch)
                return
            } catch (_: Throwable) {
            }
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RikkaApps/Shizuku/releases/latest")))
        } catch (t: Throwable) {
            toast(L.t("Nggak bisa buka browser: ${t.message}", "Couldn't open browser: ${t.message}"))
        }
    }

    private fun showAddGameDialog() {
        val input = EditText(this).apply {
            hint = "com.publisher.game"
            setHintTextColor(color(R.color.flow_text_muted))
            setTextColor(color(R.color.flow_text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            isSingleLine = true
            setBackground(shapeBg(this@MainActivity, color(R.color.flow_cell), 12, color(R.color.flow_border_glow), 1))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val wrap = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), dp(0))
            addView(input, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(L.tr("Tambah game manual"))
            .setMessage(L.tr("Masukin package name game (bisa dicek di URL Play Store: id=...)."))
            .setView(wrap)
            .setPositiveButton(L.tr("Tambah"), null)
            .setNegativeButton(L.tr("Batal"), null)
            .create()
        dialog.show()
        styleDialog(dialog)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val pkg = input.text.toString().trim()
            if (!Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$").matches(pkg)) {
                toast("Format package name nggak valid")
                return@setOnClickListener
            }
            if (!Games.isInstalled(this, pkg)) {
                toast("Game nggak terpasang di HP ini")
                return@setOnClickListener
            }
            val custom = prefs.customGames + pkg
            prefs.customGames = custom
            val installed = Games.installedGames(this, prefs.customGames).map { it.pkg }
            val enabled = prefs.enabledGames()?.toMutableSet() ?: installed.toMutableSet()
            enabled.add(pkg)
            prefs.saveEnabledGames(enabled)
            dialog.dismiss()
            renderGames()
            updateHeroMeta()
            toast(L.t("${Games.appLabel(this, pkg)} ditambahkan", "${Games.appLabel(this, pkg)} added"))
        }
    }

    // ---------------------------------------------------------------- update checker

    private fun appVersion(): String = BuildConfig.VERSION_NAME

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (t: Throwable) {
            toast(L.t("Nggak bisa buka link: ${t.message}", "Couldn't open link: ${t.message}"))
        }
    }

    private fun refreshUpdateCard() {
        if (!::updateStatusText.isInitialized) return
        val v = appVersion()
        val avail = updateAvailableVersion
        if (avail != null) {
            updateStatusText.text = L.t(
                "Update tersedia: v$avail (terpasang v$v). Tap \"Cek Update\" buat download.",
                "Update available: v$avail (installed v$v). Tap \"Check Update\" to download."
            )
            updateStatusText.setTextColor(color(R.color.flow_amber))
        } else {
            updateStatusText.text = L.t(
                "Versi terpasang: v$v · cek update otomatis tiap app dibuka.",
                "Installed version: v$v · auto-checks every time the app opens."
            )
            updateStatusText.setTextColor(color(R.color.flow_text_dim))
        }
    }

    private fun showBanner(
        title: String,
        subtitle: String = "",
        accent: Int = color(R.color.flow_cyan),
        durationMs: Long = 3600L
    ) {
        bannerHandler.removeCallbacks(bannerHideRunnable)
        bannerView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        val banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(11), dp(12), dp(11))
            background = shapeBg(this@MainActivity, color(R.color.flow_surface_high), 16, withAlpha(accent, 0.55f), 1)
            elevation = dp(10).toFloat()
            isClickable = true
            setOnClickListener { hideBanner() }
        }
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_bolt)
            setColorFilter(accent)
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(10) }
        }
        banner.addView(icon)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        col.addView(makeText(title, 13f, color(R.color.flow_text), bold = true))
        if (subtitle.isNotBlank()) {
            col.addView(
                makeText(subtitle, 11f, color(R.color.flow_text_dim)).apply {
                    setPadding(0, dp(2), 0, 0)
                }
            )
        }
        banner.addView(col)
        bannerHost.addView(
            banner,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        bannerView = banner
        bannerHandler.postDelayed(bannerHideRunnable, durationMs)
    }

    private fun hideBanner() {
        bannerHandler.removeCallbacks(bannerHideRunnable)
        bannerView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        bannerView = null
    }

    private fun downloadStatus(id: Long): Int {
        val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        var status = DownloadManager.STATUS_FAILED
        try {
            dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    if (idx >= 0) status = c.getInt(idx)
                }
            }
        } catch (_: Throwable) {
        }
        return status
    }

    private fun checkForUpdates(manual: Boolean) {
        if (updateChecking) {
            if (manual) showBanner(L.tr("Mengecek update…"), L.tr("Tunggu sebentar, request sebelumnya masih jalan."))
            return
        }
        updateChecking = true
        if (manual) showBanner(L.tr("Mengecek update…"), L.t("Menghubungi GitHub Releases LIGHT-Flow.", "Contacting LIGHT-Flow GitHub Releases."))
        UpdateChecker.fetchLatest { release, error ->
            updateChecking = false
            if (isFinishing || isDestroyed) return@fetchLatest
            if (release == null) {
                if (manual) {
                    showInfoDialog(
                        L.tr("Gagal cek update"),
                        L.t(
                            "Nggak bisa ambil info rilis terbaru dari GitHub" + (if (!error.isNullOrBlank()) " ($error)." else "."),
                            "Couldn't fetch the latest release info from GitHub" + (if (!error.isNullOrBlank()) " ($error)." else ".")
                        )
                    )
                }
                return@fetchLatest
            }
            val current = appVersion()
            if (UpdateChecker.isNewer(release.version, current)) {
                updateAvailableVersion = release.version
                refreshUpdateCard()
                if (!manual && prefs.skippedUpdateVersion == release.version) return@fetchLatest
                showUpdateAvailableDialog(release, current)
            } else {
                updateAvailableVersion = null
                refreshUpdateCard()
                if (manual) {
                    showInfoDialog(
                        L.tr("LIGHT-Flow udah terbaru"),
                        L.t(
                            "Versi terpasang: v$current.\nRilis terbaru di GitHub: ${release.tag}.\n\nNggak ada update baru buat sekarang.",
                            "Installed version: v$current.\nLatest GitHub release: ${release.tag}.\n\nNo new update right now."
                        )
                    )
                }
            }
        }
    }

    private fun plainReleaseNotes(raw: String): String = raw.lines()
        .map { it.trim().trimStart('#').trim().replace("**", "").replace("`", "") }
        .filter { it.isNotBlank() }
        .joinToString("\n")

    private fun showInfoDialog(
        title: String,
        message: String,
        positive: String = "Tutup",
        onPositive: (() -> Unit)? = null
    ) {
        val d = AlertDialog.Builder(this)
            .setTitle(L.tr(title))
            .setMessage(L.tr(message))
            .setPositiveButton(L.tr(positive)) { _, _ -> onPositive?.invoke() }
            .create()
        d.show()
        styleDialog(d)
    }

    private fun showUpdateAvailableDialog(release: FlowRelease, current: String) {
        val notes = plainReleaseNotes(release.notes)
        val message = buildString {
            append(
                L.t(
                    "Versi terpasang: v$current\nVersi terbaru: ${release.tag}\n",
                    "Installed version: v$current\nLatest version: ${release.tag}\n"
                )
            )
            if (notes.isNotBlank()) {
                append("\n")
                append(notes)
            }
            if (release.apkUrl.isNullOrBlank()) {
                append(
                    L.t(
                        "\n\nAPK belum ada di rilis ini — buka halaman GitHub buat download manual.",
                        "\n\nThis release doesn't include an APK yet — open the GitHub page to download manually."
                    )
                )
            }
        }
        val d = AlertDialog.Builder(this)
            .setTitle(L.t("Update tersedia: ${release.tag}", "Update available: ${release.tag}"))
            .setMessage(message)
            .setPositiveButton(L.t("Download + Install (1 tap)", "Download + Install (1 tap)")) { _, _ ->
                if (release.apkUrl.isNullOrBlank()) openUrl(release.htmlUrl) else startUpdateDownload(release)
            }
            .setNegativeButton(L.tr("Nanti")) { _, _ -> prefs.skippedUpdateVersion = release.version }
            .setNeutralButton(L.tr("GitHub")) { _, _ -> openUrl(release.htmlUrl) }
            .create()
        d.show()
        styleDialog(d)
    }

    private fun startUpdateDownload(release: FlowRelease) {
        val fileName = release.apkName ?: "LIGHT-Flow-v${release.version}.apk"
        if (release.apkUrl.isNullOrBlank()) {
            showInfoDialog(L.tr("Update gagal"), L.t("Rilis ${release.tag} belum nyertain file APK.", "Release ${release.tag} doesn't include an APK file yet."))
            return
        }
        val target = UpdateChecker.downloadedApkFile(this, fileName)
        if (target.exists() && prefs.updateDownloadVersion == release.version) {
            prefs.updateDownloadFile = fileName
            if (Shell.granted()) autoInstallUpdate(target, release.version) else showUpdateReadyDialog()
            return
        }
        val existingId = prefs.updateDownloadId
        if (existingId > 0L) {
            val status = downloadStatus(existingId)
            if (status == DownloadManager.STATUS_RUNNING ||
                status == DownloadManager.STATUS_PENDING ||
                status == DownloadManager.STATUS_PAUSED
            ) {
                showBanner(L.tr("Update lagi di-download"), fileName)
                return
            }
        }
        try {
            if (target.exists()) target.delete()
            val id = UpdateChecker.startDownload(this, release, fileName)
            if (id <= 0L) throw IllegalStateException("download enqueue failed")
            prefs.updateDownloadId = id
            prefs.updateDownloadVersion = release.version
            prefs.updateDownloadFile = fileName
            prefs.updateReadyPending = false
            showBanner(L.tr("Download update dimulai"), fileName, color(R.color.flow_green_soft))
        } catch (t: Throwable) {
            showInfoDialog(L.tr("Download gagal"), L.t("Nggak bisa mulai download: ${t.message ?: t.javaClass.simpleName}", "Couldn't start download: ${t.message ?: t.javaClass.simpleName}"))
        }
    }

    private fun handleDownloadFinished(id: Long) {
        val status = downloadStatus(id)
        if (status == DownloadManager.STATUS_SUCCESSFUL) {
            prefs.updateDownloadId = -1L
            val fileName = prefs.updateDownloadFile
            val file = if (fileName.isNotBlank()) UpdateChecker.downloadedApkFile(this, fileName) else null
            if (Shell.granted() && file != null && file.exists()) {
                prefs.updateReadyPending = false
                autoInstallUpdate(file, prefs.updateDownloadVersion)
            } else {
                prefs.updateReadyPending = true
                if (inForeground) showUpdateReadyDialog()
            }
        } else if (status == DownloadManager.STATUS_FAILED) {
            prefs.updateDownloadId = -1L
            prefs.updateReadyPending = false
            showBanner(L.tr("Download update gagal"), L.tr("Coba lagi dari tab Info › Cek Update"), color(R.color.flow_red), 4500L)
        }
    }

    private var updateInstalling = false

    /** One-tap update: DownloadManager finishes -> copy to /data/local/tmp -> pm install -r via Shizuku. */
    private fun autoInstallUpdate(file: File, version: String) {
        if (updateInstalling) return
        updateInstalling = true
        val label = if (version.isBlank()) file.name else "v$version"
        showBanner(
            L.t("Menginstall update $label via Shizuku…", "Installing update $label via Shizuku…"),
            file.name,
            color(R.color.flow_cyan),
            60_000L
        )
        executor.execute {
            val result = UpdateChecker.installViaShizuku(file)
            runOnUiThread {
                updateInstalling = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result.ok) {
                    showBanner(
                        L.t("Update $label terpasang ✓", "Update $label installed ✓"),
                        L.t(
                            "Kalau app belum nutup sendiri, buka ulang LIGHT-Flow biar versi baru kepakai.",
                            "If the app hasn't closed itself yet, reopen LIGHT-Flow to use the new version."
                        ),
                        color(R.color.flow_green_soft),
                        10_000L
                    )
                } else {
                    prefs.updateReadyPending = true
                    showBanner(
                        L.tr("Install gagal"),
                        result.message.take(140),
                        color(R.color.flow_red),
                        5000L
                    )
                    showUpdateReadyDialog()
                }
            }
        }
    }

    private fun checkPendingUpdateDownload() {
        val id = prefs.updateDownloadId
        if (id <= 0L) return
        val status = downloadStatus(id)
        if (status == DownloadManager.STATUS_SUCCESSFUL || status == DownloadManager.STATUS_FAILED) {
            handleDownloadFinished(id)
        }
    }

    private fun showUpdateReadyDialog() {
        val fileName = prefs.updateDownloadFile
        if (fileName.isBlank()) {
            prefs.updateReadyPending = false
            return
        }
        prefs.updateReadyPending = false
        val d = AlertDialog.Builder(this)
            .setTitle(L.tr("Update siap di-install"))
            .setMessage(
                L.t(
                    "File $fileName udah ke-download. Install sekarang? Android bakal minta izin \"Install unknown apps\" kalau belum dikasih.",
                    "$fileName has been downloaded. Install now? Android will ask for \"Install unknown apps\" permission if it isn't granted yet."
                )
            )
            .setPositiveButton(L.tr("Install")) { _, _ -> installUpdateApk() }
            .setNegativeButton(L.tr("Nanti"), null)
            .create()
        d.show()
        styleDialog(d)
    }

    private fun installUpdateApk() {
        val fileName = prefs.updateDownloadFile
        if (fileName.isBlank()) return
        val file = UpdateChecker.downloadedApkFile(this, fileName)
        if (!file.exists()) {
            showInfoDialog(
                L.tr("Update gagal"),
                L.t(
                    "File APK update nggak ketemu. Download ulang dari tab Info.",
                    "Update APK file not found. Download it again from the Info tab."
                )
            )
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            installAfterPermission = true
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (t: Throwable) {
                installAfterPermission = false
                showInfoDialog(
                    L.tr("Izin diperlukan"),
                    L.t(
                        "Kasih izin \"Install unknown apps\" buat LIGHT-Flow dulu, terus balik ke sini.",
                        "Grant the \"Install unknown apps\" permission for LIGHT-Flow first, then come back here."
                    )
                )
            }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                clipData = ClipData.newRawUri("apk", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (t: Throwable) {
            showInfoDialog(L.tr("Install gagal"), L.t("Nggak bisa buka installer: ${t.message ?: t.javaClass.simpleName}", "Couldn't open installer: ${t.message ?: t.javaClass.simpleName}"))
        }
    }

    // ---------------------------------------------------------------- misc

    private fun toast(msg: String) {
        Toast.makeText(this, L.tr(msg), Toast.LENGTH_SHORT).show()
    }
}
