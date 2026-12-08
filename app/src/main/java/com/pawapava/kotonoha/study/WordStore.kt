package com.pawapava.kotonoha.study

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class SavedWord(
    val id: String = UUID.randomUUID().toString(),
    val word: String,
    val reading: String,
    val meaning: String,
    val context: String? = null,
    val contextTranslation: String? = null,
    val videoID: String? = null,
    val time: Double? = null,
    val added: Long = System.currentTimeMillis(),
    val due: Long = System.currentTimeMillis(),
    val streak: Int = 0,
    val isPhrase: Boolean = false,
    /** Study language; null in words saved before Korean was added, which are all Japanese. */
    val lang: String? = null,
)

/** The personal vocabulary list with a light spaced repetition schedule, kept as JSON in the app's files. */
object WordStore {
    private lateinit var file: File
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val words = mutableStateListOf<SavedWord>()

    fun init(context: Context) {
        file = File(context.filesDir, "words.json")
        if (file.exists()) {
            runCatching { json.decodeFromString<List<SavedWord>>(file.readText()) }.getOrNull()?.let { words.addAll(it) }
        }
    }

    val dueCount: Int get() = words.count { it.due <= System.currentTimeMillis() }

    fun contains(word: String) = words.any { it.word == word }

    fun toggle(w: SavedWord) {
        val i = words.indexOfFirst { it.word == w.word }
        if (i >= 0) words.removeAt(i) else words.add(0, w)
        save()
    }

    fun remove(ids: Set<String>) {
        words.removeAll { it.id in ids }
        save()
    }

    fun review(id: String, knew: Boolean) {
        val i = words.indexOfFirst { it.id == id }
        if (i < 0) return
        val w = words[i]
        val now = System.currentTimeMillis()
        words[i] = if (knew) {
            val streak = w.streak + 1
            val days = listOf(1.0, 3.0, 7.0, 16.0, 35.0, 80.0, 180.0)[minOf(streak - 1, 6)]
            w.copy(streak = streak, due = now + (days * 86_400_000).toLong())
        } else {
            w.copy(streak = 0, due = now + 600_000)
        }
        save()
    }

    private fun save() {
        val snapshot = words.toList()
        runCatching {
            val tmp = File(file.parentFile, "words.json.tmp")
            tmp.writeText(json.encodeToString(snapshot))
            tmp.renameTo(file)
        }
    }
}
