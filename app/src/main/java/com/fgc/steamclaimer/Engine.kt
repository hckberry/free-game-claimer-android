package com.fgc.steamclaimer

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

/** Settings that only the browser process needs. */
object WebPrefs {
    private fun p(c: Context) = c.getSharedPreferences("fgcweb", Context.MODE_PRIVATE)
    fun epicConfirmed(c: Context) = p(c).getBoolean("epicOk", false)
    fun setEpicConfirmed(c: Context, v: Boolean) = p(c).edit().putBoolean("epicOk", v).apply()
}

/**
 * Headless claiming engine. Runs only inside the ":web" process, one WebView at a time,
 * and that whole process is killed afterwards so Chromium's memory is fully released.
 */
class Engine(
    private val ctx: Context,
    private val steamOn: Boolean,
    private val epicOn: Boolean,
    private val say: (String) -> Unit,
    private val onDone: (Result) -> Unit
) {
    data class Task(val platform: String, val url: String)
    /** claimed entries look like "steam|Game title" */
    class Result(val claimed: List<String>, val skipped: Int, val needLogin: Set<String>, val notes: Set<String>)

    companion object {
        const val STEAM_SEARCH = "https://store.steampowered.com/search/?sort_by=Price_ASC&maxprice=free&category1=998&specials=1&ndl=1"
        const val EPIC_API = "https://store-site-backend-static-ipv4.ak.epicgames.com/freeGamesPromotions?locale=en-US"
        const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        private val BLOCK = Regex("\\.(mp4|webm|m3u8|mp3)(\\?|$)|doubleclick|googletagmanager|google-analytics|facebook\\.net|youtube\\.com|ytimg\\.com")

        fun steamLoggedIn(): Boolean =
            CookieManager.getInstance().getCookie("https://store.steampowered.com")?.contains("steamLoginSecure") == true

        fun epicLoggedIn(c: Context): Boolean {
            val ck = CookieManager.getInstance().getCookie("https://store.epicgames.com") ?: ""
            return WebPrefs.epicConfirmed(c) || ck.contains("EPIC_BEARER_TOKEN") || ck.contains("EPIC_SSO_RM") || ck.contains("EPIC_SSO=")
        }
    }

    private val h = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private val queue = ArrayDeque<Task>()
    private var current: Task? = null
    private val claimed = ArrayList<String>()
    private val needLogin = LinkedHashSet<String>()
    private val notes = LinkedHashSet<String>()
    private var skipped = 0
    private var total = 0
    private var epicQueued = false
    private var js = ""
    var running = false
        private set

    private val watchdog = Runnable { if (current != null) skipped++; advance() }

    fun start() {
        running = true
        js = ctx.assets.open("claim.js").bufferedReader().use { it.readText() }
        h.postDelayed({ if (running) { notes.add("check took too long"); finish() } }, 10 * 60_000L)
        web = newWeb()
        if (steamOn) {
            if (steamLoggedIn()) {
                say("Looking for free games on Steam")
                arm(70_000)
                web!!.loadUrl(STEAM_SEARCH)
                return
            }
            needLogin.add("Steam")
        }
        afterSteam()
    }

    /** Stop quietly, without reporting a result. */
    fun abort() { if (running) { running = false; teardown() } }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newWeb(): WebView {
        val w = WebView(ctx.applicationContext)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            blockNetworkImage = true
            mediaPlaybackRequiresUserGesture = true
            userAgentString = DESKTOP_UA
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.addJavascriptInterface(Bridge(), "Android")
        w.measure(View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
        w.layout(0, 0, 1280, 900)
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? =
                if (BLOCK.containsMatchIn(req.url.toString()))
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                else null

            override fun onPageFinished(view: WebView, url: String) {
                if (!running) return
                val cur = current
                if (cur != null && cur.platform == "epic" && url.contains("/id/login")) { loginNeeded("epic"); return }
                view.evaluateJavascript(js, null)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                notes.add("browser engine crashed"); finish(); return true
            }
        }
        w.resumeTimers()
        return w
    }

    private fun arm(ms: Long) { h.removeCallbacks(watchdog); h.postDelayed(watchdog, ms) }

    private fun advance() {
        h.removeCallbacks(watchdog)
        if (!running) return
        if (queue.isEmpty()) { current = null; afterSteam(); return }
        val t = queue.removeFirst()
        current = t
        say("Claiming ${total - queue.size} of $total on ${if (t.platform == "epic") "Epic" else "Steam"}")
        arm(if (t.platform == "epic") 170_000 else 70_000)
        h.postDelayed({ if (running && current === t) web?.loadUrl(t.url) }, 1500)
    }

    private fun afterSteam() {
        if (epicOn && !epicQueued) {
            epicQueued = true
            if (!epicLoggedIn(ctx)) { needLogin.add("Epic"); finish(); return }
            say("Looking for free games on Epic")
            Thread {
                val urls = try { fetchEpic() } catch (e: Exception) { notes.add("Epic's list was unavailable"); emptyList() }
                h.post {
                    if (running) {
                        urls.forEach { queue.add(Task("epic", it)) }
                        total += urls.size
                        advance()
                    }
                }
            }.start()
        } else finish()
    }

    private fun fetchEpic(): List<String> {
        val c = URL(EPIC_API).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("User-Agent", DESKTOP_UA)
        val body = try { c.inputStream.bufferedReader().use { it.readText() } } finally { c.disconnect() }
        val els = JSONObject(body).getJSONObject("data").getJSONObject("Catalog").getJSONObject("searchStore").getJSONArray("elements")
        val out = ArrayList<String>()
        for (i in 0 until els.length()) {
            val e = els.getJSONObject(i)
            val price = e.optJSONObject("price")?.optJSONObject("totalPrice") ?: continue
            if (price.optInt("discountPrice", -1) != 0) continue
            val offers = e.optJSONObject("promotions")?.optJSONArray("promotionalOffers")
            if (offers == null || offers.length() == 0) continue
            val slug = epicSlug(e)
            if (slug.isEmpty()) continue
            var bundle = false
            val cats = e.optJSONArray("categories")
            if (cats != null) for (k in 0 until cats.length()) if (cats.optJSONObject(k)?.optString("path") == "bundles") bundle = true
            out.add("https://store.epicgames.com/en-US/" + (if (bundle) "bundle" else "p") + "/" + slug)
        }
        return out.distinct()
    }

    private fun epicSlug(e: JSONObject): String {
        val cands = ArrayList<String>()
        e.optJSONObject("catalogNs")?.optJSONArray("mappings")?.let { a -> for (i in 0 until a.length()) cands.add(a.optJSONObject(i)?.optString("pageSlug") ?: "") }
        e.optJSONArray("offerMappings")?.let { a -> for (i in 0 until a.length()) cands.add(a.optJSONObject(i)?.optString("pageSlug") ?: "") }
        cands.add(e.optString("productSlug", ""))
        for (c in cands) {
            val s = c.trim().trim('/')
            if (s.isNotEmpty() && s != "null") return s.split("/")[0]
        }
        return ""
    }

    private fun loginNeeded(platform: String) {
        needLogin.add(if (platform == "epic") "Epic" else "Steam")
        if (platform == "epic") WebPrefs.setEpicConfirmed(ctx, false)
        queue.removeAll { it.platform == platform }
        advance()
    }

    private fun teardown() {
        h.removeCallbacksAndMessages(null)
        web?.let {
            try { it.stopLoading(); it.removeJavascriptInterface("Android"); it.loadUrl("about:blank"); it.destroy() } catch (_: Exception) {}
        }
        web = null
        try { CookieManager.getInstance().flush() } catch (_: Exception) {}
    }

    private fun finish() {
        if (!running) return
        running = false
        teardown()
        onDone(Result(claimed.toList(), skipped, needLogin, notes))
    }

    private inner class Bridge {
        @JavascriptInterface fun onLogin(platform: String) { h.post { if (running) loginNeeded(platform) } }

        @JavascriptInterface fun onGames(json: String) {
            h.post {
                if (!running) return@post
                val arr = JSONArray(json)
                for (i in 0 until arr.length()) queue.add(Task("steam", arr.getString(i)))
                total += arr.length()
                advance()
            }
        }

        @JavascriptInterface fun onResult(platform: String, result: String, title: String) {
            h.post {
                if (!running) return@post
                when (result) {
                    "claimed" -> claimed.add(platform + "|" + title.trim().ifEmpty { "Unnamed game" })
                    "signedout" -> { loginNeeded(platform); return@post }
                    "captcha" -> { notes.add("Epic asked for a captcha"); skipped++ }
                    "owned", "not-free" -> {}
                    else -> skipped++
                }
                advance()
            }
        }
    }
}
