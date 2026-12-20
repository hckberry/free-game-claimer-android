package com.fgc.steamclaimer

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.*

/** Control screen only. Everything that does work lives in the services, so closing this changes nothing. */
class MainActivity : Activity() {

    private class StoreRow(val status: TextView, val link: TextView, val toggle: Toggle)

    private lateinit var headline: TextView
    private lateinit var detail: TextView
    private lateinit var dot: View
    private lateinit var primary: TextView
    private lateinit var pause: TextView
    private lateinit var steam: StoreRow
    private lateinit var epic: StoreRow
    private lateinit var auto: Toggle
    private val chips = ArrayList<TextView>()
    private val hourOptions = listOf(1, 3, 6, 12, 24)
    private lateinit var claimsBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Theme.PAPER
        window.navigationBarColor = Theme.PAPER
        var flags = window.decorView.systemUiVisibility
        if (Build.VERSION.SDK_INT >= 23) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        if (Build.VERSION.SDK_INT >= 26) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.decorView.systemUiVisibility = flags

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Theme.PAPER)
            isVerticalScrollBarEnabled = false
            addView(build())
        })

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        askBatteryExemption()
        if (Prefs.enabled(this)) KeepAliveService.send(this, null)
    }

    // ---------------------------------------------------------------- layout
    private fun build(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(40), dp(24), dp(40))
        }

        // Headline: the one loud thing on the screen.
        headline = TextView(this).apply {
            textSize = 38f; typeface = Theme.HEADLINE; setTextColor(Theme.INK)
            setLineSpacing(0f, 0.95f); letterSpacing = -0.01f
        }
        col.addView(headline)

        val detailRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.TOP }
        dot = View(this)
        detailRow.addView(dot, LinearLayout.LayoutParams(dp(9), dp(9)).apply { topMargin = dp(7); rightMargin = dp(10) })
        detail = TextView(this).apply { textSize = 15f; setTextColor(Theme.MUTED); setLineSpacing(0f, 1.1f) }
        detailRow.addView(detail, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(detailRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        // Actions
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        primary = button("Check now", true) { onPrimary() }
        pause = button("Pause", false) { KeepAliveService.send(this, KeepAliveService.ACTION_STOP); refresh() }
        actions.addView(primary, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(pause, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(10) })
        col.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(28) })

        // Stores
        col.addView(heading("Stores"))
        col.addView(rule())
        steam = storeRow("Steam", "steam", { Prefs.setSteam(this, it) })
        col.addView(row(steam, "Steam"))
        col.addView(rule())
        epic = storeRow("Epic Games", "epic", { Prefs.setEpic(this, it) })
        col.addView(row(epic, "Epic Games"))
        col.addView(rule())

        // Schedule
        col.addView(heading("Schedule"))
        col.addView(rule())
        val autoRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(16), 0, dp(16)) }
        autoRow.addView(TextView(this).apply { text = "Check automatically"; textSize = 17f; setTextColor(Theme.INK) },
            LinearLayout.LayoutParams(0, -2, 1f))
        auto = Toggle(this).apply { onChange = { Prefs.setAuto(this@MainActivity, it); KeepAliveService.send(this@MainActivity, KeepAliveService.ACTION_RESCHEDULE) } }
        autoRow.addView(auto)
        col.addView(autoRow)
        col.addView(rule())
        col.addView(TextView(this).apply { text = "How often"; textSize = 14f; setTextColor(Theme.MUTED); setPadding(0, dp(16), 0, dp(8)) })
        col.addView(segmented())

        // Recent claims
        col.addView(heading("Recently claimed"))
        col.addView(rule())
        claimsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(claimsBox)

        // Footer
        col.addView(TextView(this).apply {
            text = "If checks stop after a few hours, set this app’s battery use to unrestricted."
            textSize = 13f; setTextColor(Theme.MUTED); setLineSpacing(0f, 1.15f)
            setPadding(0, dp(28), 0, dp(6))
        })
        col.addView(TextView(this).apply {
            text = "Open battery settings"; textSize = 14f; setTextColor(Theme.INK); typeface = Theme.MEDIUM
            paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener { openBatterySettings() }
        })
        return col
    }

    private fun heading(t: String) = TextView(this).apply {
        text = t; textSize = 20f; typeface = Theme.HEADLINE; setTextColor(Theme.INK)
        setPadding(0, dp(36), 0, dp(10))
    }

    private fun rule() = View(this).apply {
        setBackgroundColor(Theme.LINE)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1))
    }

    private fun storeRow(name: String, key: String, save: (Boolean) -> Unit): StoreRow {
        val status = TextView(this).apply { textSize = 14f; setPadding(0, dp(2), 0, 0) }
        val link = TextView(this).apply {
            textSize = 14f; typeface = Theme.MEDIUM; setTextColor(Theme.INK); gravity = Gravity.CENTER
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = withRipple(rect(Color.TRANSPARENT, 10, Theme.LINE), 10)
            setOnClickListener { startActivityForResult(Intent(this@MainActivity, LoginActivity::class.java).putExtra("platform", key), if (key == "epic") 2 else 1) }
        }
        val toggle = Toggle(this).apply { onChange = { save(it); KeepAliveService.send(this@MainActivity, KeepAliveService.ACTION_RESCHEDULE) } }
        return StoreRow(status, link, toggle)
    }

    private fun row(r: StoreRow, name: String): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(14), 0, dp(14)) }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(TextView(this).apply { text = name; textSize = 17f; setTextColor(Theme.INK) })
        left.addView(r.status)
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(r.link, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(14) })
        row.addView(r.toggle)
        return row
    }

    private fun segmented(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rect(Color.TRANSPARENT, 12, Theme.LINE)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        hourOptions.forEach { h ->
            val c = TextView(this).apply {
                text = "${h}h"; textSize = 15f; typeface = Theme.MEDIUM; gravity = Gravity.CENTER
                minHeight = dp(40)
                setOnClickListener {
                    Prefs.setHours(this@MainActivity, h); refresh()
                    KeepAliveService.send(this@MainActivity, KeepAliveService.ACTION_RESCHEDULE)
                }
            }
            chips.add(c)
            box.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
        }
        return box
    }

    // ---------------------------------------------------------------- state
    private fun onPrimary() {
        if (!Prefs.enabled(this)) {
            Prefs.setEnabled(this, true)
            KeepAliveService.send(this, KeepAliveService.ACTION_RUN)
        } else if (Status.state != Status.RUN) KeepAliveService.send(this, KeepAliveService.ACTION_RUN)
        refresh()
    }

    private fun refresh() {
        val on = Prefs.enabled(this)
        val st = if (on) Status.state else Status.OFF
        headline.text = if (on) Status.headline else "Paused"
        detail.text = if (on) Status.detail else "Nothing is being checked. Start it again whenever you like."
        dot.background = rect(when (st) {
            Status.IDLE -> Theme.OK
            Status.RUN -> Theme.INK
            Status.ATTN -> Theme.WARN
            else -> Theme.IDLE
        }, 5).also { (it as android.graphics.drawable.GradientDrawable).shape = android.graphics.drawable.GradientDrawable.OVAL }

        primary.text = when { !on -> "Start"; st == Status.RUN -> "Checking…"; else -> "Check now" }
        primary.alpha = if (on && st == Status.RUN) 0.55f else 1f
        pause.visibility = if (on) View.VISIBLE else View.GONE

        bindStore(steam, "steam", Prefs.steam(this))
        bindStore(epic, "epic", Prefs.epic(this))
        auto.checked = Prefs.auto(this)

        val h = Prefs.hours(this)
        chips.forEachIndexed { i, c ->
            val sel = hourOptions[i] == h
            c.setTextColor(if (sel) Color.WHITE else Theme.INK)
            c.background = if (sel) rect(Theme.INK, 9) else null
        }
        renderClaims()
    }

    private fun bindStore(r: StoreRow, key: String, enabled: Boolean) {
        r.toggle.checked = enabled
        val s = Prefs.state(this, key)
        when {
            !enabled -> { r.status.text = "Off"; r.status.setTextColor(Theme.MUTED) }
            s == 1 -> { r.status.text = "Signed in"; r.status.setTextColor(Theme.OK) }
            s == 2 -> { r.status.text = "Sign in again to keep claiming"; r.status.setTextColor(Theme.WARN) }
            else -> { r.status.text = "Not signed in yet"; r.status.setTextColor(Theme.MUTED) }
        }
        r.link.text = if (s == 1) "Switch account" else "Sign in"
    }

    private fun renderClaims() {
        claimsBox.removeAllViews()
        val items = Prefs.claims(this).take(8)
        if (items.isEmpty()) {
            claimsBox.addView(TextView(this).apply {
                text = "Nothing yet. Games appear here as soon as they’re added to your account."
                textSize = 14f; setTextColor(Theme.MUTED); setLineSpacing(0f, 1.15f); setPadding(0, dp(16), 0, 0)
            })
            return
        }
        items.forEach { c ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, dp(14)) }
            val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            l.addView(TextView(this).apply { text = c.title; textSize = 16f; setTextColor(Theme.INK) })
            l.addView(TextView(this).apply { text = if (c.platform == "epic") "Epic Games" else "Steam"; textSize = 13f; setTextColor(Theme.MUTED) })
            r.addView(l, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(TextView(this).apply { text = whenLabel(c.time); textSize = 13f; setTextColor(Theme.MUTED); setPadding(dp(12), dp(2), 0, 0) })
            claimsBox.addView(r)
            claimsBox.addView(rule())
        }
    }

    private fun whenLabel(t: Long): String {
        val now = Calendar.getInstance(); val c = Calendar.getInstance().apply { timeInMillis = t }
        val time = DateFormat.getTimeFormat(this).format(Date(t))
        val sameDay = { a: Calendar, b: Calendar -> a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR) }
        if (sameDay(now, c)) return "Today, $time"
        now.add(Calendar.DAY_OF_YEAR, -1)
        if (sameDay(now, c)) return "Yesterday"
        return DateFormat.format("d MMM", t).toString()
    }

    // ---------------------------------------------------------------- misc
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        Prefs.setState(this, if (requestCode == 2) "epic" else "steam", 1)
        Prefs.setEnabled(this, true)
        KeepAliveService.send(this, KeepAliveService.ACTION_RUN)
        refresh()
    }

    private fun askBatteryExemption() {
        if (Prefs.batteryAsked(this)) return
        Prefs.setBatteryAsked(this)
        openBatterySettings()
    }

    private fun openBatterySettings() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (Build.VERSION.SDK_INT >= 23 && !pm.isIgnoringBatteryOptimizations(packageName))
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            else startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {}
    }

    override fun onResume() { super.onResume(); Status.listener = { refresh() }; refresh() }
    override fun onPause() { Status.listener = null; super.onPause() }
}
