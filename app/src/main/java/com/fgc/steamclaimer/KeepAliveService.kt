package com.fgc.steamclaimer

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.text.SimpleDateFormat
import java.util.*

/**
 * Always-on part. It only schedules, shows the notification, and starts the browser process
 * when a check is due. It never loads a WebView, so it idles at a few MB and ~0% CPU.
 */
class KeepAliveService : Service() {

    companion object {
        const val ACTION_RUN = "com.fgc.steamclaimer.RUN"
        const val ACTION_STOP = "com.fgc.steamclaimer.STOP"
        const val ACTION_RESCHEDULE = "com.fgc.steamclaimer.RESCHEDULE"
        const val ACTION_ENSURE = "com.fgc.steamclaimer.ENSURE"
        const val ACTION_STATUS = "com.fgc.steamclaimer.STATUS"
        const val ACTION_RESULT = "com.fgc.steamclaimer.RESULT"
        private const val CH = "fgc_status"
        private const val CH_ALERT = "fgc_alerts"
        private const val ID = 1
        private const val ID_ALERT = 2

        fun send(ctx: Context, action: String?) {
            val i = Intent(ctx, KeepAliveService::class.java)
            if (action != null) i.action = action
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var wl: PowerManager.WakeLock? = null
    private var runActive = false
    private val runTimeout = Runnable { runActive = false; releaseWl(); settle() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val a = intent?.action
        if (a == ACTION_STATUS) {
            publish(Status.RUN, "Checking stores", intent?.getStringExtra("text") ?: "")
            return START_STICKY
        }
        createChannels()
        startFg()
        when (a) {
            ACTION_RESULT -> onResult(intent!!)
            ACTION_STOP -> {
                Prefs.setEnabled(this, false)
                cancelAlarm(ACTION_RUN, 10); cancelAlarm(ACTION_ENSURE, 11)
                stopService(Intent(this, EngineService::class.java))
                runActive = false; main.removeCallbacks(runTimeout); releaseWl()
                publish(Status.OFF, "Paused", "Turn it back on any time.")
                stopForeground(true); stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RUN -> runNow()
            ACTION_RESCHEDULE -> { schedule(true); if (!runActive) settle() }
            else -> {
                val due = Prefs.auto(this) && Prefs.nextRun(this) <= System.currentTimeMillis()
                if (due) runNow() else { schedule(false); if (!runActive) settle() }
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // App swiped away: keep going, and leave a safety alarm in case the phone's task killer takes us out.
        val am = getSystemService(ALARM_SERVICE) as AlarmManager
        am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 3000, pi(ACTION_ENSURE, 11))
    }

    override fun onDestroy() { releaseWl(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    // ---------- running ----------
    private fun runNow() {
        if (runActive) return
        val steam = Prefs.steam(this); val epic = Prefs.epic(this)
        if (!steam && !epic) { publish(Status.IDLE, "Nothing to check", "Turn on Steam or Epic first."); return }
        runActive = true
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        releaseWl()
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fgc:run").apply { acquire(12 * 60 * 1000L) }
        main.removeCallbacks(runTimeout); main.postDelayed(runTimeout, 12 * 60 * 1000L)
        publish(Status.RUN, "Checking stores", "Starting")
        try {
            startService(Intent(this, EngineService::class.java).putExtra("steam", steam).putExtra("epic", epic))
        } catch (e: Exception) { runActive = false; releaseWl(); settle() }
    }

    private fun onResult(i: Intent) {
        runActive = false
        main.removeCallbacks(runTimeout)
        releaseWl()
        val claimedRaw = i.getStringArrayExtra("claimed") ?: emptyArray()
        val login = (i.getStringArrayExtra("login") ?: emptyArray()).toSet()
        val notes = i.getStringArrayExtra("notes") ?: emptyArray()

        val now = System.currentTimeMillis()
        val claims = claimedRaw.map {
            val parts = it.split("|", limit = 2)
            Prefs.Claim(now, parts[0], parts.getOrElse(1) { "Unnamed game" })
        }
        if (claims.isNotEmpty()) Prefs.addClaims(this, claims)

        if (Prefs.steam(this)) Prefs.setState(this, "steam", if ("Steam" in login) 2 else 1)
        if (Prefs.epic(this)) Prefs.setState(this, "epic", if ("Epic" in login) 2 else 1)

        Prefs.setNextRun(this, now + Prefs.hours(this) * 3_600_000L)
        schedule(false)
        settle()

        if (claims.isNotEmpty())
            alert(if (claims.size == 1) "Claimed 1 free game" else "Claimed ${claims.size} free games", claims.joinToString(", ") { it.title })
        else if (login.isNotEmpty())
            alert("Login needed", "Open the app and sign in to ${login.joinToString(" and ")}.")
        else if (notes.isNotEmpty())
            alert("Check finished with a problem", notes.joinToString(". "))
    }

    private fun releaseWl() { wl?.let { if (it.isHeld) it.release() }; wl = null }

    // ---------- scheduling ----------
    private fun schedule(reset: Boolean) {
        if (!Prefs.auto(this)) { cancelAlarm(ACTION_RUN, 10); return }
        val now = System.currentTimeMillis()
        var at = Prefs.nextRun(this)
        if (reset || at <= now) { at = now + Prefs.hours(this) * 3_600_000L; Prefs.setNextRun(this, at) }
        (getSystemService(ALARM_SERVICE) as AlarmManager)
            .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(ACTION_RUN, 10))
    }

    private fun pi(action: String, code: Int): PendingIntent {
        val i = Intent(this, KeepAliveService::class.java).setAction(action)
        val f = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(this, code, i, f)
        else PendingIntent.getService(this, code, i, f)
    }

    private fun cancelAlarm(action: String, code: Int) {
        (getSystemService(ALARM_SERVICE) as AlarmManager).cancel(pi(action, code))
    }

    // ---------- status + notifications ----------
    private fun fmt(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

    /** Resting status between checks. */
    private fun settle() {
        val next = if (Prefs.auto(this)) "Next check at ${fmt(Prefs.nextRun(this))}" else "Automatic checks are off"
        val need = ArrayList<String>()
        if (Prefs.steam(this) && Prefs.state(this, "steam") == 2) need.add("Steam")
        if (Prefs.epic(this) && Prefs.state(this, "epic") == 2) need.add("Epic")
        if (need.isNotEmpty()) publish(Status.ATTN, "Login needed", "Sign in to ${need.joinToString(" and ")} in the app. $next")
        else publish(Status.IDLE, "Watching for free games", next)
    }

    private fun publish(state: Int, headline: String, detail: String) {
        Status.state = state; Status.headline = headline; Status.detail = detail
        Status.listener?.let { l -> main.post { l() } }
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ID, ongoing())
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "Claimer is running", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Claim results", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun builder(ch: String): Notification.Builder =
        if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, ch) else Notification.Builder(this)

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun ongoing(): Notification {
        val text = if (Status.detail.isEmpty()) Status.headline else Status.headline + ". " + Status.detail
        return builder(CH).setContentTitle("Free Game Claimer is on")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_stat)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Check now", pi(ACTION_RUN, 20))
            .addAction(0, "Pause", pi(ACTION_STOP, 21))
            .build()
    }

    private fun startFg() {
        val n = ongoing()
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(ID, n)
    }

    private fun alert(title: String, text: String) {
        val n = builder(CH_ALERT).setContentTitle(title).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(R.drawable.ic_stat).setContentIntent(openApp()).setAutoCancel(true).build()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(ID_ALERT, n)
    }
}
