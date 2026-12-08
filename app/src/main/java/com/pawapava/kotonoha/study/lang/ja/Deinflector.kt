package com.pawapava.kotonoha.study.lang.ja

/** Rule based deinflection in the spirit of rikaichan and yomichan: walks conjugated forms back to dictionary forms. */
object Deinflector {
    /** Word type bit set; 0 means any. */
    object T {
        const val V1 = 1 shl 0
        const val V5 = 1 shl 1
        const val VK = 1 shl 2
        const val VS = 1 shl 3
        const val ADJ_I = 1 shl 4
        const val TE_IRU = 1 shl 5
        const val ANY = 0
    }

    data class Candidate(val text: String, val type: Int, val reasons: List<String>)

    private class Rule(val from: String, val to: String, val inType: Int, val outType: Int, val reason: String)

    private class Row(val i: String, val a: String, val e: String, val o: String, val u: String)

    private val godanRows = listOf(
        Row("い", "わ", "え", "お", "う"), Row("き", "か", "け", "こ", "く"), Row("ぎ", "が", "げ", "ご", "ぐ"),
        Row("し", "さ", "せ", "そ", "す"), Row("ち", "た", "て", "と", "つ"), Row("に", "な", "ね", "の", "ぬ"),
        Row("び", "ば", "べ", "ぼ", "ぶ"), Row("み", "ま", "め", "も", "む"), Row("り", "ら", "れ", "ろ", "る"),
    )

