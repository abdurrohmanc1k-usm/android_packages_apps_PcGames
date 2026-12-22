package org.lineageos.pcgames.core

/**
 * The colors of a generated cover, taken from a game's icon: the icon's most common saturated hue, darkened
 * for the card, and a lighter tone of it for the glow behind the icon. Icons that are all grey get a color
 * from the game's name, so two grey icons still look different.
 */
data class CoverColors(val base: Int, val glow: Int) {
    companion object {
        /** [pixels] are ARGB, as Bitmap.getPixels gives them; [seed] is the game's name. */
        fun of(pixels: IntArray, seed: String): CoverColors {
            val hue = dominantHue(pixels) ?: fallbackHue(seed)
            return CoverColors(hsvToArgb(hue, BASE_SATURATION, BASE_VALUE), hsvToArgb(hue, GLOW_SATURATION, GLOW_VALUE))
        }

        /** The center of the busiest of [BINS] hue bins, counting only opaque pixels with some color in them. */
        fun dominantHue(pixels: IntArray): Float? {
            val bins = IntArray(BINS)
            pixels.forEach { pixel -> hueOf(pixel)?.let { bins[(it / 360f * BINS).toInt().coerceIn(0, BINS - 1)]++ } }
            val best = bins.indices.maxByOrNull { bins[it] } ?: return null
            if (bins[best] == 0) return null
            return (best + 0.5f) * 360f / BINS
        }

        fun fallbackHue(seed: String): Float = Math.floorMod(seed.hashCode(), 360).toFloat()

        private fun hueOf(pixel: Int): Float? {
            if ((pixel ushr 24) < OPAQUE) return null
            val r = (pixel shr 16 and 0xFF) / 255f
            val g = (pixel shr 8 and 0xFF) / 255f
            val b = (pixel and 0xFF) / 255f
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val chroma = max - min
            if (max < MIN_VALUE || chroma < MIN_CHROMA) return null
            val sector = CHANNEL_SECTORS[listOf(r, g, b).indexOfFirst { it == max }]
            return Math.floorMod(sector(r, g, b, chroma).toInt(), 360).toFloat()
        }

        // The brightest channel (red, green, blue) decides the hue's 120 degree sector.
        private val CHANNEL_SECTORS: List<(Float, Float, Float, Float) -> Float> = listOf(
            { _, g, b, c -> 60f * ((g - b) / c) },
            { r, _, b, c -> 60f * ((b - r) / c + 2f) },
            { r, g, _, c -> 60f * ((r - g) / c + 4f) },
        )

        fun hsvToArgb(hue: Float, saturation: Float, value: Float): Int {
            val c = value * saturation
            val x = c * (1 - Math.abs((hue / 60f) % 2 - 1))
            val m = value - c
            val (r, g, b) = RGB_BY_SECTOR[(hue / 60f).toInt().coerceIn(0, 5)](c, x)
            fun channel(v: Float) = ((v + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
        }

        private val RGB_BY_SECTOR: List<(Float, Float) -> Triple<Float, Float, Float>> = listOf(
            { c, x -> Triple(c, x, 0f) },
            { c, x -> Triple(x, c, 0f) },
            { c, x -> Triple(0f, c, x) },
            { c, x -> Triple(0f, x, c) },
            { c, x -> Triple(x, 0f, c) },
            { c, x -> Triple(c, 0f, x) },
        )

        private const val BINS = 24
        private const val OPAQUE = 0xC0
        private const val MIN_VALUE = 0.2f
        private const val MIN_CHROMA = 0.18f
        private const val BASE_SATURATION = 0.62f
        private const val BASE_VALUE = 0.36f
        private const val GLOW_SATURATION = 0.45f
        private const val GLOW_VALUE = 0.82f
    }
}
