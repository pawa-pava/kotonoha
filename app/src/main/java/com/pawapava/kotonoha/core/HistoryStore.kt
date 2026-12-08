package com.pawapava.kotonoha.core

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import com.pawapava.kotonoha.core.youtube.VideoItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class HistoryEntry(
    val id: String,
    val title: String,
    val channel: String,
    val channelUrl: String? = null,
    val thumbnail: String? = null,
    val duration: Long = 0,
    val watchedAt: Long = System.currentTimeMillis(),
    /** Where the video was left, to continue from there. */
    val position: Double = 0.0,
) {
    fun toVideo() = VideoItem(id, "https://www.youtube.com/watch?v=$id", title, channel, channelUrl, thumbnail, null, duration, -1, null, false, false)
}

/** Videos watched on this phone, newest first, with where each one was left. */
object HistoryStore {
    private lateinit var file: File
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    val entries = mutableStateListOf<HistoryEntry>()

    fun init(context: Context) {
        file = File(context.filesDir, "history.json")
        if (file.exists()) runCatching { json.decodeFromString<List<HistoryEntry>>(file.readText()) }.getOrNull()?.let { entries.addAll(it) }
    }

    fun position(id: String): Double = entries.firstOrNull { it.id == id }?.position ?: 0.0

    fun add(entry: HistoryEntry) {
        val old = entries.firstOrNull { it.id == entry.id }
        entries.removeAll { it.id == entry.id }
        entries.add(0, entry.copy(position = old?.position ?: entry.position))
        while (entries.size > 300) entries.removeAt(entries.size - 1)
        save()
    }

    fun updatePosition(id: String, position: Double, duration: Double) {
        val i = entries.indexOfFirst { it.id == id }
        if (i < 0) return
        // Watched almost to the end counts as finished and starts over next time.
        val keep = if (duration > 0 && position > duration - 15) 0.0 else position
        entries[i] = entries[i].copy(position = keep)
        save()
    }

    fun clear() {
        entries.clear()
        save()
    }

    private fun save() {
        val snapshot = entries.toList()
        runCatching { file.writeText(json.encodeToString(snapshot)) }
    }
}
