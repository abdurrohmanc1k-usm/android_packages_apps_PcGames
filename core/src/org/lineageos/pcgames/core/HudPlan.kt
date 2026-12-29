package org.lineageos.pcgames.core

import java.util.Locale

/** The corner of the screen the performance overlay sits in. */
enum class HudPosition(val isTop: Boolean, val isStart: Boolean) {
    TOP_LEFT(true, true),
    TOP_RIGHT(true, false),
    BOTTOM_LEFT(false, true),
    BOTTOM_RIGHT(false, false),
    ;

    companion object {
        val DEFAULT = TOP_LEFT

        fun named(name: String?): HudPosition = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** How large the overlay's text is, in sp. */
enum class HudSize(val textSp: Float) {
    SMALL(11f),
    MEDIUM(14f),
    LARGE(18f),
    ;

    companion object {
        val DEFAULT = MEDIUM

        fun named(name: String?): HudSize = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** One measure of the overlay, in the order it shows them. */
enum class HudMetric { FPS, CPU, GPU, RAM, POWER }

/**
 * How much the overlay shows: the frame rate alone, one row with the frame rate and the processor and graphics load, or
 * one row per measure.
 */
enum class HudDetail(val metrics: List<HudMetric>, val isOneRow: Boolean) {
    FPS(listOf(HudMetric.FPS), true),
    COMPACT(listOf(HudMetric.FPS, HudMetric.CPU, HudMetric.GPU), true),
    FULL(HudMetric.entries, false),
    ;

    companion object {
        val DEFAULT = FULL

        fun named(name: String?): HudDetail = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Over which windows the overlay shows: the games the hub lists (Android games), or every app, which also covers the
 * windows of Linux games (they all belong to the compositor's app, so they cannot be told apart from other Linux apps).
 */
enum class HudScope {
    GAMES,
    EVERY_APP,
    ;

    companion object {
        val DEFAULT = GAMES

        fun named(name: String?): HudScope = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * One reading of the overlay. Null is a measure this PC does not give (no load counter for nouveau, no battery on a
 * desktop) or that needs a second reading first; the overlay leaves it out.
 */
data class HudReading(
    val fps: Float? = null,
    val cpuPercent: Double? = null,
    val cpuCelsius: Double? = null,
    val gpuPercent: Double? = null,
    val gpuCelsius: Double? = null,
    val ramUsedMb: Long? = null,
    val ramTotalMb: Long? = null,
    val batteryWatts: Double? = null,
    val gpuWatts: Double? = null,
)

/** The text of each measure, without its label: "60", "34% 61°C", "5.2/15.6 GB", "18.4 W, GPU 9.1 W". */
object HudText {
    private const val MB_PER_GB = 1024.0

    private val FORMATTERS: Map<HudMetric, (HudReading) -> String?> = mapOf(
        HudMetric.FPS to { r -> r.fps?.let { String.format(Locale.ROOT, "%.0f", it) } },
        HudMetric.CPU to { r -> loadAndHeat(r.cpuPercent, r.cpuCelsius) },
        HudMetric.GPU to { r -> loadAndHeat(r.gpuPercent, r.gpuCelsius) },
        HudMetric.RAM to { r -> memory(r.ramUsedMb, r.ramTotalMb) },
        HudMetric.POWER to { r -> power(r.batteryWatts, r.gpuWatts) },
    )

    /** The measures of [detail] this reading has, with their text, in order. */
    fun linesOf(reading: HudReading, detail: HudDetail): List<Pair<HudMetric, String>> =
        detail.metrics.mapNotNull { metric -> FORMATTERS.getValue(metric)(reading)?.let { metric to it } }

    private fun loadAndHeat(percent: Double?, celsius: Double?): String? = listOfNotNull(
        percent?.let { String.format(Locale.ROOT, "%.0f%%", it) },
        celsius?.let { String.format(Locale.ROOT, "%.0f°C", it) },
    ).joinToString(" ").ifEmpty { null }

    private fun memory(usedMb: Long?, totalMb: Long?): String? {
        val used = usedMb ?: return null
        val total = totalMb ?: return null
        return String.format(Locale.ROOT, "%.1f/%.1f GB", used / MB_PER_GB, total / MB_PER_GB)
    }

    private fun power(batteryWatts: Double?, gpuWatts: Double?): String? = listOfNotNull(
        batteryWatts?.let { String.format(Locale.ROOT, "%.1f W", it) },
        gpuWatts?.let { String.format(Locale.ROOT, "GPU %.1f W", it) },
    ).joinToString(", ").ifEmpty { null }
}

/** What the overlay does with the frame rate the system reports. */
object HudFps {
    /**
     * The system reports the rate only while the game draws: with no report for this long the game shows a still
     * picture (paused, a loading screen), and the overlay shows 0 instead of the last rate.
     */
    const val STALE_MILLIS = 2_000L

    fun shown(lastFps: Float?, lastReportMillis: Long, nowMillis: Long): Float? {
        val fps = lastFps ?: return null
        return fps.takeIf { nowMillis - lastReportMillis <= STALE_MILLIS } ?: 0f
    }
}

/** The battery's draw from the health service's numbers, only while it runs on the battery. */
object BatteryPower {
    private const val MICRO = 1_000_000.0
    private const val MILLI = 1_000.0

    /** Watts from the current (microamperes; the sign differs between drivers) and the voltage (millivolts). */
    fun watts(currentMicroAmps: Long?, voltageMilliVolts: Int?, isDischarging: Boolean): Double? {
        if (!isDischarging) return null
        val current = currentMicroAmps?.takeIf { it != 0L && it != Int.MIN_VALUE.toLong() && it != Long.MIN_VALUE } ?: return null
        val voltage = voltageMilliVolts?.takeIf { it > 0 } ?: return null
        return Math.abs(current) / MICRO * (voltage / MILLI)
    }
}

/** A rectangle in display pixels: the game's window, or the whole display. */
data class HudBounds(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Where the overlay goes: in the chosen corner of the game's window, [margin] pixels in, so a windowed game on the
 * desktop has it on its own corner and a full-screen game on the screen's. The overlay window is placed by gravity from
 * that corner's display edge, so its own size is not needed: x and y are the distances from the left or right edge and
 * from the top or bottom edge.
 */
object HudPlacement {
    fun offsets(position: HudPosition, window: HudBounds, displayWidth: Int, displayHeight: Int, margin: Int): Pair<Int, Int> {
        val x = if (position.isStart) window.left + margin else displayWidth - window.right + margin
        val y = if (position.isTop) window.top + margin else displayHeight - window.bottom + margin
        return x.coerceAtLeast(0) to y.coerceAtLeast(0)
    }
}
