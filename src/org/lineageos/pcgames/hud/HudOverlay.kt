package org.lineageos.pcgames.hud

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import org.lineageos.pcgames.core.HudBounds
import org.lineageos.pcgames.core.HudPlacement
import org.lineageos.pcgames.core.HudPosition
import org.lineageos.pcgames.core.HudSize

/**
 * The overlay's window: one text view in a dark rounded box, on the display of the game, in a corner of its window. A
 * trusted system overlay (TYPE_SECURE_SYSTEM_OVERLAY, allowed to the platform signed app) that takes no touch and no
 * focus: input goes to the game under it, and games that hide other apps' overlays do not hide it. Main thread only.
 */
class HudOverlay(private val context: Context) {
    private class Shown(val displayId: Int, val windowManager: WindowManager, val view: TextView, val params: WindowManager.LayoutParams)

    private var shown: Shown? = null

    val isShown get() = shown != null

    /** Shows the overlay on [displayId] in the [position] corner of [window], or moves it there. */
    fun show(displayId: Int, window: HudBounds, position: HudPosition, size: HudSize) {
        val current = shown?.takeIf { it.displayId == displayId } ?: attach(displayId) ?: return
        current.view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size.textSp)
        place(current, window, position)
    }

    fun hide() {
        val current = shown ?: return
        shown = null
        runCatching { current.windowManager.removeView(current.view) }
    }

    /** The measures, one per line or in one row: the label in a muted color, the value in white. */
    fun setLines(lines: List<Pair<String, String>>, isOneRow: Boolean) {
        val view = shown?.view ?: return
        val text = SpannableStringBuilder()
        lines.forEachIndexed { index, (label, value) ->
            if (index > 0) text.append(if (isOneRow) "   " else "\n")
            val start = text.length
            text.append(label)
            text.setSpan(ForegroundColorSpan(LABEL_COLOR), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append(' ').append(value)
        }
        view.text = text
    }

    private fun attach(displayId: Int): Shown? {
        hide()
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(displayId) ?: return null
        val windowContext = context.createWindowContext(display, WindowManager.LayoutParams.TYPE_SECURE_SYSTEM_OVERLAY, null)
        val windowManager = windowContext.getSystemService(WindowManager::class.java)
        val view = buildView(windowContext)
        val params = buildParams()
        return runCatching { windowManager.addView(view, params) }
            .map { Shown(displayId, windowManager, view, params).also { shown = it } }
            .getOrNull()
    }

    private fun place(current: Shown, window: HudBounds, position: HudPosition) {
        val display = current.windowManager.maximumWindowMetrics.bounds
        val margin = dp(current.view.context, MARGIN_DP)
        val (x, y) = HudPlacement.offsets(position, window, display.width(), display.height(), margin)
        val gravity = (if (position.isTop) Gravity.TOP else Gravity.BOTTOM) or (if (position.isStart) Gravity.LEFT else Gravity.RIGHT)
        val params = current.params
        if (params.gravity == gravity && params.x == x && params.y == y) return
        params.gravity = gravity
        params.x = x
        params.y = y
        runCatching { current.windowManager.updateViewLayout(current.view, params) }
    }

    private fun buildView(windowContext: Context) = TextView(windowContext).apply {
        setTextColor(VALUE_COLOR)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        // Digits of equal width, so the numbers do not shake as they change.
        fontFeatureSettings = "tnum"
        setShadowLayer(dp(windowContext, 2).toFloat(), 0f, 0f, SHADOW_COLOR)
        val padding = dp(windowContext, PADDING_DP)
        setPadding(padding, padding / 2, padding, padding / 2)
        background = GradientDrawable().apply {
            cornerRadius = dp(windowContext, CORNER_DP).toFloat()
            setColor(BOX_COLOR)
        }
    }

    private fun buildParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_SECURE_SYSTEM_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        title = "PerformanceOverlay"
        gravity = Gravity.TOP or Gravity.LEFT
        // Placed against the game's window, not pushed in by the bars: the window's own corner is the reference.
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        setTrustedOverlay()
    }

    private fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        const val MARGIN_DP = 12
        const val PADDING_DP = 10
        const val CORNER_DP = 10
        const val BOX_COLOR = 0xB30B0D12.toInt()
        const val VALUE_COLOR = 0xFFF2F4F8.toInt()
        const val LABEL_COLOR = 0xFF3DD6C6.toInt()
        const val SHADOW_COLOR = 0xFF000000.toInt()
    }
}
