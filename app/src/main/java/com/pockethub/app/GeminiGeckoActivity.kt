package com.pockethub.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import java.io.File

private object GeminiGeckoHolder {
    const val GEMINI_URL = "https://gemini.google.com/app"
    private const val TURBO_EXT_URI = "resource://android/assets/gemini_turbo/"

    @Volatile
    private var runtime: GeckoRuntime? = null

    @Volatile
    private var geminiSession: GeckoSession? = null

    @Volatile
    private var portalSession: GeckoSession? = null

    @Volatile
    var geminiCanGoBack: Boolean = false

    @Volatile
    var portalCanGoBack: Boolean = false

    @Volatile
    var progressListener: ((Int) -> Unit)? = null

    private fun writeTurboGeckoConfig(appContext: Context): String? {
        return runCatching {
            val file = File(appContext.filesDir, "pockethub-geckoview-config.yaml")
            file.writeText(
                """
                prefs:
                  fission.autostart: false
                  ui.prefersReducedMotion: 1
                  general.smoothScroll: false
                  layout.css.backdrop-filter.enabled: false
                  image.animation_mode: "none"
                  dom.animations.offscreen-throttling: true
                  nglayout.initialpaint.delay: 0
                  browser.cache.memory.capacity: 32768
                  network.http.http3.enabled: false
                  datareporting.policy.dataSubmissionEnabled: false
                  toolkit.telemetry.enabled: false
                  toolkit.telemetry.unified: false
                  app.shield.optoutstudies.enabled: false
                  dom.battery.enabled: false
                  dom.gamepad.enabled: false
                  media.peerconnection.enabled: false
                """.trimIndent() + "\n"
            )
            file.absolutePath
        }.getOrNull()
    }

    @Synchronized
    fun getOrCreateRuntime(appContext: Context, fontScalePercent: Int, darkMode: Boolean): GeckoRuntime {
        val existing = runtime
        if (existing != null) {
            applyRuntimeSettings(existing, fontScalePercent, darkMode)
            return existing
        }

        val builder = GeckoRuntimeSettings.Builder()
            .automaticFontSizeAdjustment(false)
            .fontSizeFactor(fontScalePercent.coerceIn(50, 150) / 100f)
            .preferredColorScheme(
                if (darkMode) GeckoRuntimeSettings.COLOR_SCHEME_DARK
                else GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            )
            .consoleOutput(false)
            .remoteDebuggingEnabled(false)
            .aboutConfigEnabled(false)

        val configPath = writeTurboGeckoConfig(appContext)
        if (!configPath.isNullOrBlank()) {
            builder.configFilePath(configPath)
        }

        val created = GeckoRuntime.create(appContext, builder.build())
        runtime = created
        return created
    }

    fun applyRuntimeSettings(rt: GeckoRuntime, fontScalePercent: Int, darkMode: Boolean) {
        runCatching {
            rt.settings.automaticFontSizeAdjustment = false
            rt.settings.fontSizeFactor = fontScalePercent.coerceIn(50, 150) / 100f
            rt.settings.preferredColorScheme =
                if (darkMode) GeckoRuntimeSettings.COLOR_SCHEME_DARK
                else GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
        }
    }

    @Synchronized
    fun getOrCreateSession(rt: GeckoRuntime, isPortal: Boolean, targetUrl: String): GeckoSession {
        val existing = if (isPortal) portalSession else geminiSession
        if (existing != null && existing.isOpen) {
            if (isPortal && targetUrl.isNotBlank()) {
                existing.loadUri(targetUrl)
            }
            return existing
        }

        val sessionSettings = GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .build()

        val created = GeckoSession(sessionSettings)
        created.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                if (isPortal) portalCanGoBack = canGoBack else geminiCanGoBack = canGoBack
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny> {
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                    session.loadUri(request.uri)
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }
        }

        created.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onProgressChange(session: GeckoSession, progress: Int) {
                progressListener?.invoke(progress)
            }
        }

        created.open(rt)
        if (isPortal) {
            portalSession = created
            created.loadUri(targetUrl.ifBlank { GEMINI_URL })
        } else {
            geminiSession = created
            // 先确保内置极速扩展装好再加载页面，保证首屏就生效去动画与加粗
            val installResult = runCatching {
                rt.webExtensionController.installBuiltIn(TURBO_EXT_URI)
            }.getOrNull()

            if (installResult != null) {
                installResult.accept(
                    { created.loadUri(GEMINI_URL) },
                    { created.loadUri(GEMINI_URL) }
                )
            } else {
                created.loadUri(GEMINI_URL)
            }
        }

        return created
    }
}

class GeminiGeckoActivity : ComponentActivity() {

    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"

