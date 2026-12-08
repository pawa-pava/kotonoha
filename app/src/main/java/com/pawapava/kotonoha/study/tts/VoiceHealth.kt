package com.pawapava.kotonoha.study.tts

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class VoiceInfo(val id: String, val title: String, val lang: String)

/** A short rolling log of the voice pipeline in the cache folder, so a phone that falls back can be diagnosed. */
object VoiceLog {
    private val executor = Executors.newSingleThreadExecutor()
    private var file: File? = null
    private val lines = ArrayList<String>()
    private val stamp = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun init(context: Context) {
        file = File(context.cacheDir, "voice-log.txt")
    }

    fun write(line: String) {
        val time = synchronized(stamp) { stamp.format(Date()) }
        Log.d("KTVOICE", line)
        executor.execute {
            val f = file ?: return@execute
            if (lines.isEmpty() && f.exists()) lines.addAll(f.readLines().takeLast(300))
            lines.add("$time $line")
            if (lines.size > 400) lines.subList(0, lines.size - 300).clear()
            runCatching { f.writeText(lines.joinToString("\n")) }
        }
    }
}

/** What the dub is speaking with right now, for the status line in the voice panel. */
object VoiceHealth {
    sealed interface Source {
        data object Idle : Source
        data object Live : Source
        data object Fallback : Source
        data class Offline(val reason: String) : Source
    }

    private val main = Handler(Looper.getMainLooper())

    var source: Source by mutableStateOf(Source.Idle)
        private set
    var lastLatency: Double? by mutableStateOf(null)
        private set
    /** Name of the live voice that read the last phrase; a stand in shows up here when the chosen one is down. */
    var voice: String? by mutableStateOf(null)
        private set
    private var failures = 0

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    fun spoke(live: Boolean) = onMain {
        source = if (live) Source.Live else if (source is Source.Offline) source else Source.Fallback
    }

    fun synthesized(seconds: Double) = onMain {
        failures = 0
        lastLatency = seconds
        if (source is Source.Offline) source = Source.Fallback
    }

    fun failed(reason: String) = onMain {
        failures += 1
        if (failures >= 3) source = Source.Offline(reason)
    }

    fun usedVoice(title: String) = onMain { voice = title }

    fun reset() = onMain { source = Source.Idle }
}
