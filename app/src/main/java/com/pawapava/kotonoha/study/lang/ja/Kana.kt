package com.pawapava.kotonoha.study.lang.ja

object Kana {
    fun isKanji(u: Int): Boolean = when (u) {
        in 0x4E00..0x9FFF, in 0x3400..0x4DBF, in 0xF900..0xFAFF, 0x3005, 0x3006, 0x30F6 -> true
        else -> false
    }

    fun isHiragana(u: Int) = u in 0x3041..0x309F
    fun isKatakana(u: Int) = u in 0x30A0..0x30FF || u in 0xFF66..0xFF9F
    fun isKana(u: Int) = isHiragana(u) || isKatakana(u)
    fun isJapanese(u: Int) = isKana(u) || isKanji(u)

    fun hasKanji(s: String) = s.codePoints().anyMatch { isKanji(it) }
    fun hasJapanese(s: String) = s.codePoints().anyMatch { isJapanese(it) }
    fun isAllKana(s: String) = s.isNotEmpty() && s.codePoints().allMatch { isKana(it) || it == 'ー'.code }
    fun isKanjiOnly(s: String) = s.isNotEmpty() && s.codePoints().allMatch { isKanji(it) }

    fun toHiragana(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(if (c.code in 0x30A1..0x30F6) (c.code - 0x60).toChar() else c)
        return sb.toString()
    }

    fun toKatakana(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(if (c.code in 0x3041..0x3096) (c.code + 0x60).toChar() else c)
        return sb.toString()
    }

    private val digraphs: Map<String, String> = mapOf(
        "きゃ" to "kya", "きゅ" to "kyu", "きょ" to "kyo", "しゃ" to "sha", "しゅ" to "shu", "しょ" to "sho",
        "ちゃ" to "cha", "ちゅ" to "chu", "ちょ" to "cho", "にゃ" to "nya", "にゅ" to "nyu", "にょ" to "nyo",
        "ひゃ" to "hya", "ひゅ" to "hyu", "ひょ" to "hyo", "みゃ" to "mya", "みゅ" to "myu", "みょ" to "myo",
        "りゃ" to "rya", "りゅ" to "ryu", "りょ" to "ryo", "ぎゃ" to "gya", "ぎゅ" to "gyu", "ぎょ" to "gyo",
        "じゃ" to "ja", "じゅ" to "ju", "じょ" to "jo", "ぢゃ" to "ja", "ぢゅ" to "ju", "ぢょ" to "jo",
        "びゃ" to "bya", "びゅ" to "byu", "びょ" to "byo", "ぴゃ" to "pya", "ぴゅ" to "pyu", "ぴょ" to "pyo",
        "しぇ" to "she", "じぇ" to "je", "ちぇ" to "che", "てぃ" to "ti", "でぃ" to "di", "とぅ" to "tu", "どぅ" to "du",
        "ふぁ" to "fa", "ふぃ" to "fi", "ふぇ" to "fe", "ふぉ" to "fo", "うぃ" to "wi", "うぇ" to "we", "うぉ" to "wo",
        "ゔぁ" to "va", "ゔぃ" to "vi", "ゔぇ" to "ve", "ゔぉ" to "vo", "つぁ" to "tsa", "つぃ" to "tsi", "つぇ" to "tse",
        "つぉ" to "tso", "いぇ" to "ye", "くぁ" to "kwa", "ぐぁ" to "gwa", "てゅ" to "tyu", "でゅ" to "dyu", "ふゅ" to "fyu",
    )

    private val monographs: Map<Char, String> = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'ゐ' to "wi", 'ゑ' to "we", 'を' to "o", 'ん' to "n",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
        'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
        'ゃ' to "ya", 'ゅ' to "yu", 'ょ' to "yo", 'ゎ' to "wa", 'ゔ' to "vu", 'ゕ' to "ka", 'ゖ' to "ke",
        '、' to ",", '。' to ".", '！' to "!", '？' to "?", '「' to "\"", '」' to "\"", '『' to "\"", '』' to "\"",
        '（' to "(", '）' to ")", '・' to " ", '〜' to "~", '～' to "~", '　' to " ", '…' to "...",
    )

    /** Hepburn romanization in the typing style (toukyou, raamen) so it matches what a keyboard expects. */
    fun romaji(text: String): String {
        val chars = toHiragana(text).toCharArray()
        val out = StringBuilder()
        var i = 0
        var geminate = false
        while (i < chars.size) {
            val c = chars[i]
            if (c == 'っ') {
                geminate = true
                i += 1
                continue
            }
            var piece: String
            val d = if (i + 1 < chars.size) digraphs["" + c + chars[i + 1]] else null
            if (d != null) {
                piece = d
                i += 2
            } else if (c == 'ー') {
                val last = out.lastOrNull()
                piece = if (last != null && last in "aeiou") last.toString() else ""
                i += 1
            } else {
                val m = monographs[c]
                if (m != null) {
                    piece = m
                    i += 1
                    if (c == 'ん' && i < chars.size) {
                        val next = monographs[chars[i]]
                        val first = next?.firstOrNull()
                        if (first != null && first in "aeiouy") piece = "n'"
                    }
                } else {
                    piece = c.toString()
                    i += 1
                }
            }
            if (geminate) {
                if (piece.startsWith("ch")) {
                    piece = "t$piece"
                } else {
                    val first = piece.firstOrNull()
                    if (first != null && first.isLetter() && first !in "aeiou") piece = first + piece
                }
                geminate = false
            }
            out.append(piece)
        }
        return out.toString()
    }
}
