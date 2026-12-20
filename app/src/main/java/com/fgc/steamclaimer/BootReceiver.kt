package com.fgc.steamclaimer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (Prefs.enabled(ctx) && Prefs.auto(ctx)) KeepAliveService.send(ctx, null)
    }
}
