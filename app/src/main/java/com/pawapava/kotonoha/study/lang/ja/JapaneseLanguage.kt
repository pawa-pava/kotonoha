package com.pawapava.kotonoha.study.lang.ja

import com.pawapava.kotonoha.study.lang.AnalyzedLine
import com.pawapava.kotonoha.study.lang.DictEntry
import com.pawapava.kotonoha.study.lang.KanjiInfo
import com.pawapava.kotonoha.study.lang.LookupResult
import com.pawapava.kotonoha.study.lang.StudyLanguage
import com.pawapava.kotonoha.study.tts.VoiceInfo

object JapaneseLanguage : StudyLanguage {
    override val id = "ja"
    override val title = "Японский"
    override val genitive = "японского"
    override val flag = "🇯🇵"
    override val region = "JP"
    override val speechLocale = "ja-JP"
    override val voices = listOf(
        VoiceInfo("ja-JP-NanamiNeural", "Нанами", "ja-JP"),
        VoiceInfo("ja-JP-KeitaNeural", "Кейта", "ja-JP"),
    )
    override val defaultVoice = "ja-JP-NanamiNeural"
    override val rubyTitle = "Фуригана над кандзи"
    override val rubyChip = "ふ"
    override val romanTitle = "Ромадзи под словами"
    override val charactersTitle = "Кандзи"
    override val sample = "日本語を勉強しています"
    override val sampleTranslation = "Я изучаю японский"

    private val noGloss = setOf(
        "は", "が", "を", "に", "で", "へ", "と", "も", "の", "や", "か", "よ", "ね", "な", "わ", "ぞ", "さ",
        "います", "ます", "です", "でした", "ました", "だ", "だった", "ください", "ない", "いる", "ある", "あります",
        "する", "します", "した", "して", "いた", "って", "ので", "から", "けど", "まで", "より", "こと", "もの",
        "よう", "そう", "ん", "んです", "でしょう", "じゃない", "ている", "てる", "ちゃう", "けれど", "しか", "だけ",
    )

    override fun detects(text: String) = Kana.hasJapanese(text)
    override fun analyze(text: String): AnalyzedLine = JapaneseAnalyzer.analyze(text)
    override fun cachedAnalysis(text: String) = JapaneseAnalyzer.cached(text)
    override fun lookup(text: String, limit: Int): List<LookupResult> = JDict.lookup(text, limit)

    override fun wantsGloss(word: String) =
        !(word in noGloss || (word.codePointCount(0, word.length) <= 1 && !Kana.hasKanji(word)))

    private fun reading(headword: String, entry: DictEntry?, hint: String?): String {
        val r = entry?.reading
        if (!r.isNullOrEmpty()) return r
        return hint ?: JapaneseAnalyzer.reading(headword)
    }

    override fun readingAbove(headword: String, entry: DictEntry?, hint: String?) =
        if (Kana.hasKanji(headword)) reading(headword, entry, hint) else null

    override fun roman(headword: String, entry: DictEntry?, hint: String?) = Kana.romaji(reading(headword, entry, hint))

    override fun characters(headword: String, entry: DictEntry?): List<KanjiInfo> = JDict.kanji(headword)

    override fun entrySubtitle(entry: DictEntry) = if (entry.kanji.isEmpty()) null else entry.kana.joinToString(", ")
}
