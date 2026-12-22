package org.lineageos.pcgames.replay

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.lineageos.pcgames.core.ReplayPlan

/** What the replay is doing now, for the hub's replay page and its chip. */
enum class ReplayStatus { OFF, RECORDING, NO_ENCODER, FAILED }

/**
 * The replay's settings (off by default, 1 minute) and its live status. The service and the hub run in the
 * same process, so the status is a plain StateFlow the service writes.
 */
object ReplayState {
    private const val PREFS = "replay"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SECONDS = "seconds"
    private val statusState = MutableStateFlow(ReplayStatus.OFF)

    val status: StateFlow<ReplayStatus> get() = statusState

    internal fun report(status: ReplayStatus) {
        statusState.value = status
    }

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)

    /** The length kept, limited to what this PC's memory allows. */
    fun lengthSeconds(context: Context) =
        ReplayPlan.lengthFor(prefs(context).getInt(KEY_SECONDS, ReplayPlan.DEFAULT_SECONDS), totalMemory(context))

    fun lengthsOffered(context: Context) = ReplayPlan.lengthsFor(totalMemory(context))

    /** Turns the replay on or off and starts or stops its service. */
    fun setEnabled(context: Context, isEnabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, isEnabled).apply()
        send(context, if (isEnabled) ReplayService.ACTION_START else ReplayService.ACTION_STOP)
    }

    /** The service could not record: the setting goes back to off, without a command to the service. */
    internal fun turnOff(context: Context) {
        prefs(context).edit().putBoolean(KEY_ENABLED, false).apply()
    }

    /** A new length: a running replay starts over with it, since the buffer's size depends on it. */
    fun setLengthSeconds(context: Context, seconds: Int) {
        prefs(context).edit().putInt(KEY_SECONDS, seconds).apply()
        if (isEnabled(context)) send(context, ReplayService.ACTION_START)
    }

    fun save(context: Context) {
        if (status.value == ReplayStatus.RECORDING) send(context, ReplayService.ACTION_SAVE)
    }

    /** Starts the service again after a restart of the PC, when the person left the replay on. */
    fun restore(context: Context) {
        if (isEnabled(context)) send(context, ReplayService.ACTION_START)
    }

    private fun send(context: Context, action: String) {
        val intent = Intent(context, ReplayService::class.java).setAction(action)
        if (action == ReplayService.ACTION_START) return context.startForegroundService(intent).let {}
        // Stop and save only reach a running service, which is in the foreground: a stopped one has nothing to do.
        if (status.value == ReplayStatus.RECORDING) runCatching { context.startService(intent) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun totalMemory(context: Context): Long =
        ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.totalMem
}
