package org.lineageos.pcgames

import android.app.Application
import android.graphics.Bitmap
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.lineageos.pcgames.core.CoverColors
import org.lineageos.pcgames.core.Game
import org.lineageos.pcgames.core.GameLibrary
import org.lineageos.pcgames.core.Shelf

/** A game's art ready to draw: its pictures and the colors of its generated cover. */
class CardArt(val art: GameArt?, val colors: CoverColors)

/** The hub's pages. */
enum class Page { GAMES, REPLAY, HUD }

/** The hub's state: the games, the search, and the art of each game, read once and kept in memory. */
class HubViewModel(application: Application) : AndroidViewModel(application) {
    private val sources = GameSources(application)
    private val games = MutableStateFlow<List<Game>>(emptyList())
    private val shelvesState = MutableStateFlow<List<Shelf>?>(null)
    private val queryState = MutableStateFlow("")
    private val artCache = LruCache<String, CardArt>(ART_CACHE_SIZE)
    private val pageState = MutableStateFlow(Page.GAMES)

    val page: StateFlow<Page> get() = pageState

    fun show(page: Page) {
        pageState.value = page
    }

    /** Null until the first read is done. */
    val shelves: StateFlow<List<Shelf>?> get() = shelvesState
    val query: StateFlow<String> get() = queryState

    init {
        refresh()
    }

    /** Reads the games again: the hub comes back to the front after an install or an uninstall. */
    fun refresh() {
        viewModelScope.launch {
            games.value = withContext(Dispatchers.IO) { sources.readGames() }
            applyQuery()
        }
    }

    fun setQuery(text: String) {
        queryState.value = text
        applyQuery()
    }

    /** The art of [game]: from memory when it was read before, else read on an IO thread. */
    suspend fun artOf(game: Game): CardArt {
        artCache.get(game.key)?.let { return it }
        val card = withContext(Dispatchers.IO) {
            val art = sources.readArt(game)
            CardArt(art, art?.let { colorsOf(it.icon, game.label) } ?: CoverColors.of(IntArray(0), game.label))
        }
        artCache.put(game.key, card)
        return card
    }

    private fun applyQuery() {
        shelvesState.value = GameLibrary.shelvesOf(games.value, queryState.value)
    }

    private fun colorsOf(icon: Bitmap, seed: String): CoverColors {
        val small = Bitmap.createScaledBitmap(icon, COLOR_SAMPLE, COLOR_SAMPLE, true)
        val pixels = IntArray(COLOR_SAMPLE * COLOR_SAMPLE)
        small.getPixels(pixels, 0, COLOR_SAMPLE, 0, 0, COLOR_SAMPLE, COLOR_SAMPLE)
        return CoverColors.of(pixels, seed)
    }

    private companion object {
        const val ART_CACHE_SIZE = 200
        const val COLOR_SAMPLE = 32
    }
}
