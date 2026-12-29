package org.lineageos.pcgames

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import org.lineageos.pcgames.ui.GamesPage
import org.lineageos.pcgames.ui.GamesTheme
import org.lineageos.pcgames.ui.HudPage
import org.lineageos.pcgames.ui.ReplayPage

/**
 * The game hub, full screen. It opens from its launcher icon, and from the controller's Home button once the
 * system sends ACTION_OPEN_HUB. The replay's and the performance overlay's notifications open their pages
 * (ACTION_REPLAY_SETTINGS, ACTION_HUD_SETTINGS).
 */
class HubActivity : ComponentActivity() {
    private val model by lazy { ViewModelProvider(this)[HubViewModel::class.java] }

    private val pages: Map<Page, @androidx.compose.runtime.Composable (HubViewModel) -> Unit> = mapOf(
        Page.GAMES to { GamesPage(it) },
        Page.REPLAY to { ReplayPage(it) },
        Page.HUD to { HudPage(it) },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) showRequested(intent)
        setContent {
            GamesTheme {
                val page by model.page.collectAsState()
                pages.getValue(page)(model)
            }
        }
        // The window's insets controller only exists once the content (and with it the decor view) is set.
        window.insetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        showRequested(intent)
    }

    // Back from a game, an install or an uninstall: the list may have changed.
    override fun onResume() {
        super.onResume()
        model.refresh()
    }

    /**
     * The controller's A and B work as the confirm and back keys everywhere in the hub, whatever the
     * controller's key layout makes of them. B goes to the back dispatcher itself: with predictive back, a
     * back key made here would not reach it.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val press = controllerKeys[event.keyCode] ?: return super.dispatchKeyEvent(event)
        return press(event)
    }

    private val controllerKeys: Map<Int, (KeyEvent) -> Boolean> = mapOf(
        KeyEvent.KEYCODE_BUTTON_A to { event -> super.dispatchKeyEvent(withKeyCode(event, KeyEvent.KEYCODE_DPAD_CENTER)) },
        KeyEvent.KEYCODE_BUTTON_B to { event ->
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            true
        },
    )

    private fun withKeyCode(event: KeyEvent, keyCode: Int) = KeyEvent(
        event.downTime, event.eventTime, event.action, keyCode, event.repeatCount, event.metaState,
        event.deviceId, event.scanCode, event.flags, event.source,
    )

    private fun showRequested(intent: Intent) {
        model.show(PAGES_BY_ACTION[intent.action] ?: Page.GAMES)
    }

    companion object {
        /** The hub from anywhere: the controller's Home button (KeyGestureController) sends it. */
        const val ACTION_OPEN_HUB = "org.lineageos.pcgames.action.OPEN_HUB"
        const val ACTION_REPLAY_SETTINGS = "org.lineageos.pcgames.action.REPLAY_SETTINGS"
        const val ACTION_HUD_SETTINGS = "org.lineageos.pcgames.action.HUD_SETTINGS"
        private val PAGES_BY_ACTION = mapOf(ACTION_REPLAY_SETTINGS to Page.REPLAY, ACTION_HUD_SETTINGS to Page.HUD)
    }
}
