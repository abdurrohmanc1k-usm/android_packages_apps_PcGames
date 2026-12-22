package org.lineageos.pcgames.core

enum class Track { VIDEO, AUDIO }

/** One encoded access unit as the encoder gave it: a video frame or a block of audio. */
class EncodedSample(val track: Track, val ptsUs: Long, val isKeyFrame: Boolean, val data: ByteArray)

/** What a save writes: video from a key frame on, and the audio of the same time. */
class ReplaySnapshot(val video: List<EncodedSample>, val audio: List<EncodedSample>) {
    val startUs: Long get() = video.firstOrNull()?.ptsUs ?: 0L
    val isEmpty: Boolean get() = video.isEmpty()
}

/**
 * The last [windowUs] of encoded video and audio, in memory. The video is cut at key frames only, so what is
 * kept always starts with one and can be written to a file without encoding again: after a cut, the oldest
 * frame is the newest key frame that is still at least [windowUs] old, so the buffer holds a little more than
 * the window, never less. [maxBytes] cuts whole key frame intervals sooner when the encoder goes over its
 * bitrate. The encoders' threads add, the save thread takes a snapshot.
 */
class ReplayBuffer(private val windowUs: Long, private val maxBytes: Long) {
    private val video = ArrayDeque<EncodedSample>()
    private val audio = ArrayDeque<EncodedSample>()
    private var bytes = 0L

    @Synchronized
    fun add(sample: EncodedSample) {
        // Until the first key frame, frames could not be decoded from a file.
        if (sample.track == Track.VIDEO && video.isEmpty() && !sample.isKeyFrame) return
        QUEUES.getValue(sample.track)(this).addLast(sample)
        bytes += sample.data.size
        trim()
    }

    @Synchronized
    fun snapshot(): ReplaySnapshot {
        val start = video.firstOrNull()?.ptsUs ?: return ReplaySnapshot(emptyList(), emptyList())
        return ReplaySnapshot(video.toList(), audio.filter { it.ptsUs >= start })
    }

    @Synchronized
    fun clear() {
        video.clear()
        audio.clear()
        bytes = 0
    }

    val sizeBytes: Long @Synchronized get() = bytes

    private fun trim() {
        val newest = video.lastOrNull()?.ptsUs ?: return
        while (isOlderThanWindow(nextKeyFrameIndex(), newest) || (bytes > maxBytes && nextKeyFrameIndex() > 0)) {
            repeat(nextKeyFrameIndex()) { drop(video) }
        }
        val start = video.first().ptsUs
        while (audio.isNotEmpty() && audio.first().ptsUs < start) drop(audio)
    }

    private fun isOlderThanWindow(index: Int, newest: Long) = index > 0 && video[index].ptsUs <= newest - windowUs

    // The second key frame of the buffer (the first is always at index 0), or -1.
    private fun nextKeyFrameIndex(): Int {
        for (i in 1 until video.size) if (video[i].isKeyFrame) return i
        return -1
    }

    private fun drop(queue: ArrayDeque<EncodedSample>) {
        bytes -= queue.removeFirst().data.size
    }

    private companion object {
        val QUEUES: Map<Track, (ReplayBuffer) -> ArrayDeque<EncodedSample>> = mapOf(
            Track.VIDEO to { it.video },
            Track.AUDIO to { it.audio },
        )
    }
}
