package com.fgc.steamclaimer

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process

/**
 * Runs in the separate ":web" process. Started per check, reports back to KeepAliveService,
 * then the whole process is killed so no browser memory stays resident.
 */
class EngineService : Service() {

    companion object {
        @Volatile var running = false

        fun scheduleKill() {
            Handler(Looper.getMainLooper()).postDelayed({
                if (!running && !LoginActivity.alive) Process.killProcess(Process.myPid())
            }, 1500)
        }
    }

    private var engine: Engine? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        if (engine?.running == true) return START_NOT_STICKY
        running = true
        val e = Engine(
            applicationContext,
            intent.getBooleanExtra("steam", true),
            intent.getBooleanExtra("epic", true),
            { text -> toMain(Intent().setAction(KeepAliveService.ACTION_STATUS).putExtra("text", text)) },
            { r -> done(r) }
        )
        engine = e
        e.start()
        return START_NOT_STICKY
    }

    private fun done(r: Engine.Result) {
        engine = null
        toMain(Intent().setAction(KeepAliveService.ACTION_RESULT)
            .putExtra("claimed", r.claimed.toTypedArray())
            .putExtra("skipped", r.skipped)
            .putExtra("login", r.needLogin.toTypedArray())
            .putExtra("notes", r.notes.toTypedArray()))
        running = false
        stopSelf()
        scheduleKill()
    }

    private fun toMain(i: Intent) {
        try { startService(i.setClass(this, KeepAliveService::class.java)) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        engine?.abort(); engine = null
        running = false
        scheduleKill()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
