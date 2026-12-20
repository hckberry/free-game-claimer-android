package com.fgc.steamclaimer

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView

/** Sign-in page. Runs in the ":web" process (same cookie jar as the engine) and is the only screen that loads a browser. */
class LoginActivity : Activity() {

    companion object { @Volatile var alive = false }

    private var web: WebView? = null
    private var platform = "steam"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        alive = true
        platform = intent.getStringExtra("platform") ?: "steam"
        window.statusBarColor = Theme.PAPER
        window.navigationBarColor = Theme.PAPER
        var flags = window.decorView.systemUiVisibility
        if (Build.VERSION.SDK_INT >= 23) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        if (Build.VERSION.SDK_INT >= 26) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.decorView.systemUiVisibility = flags

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Theme.PAPER) }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(12), dp(8))
        }
        val cancel = TextView(this).apply {
            text = "Cancel"; textSize = 15f; setTextColor(Theme.MUTED); typeface = Theme.MEDIUM
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setOnClickListener { setResult(RESULT_CANCELED); finish() }
        }
        val title = TextView(this).apply {
            text = if (platform == "epic") "Sign in to Epic Games" else "Sign in to Steam"
            textSize = 16f; setTextColor(Theme.INK); typeface = Theme.MEDIUM; gravity = Gravity.CENTER
        }
        val done = button("I'm signed in", true, 40) { finishLogin() }
        bar.addView(cancel)
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(done)
        root.addView(bar)

        val w = WebView(this)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, u: String) { CookieManager.getInstance().flush() }
        }
        web = w
        root.addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        w.loadUrl(
            if (platform == "epic") "https://www.epicgames.com/id/login?redirect_uri=https%3A%2F%2Fstore.epicgames.com%2Fen-US%2F"
            else "https://store.steampowered.com/login/"
        )
    }

    private fun finishLogin() {
        CookieManager.getInstance().flush()
        if (platform == "epic") WebPrefs.setEpicConfirmed(this, true)
        setResult(RESULT_OK, intent)
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else { setResult(RESULT_CANCELED); finish() }
    }

    override fun onDestroy() {
        alive = false
        web?.let { try { it.destroy() } catch (_: Exception) {} }
        web = null
        EngineService.scheduleKill()   // frees the browser process once nothing needs it
        super.onDestroy()
    }
}
