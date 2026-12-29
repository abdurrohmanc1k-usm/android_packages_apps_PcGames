package org.lineageos.pcgames.hud

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.lineageos.pcgames.core.HudDetail
import org.lineageos.pcgames.core.HudPosition
import org.lineageos.pcgames.core.HudScope
import org.lineageos.pcgames.core.HudSize

/** The overlay's settings as one value, for the service to draw with. */
data class HudSettings(val position: HudPosition, val size: HudSize, val detail: HudDetail, val scope: HudScope)

/**
 * The performance overlay's settings: off by default; top left, medium text, every measure, over games. Kept for the
 * next start; a change while it runs reaches the service at once (same process, a StateFlow it collects).
 */
object HudState {
    private const val PREFS = "hud"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_POSITION = "position"
    private const val KEY_SIZE = "size"
    private const val KEY_DETAIL = "detail"
    private const val KEY_SCOPE = "scope"
    private val settingsState = MutableStateFlow<HudSettings?>(null)
    private val enabledState = MutableStateFlow<Boolean?>(null)

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)

    /** Whether the overlay is on, for the hub's chip and page; the notification's button turns it off too. */
    fun enabled(context: Context): StateFlow<Boolean?> {
        if (enabledState.value == null) enabledState.value = isEnabled(context)
        return enabledState
    }

    fun settings(context: Context): StateFlow<HudSettings?> {
        if (settingsState.value == null) settingsState.value = readSettings(context)
        return settingsState
    }

    fun setEnabled(context: Context, isEnabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, isEnabled).apply()
        enabledState.value = isEnabled
        send(context, if (isEnabled) HudService.ACTION_START else HudService.ACTION_STOP)
    }

    fun setPosition(context: Context, position: HudPosition) = save(context, KEY_POSITION, position.name)

    fun setSize(context: Context, size: HudSize) = save(context, KEY_SIZE, size.name)

    fun setDetail(context: Context, detail: HudDetail) = save(context, KEY_DETAIL, detail.name)

    fun setScope(context: Context, scope: HudScope) = save(context, KEY_SCOPE, scope.name)

    /** Starts the overlay again after a restart of the PC, when the person left it on. */
    fun restore(context: Context) {
        if (isEnabled(context)) send(context, HudService.ACTION_START)
    }

    /** The service stops (its notification's button, or the page): the setting goes back to off. */
    internal fun turnOff(context: Context) {
        prefs(context).edit().putBoolean(KEY_ENABLED, false).apply()
        enabledState.value = false
    }

    private fun save(context: Context, key: String, value: String) {
        prefs(context).edit().putString(key, value).apply()
        settingsState.value = readSettings(context)
    }

    private fun readSettings(context: Context): HudSettings {
        val prefs = prefs(context)
        return HudSettings(
            HudPosition.named(prefs.getString(KEY_POSITION, null)),
            HudSize.named(prefs.getString(KEY_SIZE, null)),
            HudDetail.named(prefs.getString(KEY_DETAIL, null)),
            HudScope.named(prefs.getString(KEY_SCOPE, null)),
        )
    }

    private fun send(context: Context, action: String) {
        val intent = Intent(context, HudService::class.java).setAction(action)
        if (action == HudService.ACTION_START) return context.startForegroundService(intent).let {}
        runCatching { context.startService(intent) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
