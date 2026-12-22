package org.lineageos.pcgames.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The names of saved replays: "Replay 2026-12-22 14.03.21.mp4", which sort by time in any file manager. */
object ReplayNames {
    private val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")

    fun fileNameAt(time: LocalDateTime): String = "Replay ${FORMAT.format(time)}.mp4"
}
