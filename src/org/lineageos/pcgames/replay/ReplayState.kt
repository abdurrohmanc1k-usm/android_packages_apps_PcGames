package org.lineageos.pcgames.replay

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.view.Display
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.lineageos.pcgames.core.ReplayEncoder
import org.lineageos.pcgames.core.ReplayPlan
import org.lineageos.pcgames.core.ReplayResolution
import org.lineageos.pcgames.core.VideoSize

/** What the replay is doing now, for the hub's replay page and its chip. */
enum class ReplayStatus { OFF, RECORDING, NO_ENCODER, NO_SOFTWARE_ENCODER, FAILED }

/**
 * The replay's settings (off by default, 1 minute, the display's size limited to 1080p, the processor's encoder
 * off) and its live status.
 * The service and the hub run in the same process, so the status is a plain StateFlow the service writes.
 * The settings are kept and apply each time the replay starts; changing one while it records starts it over.
 */
object ReplayState {
    private const val PREFS = "replay"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SECONDS = "seconds"
    private const val KEY_RESOLUTION = "resolution"
    private const val KEY_SOFTWARE_ENCODER = "software_encoder"
    private val statusState = MutableStateFlow(ReplayStatus.OFF)

    // The memory the running replay's buffer holds: it is free again once the replay starts over.
    @Volatile
    internal var bufferBytes: () -> Long = { 0L }

    // The encoder of the running recording, null while it does not record.
    @Volatile
    internal var recordingEncoder: ReplayEncoder? = null

    val status: StateFlow<ReplayStatus> get() = statusState

    internal fun report(status: ReplayStatus) {
        statusState.value = status
    }

    fun isEnabled(context: Context) = prefs(context).getBoolean(KEY_ENABLED, false)

    fun resolution(context: Context): ReplayResolution = ReplayResolution.named(prefs(context).getString(KEY_RESOLUTION, null))

    /** The display's size in pixels (the default display, which the replay mirrors). */
    fun displaySize(context: Context): Point = Point().also {
        @Suppress("DEPRECATION")
        context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(it)
    }

    /** True when the person lets the replay record with the processor on a GPU without a video encoder. */
    fun isSoftwareEncoderAllowed(context: Context) = prefs(context).getBoolean(KEY_SOFTWARE_ENCODER, false)

    /** The encoders the replay tries, in order: the GPU's, then the processor's when the person allows it. */
    fun videoCodecs(context: Context): List<VideoCodec> = listOfNotNull(
        ScreenEncoder.find(ReplayEncoder.HARDWARE),
        ScreenEncoder.find(ReplayEncoder.SOFTWARE)?.takeIf { isSoftwareEncoderAllowed(context) },
    )

    /** How the replay records on this PC: the first encoder it tries, or the GPU's when there is none. */
    fun encoder(context: Context): ReplayEncoder = videoCodecs(context).firstOrNull()?.encoder ?: ReplayEncoder.HARDWARE

    /** The size the replay records at: the chosen resolution on this display, within what the encoder takes. */
    fun videoSize(context: Context): VideoSize = videoSizeFor(context, encoder(context))

    fun videoSizeFor(context: Context, encoder: ReplayEncoder): VideoSize =
        displaySize(context).let { encoder.fit(resolution(context).sizeFor(it.x, it.y)) }

    /** The longest replay the memory free now allows at the chosen resolution. */
    fun maxSeconds(context: Context): Int {
        val encoder = encoder(context)
        return ReplayPlan.maxSecondsFor(encoder.bitrateFor(videoSizeFor(context, encoder)), availableMemory(context) + bufferBytes())
    }

    /** The length kept: the chosen one, limited to what the memory allows at the chosen resolution. */
    fun lengthSeconds(context: Context) =
        ReplayPlan.lengthFor(prefs(context).getInt(KEY_SECONDS, ReplayPlan.DEFAULT_SECONDS), maxSeconds(context))

    /** Turns the replay on or off and starts or stops its service. */
    fun setEnabled(context: Context, isEnabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, isEnabled).apply()
        send(context, if (isEnabled) ReplayService.ACTION_START else ReplayService.ACTION_STOP)
    }

    /** The service could not record: the setting goes back to off, without a command to the service. */
    internal fun turnOff(context: Context) {
        prefs(context).edit().putBoolean(KEY_ENABLED, false).apply()
    }

    /**
     * A new length, kept as the length used: one over what the memory allows becomes the most it allows.
     * Returns the length used. A running replay starts over with it (the buffer's size depends on it).
     */
    fun setLengthSeconds(context: Context, seconds: Int): Int {
        val used = ReplayPlan.lengthFor(seconds, maxSeconds(context))
        prefs(context).edit().putInt(KEY_SECONDS, used).apply()
        restartIfRecording(context)
        return used
    }

    /** A new resolution; a running replay starts over at it. The length is limited again for it. */
    fun setResolution(context: Context, resolution: ReplayResolution) {
        prefs(context).edit().putString(KEY_RESOLUTION, resolution.name).commit()
        prefs(context).edit().putInt(KEY_SECONDS, lengthSeconds(context)).apply()
        restartIfRecording(context)
    }

    /**
     * Lets the replay use the processor's encoder or not. Only a recording on the processor starts over (turning
     * it off then stops it, as there is no other encoder); returns true when it does. A refusal shown on the page
     * goes away, so the person can turn the replay on again.
     */
    fun setSoftwareEncoderAllowed(context: Context, isAllowed: Boolean): Boolean {
        prefs(context).edit().putBoolean(KEY_SOFTWARE_ENCODER, isAllowed).commit()
        if (!isRecording()) report(ReplayStatus.OFF)
        if (recordingEncoder != ReplayEncoder.SOFTWARE) return false
        restartIfRecording(context)
        return true
    }

    /** True when a change of the settings now starts the recording over. */
    fun isRecording() = status.value == ReplayStatus.RECORDING

    fun save(context: Context) {
        if (isRecording()) send(context, ReplayService.ACTION_SAVE)
    }

    /** Starts the service again after a restart of the PC, when the person left the replay on. */
    fun restore(context: Context) {
        if (isEnabled(context)) send(context, ReplayService.ACTION_START)
    }

    private fun restartIfRecording(context: Context) {
        if (isEnabled(context) && isRecording()) send(context, ReplayService.ACTION_START)
    }

    private fun send(context: Context, action: String) {
        val intent = Intent(context, ReplayService::class.java).setAction(action)
        if (action == ReplayService.ACTION_START) return context.startForegroundService(intent).let {}
        // Stop and save only reach a running service, which is in the foreground: a stopped one has nothing to do.
        if (isRecording()) runCatching { context.startService(intent) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun availableMemory(context: Context): Long =
        ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.availMem
}
