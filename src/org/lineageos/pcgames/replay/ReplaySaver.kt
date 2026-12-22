package org.lineageos.pcgames.replay

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import org.lineageos.pcgames.core.EncodedSample
import org.lineageos.pcgames.core.ReplayNames
import org.lineageos.pcgames.core.ReplaySnapshot
import org.lineageos.pcgames.core.Track
import java.nio.ByteBuffer
import java.time.LocalDateTime

/**
 * Writes a snapshot of the buffer to an MP4 in Movies/Replays, as encoded: the muxer only copies the frames,
 * so a save takes well under a second and the game never notices. The file is pending (hidden from galleries)
 * until it is complete.
 */
object ReplaySaver {
    private val RELATIVE_PATH = Environment.DIRECTORY_MOVIES + "/Replays"

    fun save(context: Context, snapshot: ReplaySnapshot, videoFormat: MediaFormat, audioFormat: MediaFormat?): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, ReplayNames.fileNameAt(LocalDateTime.now()))
            put(MediaStore.Video.Media.MIME_TYPE, MP4)
            put(MediaStore.Video.Media.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("no MediaStore entry")
        try {
            resolver.openFileDescriptor(uri, "rw")!!.use { file ->
                val muxer = MediaMuxer(file.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try {
                    write(muxer, snapshot, videoFormat, audioFormat)
                } finally {
                    muxer.release()
                }
            }
        } catch (e: RuntimeException) {
            resolver.delete(uri, null, null)
            throw e
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        return uri
    }

    private fun write(muxer: MediaMuxer, snapshot: ReplaySnapshot, videoFormat: MediaFormat, audioFormat: MediaFormat?) {
        val tracks = mutableMapOf(Track.VIDEO to muxer.addTrack(videoFormat))
        audioFormat?.takeIf { snapshot.audio.isNotEmpty() }?.let { tracks[Track.AUDIO] = muxer.addTrack(it) }
        muxer.start()
        val info = MediaCodec.BufferInfo()
        interleaved(snapshot).filter { it.track in tracks }.forEach { sample ->
            info.set(0, sample.data.size, sample.ptsUs - snapshot.startUs, if (sample.isKeyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            muxer.writeSampleData(tracks.getValue(sample.track), ByteBuffer.wrap(sample.data), info)
        }
        muxer.stop()
    }

    // Both tracks in time order, as an MP4's chunks are best laid out.
    private fun interleaved(snapshot: ReplaySnapshot): Sequence<EncodedSample> =
        (snapshot.video + snapshot.audio).sortedBy { it.ptsUs }.asSequence()

    private const val MP4 = "video/mp4"
}