    private val rules: List<Rule> by lazy {
        val r = ArrayList<Rule>()
        fun add(from: String, to: String, inType: Int, outType: Int, reason: String) {
            r.add(Rule(from, to, inType, outType, reason))
        }
        // Suffixes attached to the masu stem.
        val stemSuffixes = listOf(
            Triple("ます", T.ANY, "вежл."), Triple("ました", T.ANY, "вежл. прош."), Triple("ません", T.ANY, "вежл. отриц."),
            Triple("ませんでした", T.ANY, "вежл. прош. отриц."), Triple("ましょう", T.ANY, "вежл. призыв"), Triple("まして", T.ANY, "вежл. те"),
            Triple("たい", T.ADJ_I, "хочу"), Triple("ながら", T.ANY, "одновременно"), Triple("なさい", T.ANY, "приказ"),
            Triple("そう", T.ANY, "похоже"), Triple("すぎる", T.V1, "слишком"), Triple("方", T.ANY, "способ"), Triple("に", T.ANY, "цель"),
            Triple("", T.ANY, "основа"),
        )
        for ((suffix, inType, reason) in stemSuffixes) {
            add(suffix, "る", inType, T.V1, reason)
            for (row in godanRows) add(row.i + suffix, row.u, inType, T.V5, reason)
            add("し$suffix", "する", inType, T.VS, reason)
            add("き$suffix", "くる", inType, T.VK, reason)
            add("来$suffix", "来る", inType, T.VK, reason)
        }
        // Te form, past, conditional, representative.
        data class TeForm(val te: String, val de: String, val inType: Int, val reason: String)
        val teForms = listOf(
            TeForm("て", "で", T.TE_IRU, "те"), TeForm("た", "だ", T.ANY, "прош."), TeForm("たら", "だら", T.ANY, "если"),
            TeForm("たり", "だり", T.ANY, "то и дело"),
        )
        for (f in teForms) {
            val inType = f.inType
            add(f.te, "る", inType, T.V1, f.reason)
            add("っ" + f.te, "う", inType, T.V5, f.reason)
            add("っ" + f.te, "つ", inType, T.V5, f.reason)
            add("っ" + f.te, "る", inType, T.V5, f.reason)
            add("い" + f.te, "く", inType, T.V5, f.reason)
            add("い" + f.de, "ぐ", inType, T.V5, f.reason)
            add("し" + f.te, "す", inType, T.V5, f.reason)
            add("ん" + f.de, "ぬ", inType, T.V5, f.reason)
            add("ん" + f.de, "ぶ", inType, T.V5, f.reason)
            add("ん" + f.de, "む", inType, T.V5, f.reason)
            add("行っ" + f.te, "行く", inType, T.V5, f.reason)
            add("いっ" + f.te, "いく", inType, T.V5, f.reason)
            add("し" + f.te, "する", inType, T.VS, f.reason)
            add("き" + f.te, "くる", inType, T.VK, f.reason)
            add("来" + f.te, "来る", inType, T.VK, f.reason)
            if (f.te != "て") add("かっ" + f.te, "い", T.ADJ_I, T.ADJ_I, f.reason)
        }
        // Progressive and completion auxiliaries that hang on the te form.
        for ((aux, inType) in listOf(
            "ている" to T.V1, "てる" to T.V1, "ています" to T.ANY, "てた" to T.ANY, "てしまう" to T.V5, "ておく" to T.V5,
            "とく" to T.V5, "ちゃう" to T.V5, "てくる" to T.VK, "ていく" to T.V5, "てあげる" to T.V1, "てくれる" to T.V1,
            "てもらう" to T.V5, "てみる" to T.V1,
        )) add(aux, "て", inType, T.TE_IRU, "те + вспом.")
        for ((aux, inType) in listOf(
            "でいる" to T.V1, "でる" to T.V1, "でいます" to T.ANY, "でた" to T.ANY, "でしまう" to T.V5, "じゃう" to T.V5,
            "でおく" to T.V5, "どく" to T.V5, "でみる" to T.V1,
        )) add(aux, "で", inType, T.TE_IRU, "те + вспом.")
        add("ちゃった", "て", T.ANY, T.TE_IRU, "завершённость")
        add("じゃった", "で", T.ANY, T.TE_IRU, "завершённость")
        // Negative, which conjugates like an i adjective.
        add("ない", "る", T.ADJ_I, T.V1, "отриц.")
        for (row in godanRows) add(row.a + "ない", row.u, T.ADJ_I, T.V5, "отриц.")
        add("しない", "する", T.ADJ_I, T.VS, "отриц.")
        add("こない", "くる", T.ADJ_I, T.VK, "отриц.")
        add("来ない", "来る", T.ADJ_I, T.VK, "отриц.")
        add("ず", "る", T.ANY, T.V1, "отриц. книжн.")
        for (row in godanRows) add(row.a + "ず", row.u, T.ANY, T.V5, "отриц. книжн.")
        add("せず", "する", T.ANY, T.VS, "отриц. книжн.")
        add("ん", "る", T.ANY, T.V1, "отриц. разг.")
        for (row in godanRows) add(row.a + "ん", row.u, T.ANY, T.V5, "отриц. разг.")
        // Potential, passive and causative all conjugate like ichidan verbs.
        add("られる", "る", T.V1, T.V1, "пассив или потенц.")
        for (row in godanRows) add(row.e + "る", row.u, T.V1, T.V5, "потенц.")
        for (row in godanRows) add(row.a + "れる", row.u, T.V1, T.V5, "пассив")
        for (row in godanRows) add(row.a + "せる", row.u, T.V1, T.V5, "побуд.")
        add("させる", "る", T.V1, T.V1, "побуд.")
        add("させる", "する", T.V1, T.VS, "побуд.")
        add("される", "する", T.V1, T.VS, "пассив")
        add("できる", "する", T.V1, T.VS, "потенц.")
        add("こられる", "くる", T.V1, T.VK, "потенц.")
        // Volitional, conditional, imperative.
        add("よう", "る", T.ANY, T.V1, "давай")
        for (row in godanRows) add(row.o + "う", row.u, T.ANY, T.V5, "давай")
        add("しよう", "する", T.ANY, T.VS, "давай")
        add("こよう", "くる", T.ANY, T.VK, "давай")
        add("れば", "る", T.ANY, T.V1, "если")
        for (row in godanRows) add(row.e + "ば", row.u, T.ANY, T.V5, "если")
        add("すれば", "する", T.ANY, T.VS, "если")
        add("くれば", "くる", T.ANY, T.VK, "если")
        add("ろ", "る", T.ANY, T.V1, "приказ")
        for (row in godanRows) add(row.e, row.u, T.ANY, T.V5, "приказ")
        add("しろ", "する", T.ANY, T.VS, "приказ")
        add("こい", "くる", T.ANY, T.VK, "приказ")
        // I adjectives.
        add("かった", "い", T.ADJ_I, T.ADJ_I, "прош.")
        add("くない", "い", T.ADJ_I, T.ADJ_I, "отриц.")
        add("くて", "い", T.ANY, T.ADJ_I, "те")
        add("く", "い", T.ANY, T.ADJ_I, "наречие")
        add("ければ", "い", T.ANY, T.ADJ_I, "если")
        add("さ", "い", T.ANY, T.ADJ_I, "сущ.")
        add("そう", "い", T.ANY, T.ADJ_I, "похоже")
        add("すぎる", "い", T.V1, T.ADJ_I, "слишком")
        add("かったら", "い", T.ANY, T.ADJ_I, "если")
        r.filter { it.from != it.to }
    }

    fun candidates(text: String): List<Candidate> {
        val result = arrayListOf(Candidate(text, T.ANY, emptyList()))
        val seen = hashSetOf("$text#0")
        var i = 0
        while (i < result.size && result.size < 400) {
            val current = result[i]
            i += 1
            if (current.reasons.size >= 5) continue
            for (rule in rules) {
                if (!current.text.endsWith(rule.from)) continue
                if (current.type != T.ANY && (current.type and rule.inType) == 0) continue
                val stem = current.text.dropLast(rule.from.length)
                if (stem.isEmpty() && rule.to.isEmpty()) continue
                val next = stem + rule.to
                if (next.isEmpty() || next == current.text) continue
                val key = "$next#${rule.outType}"
                if (!seen.add(key)) continue
                result.add(Candidate(next, rule.outType, listOf(rule.reason) + current.reasons))
            }
        }
        return result
    }

    fun typeOfPos(pos: Set<String>): Int {
        var t = 0
        for (p in pos) {
            when {
                p.startsWith("v1") -> t = t or T.V1
                p.startsWith("v5") -> t = t or T.V5
                p == "vk" -> t = t or T.VK
                p.startsWith("vs") || p == "vz" -> t = t or T.VS
                p == "adj-i" || p == "adj-ix" -> t = t or T.ADJ_I
            }
        }
        return t
    }
}
