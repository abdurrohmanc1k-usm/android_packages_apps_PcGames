package org.lineageos.pcgames.replay

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.audiopolicy.AudioMix
import android.media.audiopolicy.AudioMixingRule
import android.media.audiopolicy.AudioPolicy
import android.util.Log
import org.lineageos.pcgames.core.EncodedSample
import org.lineageos.pcgames.core.ReplayPlan
import org.lineageos.pcgames.core.Track

/**
 * What the PC plays, encoded in AAC. It is the capture AudioPlaybackCaptureConfiguration makes: a loop back
 * mix of the media, game and unknown usages, so the sound still plays on the speakers. That class needs a
 * MediaProjection; a system app registers the same mix as an AudioPolicy of its own instead
 * (MODIFY_AUDIO_ROUTING) and reads it with CAPTURE_AUDIO_OUTPUT. Apps that refuse to be captured
 * (allowAudioPlaybackCapture="false") stay out, as in any screen recording. Runs on its own thread.
 */
class SystemAudioEncoder(
    private val context: Context,
    private val onSample: (EncodedSample) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var policy: AudioPolicy? = null
    private var thread: Thread? = null

    @Volatile
    private var isRunning = false

    /** The AAC format with its codec specific data, for the muxer; null until the encoder has one. */
    @Volatile
    var outputFormat: MediaFormat? = null
        private set

    /** False when the policy cannot be registered: the replay then keeps the video only. */
    fun start(): Boolean {
        val mix = AudioMix.Builder(captureRule())
            .setFormat(PCM_FORMAT)
            .setRouteFlags(AudioMix.ROUTE_FLAG_LOOP_BACK_RENDER)
            .build()
        val registered = AudioPolicy.Builder(context).addMix(mix).build()
        if (audio.registerAudioPolicy(registered) != AudioManager.SUCCESS) {
            Log.w(TAG, "system audio: the audio policy was refused")
            return false
        }
        policy = registered
        val record = registered.createAudioRecordSink(mix) ?: return false.also { stop() }
        isRunning = true
        thread = Thread({ encode(record) }, "replay-audio").apply { start() }
        return true
    }

    fun stop() {
        isRunning = false
        thread?.join(STOP_TIMEOUT_MS)
        thread = null
        policy?.let(audio::unregisterAudioPolicy)
        policy = null
    }

    private fun encode(record: AudioRecord) {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            codec.configure(AAC_FORMAT, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            record.startRecording()
            pump(record, codec)
        } catch (e: RuntimeException) {
            Log.w(TAG, "system audio: ${e.message}")
            if (isRunning) onError(e.message.orEmpty())
        } finally {
            runCatching { record.stop() }
            record.release()
            runCatching { codec.stop() }
            codec.release()
        }
    }

    // The time of each block comes from the frames read so far, on the clock the video's frames use.
    private fun pump(record: AudioRecord, codec: MediaCodec) {
        val chunk = ByteArray(CHUNK_BYTES)
        val info = MediaCodec.BufferInfo()
        val startUs = System.nanoTime() / 1000
        var frames = 0L
        while (isRunning) {
            val read = record.read(chunk, 0, chunk.size)
            if (read <= 0) continue
            val input = codec.dequeueInputBuffer(TIMEOUT_US)
            if (input >= 0) {
                codec.getInputBuffer(input)!!.apply { clear(); put(chunk, 0, read) }
                codec.queueInputBuffer(input, 0, read, startUs + frames * 1_000_000 / ReplayPlan.AUDIO_SAMPLE_RATE, 0)
                frames += read / BYTES_PER_FRAME
            }
            drain(codec, info)
        }
    }

    private fun drain(codec: MediaCodec, info: MediaCodec.BufferInfo) {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, 0)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) outputFormat = codec.outputFormat
            if (index < 0) return
            val buffer = codec.getOutputBuffer(index)
            if (buffer != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                val data = ByteArray(info.size)
                buffer.position(info.offset)
                buffer.get(data)
                onSample(EncodedSample(Track.AUDIO, info.presentationTimeUs, true, data))
            }
            codec.releaseOutputBuffer(index, false)
        }
    }

    private fun captureRule(): AudioMixingRule = CAPTURED_USAGES.fold(AudioMixingRule.Builder()) { rule, usage ->
        rule.addRule(AudioAttributes.Builder().setUsage(usage).build(), AudioMixingRule.RULE_MATCH_ATTRIBUTE_USAGE)
    }.build()

    private companion object {
        const val TAG = "PcGames"
        const val TIMEOUT_US = 10_000L
        const val STOP_TIMEOUT_MS = 2_000L
        const val BYTES_PER_FRAME = 2 * ReplayPlan.AUDIO_CHANNELS
        const val CHUNK_BYTES = 1024 * BYTES_PER_FRAME

        // What playback capture takes by default; calls (voice communication) are never captured.
        val CAPTURED_USAGES = listOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME, AudioAttributes.USAGE_UNKNOWN)

        val PCM_FORMAT: AudioFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(ReplayPlan.AUDIO_SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()

        val AAC_FORMAT: MediaFormat = MediaFormat.createAudioFormat(
            MediaFormat.MIMETYPE_AUDIO_AAC, ReplayPlan.AUDIO_SAMPLE_RATE, ReplayPlan.AUDIO_CHANNELS,
        ).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, ReplayPlan.AUDIO_BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK_BYTES)
        }
    }
}
