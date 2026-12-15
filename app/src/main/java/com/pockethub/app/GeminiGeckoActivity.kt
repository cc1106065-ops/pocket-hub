package com.pockethub.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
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

private object GeminiGeckoHolder {
    const val GEMINI_URL = "https://gemini.google.com/app"
    private const val TURBO_EXT_URI = "resource://android/assets/gemini_turbo/"

    @Volatile
    private var runtime: GeckoRuntime? = null

    @Volatile
    private var session: GeckoSession? = null

    @Volatile
    var canGoBack: Boolean = false

    @Volatile
    var progressListener: ((Int) -> Unit)? = null

    @Synchronized
    fun getOrCreateRuntime(appContext: Context, fontScalePercent: Int, darkMode: Boolean): GeckoRuntime {
        val existing = runtime
        if (existing != null) {
            applyRuntimeSettings(existing, fontScalePercent, darkMode)
            return existing
        }

        val settings = GeckoRuntimeSettings.Builder()
            .automaticFontSizeAdjustment(false)
            .fontSizeFactor(fontScalePercent.coerceIn(50, 150) / 100f)
            .preferredColorScheme(
                if (darkMode) GeckoRuntimeSettings.COLOR_SCHEME_DARK
                else GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            )
            .consoleOutput(false)
            .remoteDebuggingEnabled(false)
            .aboutConfigEnabled(false)
            .build()

        val created = GeckoRuntime.create(appContext, settings)
        runCatching {
            created.webExtensionController.installBuiltIn(TURBO_EXT_URI)
        }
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
    fun getOrCreateSession(rt: GeckoRuntime): GeckoSession {
        val existing = session
        if (existing != null && existing.isOpen) {
            return existing
        }

        val sessionSettings = GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .build()

        val created = GeckoSession(sessionSettings)
        created.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                this@GeminiGeckoHolder.canGoBack = canGoBack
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
        created.loadUri(GEMINI_URL)
        session = created
        return created
    }
}

class GeminiGeckoActivity : ComponentActivity() {

    private lateinit var geckoView: GeckoView
    private lateinit var runtime: GeckoRuntime
    private lateinit var session: GeckoSession
    private lateinit var progressBar: ProgressBar
    private lateinit var fontLabel: TextView
    private var fontScalePct: Int = 100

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

        val cfg = HubStore.loadConfig(this)
        fontScalePct = cfg.fontScalePercent.coerceIn(50, 150)

        if (cfg.keepScreenOnAi) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val isDark = cfg.darkMode
        val bgColor = if (isDark) Color.parseColor("#0B1220") else Color.parseColor("#F4F6F9")
        val barColor = if (isDark) Color.parseColor("#131D30") else Color.parseColor("#FFFFFF")
        val textColor = if (isDark) Color.parseColor("#F1F5F9") else Color.parseColor("#0F172A")
        val accentColor = if (isDark) Color.parseColor("#38BDF8") else Color.parseColor("#0284C7")
        val dividerColor = if (isDark) Color.parseColor("#243044") else Color.parseColor("#E2E8F0")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        // 超窄极速顶栏（34dp）：返回 | 字体缩放 A- 100% A+ | 刷新 | 主页
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(barColor)
            setPadding(dp(6), dp(2), dp(6), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(34)
            )
        }

        fun makeBtn(label: String, color: Int, bold: Boolean = false, onClick: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                setTextColor(color)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                if (bold) setTypeface(null, Typeface.BOLD)
                setPadding(dp(7), dp(3), dp(7), dp(3))
                setOnClickListener { onClick() }
            }
        }

        val backBtn = makeBtn("← 返回", accentColor, bold = true) {
            if (GeminiGeckoHolder.canGoBack) session.goBack() else finish()
        }

        val spacerLeft = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val fontDownBtn = makeBtn("A-", textColor, bold = true) {
            updateFontScale(fontScalePct - 5)
        }
        fontLabel = makeBtn("$fontScalePct%", textColor, bold = false) {
            updateFontScale(100)
        }
        val fontUpBtn = makeBtn("A+", textColor, bold = true) {
            updateFontScale(fontScalePct + 5)
        }

        val spacerRight = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val reloadBtn = makeBtn("刷新", accentColor) {
            session.reload()
        }
        val homeBtn = makeBtn("主页", accentColor) {
            session.loadUri(GeminiGeckoHolder.GEMINI_URL)
        }

        topBar.addView(backBtn)
        topBar.addView(spacerLeft)
        topBar.addView(fontDownBtn)
        topBar.addView(fontLabel)
        topBar.addView(fontUpBtn)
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
        session = GeminiGeckoHolder.getOrCreateSession(runtime)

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
                if (GeminiGeckoHolder.canGoBack) {
                    session.goBack()
                } else {
                    finish()
                }
            }
        })
    }

    override fun onDestroy() {
        GeminiGeckoHolder.progressListener = null
        // 只解绑视图，不关闭 session：下次点进来秒开、不重载、不掉登录
        runCatching {
            geckoView.releaseSession()
        }
        super.onDestroy()
    }
}
