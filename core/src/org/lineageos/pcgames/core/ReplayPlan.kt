package org.lineageos.pcgames.core

/** A video size in pixels. */
data class VideoSize(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height

    companion object {
        /**
         * The display's size, made smaller when needed to fit 1920 x 1080 (either way round), with even sides
         * as H.264 wants them.
         */
        fun cappedTo1080p(width: Int, height: Int): VideoSize {
            val scale = minOf(1.0, MAX_LONG_SIDE.toDouble() / maxOf(width, height), MAX_SHORT_SIDE.toDouble() / minOf(width, height))
            fun even(side: Int) = ((side * scale).toInt() / 2 * 2).coerceAtLeast(2)
            return VideoSize(even(width), even(height))
        }

        private const val MAX_LONG_SIDE = 1920
        private const val MAX_SHORT_SIDE = 1080
    }
}

/** How long the replay keeps, which lengths the person may choose, and what it costs in memory. */
object ReplayPlan {
    val LENGTHS_SECONDS = listOf(30, 60, 120, 300)
    const val DEFAULT_SECONDS = 60
    const val FRAME_RATE = 60
    const val KEY_FRAME_INTERVAL_SECONDS = 2
    const val AUDIO_BITRATE = 160_000
    const val AUDIO_SAMPLE_RATE = 48_000
    const val AUDIO_CHANNELS = 2

    // 8 GB PCs report a little less than 8 GiB of memory (the firmware and the GPU keep some).
    private const val SMALL_PC_BYTES = 8_500_000_000L
    private const val SMALL_PC_MAX_SECONDS = 60
    private const val FULL_HD_BITRATE = 12_000_000
    private const val MIN_VIDEO_BITRATE = 4_000_000
    private const val FULL_HD_PIXELS = 1920L * 1080

    // Room over the target bitrate before the buffer cuts sooner: encoders overshoot on busy scenes.
    private const val BITRATE_HEADROOM = 1.5

    /** The lengths a PC with [totalMemoryBytes] of memory offers: up to 1 minute on PCs of 8 GB or less. */
    fun lengthsFor(totalMemoryBytes: Long): List<Int> {
        val max = if (totalMemoryBytes <= SMALL_PC_BYTES) SMALL_PC_MAX_SECONDS else Int.MAX_VALUE
        return LENGTHS_SECONDS.filter { it <= max }
    }

    /** The chosen length, or the longest one this PC offers when the choice is not one of them. */
    fun lengthFor(chosenSeconds: Int, totalMemoryBytes: Long): Int {
        val offered = lengthsFor(totalMemoryBytes)
        return chosenSeconds.takeIf { it in offered } ?: offered.filter { it <= chosenSeconds }.maxOrNull() ?: offered.first()
    }

    /** 12 Mbit/s at 1080p, in proportion to the pixels below it, never under 4 Mbit/s. */
    fun videoBitrateFor(size: VideoSize): Int =
        (FULL_HD_BITRATE * size.pixels / FULL_HD_PIXELS).toInt().coerceIn(MIN_VIDEO_BITRATE, FULL_HD_BITRATE)

    /** The most memory the buffer may take for [seconds] at [videoBitrate]. */
    fun maxBufferBytes(seconds: Int, videoBitrate: Int): Long {
        val window = seconds + KEY_FRAME_INTERVAL_SECONDS
        return ((videoBitrate + AUDIO_BITRATE).toLong() * window / 8 * BITRATE_HEADROOM).toLong()
    }
}
