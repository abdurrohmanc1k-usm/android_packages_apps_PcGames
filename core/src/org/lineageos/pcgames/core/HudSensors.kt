package org.lineageos.pcgames.core

import org.lineageos.pctaskmanager.core.CpuTimes
import org.lineageos.pctaskmanager.core.CpuUsage
import org.lineageos.pctaskmanager.core.GpuReader
import org.lineageos.pctaskmanager.core.ProcSource

/**
 * The processor's temperature: the package sensor of the CPU's hwmon driver, by driver name (a table of real drivers,
 * with the label each one gives its package sensor), else the x86_pkg_temp thermal zone. The file found is kept: the
 * hwmon numbers do not change while the PC runs.
 */
class CpuTemperatureReader(private val source: ProcSource) {
    private val packageLabels = mapOf(
        "coretemp" to listOf("Package id 0"),
        "k10temp" to listOf("Tdie", "Tctl"),
        "zenpower" to listOf("Tdie", "Tctl"),
    )
    private var input: String? = null

    fun read(): Double? {
        val path = input ?: findInput()?.also { input = it } ?: return null
        return source.read(path)?.trim()?.toDoubleOrNull()?.div(MILLIDEGREES)
    }

    private fun findInput(): String? = findHwmonInput() ?: findThermalZone()

    private fun findHwmonInput(): String? = (0 until MAX_HWMONS).firstNotNullOfOrNull { index ->
        val dir = "/sys/class/hwmon/hwmon$index"
        packageLabels[source.read("$dir/name")?.trim()]?.let { labels -> inputFor(dir, labels) }
    }

    // coretemp numbers its inputs by core, with the package first on most PCs but not all: the label decides.
    private fun inputFor(dir: String, labels: List<String>): String {
        val byLabel = (1..MAX_INPUTS).mapNotNull { n -> source.read("$dir/temp${n}_label")?.trim()?.let { it to "$dir/temp${n}_input" } }.toMap()
        return labels.firstNotNullOfOrNull { byLabel[it] } ?: "$dir/temp1_input"
    }

    private fun findThermalZone(): String? = (0 until MAX_ZONES).firstNotNullOfOrNull { index ->
        "/sys/class/thermal/thermal_zone$index".takeIf { source.read("$it/type")?.trim() == PACKAGE_ZONE }?.let { "$it/temp" }
    }

    private companion object {
        const val MAX_HWMONS = 32
        const val MAX_INPUTS = 16
        const val MAX_ZONES = 32
        const val MILLIDEGREES = 1000.0
        const val PACKAGE_ZONE = "x86_pkg_temp"
    }
}

/** How a GPU's hwmon folder tells its power: watts now, or an energy counter read twice. */
private fun interface PowerStrategy {
    fun read(source: ProcSource, file: String, nowMillis: Long): Double?
}

/** amdgpu and nouveau report the power itself, in microwatts. */
private object DirectPower : PowerStrategy {
    override fun read(source: ProcSource, file: String, nowMillis: Long): Double? =
        source.read(file)?.trim()?.toDoubleOrNull()?.div(MICRO)?.takeIf { it > 0.0 }
}

/** i915 and xe on a discrete card count the energy used, in microjoules: the power is its growth over the time between readings. */
private class EnergyPower : PowerStrategy {
    private var before: Pair<Double, Long>? = null

    override fun read(source: ProcSource, file: String, nowMillis: Long): Double? {
        val energy = source.read(file)?.trim()?.toDoubleOrNull() ?: return null
        val old = before
        before = energy to nowMillis
        old ?: return null
        val seconds = (nowMillis - old.second) / MILLIS_PER_SECOND
        if (seconds <= 0.0 || energy < old.first) return null
        return (energy - old.first) / MICRO / seconds
    }
}

private const val MICRO = 1_000_000.0
private const val MILLIS_PER_SECOND = 1000.0

/** The graphics card's power draw, from the first card whose hwmon folder has one of the files of [strategies]. */
class GpuPowerReader(private val source: ProcSource) {
    private val strategies = listOf(
        "power1_average" to DirectPower,
        "power1_input" to DirectPower,
        "energy1_input" to EnergyPower(),
    )
    private var found: Pair<String, PowerStrategy>? = null
    private var isSearched = false

    fun read(nowMillis: Long): Double? {
        val (file, strategy) = found ?: findOnce() ?: return null
        return strategy.read(source, file, nowMillis)
    }

    // Looked for once: a PC without such a file does not search sysfs every second.
    private fun findOnce(): Pair<String, PowerStrategy>? {
        if (isSearched) return null
        isSearched = true
        found = findFile()
        return found
    }

    private fun findFile(): Pair<String, PowerStrategy>? = (0 until MAX_CARDS).firstNotNullOfOrNull { card ->
        (0 until MAX_HWMONS).firstNotNullOfOrNull { hwmon ->
            val dir = "/sys/class/drm/card$card/device/hwmon/hwmon$hwmon"
            strategies.firstOrNull { (file, _) -> source.read("$dir/$file") != null }?.let { (file, strategy) -> "$dir/$file" to strategy }
        }
    }

    private companion object {
        const val MAX_CARDS = 4
        const val MAX_HWMONS = 32
    }
}

/**
 * The machine's side of an overlay reading: processor load and temperature, graphics load, temperature and power.
 * The frame rate, the memory and the battery come from Android services and are added by the app. Keep one sampler
 * for the whole time the overlay shows: the loads and the energy counter need the earlier reading.
 */
class HudSampler(private val source: ProcSource) {
    private val gpu = GpuReader(source)
    private val cpuTemperature = CpuTemperatureReader(source)
    private val gpuPower = GpuPowerReader(source)
    private var cpuBefore: CpuTimes? = null

    fun read(nowMillis: Long): HudReading {
        val cpuNow = source.read(PROC_STAT)?.let(CpuTimes::parse)
        val cpuPercent = cpuBefore?.let { old -> cpuNow?.let { CpuUsage.between(old, it).totalPercent } }
        cpuBefore = cpuNow
        val card = gpu.read(nowMillis)
        return HudReading(
            cpuPercent = cpuPercent,
            cpuCelsius = cpuTemperature.read(),
            gpuPercent = card?.busyPercent,
            gpuCelsius = card?.temperatureCelsius,
            gpuWatts = gpuPower.read(nowMillis),
        )
    }

    private companion object {
        const val PROC_STAT = "/proc/stat"
    }
}
