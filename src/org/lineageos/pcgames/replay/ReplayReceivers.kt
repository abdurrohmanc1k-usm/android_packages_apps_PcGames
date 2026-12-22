package org.lineageos.pcgames.replay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the replay again once the person's storage is unlocked, when they left it on. */
class ReplayBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = ReplayState.restore(context)
}

/**
 * Saves the replay for the system's shortcuts (the keyboard shortcut and the controller's quick panel), behind
 * the signature permission CONTROL_REPLAY: no other app can make the PC save what is on the screen.
 */
class ReplayCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ReplayService.ACTION_SAVE) ReplayState.save(context)
    }
}
