package org.lineageos.pcgames.replay

import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Handler
import android.os.SystemProperties
import android.util.Log
import org.lineageos.pcgames.core.EncodedSample
import org.lineageos.pcgames.core.ReplayEncoder
import org.lineageos.pcgames.core.ReplayPlan
import org.lineageos.pcgames.core.Track
import org.lineageos.pcgames.core.VideoSize

/** A video encoder the replay can use: how it records and the codec's name. */
data class VideoCodec(val encoder: ReplayEncoder, val name: String)

/**
 * The display mirrored into an H.264 encoder: a VirtualDisplay with VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR (allowed by
 * CAPTURE_VIDEO_OUTPUT) draws the default display, scaled to [size], into the encoder's input surface. With the
 * GPU's encoder (c2.pc.avc.encoder) the frames go from the compositor to the encoder as GPU buffers and never
 * through the CPU; the processor's encoder (c2.android.avc.encoder), which the person turns on for a GPU without
 * one, reads them on the CPU at 30 frames per second. Each encoded frame goes to [onSample]; a key frame every 2 s
 * lets the buffer be cut anywhere on one. The codec's callbacks run on [handler].
 */
class ScreenEncoder(
    private val displays: DisplayManager,
    private val codec: VideoCodec,
    private val size: VideoSize,
    private val densityDpi: Int,
    private val handler: Handler,
    private val onSample: (EncodedSample) -> Unit,
    private val onError: (String) -> Unit,
) {
    private var running: MediaCodec? = null
    private var mirror: VirtualDisplay? = null

    /** The encoder's output format, with the H.264 parameter sets the file needs; null until the first frame. */
    @Volatile
    var outputFormat: MediaFormat? = null
        private set

    fun start() {
        val created = MediaCodec.createByCodecName(codec.name)
        running = created
        created.setCallback(callback, handler)
        created.configure(formatFor(codec.encoder, size), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = created.createInputSurface()
        created.start()
        mirror = displays.createVirtualDisplay(
            DISPLAY_NAME, size.width, size.height, densityDpi, surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
        ) ?: error("no virtual display")
    }

    fun stop() {
        mirror?.release()
        mirror = null
        running?.let { runCatching { it.stop() }; it.release() }
        running = null
    }

    private val callback = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {}

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            val buffer = codec.getOutputBuffer(index)
            // The parameter sets also come in outputFormat (csd-0, csd-1), which is what the muxer takes.
            if (buffer != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val data = ByteArray(info.size)
                buffer.position(info.offset)
                buffer.get(data)
                onSample(EncodedSample(Track.VIDEO, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0, data))
            }
            codec.releaseOutputBuffer(index, false)
        }

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
            outputFormat = format
        }

        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
            Log.w(TAG, "video encoder: ${e.diagnosticInfo}")
            onError(e.diagnosticInfo)
        }
    }

    companion object {
        private const val TAG = "PcGames"
        const val CODEC_NAME = "c2.pc.avc.encoder"
        const val SOFTWARE_CODEC_NAME = "c2.android.avc.encoder"
        private const val DISPLAY_NAME = "pc-games-replay"
        private const val HW_VIDEO_PROPERTY = "persist.vendor.pc.hwvideo"

        // A still screen sends no frames; a repeated frame keeps the key frames coming every 2 s.
        private const val REPEAT_FRAME_AFTER_US = 100_000L

        // The codecs do not change while the app runs: the list is read once.
        private val encoders by lazy { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder && !it.isAlias } }

        private val FINDERS: Map<ReplayEncoder, () -> String?> = mapOf(
            ReplayEncoder.HARDWARE to ::findHardwareCodec,
            ReplayEncoder.SOFTWARE to ::findSoftwareCodec,
        )

        /** The codec that records with [encoder] on this PC, or null when there is none. */
        fun find(encoder: ReplayEncoder): VideoCodec? = FINDERS.getValue(encoder)()?.let { VideoCodec(encoder, it) }

        // The GPU's encoder, when it is there and turned on.
        private fun findHardwareCodec(): String? {
            if (SystemProperties.get(HW_VIDEO_PROPERTY, "1") == "0") return null
            return CODEC_NAME.takeIf { name -> encoders.any { it.name == name } }
        }

        // The platform's H.264 encoder on the processor, or another software-only H.264 encoder of the system.
        private fun findSoftwareCodec(): String? {
            val avc = encoders.filter { info -> info.isSoftwareOnly && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) } }
            return (avc.firstOrNull { it.name == SOFTWARE_CODEC_NAME } ?: avc.firstOrNull())?.name
        }

        private fun formatFor(encoder: ReplayEncoder, size: VideoSize) =
            MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, encoder.bitrateFor(size))
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                setInteger(MediaFormat.KEY_FRAME_RATE, encoder.frameRate)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, ReplayPlan.KEY_FRAME_INTERVAL_SECONDS)
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, REPEAT_FRAME_AFTER_US)
                setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, encoder.frameRate.toFloat())
            }
    }
}
