package com.github.IAP2Loc

import android.util.Log
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque

internal object DebugLog {
    private const val MAX_LINES = 500
    private val lines = ArrayDeque<String>()
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())

    @Synchronized
    fun add(message: String, echoToSystemLog: Boolean = true) {
        val line = "${timeFormat.format(Instant.now())}  $message"
        lines.addLast(line)
        while (lines.size > MAX_LINES) lines.removeFirst()
        if (echoToSystemLog) Log.i("IAP2Loc", message)
    }

    @Synchronized
    fun snapshot(): List<String> = lines.toList()

    @Synchronized
    fun clear() = lines.clear()
}
