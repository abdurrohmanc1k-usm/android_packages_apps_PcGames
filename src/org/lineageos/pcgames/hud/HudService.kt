package org.lineageos.pcgames.hud

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.TaskStackListener
import android.app.WindowConfiguration
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.window.TaskFpsCallback
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.lineageos.pcgames.GameSources
import org.lineageos.pcgames.HubActivity
import org.lineageos.pcgames.R
import org.lineageos.pcgames.core.BatteryPower
import org.lineageos.pcgames.core.HudBounds
import org.lineageos.pcgames.core.HudFps
import org.lineageos.pcgames.core.HudMetric
import org.lineageos.pcgames.core.HudReading
import org.lineageos.pcgames.core.HudSampler
import org.lineageos.pcgames.core.HudScope
import org.lineageos.pcgames.core.HudText
import org.lineageos.pctaskmanager.core.ProcSource

/**
 * The performance overlay: while it is on, the frame rate, processor and graphics load and temperature, power and
 * memory over the app in front, when it is a game (or any app, by the person's choice). A foreground service with its
 * notification. The frame rate is the one SurfaceFlinger counts for the game's task (WindowManager's task FPS
 * callback, ACCESS_FPS_COUNTER); the rest is read once a second on the service's thread.
 */
class HudService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("hud").apply { start() }
    private val worker = Handler(thread.looper)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val overlay by lazy { HudOverlay(this) }
    private val sampler = HudSampler(SysfsSource)
    private val games by lazy { GameSources(this) }
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val activities by lazy { getSystemService(ActivityManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val gameAnswers = HashMap<String, Pair<Boolean, Long>>()
    private var isRunning = false
    private var fpsTaskId = NO_TASK

    @Volatile private var settings: HudSettings? = null
    @Volatile private var isLocked = false
    @Volatile private var lastFps: Float? = null
    @Volatile private var lastFpsMillis = 0L

    /** The task the overlay is drawn over: its display and its window's bounds. */
    private data class Target(val taskId: Int, val displayId: Int, val bounds: HudBounds)

    // Home, recents, the assistant and the screen saver are never games.
    private val skippedActivityTypes = setOf(
        WindowConfiguration.ACTIVITY_TYPE_HOME,
        WindowConfiguration.ACTIVITY_TYPE_RECENTS,
        WindowConfiguration.ACTIVITY_TYPE_ASSISTANT,
        WindowConfiguration.ACTIVITY_TYPE_DREAM,
    )

    private val metricLabels = mapOf(
        HudMetric.FPS to R.string.hud_label_fps,
        HudMetric.CPU to R.string.hud_label_cpu,
        HudMetric.GPU to R.string.hud_label_gpu,
        HudMetric.RAM to R.string.hud_label_ram,
        HudMetric.POWER to R.string.hud_label_power,
    )

    private val commands: Map<String, () -> Unit> = mapOf(
        ACTION_START to ::start,
        ACTION_STOP to ::stop,
    )

    private val taskListener = object : TaskStackListener() {
        override fun onTaskStackChanged() = checkFront()

        override fun onTaskFocusChanged(taskId: Int, focused: Boolean) = checkFront()

        override fun onTaskDisplayChanged(taskId: Int, newDisplayId: Int) = checkFront()
    }

    private val fpsCallback = object : TaskFpsCallback() {
        override fun onFpsReported(fps: Float) {
            lastFps = fps
            lastFpsMillis = SystemClock.uptimeMillis()
        }
    }

    // Never over the lock screen: the overlay is a system window and would sit above it.
    private val lockListener = KeyguardManager.KeyguardLockedStateListener { locked ->
        isLocked = locked
        checkFront()
    }

    private val readFront = Runnable { showOver(findFront()) }

    // Once a second: the app in front (a windowed game may have moved) and a new reading.
    private val tick = object : Runnable {
        override fun run() {
            val front = findFront()
            showOver(front)
            front?.let { sample() }
            worker.postDelayed(this, SAMPLE_MILLIS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_STOP) startForeground(NOTIFICATION_ID, runningNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        commands[intent?.action ?: ACTION_START]?.invoke()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopWatching()
        scope.cancel()
        worker.removeCallbacksAndMessages(null)
        thread.quitSafely()
        overlay.hide()
        super.onDestroy()
    }

    private fun start() {
        if (isRunning) return
        isRunning = true
        isLocked = keyguard.isKeyguardLocked
        runCatching { ActivityTaskManager.getService().registerTaskStackListener(taskListener) }
            .onFailure { Log.w(TAG, "hud: no task listener: ${it.message}") }
        runCatching { keyguard.addKeyguardLockedStateListener(mainExecutor, lockListener) }
            .onFailure { Log.w(TAG, "hud: no lock listener: ${it.message}") }
        scope.launch {
            HudState.settings(this@HudService).collect {
                settings = it
                checkFront()
            }
        }
        worker.post(tick)
    }

    private fun stop() {
        HudState.turnOff(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopWatching() {
        if (!isRunning) return
        isRunning = false
        runCatching { ActivityTaskManager.getService().unregisterTaskStackListener(taskListener) }
        runCatching { keyguard.removeKeyguardLockedStateListener(lockListener) }
        main.post { watchFps(NO_TASK) }
    }

    private fun checkFront() {
        worker.removeCallbacks(readFront)
        worker.post(readFront)
    }

    /** The focused task when the overlay belongs over it, on the service's thread; null hides the overlay. */
    private fun findFront(): Target? {
        val current = settings ?: return null
        if (isLocked) return null
        val info = runCatching { ActivityTaskManager.getService().focusedRootTaskInfo }.getOrNull() ?: return null
        val app = info.topActivity?.packageName ?: return null
        if (app == packageName || info.topActivityType in skippedActivityTypes) return null
        if (current.scope == HudScope.GAMES && !isGame(app)) return null
        val bounds = info.bounds
        return Target(info.taskId, info.displayId, HudBounds(bounds.left, bounds.top, bounds.right, bounds.bottom))
    }

    // Asked again after a while: a key mapper profile made while the overlay runs makes the app a game.
    private fun isGame(app: String): Boolean {
        val now = SystemClock.uptimeMillis()
        gameAnswers[app]?.takeIf { now - it.second < GAME_ANSWER_MILLIS }?.let { return it.first }
        return games.isAndroidGame(app).also { gameAnswers[app] = it to now }
    }

    private fun showOver(target: Target?) = main.post {
        val current = settings
        if (target == null || current == null || !isRunning) {
            overlay.hide()
            watchFps(NO_TASK)
            return@post
        }
        watchFps(target.taskId)
        overlay.show(target.displayId, target.bounds, current.position, current.size)
    }

    /** Follows the frame rate of [taskId], and stops following the earlier task. Main thread. */
    private fun watchFps(taskId: Int) {
        if (taskId == fpsTaskId) return
        if (fpsTaskId != NO_TASK) runCatching { windows.unregisterTaskFpsCallback(fpsCallback) }
        fpsTaskId = NO_TASK
        lastFps = null
        if (taskId == NO_TASK) return
        runCatching { windows.registerTaskFpsCallback(taskId, mainExecutor, fpsCallback) }
            .onSuccess { fpsTaskId = taskId }
            .onFailure { Log.w(TAG, "hud: no frame rate for task $taskId: ${it.message}") }
    }

    private fun sample() {
        val current = settings ?: return
        val now = SystemClock.uptimeMillis()
        val reading = withAndroidNumbers(sampler.read(now), now)
        val lines = HudText.linesOf(reading, current.detail).map { (metric, text) -> getString(metricLabels.getValue(metric)) to text }
        main.post { overlay.setLines(lines, current.detail.isOneRow) }
    }

    // The frame rate, the memory and the battery's draw come from Android services, not from files.
    private fun withAndroidNumbers(reading: HudReading, now: Long): HudReading {
        val memory = ActivityManager.MemoryInfo().also(activities::getMemoryInfo)
        val battery = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val isDischarging = battery?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false) == true &&
            battery.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_DISCHARGING
        val current = getSystemService(BatteryManager::class.java).getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        return reading.copy(
            fps = HudFps.shown(lastFps, lastFpsMillis, now),
            ramUsedMb = (memory.totalMem - memory.availMem) / BYTES_PER_MB,
            ramTotalMb = memory.totalMem / BYTES_PER_MB,
            batteryWatts = BatteryPower.watts(current, battery?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0), isDischarging),
        )
    }

    private fun runningNotification(): Notification {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_HUD, getString(R.string.channel_hud), NotificationManager.IMPORTANCE_LOW),
        )
        return Notification.Builder(this, CHANNEL_HUD)
            .setSmallIcon(R.drawable.ic_hud)
            .setContentTitle(getString(R.string.hud_running_title))
            .setContentText(getString(R.string.hud_running_text))
            .setContentIntent(openSettings())
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.hud_turn_off), stopCommand()).build())
            .build()
    }

    private fun stopCommand(): PendingIntent = PendingIntent.getService(
        this, ACTION_STOP.hashCode(), Intent(this, HudService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openSettings(): PendingIntent = PendingIntent.getActivity(
        this, 1, Intent(this, HubActivity::class.java).setAction(HubActivity.ACTION_HUD_SETTINGS), PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val TAG = "PcGames"
        const val ACTION_START = "org.lineageos.pcgames.action.START_HUD"
        const val ACTION_STOP = "org.lineageos.pcgames.action.STOP_HUD"
        private const val CHANNEL_HUD = "hud"
        private const val NOTIFICATION_ID = 3
        private const val NO_TASK = -1
        private const val SAMPLE_MILLIS = 1_000L
        private const val GAME_ANSWER_MILLIS = 30_000L
        private const val BYTES_PER_MB = 1024L * 1024L
    }
}

/** The kernel's files, read as text: where the machine's numbers come from (PcTaskManager's readers take a ProcSource). */
internal object SysfsSource : ProcSource {
    override fun read(path: String): String? = try {
        File(path).readText()
    } catch (_: IOException) {
        null
    }

    override fun listPids(): List<Int> = emptyList()
}