        fun openUrl(context: Context, url: String, title: String = "") {
            val intent = Intent(context, GeminiGeckoActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
            }
            context.startActivity(intent)
        }
    }

    private lateinit var geckoView: GeckoView
    private lateinit var runtime: GeckoRuntime
    private lateinit var session: GeckoSession
    private lateinit var progressBar: ProgressBar
    private lateinit var fontLabel: TextView
    private var fontScalePct: Int = 100
    private var isPortalMode: Boolean = false

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        v.toFloat(),
        resources.displayMetrics
    ).toInt()

    private fun updateFontScale(newPct: Int) {
        val clamped = newPct.coerceIn(50, 150)
        fontScalePct = clamped
        fontLabel.text = "$clamped%"
        val cfg = HubStore.loadConfig(this)
        if (cfg.fontScalePercent != clamped) {
            HubStore.saveConfig(this, cfg.copy(fontScalePercent = clamped))
        }
        GeminiGeckoHolder.applyRuntimeSettings(runtime, clamped, cfg.darkMode)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val customUrl = intent.getStringExtra(EXTRA_URL)?.trim().orEmpty()
        isPortalMode = customUrl.isNotBlank()
        val homeUrl = if (isPortalMode) customUrl else GeminiGeckoHolder.GEMINI_URL

        val cfg = HubStore.loadConfig(this)
        fontScalePct = cfg.fontScalePercent.coerceIn(50, 150)

        if (cfg.keepScreenOnAi) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val isDark = cfg.darkMode
        val bgColor = if (isDark) Color.parseColor("#0B1220") else Color.parseColor("#FFFFFF")
        val barColor = if (isDark) Color.parseColor("#111827") else Color.parseColor("#FAFAFA")
        val pillBg = if (isDark) Color.parseColor("#1E293B") else Color.parseColor("#EEF2F6")
        val textColor = if (isDark) Color.parseColor("#F1F5F9") else Color.parseColor("#111827")
        val subTextColor = if (isDark) Color.parseColor("#94A3B8") else Color.parseColor("#475569")
        val accentColor = if (isDark) Color.parseColor("#38BDF8") else Color.parseColor("#0284C7")
        val dividerColor = if (isDark) Color.parseColor("#1F2937") else Color.parseColor("#E5E7EB")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // 精致极简顶栏（36dp）：← | [ A- 100% A+ ] | 刷新 | 新对话/首页
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(barColor)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(36)
            )
        }

        fun makeBtn(label: String, color: Int, bold: Boolean = false, padH: Int = 8, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                if (bold) setTypeface(null, Typeface.BOLD)
                setPadding(dp(padH), dp(3), dp(padH), dp(3))
                setOnClickListener { onClick() }
            }
        }

        val backBtn = makeBtn("← 返回", accentColor, bold = true, padH = 6) {
            val canBack = if (isPortalMode) GeminiGeckoHolder.portalCanGoBack else GeminiGeckoHolder.geminiCanGoBack
            if (canBack) session.goBack() else finish()
        }

        val spacerLeft = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val fontPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(pillBg)
                cornerRadius = dp(14).toFloat()
            }
            setPadding(dp(4), dp(1), dp(4), dp(1))
        }
        val fontDownBtn = makeBtn("A-", textColor, bold = true, padH = 8) {
            updateFontScale(fontScalePct - 5)
        }
        fontLabel = makeBtn("$fontScalePct%", subTextColor, bold = false, padH = 4) {
            updateFontScale(100)
        }
        val fontUpBtn = makeBtn("A+", textColor, bold = true, padH = 8) {
            updateFontScale(fontScalePct + 5)
        }
        fontPill.addView(fontDownBtn)
        fontPill.addView(fontLabel)
        fontPill.addView(fontUpBtn)

        val spacerRight = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val reloadBtn = makeBtn("刷新", subTextColor, bold = false, padH = 6) {
            session.reload()
        }
        val homeBtn = makeBtn(if (isPortalMode) "首页" else "新对话", accentColor, bold = true, padH = 6) {
            session.loadUri(homeUrl)
        }

        topBar.addView(backBtn)
        topBar.addView(spacerLeft)
        topBar.addView(fontPill)
        topBar.addView(spacerRight)
        topBar.addView(reloadBtn)
        topBar.addView(homeBtn)
        root.addView(topBar)

        val divider = View(this).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1)
            )
        }
        root.addView(divider)

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(2)
            )
        }
        root.addView(progressBar)

        geckoView = GeckoView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        root.addView(geckoView)
        setContentView(root)

        runtime = GeminiGeckoHolder.getOrCreateRuntime(applicationContext, fontScalePct, isDark)
        session = GeminiGeckoHolder.getOrCreateSession(runtime, isPortalMode, homeUrl)

        GeminiGeckoHolder.progressListener = { progress ->
            runOnUiThread {
                if (progress in 1..99) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = progress
                } else {
                    progressBar.visibility = View.GONE
                }
            }
        }

        geckoView.setSession(session)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val canBack = if (isPortalMode) GeminiGeckoHolder.portalCanGoBack else GeminiGeckoHolder.geminiCanGoBack
                if (canBack) {
                    session.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    override fun onDestroy() {
        GeminiGeckoHolder.progressListener = null
        runCatching {
            geckoView.releaseSession()
        }
        super.onDestroy()
    }
}
