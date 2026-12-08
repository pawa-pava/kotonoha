package com.pawapava.kotonoha.study

import androidx.compose.runtime.mutableStateMapOf
import com.pawapava.kotonoha.study.lang.StudyLanguages
import com.pawapava.kotonoha.study.lang.WordGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Short Russian meanings of words for the line under the text, from the language's dictionary, with Google for the rest. */
object GlossStore {
    private val values = mutableStateMapOf<String, String>()
    private val pending = HashSet<String>()
    private val missing = HashSet<String>()
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun skips(w: String, lang: String) = !StudyLanguages.language(lang).wantsGloss(w)

    fun gloss(g: WordGroup, lang: String): String? = if (skips(g.surface, lang)) null else values[g.surface]

    fun request(groups: List<WordGroup>, lang: String) {
        main.launch {
            val need = groups.filter { it.isWord && !skips(it.surface, lang) }.map { it.surface }
                .filter { values[it] == null && it !in pending && it !in missing }.distinct()
            if (need.isEmpty()) return@launch
            pending.addAll(need)
            val language = StudyLanguages.language(lang)
            data class Found(val ru: String?, val en: String?, val form: String)
            val found = withContext(Dispatchers.Default) {
                val out = HashMap<String, Found>()
                for (w in need) {
                    val r = language.lookup(w, 1).firstOrNull() ?: continue
                    val ru = r.entry.ru.firstOrNull { it.glosses.isNotEmpty() }?.let { clean(it.glosses) }
                    val en = r.entry.en.firstOrNull()?.let { clean(it.glosses) }
                    out[w] = Found(if (!ru.isNullOrEmpty() && Scripts.isRussian(ru)) ru else null, en, r.form)
                }
                out
            }
            val fromEnglish = ArrayList<Pair<String, String>>()
            val viaGoogle = ArrayList<Pair<String, String>>()
            for (w in need) {
                val f = found[w]
                when {
                    f?.ru != null -> values[w] = f.ru
                    !f?.en.isNullOrEmpty() -> fromEnglish.add(w to f!!.en!!)
                    else -> viaGoogle.add(w to (f?.form ?: w))
                }
            }
            if (fromEnglish.isNotEmpty()) {
                val tr = Translator.translateFromEnglish(fromEnglish.map { it.second })
                for ((p, t) in fromEnglish.zip(tr)) {
                    if (!t.isNullOrEmpty()) values[p.first] = clean(t) else viaGoogle.add(p.first to (found[p.first]?.form ?: p.first))
                }
            }
            if (viaGoogle.isNotEmpty()) {
                val tr = Translator.translateBatch(viaGoogle.map { it.second }, lang)
                for ((p, t) in viaGoogle.zip(tr)) {
                    if (!t.isNullOrEmpty() && Scripts.isRussian(t)) values[p.first] = clean(t) else missing.add(p.first)
                }
            }
            pending.removeAll(need.toSet())
        }
    }

    /** One short meaning: the first variant that fits a small label, else the shortest one. */
    fun clean(s: String): String {
        fun tidy(v: String): String {
            var t = v.replace(Regex("""\(\([^)]*\)\)|\([^)]*\)|\{[^}]*\}"""), "")
            t = t.replace(Regex("""^\s*\d+[).]\s*"""), "")
            t = t.replace("[", "").replace("]", "")
            return t.trim { it.isWhitespace() || it in ".,;:!?-—–\"'«»()" }
        }
        val variants = s.split(Regex("[;,]")).map(::tidy).filter { it.length >= 2 }
        if (variants.isEmpty()) return tidy(s)
        return variants.firstOrNull { it.length <= 12 } ?: variants.minBy { it.length }
    }
}
