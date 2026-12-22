package org.lineageos.pcgames.core

import java.text.Normalizer

/** Where a game comes from, in the order its shelf is shown. */
enum class GameSource { ANDROID, LINUX }

/**
 * One game of the hub. [key] is unique across sources: the package name of an Android game, PcWayland's
 * shortcut id ("container/app id") of a Linux one. [detail] is what tells two games of the same name apart
 * (the container of a Linux game).
 */
data class Game(
    val key: String,
    val label: String,
    val source: GameSource,
    val detail: String = "",
    val hasKeyMapperProfile: Boolean = false,
)

/** An installed Android app, as the hub reads it from the package manager. */
data class AndroidApp(val packageName: String, val label: String, val isGameCategory: Boolean, val isLaunchable: Boolean)

/** A Linux app of a container, as PcWayland's catalog has it. */
data class LinuxGame(val shortcutId: String, val label: String, val container: String)

/** One shelf of the hub: a title and its games, best first. */
data class Shelf(val source: GameSource, val games: List<Game>)

object GameLibrary {
    /**
     * The Android games: the apps that say they are games (ApplicationInfo.CATEGORY_GAME), and the apps the key
     * mapper has a profile for, since many games never set the category. Only apps with a launcher entry.
     */
    fun androidGames(apps: List<AndroidApp>, profiles: Set<String>): List<Game> =
        apps.filter { it.isLaunchable && (it.isGameCategory || it.packageName in profiles) }
            .map { Game(it.packageName, it.label, GameSource.ANDROID, hasKeyMapperProfile = it.packageName in profiles) }

    fun linuxGames(games: List<LinuxGame>): List<Game> =
        games.map { Game(it.shortcutId, it.label, GameSource.LINUX, detail = it.container) }

    /** The shelves that have games, each sorted by name, filtered by [query] (any part of the name). */
    fun shelvesOf(games: List<Game>, query: String = ""): List<Shelf> {
        val wanted = normalize(query)
        return GameSource.entries.mapNotNull { source ->
            games.filter { it.source == source && normalize(it.label).contains(wanted) }
                .sortedWith(compareBy({ normalize(it.label) }, { it.detail }))
                .takeIf { it.isNotEmpty() }
                ?.let { Shelf(source, it) }
        }
    }

    /** Lower case, without accents, so "pokemon" finds "Pokémon". */
    fun normalize(text: String): String =
        Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD).replace(MARKS, "")

    private val MARKS = Regex("\\p{Mn}+")
}
