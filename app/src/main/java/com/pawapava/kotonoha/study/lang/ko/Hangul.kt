package com.pawapava.kotonoha.study.lang.ko

/** Hangul syllables: splitting into letters, building back, and romanization by how a word sounds. */
object Hangul {
    /** Indexes into the Unicode tables: 19 initials, 21 vowels, 28 finals with 0 for none. */
    data class Syllable(var lead: Int, var vowel: Int, var tail: Int)

    fun isSyllable(c: Char) = c.code in 0xAC00..0xD7A3
    fun isHangul(c: Char) = isSyllable(c)
    fun hasHangul(text: String) = text.any(::isSyllable)
    fun isHanja(u: Int) = u in 0x4E00..0x9FFF || u in 0x3400..0x4DBF || u in 0xF900..0xFAFF

    fun decompose(c: Char): Syllable? {
        if (!isSyllable(c)) return null
        val index = c.code - 0xAC00
        return Syllable(index / 588, (index % 588) / 28, index % 28)
    }

    fun compose(lead: Int, vowel: Int, tail: Int): Char = (0xAC00 + lead * 588 + vowel * 28 + tail).toChar()

    private val leadRoman = listOf("g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h")
    private val vowelRoman = listOf("a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i")

    /** How a final consonant sounds before a pause: one of seven. */
    private enum class Final(val roman: String) {
        NONE(""), K("k"), N("n"), T("t"), L("l"), M("m"), P("p"), NG("ng");

        companion object {
            fun of(tail: Int): Final = when (tail) {
                0 -> NONE
                1, 2, 3, 9, 24 -> K
                4, 5, 6 -> N
                7, 19, 20, 22, 23, 25, 27 -> T
                8, 11, 12, 13, 15 -> L
                10, 16 -> M
                14, 17, 18, 26 -> P
                21 -> NG
                else -> NONE
            }
        }
    }

    /** Initial that a final becomes when it moves into the next syllable. */
    private fun leadFor(tail: Int): Int? = when (tail) {
        1 -> 0; 2 -> 1; 4 -> 2; 7 -> 3; 8 -> 5; 16 -> 6; 17 -> 7; 19 -> 9; 20 -> 10
        22 -> 12; 23 -> 14; 24 -> 15; 25 -> 16; 26 -> 17
        else -> null
    }

    /** Double finals before a vowel: the part that stays and the initial that moves over. */
    private fun splitDouble(tail: Int): Pair<Int, Int>? = when (tail) {
        3 -> 1 to 9; 5 -> 4 to 12; 6 -> 0 to 2; 9 -> 8 to 0; 10 -> 8 to 6; 11 -> 8 to 7
        12 -> 8 to 9; 13 -> 8 to 16; 14 -> 8 to 17; 15 -> 0 to 5; 18 -> 17 to 9
        else -> null
    }

    /** Revised Romanization of what is heard, not of the spelling: 먹는다 is meongneunda, 좋아요 is joayo. */
    fun romanize(text: String): String {
        val out = StringBuilder()
        val run = ArrayList<Syllable>()
        for (c in text) {
            val s = decompose(c)
            if (s != null) {
                run.add(s)
            } else {
                out.append(romanizeRun(run))
                run.clear()
                out.append(c)
            }
        }
        out.append(romanizeRun(run))
        return out.toString()
    }

    private fun romanizeRun(input: List<Syllable>): String {
        if (input.isEmpty()) return ""
        val s = input.map { it.copy() }
        // Liaison, aspiration and silent ㅎ between syllables.
        for (i in 0 until s.size - 1) {
            val t = s[i].tail
            if (t == 0) continue
            val next = s[i + 1].lead
            if (next == 11) {
                if (t == 21) continue
                if (t == 27) {
                    s[i].tail = 0
                    continue
                }
                val d = splitDouble(t)
                if (d != null) {
                    s[i].tail = d.first
                    s[i + 1].lead = d.second
                } else {
                    val lead = leadFor(t)
                    if (lead != null) {
                        s[i].tail = 0
                        s[i + 1].lead = lead
                    }
                }
                // 같이 sounds 가치, 굳이 sounds 구지.
                if (s[i + 1].vowel == 20) {
                    if (s[i + 1].lead == 3) s[i + 1].lead = 12 else if (s[i + 1].lead == 16) s[i + 1].lead = 14
                }
                continue
            }
            if (next == 18) {
                when (t) {
                    1, 9 -> {
                        s[i].tail = if (t == 9) 8 else 0
                        s[i + 1].lead = 15
                    }
                    7, 19, 25 -> {
                        s[i].tail = 0
                        s[i + 1].lead = 16
                    }
                    22, 23 -> {
                        s[i].tail = 0
                        s[i + 1].lead = 14
                    }
                    17, 11 -> {
                        s[i].tail = if (t == 11) 8 else 0
                        s[i + 1].lead = 17
                    }
                }
                continue
            }
            if (t == 27 || t == 6 || t == 15) {
                val keep = if (t == 6) 4 else if (t == 15) 8 else 0
                when (next) {
                    0 -> s[i + 1].lead = 15
                    3 -> s[i + 1].lead = 16
                    12 -> s[i + 1].lead = 14
                    9 -> s[i + 1].lead = 10
                }
                s[i].tail = if (t == 27 && next == 2) 4 else keep
            }
        }
        // Finals by sound, then nasal and liquid assimilation.
        val finals = s.map { Final.of(it.tail) }.toMutableList()
        for (i in 0 until s.size - 1) {
            val next = s[i + 1].lead
            val f = finals[i]
            when {
                f == Final.K && (next == 2 || next == 6) -> finals[i] = Final.NG
                f == Final.T && (next == 2 || next == 6) -> finals[i] = Final.N
                f == Final.P && (next == 2 || next == 6) -> finals[i] = Final.M
                f == Final.N && next == 5 -> finals[i] = Final.L
                f == Final.L && next == 2 -> s[i + 1].lead = 5
                (f == Final.M || f == Final.NG) && next == 5 -> s[i + 1].lead = 2
                f == Final.K && next == 5 -> {
                    finals[i] = Final.NG
                    s[i + 1].lead = 2
                }
                f == Final.P && next == 5 -> {
                    finals[i] = Final.M
                    s[i + 1].lead = 2
                }
                f == Final.T && next == 5 -> {
                    finals[i] = Final.N
                    s[i + 1].lead = 2
                }
            }
        }
        val r = StringBuilder()
        for ((i, x) in s.withIndex()) {
            val afterL = i > 0 && finals[i - 1] == Final.L
            r.append(if (x.lead == 5 && afterL) "l" else leadRoman[x.lead])
            r.append(vowelRoman[x.vowel])
            r.append(finals[i].roman)
        }
        return r.toString()
    }
}
