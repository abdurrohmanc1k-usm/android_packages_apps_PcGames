package org.lineageos.pcgames

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import org.lineageos.pcgames.core.AndroidApp
import org.lineageos.pcgames.core.Game
import org.lineageos.pcgames.core.GameLibrary
import org.lineageos.pcgames.core.GameSource
import org.lineageos.pcgames.core.LinuxGame

/**
 * Where the games come from: the package manager (Android games and the apps the key mapper has a profile for)
 * and PcWayland's catalog (Linux games). Each source that is missing (the key mapper or the compositor not
 * installed, or not answering) simply adds nothing.
 */
class GameSources(private val context: Context) {
    private val packages = context.packageManager

    /** Every game, in no order. Reads providers and the package manager: call off the main thread. */
    fun readGames(): List<Game> =
        GameLibrary.androidGames(readAndroidApps(), readKeyMapperProfiles()) + GameLibrary.linuxGames(readLinuxGames())

    /** The art of a game, for its card and the hub's background: a banner when the app has one, else its icon. */
    fun readArt(game: Game): GameArt? = runCatching { ART_READERS.getValue(game.source)(this, game) }
        .onFailure { Log.w(TAG, "no art for ${game.key}: ${it.message}") }
        .getOrNull()

    /**
     * True when [packageName] is an Android game the hub lists: an app of the game category, or one the key mapper has a
     * profile for. The performance overlay asks it when an app comes to the front. Reads a provider: off the main thread.
     */
    fun isAndroidGame(packageName: String): Boolean {
        val info = runCatching { packages.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0)) }.getOrNull()
            ?: return false
        return isGame(info) || packageName in readKeyMapperProfiles()
    }

    private fun readAndroidApps(): List<AndroidApp> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packages.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName != context.packageName }
            .map { AndroidApp(it.packageName, it.loadLabel(packages).toString(), isGame(it), isLaunchable = true) }
    }

    @Suppress("DEPRECATION")
    private fun isGame(info: ApplicationInfo) =
        info.category == ApplicationInfo.CATEGORY_GAME || info.flags and ApplicationInfo.FLAG_IS_GAME != 0

    private fun readKeyMapperProfiles(): Set<String> = readRows(KEYMAPPER_PROFILES) { it.getString(0) }.toSet()

    private fun readLinuxGames(): List<LinuxGame> =
        readRows(LINUX_GAMES) { LinuxGame(it.getString(0), it.getString(1), it.getString(2)) }

    private fun <T> readRows(uri: Uri, row: (android.database.Cursor) -> T): List<T> = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            generateSequence { cursor.takeIf { it.moveToNext() }?.let(row) }.toList()
        }.orEmpty()
    }.onFailure { Log.i(TAG, "$uri: ${it.message}") }.getOrDefault(emptyList())

    private fun readAndroidArt(game: Game): GameArt? {
        val info = packages.getApplicationInfo(game.key, PackageManager.ApplicationInfoFlags.of(0))
        val banner = packages.getApplicationBanner(info)
        val icon = packages.getApplicationIcon(info)
        return GameArt(icon = render(icon, ICON_SIZE, ICON_SIZE), banner = banner?.let { render(it, BANNER_WIDTH, BANNER_HEIGHT) })
    }

    private fun readLinuxArt(game: Game): GameArt? {
        val uri = LINUX_ICON.buildUpon().appendPath(game.key).build()
        val bitmap = context.contentResolver.openInputStream(uri)?.use(BitmapFactory::decodeStream) ?: return null
        return GameArt(icon = bitmap, banner = null)
    }

    private fun render(drawable: Drawable, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }

    private companion object {
        const val TAG = "PcGames"
        const val ICON_SIZE = 256
        const val BANNER_WIDTH = 640
        const val BANNER_HEIGHT = 360
        val KEYMAPPER_PROFILES: Uri = Uri.parse("content://org.lineageos.pckeymapper.profiles/packages")
        val LINUX_GAMES: Uri = Uri.parse("content://org.lineageos.pcwayland.games/games")
        val LINUX_ICON: Uri = Uri.parse("content://org.lineageos.pcwayland.games/icon")

        val ART_READERS: Map<GameSource, (GameSources, Game) -> GameArt?> = mapOf(
            GameSource.ANDROID to { sources, game -> sources.readAndroidArt(game) },
            GameSource.LINUX to { sources, game -> sources.readLinuxArt(game) },
        )
    }
}

/** A game's pictures: its icon, and a wide banner when the app ships one (Android TV banners). */
class GameArt(val icon: Bitmap, val banner: Bitmap?)
