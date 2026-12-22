package org.lineageos.pcgames.replay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import android.view.Display
import org.lineageos.pcgames.HubActivity
import org.lineageos.pcgames.R
import org.lineageos.pcgames.core.EncodedSample
import org.lineageos.pcgames.core.ReplayBuffer
import org.lineageos.pcgames.core.ReplayPlan
import org.lineageos.pcgames.core.VideoSize

/**
 * The instant replay: while it is on, the last minutes of the screen and of the PC's sound stay encoded in
 * memory (ReplayBuffer), and a save writes them to Movies/Replays without stopping anything. A foreground
 * service of type mediaProjection (allowed by CAPTURE_VIDEO_OUTPUT), with its notification for as long as it
 * records. Everything but the save runs on the service's thread.
 */
class ReplayService : Service() {
    private val thread = HandlerThread("replay").apply { start() }
    private val handler = Handler(thread.looper)
    private val saveThread = HandlerThread("replay-save").apply { start() }
    private val saveHandler = Handler(saveThread.looper)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val displays by lazy { getSystemService(DisplayManager::class.java) }
    private var session: Session? = null

    /** One recording: the buffer and the two encoders that fill it. */
    private class Session(val size: VideoSize, val buffer: ReplayBuffer, val video: ScreenEncoder, val audio: SystemAudioEncoder?)

    private val commands: Map<String, () -> Unit> = mapOf(
        ACTION_START to { handler.post(::restart) },
        ACTION_STOP to { handler.post(::stopRecording) },
        ACTION_SAVE to { handler.post(::save) },
    )

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}

        override fun onDisplayRemoved(displayId: Int) {}

        // A new resolution or a rotation: the encoder is made again for the new size.
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            val current = session ?: return
            if (sizeOfDisplay() != current.size) restart()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // The notification goes up at once: a foreground service has a few seconds to show it.
        if (intent?.action == ACTION_START) startForeground(NOTIFICATION_ID, recordingNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        commands[intent?.action ?: ACTION_START]?.invoke()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.post {
            endSession()
            thread.quitSafely()
        }
        saveThread.quitSafely()
        super.onDestroy()
    }

    private fun restart() {
        endSession()
        if (!ScreenEncoder.isAvailable()) return refuse(ReplayStatus.NO_ENCODER, R.string.replay_no_encoder)
        val size = sizeOfDisplay()
        val seconds = ReplayState.lengthSeconds(this)
        val buffer = ReplayBuffer(seconds * 1_000_000L, ReplayPlan.maxBufferBytes(seconds, ReplayPlan.videoBitrateFor(size)))
        val video = ScreenEncoder(displays, size, resources.displayMetrics.densityDpi, handler, buffer::add) { handler.post(::fail) }
        try {
            video.start()
        } catch (e: Exception) {
            Log.w(TAG, "replay: the video encoder did not start: ${e.message}")
            video.stop()
            return refuse(ReplayStatus.NO_ENCODER, R.string.replay_no_encoder)
        }
        val audio = SystemAudioEncoder(this, buffer::add) { Log.w(TAG, "replay: system audio stopped: $it") }
            .takeIf { runCatching { it.start() }.getOrDefault(false) }
        session = Session(size, buffer, video, audio)
        displays.registerDisplayListener(displayListener, handler)
        ReplayState.report(ReplayStatus.RECORDING)
        Log.i(TAG, "replay: recording ${size.width}x${size.height}, $seconds s, audio ${audio != null}")
    }

    private fun stopRecording() {
        endSession()
        ReplayState.report(ReplayStatus.OFF)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun fail() {
        endSession()
        refuse(ReplayStatus.FAILED, R.string.replay_failed)
    }

    // The replay does not run: it turns itself off and says why in a notification of its own.
    private fun refuse(status: ReplayStatus, message: Int) {
        ReplayState.turnOff(this)
        ReplayState.report(status)
        stopForeground(STOP_FOREGROUND_REMOVE)
        notify(NOTICE_ID, notice(getString(message), openHub()))
        stopSelf()
    }

    private fun endSession() {
        val ended = session ?: return
        session = null
        displays.unregisterDisplayListener(displayListener)
        ended.video.stop()
        ended.audio?.stop()
        ended.buffer.clear()
    }

    private fun save() {
        val current = session ?: return
        val videoFormat = current.video.outputFormat ?: return
        val snapshot = current.buffer.snapshot()
        if (snapshot.isEmpty) return
        val audioFormat = current.audio?.outputFormat
        saveHandler.post {
            val saved = runCatching { ReplaySaver.save(this, snapshot, videoFormat, audioFormat) }
                .onFailure { Log.w(TAG, "replay: save failed: ${it.message}") }
                .getOrNull()
            val text = saved?.let { getString(R.string.replay_saved) } ?: getString(R.string.replay_save_failed)
            notify(NOTICE_ID, notice(text, saved?.let(::openVideo) ?: openHub()))
        }
    }

    private fun sizeOfDisplay(): VideoSize {
        val point = Point()
        @Suppress("DEPRECATION")
        displays.getDisplay(Display.DEFAULT_DISPLAY).getRealSize(point)
        return VideoSize.cappedTo1080p(point.x, point.y)
    }

    private fun recordingNotification(): Notification {
        createChannels()
        return Notification.Builder(this, CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_replay)
            .setContentTitle(getString(R.string.replay_recording_title))
            .setContentText(getString(R.string.replay_recording_text, ReplayState.lengthSeconds(this)))
            .setContentIntent(openHub())
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.replay_save), command(ACTION_SAVE)).build())
            .addAction(Notification.Action.Builder(null, getString(R.string.replay_turn_off), command(ACTION_STOP)).build())
            .build()
    }

    private fun notice(text: String, open: PendingIntent): Notification {
        createChannels()
        return Notification.Builder(this, CHANNEL_NOTICES)
            .setSmallIcon(R.drawable.ic_replay)
            .setContentTitle(getString(R.string.replay_title))
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
    }

    private fun notify(id: Int, notification: Notification) = notifications.notify(id, notification)

    private fun createChannels() {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_RECORDING, getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW),
        )
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_NOTICES, getString(R.string.channel_notices), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    private fun command(action: String): PendingIntent = PendingIntent.getService(
        this, action.hashCode(), Intent(this, ReplayService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openHub(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, HubActivity::class.java).setAction(HubActivity.ACTION_REPLAY_SETTINGS), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openVideo(uri: Uri): PendingIntent = PendingIntent.getActivity(
        this, uri.hashCode(), Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val TAG = "PcGames"
        const val ACTION_START = "org.lineageos.pcgames.action.START_REPLAY"
        const val ACTION_STOP = "org.lineageos.pcgames.action.STOP_REPLAY"
        const val ACTION_SAVE = "org.lineageos.pcgames.action.SAVE_REPLAY"
        private const val CHANNEL_RECORDING = "replay"
        private const val CHANNEL_NOTICES = "replay_notices"
        private const val NOTIFICATION_ID = 1
        private const val NOTICE_ID = 2
    }
}
