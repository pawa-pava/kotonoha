package com.pawapava.kotonoha.study.lang

import com.pawapava.kotonoha.core.Prefs
import com.pawapava.kotonoha.study.StudyPrefs
import com.pawapava.kotonoha.study.lang.en.EnglishLanguage
import com.pawapava.kotonoha.study.lang.ja.JapaneseLanguage
import com.pawapava.kotonoha.study.lang.ko.KoreanLanguage
import com.pawapava.kotonoha.study.tts.VoiceInfo

/**
 * A language the study layer teaches. Everything that depends on the language sits behind this interface:
 * adding one is a new implementation in its own package, its dictionary file and a line in [StudyLanguages.all].
 */
interface StudyLanguage {
    /** ISO 639-1 code: caption track and YouTube interface language, translation source. */
    val id: String
    /** Name in the picker, «Японский». */
    val title: String
    /** Genitive for labels like «Темп японского». */
    val genitive: String
    val flag: String
    /** YouTube region for content in this language. */
    val region: String
    /** Locale of the on device voice. */
    val speechLocale: String
    val voices: List<VoiceInfo>
    val defaultVoice: String
    /** The small reading above words (furigana, hanja): settings title and panel chip. */
    val rubyTitle: String
    val rubyChip: String
    /** Latin transcription under words. */
    val romanTitle: String
    /** Character cards block on the word page. */
    val charactersTitle: String
    val sample: String
    val sampleTranslation: String

    /** True when no other study language shares the script, so the text alone tells the language. */
    val distinctScript: Boolean get() = true

    /** True when the text is written in this language's script. */
    fun detects(text: String): Boolean
    fun analyze(text: String): AnalyzedLine
    /** Analysis already in the cache, without doing any work; lets the UI draw a line it has seen at once. */
    fun cachedAnalysis(text: String): AnalyzedLine?
    /** Dictionary entries for a word as it appears in text, best first. */
    fun lookup(text: String, limit: Int): List<LookupResult>
    /** Whether a word gets a small meaning under it; particles and endings do not. */
    fun wantsGloss(word: String): Boolean
    /** Small line above the headword on the word page, when the script needs one. */
    fun readingAbove(headword: String, entry: DictEntry?, hint: String?): String?
    /** Latin transcription of the headword for the word page. */
    fun roman(headword: String, entry: DictEntry?, hint: String?): String
    /** Character cards for the word page. */
    fun characters(headword: String, entry: DictEntry?): List<KanjiInfo>
    /** Second line of a dictionary entry card. */
    fun entrySubtitle(entry: DictEntry): String?

    /** Settings key of the chosen neural voice for words in this language. */
    val voiceKey: String get() = if (id == "ja") StudyPrefs.jaVoiceName else "voice.$id"
    val selectedVoice: String get() = Prefs.string(voiceKey) ?: defaultVoice
}

object StudyLanguages {
    val all: List<StudyLanguage> by lazy { listOf(JapaneseLanguage, KoreanLanguage, EnglishLanguage) }

    fun language(id: String?): StudyLanguage = all.firstOrNull { it.id == id } ?: all[0]

    /** The language picked in settings. */
    val selected: StudyLanguage get() = language(Prefs.string(StudyPrefs.studyLanguage))

    /** The language a text is written in, the selected one first when several scripts match. */
    fun detect(text: String): StudyLanguage? {
        val chosen = selected
        if (chosen.detects(text)) return chosen
        return all.firstOrNull { it.distinctScript && it.detects(text) }
    }
}
