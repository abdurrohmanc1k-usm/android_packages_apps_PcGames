package org.lineageos.pcgames.hud

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the performance overlay again once the person's storage is unlocked, when they left it on. */
class HudBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = HudState.restore(context)
}
