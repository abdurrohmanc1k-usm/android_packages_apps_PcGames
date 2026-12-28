package org.lineageos.pcgames.core

/** A video size in pixels. */
data class VideoSize(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
}

/**
 * The replay's output resolutions, by the short side of the picture (1080p is 1920 x 1080 on a 16:9 screen
 * and 1728 x 1080 on a 16:10 one). [SCREEN] is the display's own size. The picture keeps the display's shape.
 */
enum class ReplayResolution(val shortSide: Int?) {
    SCREEN(null),
    P1440(1440),
    P1080(1080),
    P900(900),
    P720(720),
    P540(540),
    P480(480),
    ;

    /**
     * The video size for a display of [width] x [height]: the display's size scaled so its short side is
     * [shortSide], with even sides as H.264 wants them. A resolution as large as the display or larger gives
     * the display's own size, and no side goes past the encoder's 4096.
     */
    fun sizeFor(width: Int, height: Int): VideoSize {
        val shortest = minOf(width, height)
        val target = shortSide?.coerceAtMost(shortest) ?: shortest
        val scale = minOf(target.toDouble() / shortest, MAX_SIDE.toDouble() / maxOf(width, height))
        fun even(side: Int) = ((side * scale).toInt() / 2 * 2).coerceAtLeast(2)
        return VideoSize(even(width), even(height))
    }

    /** True when this resolution is smaller than a display of [width] x [height]; the others give the display's size. */
    fun isBelow(width: Int, height: Int): Boolean = shortSide != null && shortSide < minOf(width, height)

    companion object {
        /** The display's size, limited to 1080p. */
        val DEFAULT = P1080
        private const val MAX_SIDE = 4096

        fun named(name: String?): ReplayResolution = entries.firstOrNull { it.name == name } ?: DEFAULT

        /** The choices a display of [width] x [height] offers: its own size and the ones below it. */
        fun offeredFor(width: Int, height: Int): List<ReplayResolution> =
            listOf(SCREEN) + entries.filter { it.isBelow(width, height) }
    }
}

/**
 * How the replay encodes the video. [HARDWARE] is the GPU's H.264 encoder at the chosen size and 60 frames per
 * second. [SOFTWARE] is the platform's H.264 encoder on the processor, only for a GPU without one and only when
 * the person turns it on: at most 1280 x 720 in the display's shape and 30 frames per second, so the game keeps
 * most of the processor.
 */
enum class ReplayEncoder(val frameRate: Int, private val maxSize: VideoSize?, private val fullHdBitrate: Int) {
    HARDWARE(60, null, 12_000_000),
    SOFTWARE(30, VideoSize(1280, 720), 9_000_000),
    ;

    /** The bitrate at 1080p (12 Mbit/s on the GPU, 9 on the processor), in proportion to the pixels, never under 2 Mbit/s. */
    fun bitrateFor(size: VideoSize): Int = (fullHdBitrate * size.pixels / FULL_HD_PIXELS).toInt().coerceAtLeast(MIN_VIDEO_BITRATE)

    /** [size] scaled down to fit this encoder's largest size in either orientation, with even sides; as it is when it fits. */
    fun fit(size: VideoSize): VideoSize {
        val limit = maxSize ?: return size
        val scale = minOf(1.0, limit.width.toDouble() / maxOf(size.width, size.height), limit.height.toDouble() / minOf(size.width, size.height))
        fun even(side: Int) = ((side * scale).toInt() / 2 * 2).coerceAtLeast(2)
        return VideoSize(even(size.width), even(size.height))
    }

    private companion object {
        const val MIN_VIDEO_BITRATE = 2_000_000
        const val FULL_HD_PIXELS = 1920L * 1080
    }
}

/** How long the replay keeps, how much it may keep, and what it costs in memory. */
object ReplayPlan {
    val LENGTHS_SECONDS = listOf(30, 60, 120, 300)
    const val DEFAULT_SECONDS = 60
    const val MIN_SECONDS = 15
    const val KEY_FRAME_INTERVAL_SECONDS = 2
    const val AUDIO_BITRATE = 160_000
    const val AUDIO_SAMPLE_RATE = 48_000
    const val AUDIO_CHANNELS = 2

    // Room over the target bitrate before the buffer cuts sooner: encoders overshoot on busy scenes.
    private const val BITRATE_HEADROOM = 1.5

    // The share of the memory free when the replay starts that its buffer may take.
    private const val MEMORY_SHARE = 0.25
    private const val MAX_STEP_SECONDS = 5

    /** The most memory the buffer may take for [seconds] at [videoBitrate]. */
    fun maxBufferBytes(seconds: Int, videoBitrate: Int): Long =
        (bytesPerSecond(videoBitrate) * (seconds + KEY_FRAME_INTERVAL_SECONDS)).toLong()

    /**
     * The longest replay that fits in a quarter of [availableMemoryBytes] at [videoBitrate], in steps of 5
     * seconds, never under [MIN_SECONDS].
     */
    fun maxSecondsFor(videoBitrate: Int, availableMemoryBytes: Long): Int {
        val seconds = (availableMemoryBytes * MEMORY_SHARE / bytesPerSecond(videoBitrate)).toLong() - KEY_FRAME_INTERVAL_SECONDS
        return (seconds / MAX_STEP_SECONDS * MAX_STEP_SECONDS).toInt().coerceAtLeast(MIN_SECONDS)
    }

    /** The length used for a request of [requestedSeconds]: at least [MIN_SECONDS], at most [maxSeconds]. */
    fun lengthFor(requestedSeconds: Int, maxSeconds: Int): Int = requestedSeconds.coerceIn(MIN_SECONDS, maxOf(MIN_SECONDS, maxSeconds))

    private fun bytesPerSecond(videoBitrate: Int): Double = (videoBitrate + AUDIO_BITRATE) / 8.0 * BITRATE_HEADROOM
}

/** A replay length typed by the person: "1:30" (minutes and seconds) or "1,5" / "1.5" (minutes). */
object ReplayDuration {
    private val MINUTES_SECONDS = Regex("""^(\d{1,3}):([0-5]?\d)$""")
    private val DECIMAL_MINUTES = Regex("""^(\d{1,3})(?:[.,](\d{1,2}))?$""")

    /** The length in seconds, or null when the text is neither form. */
    fun parse(text: String): Int? {
        val trimmed = text.trim()
        MINUTES_SECONDS.matchEntire(trimmed)?.let { return it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
        val decimal = DECIMAL_MINUTES.matchEntire(trimmed) ?: return null
        val fraction = decimal.groupValues[2].let { if (it.isEmpty()) 0.0 else "0.$it".toDouble() }
        return ((decimal.groupValues[1].toInt() + fraction) * 60).toInt()
    }

    /** "1:30" for 90 seconds. */
    fun format(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)
}
