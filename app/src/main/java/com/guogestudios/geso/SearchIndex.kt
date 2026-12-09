package com.guogestudios.geso

import java.text.Normalizer
import java.util.Locale
import java.util.PriorityQueue

internal data class SearchHit(val question: Question, val bankName: String, val score: Int, val tags: List<String> = emptyList())

internal class SearchIndex(banks: List<QuestionBank>) {
    private data class Entry(val question: Question, val bank: QuestionBank, val text: String, val grams: Int)
    private data class Ranked(val id: Int, val score: Int)

    private val entries: List<Entry>
    private val postings: Map<Int, IntArray>
    private val bestFirst = compareByDescending<Ranked> { it.score }.thenBy { it.id }

    init {
        val lists = HashMap<Int, MutableList<Int>>()
        entries = buildList {
            for (bank in banks) {
                for (question in bank.questions) {
                    val text = normalize(question.question)
                    val pairs = grams(text)
                    for (pair in pairs) lists.getOrPut(pair) { mutableListOf() }.add(size)
                    for (char in text.toSet()) lists.getOrPut(char.code) { mutableListOf() }.add(size)
                    add(Entry(question, bank, text, pairs.size))
                }
            }
        }
        postings = lists.mapValues { (_, ids) -> ids.toIntArray() }
    }

    fun search(query: String, checkCancelled: () -> Unit = {}): List<SearchHit> {
        val normalized = normalize(query.take(BankImport.MAX_QUESTION_LENGTH))
        if (normalized.isEmpty() || entries.isEmpty()) return emptyList()

        val queryGrams = if (normalized.length == 1) setOf(normalized[0].code) else grams(normalized)
        val counts = IntArray(entries.size)
        val candidates = IntArray(entries.size)
        var candidateCount = 0
        for (gram in queryGrams) {
            val ids = postings[gram] ?: continue
            for (position in ids.indices) {
                if (position % 1024 == 0) checkCancelled()
                val id = ids[position]
                if (counts[id]++ == 0) candidates[candidateCount++] = id
            }
        }

        val top = PriorityQueue(50, bestFirst.reversed())
        for (position in 0 until candidateCount) {
            if (position % 1024 == 0) checkCancelled()
            val id = candidates[position]
            val entry = entries[id]
            val matched = counts[id]
            val score = when {
                entry.text == normalized -> 100
                normalized in entry.text -> 65 + (34 * normalized.length / entry.text.length)
                normalized.length <= 2 || matched * 100 < queryGrams.size * 20 -> continue
                else -> 130 * matched / (queryGrams.size + entry.grams)
            }
            val hit = Ranked(id, score)
            if (top.size < 50) {
                top.add(hit)
            } else if (bestFirst.compare(hit, top.peek()) < 0) {
                top.remove()
                top.add(hit)
            }
        }
        return top.sortedWith(bestFirst).map { hit ->
            val entry = entries[hit.id]
            SearchHit(entry.question, entry.bank.name, hit.score, entry.bank.tags)
        }
    }

    private fun normalize(value: String): String {
        val text = Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        return buildString(text.length) {
            text.codePoints().forEachOrdered { code ->
                if (Character.isLetterOrDigit(code) || Character.getType(code) == Character.MATH_SYMBOL.toInt()
                    || code == '-'.code || code == '.'.code || code == '%'.code || code == '/'.code
                    || Character.getType(code) == Character.NON_SPACING_MARK.toInt()
                ) {
                    appendCodePoint(code)
                }
            }
        }
    }

    private fun grams(text: String): Set<Int> = buildSet {
        for (i in 0 until text.lastIndex) {
            // Pair keys are outside the UTF-16 single-character range.
            add((text[i].code shl 16) or text[i + 1].code)
        }
    }
}
