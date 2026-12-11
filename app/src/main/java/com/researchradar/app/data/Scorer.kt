package com.researchradar.app.data

import kotlin.math.exp
import kotlin.math.min

data class Interest(val term: String, val weight: Double)

/**
 * Local keyword relevance. Each interest is a word or phrase with a weight; a paper scores
 * for hits in its title (strongest), keywords and abstract. Result is 0..100.
 */
object Scorer {

    /** One interest per line or comma. A trailing "*2" or ":2" sets the weight (default 1). */
    fun parseInterests(text: String): List<Interest> =
        text.split('\n', ',', '，', ';', '；')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val m = Regex("""^(.*?)\s*[*:：]\s*(\d+(\.\d+)?)$""").find(line)
                val term = normalize(m?.groupValues?.get(1) ?: line)
                val weight = m?.groupValues?.get(2)?.toDoubleOrNull() ?: 1.0
                if (term.isEmpty() || weight <= 0) null else Interest(term, weight)
            }
            .distinctBy { it.term }

    fun normalize(s: String): String =
        s.lowercase().replace(Regex("""[-_/]+"""), " ").replace(Regex("""\s+"""), " ").trim()

    class Matcher(val interest: Interest) {
        // Whole-word match, tolerating a plural "s"; CJK terms have no word boundaries.
        private val regex: Regex = run {
            val q = Regex.escape(interest.term)
            if (interest.term.any { it.code > 0x2E7F }) Regex(q)
            else Regex("""(?<![a-z0-9])$q(?:e?s)?(?![a-z0-9])""")
        }
        fun count(text: String, cap: Int): Int {
            var n = 0
            var m = regex.find(text)
            while (m != null && n < cap) { n++; m = m.next() }
            return n
        }
    }

    fun matchers(interests: List<Interest>) = interests.map { Matcher(it) }

    data class Result(val relevance: Double, val matched: List<String>)

    fun score(title: String, abstract: String, keywords: List<String>, matchers: List<Matcher>): Result {
        if (matchers.isEmpty()) return Result(0.0, emptyList())
        val t = normalize(title)
        val k = normalize(keywords.joinToString(" | "))
        val a = normalize(abstract)
        var raw = 0.0
        val matched = ArrayList<String>()
        for (m in matchers) {
            val inTitle = m.count(t, 1)
            val inKeywords = m.count(k, 1)
            val inAbstract = m.count(a, 3)
            val hit = 3.0 * inTitle + 2.0 * inKeywords + 0.7 * inAbstract
            if (hit > 0) {
                raw += m.interest.weight * hit
                matched.add(m.interest.term)
            }
        }
        val relevance = 100.0 * (1.0 - exp(-raw / 6.0))
        return Result(min(100.0, relevance), matched)
    }
}
