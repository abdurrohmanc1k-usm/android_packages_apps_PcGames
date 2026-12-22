package org.lineageos.pcgames

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import org.lineageos.pcgames.core.Game
import org.lineageos.pcgames.core.GameSource

/** What the options of a game offer, in the order the options show them. */
enum class GameAction(val label: Int) {
    PLAY(R.string.action_play),
    KEY_MAPPER(R.string.action_key_mapper),
    INFO(R.string.action_info),
    UNINSTALL(R.string.action_uninstall),
}

/**
 * Starts a game or one of its actions. Android games go through the package manager and Settings; Linux
 * games through PcWayland's activities for launchers (LaunchAction, LinuxAppInfoActivity, UninstallActivity),
 * which take the game's shortcut id.
 */
object GameActions {
    /** The actions a game offers: the key mapper only maps touches, so it is only for Android games. */
    fun actionsOf(game: Game): List<GameAction> = ACTIONS.getValue(game.source)

    fun run(activity: Activity, game: Game, action: GameAction) {
        val intent = INTENTS.getValue(game.source to action)(activity, game)
            ?: return toast(activity, activity.getString(R.string.cannot_open, game.label))
        try {
            activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "${game.key} $action: ${e.message}")
            toast(activity, activity.getString(R.string.cannot_open, game.label))
        } catch (e: SecurityException) {
            Log.w(TAG, "${game.key} $action: ${e.message}")
            toast(activity, activity.getString(R.string.cannot_open, game.label))
        }
    }

    private fun toast(activity: Activity, text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private fun linux(activity: Activity, game: Game, className: String): Intent =
        Intent().setComponent(ComponentName(WAYLAND_PACKAGE, className))
            .putExtra(EXTRA_SHORTCUT, game.key)
            .putExtra(EXTRA_DISPLAY, activity.display.displayId)

    private const val TAG = "PcGames"
    private const val WAYLAND_PACKAGE = "org.lineageos.pcwayland"
    private const val EXTRA_SHORTCUT = "org.lineageos.pcwayland.extra.SHORTCUT"
    private const val EXTRA_DISPLAY = "org.lineageos.pcwayland.extra.DISPLAY"
    private const val KEYMAPPER_PACKAGE = "org.lineageos.pckeymapper"

    private val ACTIONS: Map<GameSource, List<GameAction>> = mapOf(
        GameSource.ANDROID to GameAction.entries,
        GameSource.LINUX to GameAction.entries - GameAction.KEY_MAPPER,
    )

    private val INTENTS: Map<Pair<GameSource, GameAction>, (Activity, Game) -> Intent?> = mapOf(
        (GameSource.ANDROID to GameAction.PLAY) to { activity, game -> activity.packageManager.getLaunchIntentForPackage(game.key) },
        (GameSource.ANDROID to GameAction.KEY_MAPPER) to { activity, _ -> activity.packageManager.getLaunchIntentForPackage(KEYMAPPER_PACKAGE) },
        (GameSource.ANDROID to GameAction.INFO) to { _, game ->
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", game.key, null))
        },
        (GameSource.ANDROID to GameAction.UNINSTALL) to { _, game -> Intent(Intent.ACTION_DELETE, Uri.fromParts("package", game.key, null)) },
        (GameSource.LINUX to GameAction.PLAY) to { activity, game -> linux(activity, game, "$WAYLAND_PACKAGE.LaunchAction") },
        (GameSource.LINUX to GameAction.INFO) to { activity, game -> linux(activity, game, "$WAYLAND_PACKAGE.LinuxAppInfoActivity") },
        (GameSource.LINUX to GameAction.UNINSTALL) to { activity, game -> linux(activity, game, "$WAYLAND_PACKAGE.UninstallActivity") },
    )
}
