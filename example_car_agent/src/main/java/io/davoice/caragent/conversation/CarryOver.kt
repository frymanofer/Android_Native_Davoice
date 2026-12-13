package io.davoice.caragent.conversation

import android.util.Log
import java.text.Normalizer

// The recognizer's text that was already sent, carried into the next request (2026-12-09 S20): a request sent on the end-of-speech
// silence leaves Android's recognition session open, so after the reply the microphone's first results start with the OLD sentence
// ("Data voice hit the driver's seat to low Te." 3 s after "Could you say it again?" -> sent again as a new request; the next request
// came as "...seat to low. Hey, Dar Voice heat the driver's seat to medium?"). The recognizer may revise the old last word
// ("The?" -> "Te."). What was sent is cut off the front of the new text; nothing left = nothing new was said.
// Same rules as the React Native car app (src/conversation/carryOver.ts, shared fixture carry_over.json).
object CarryOver {
    private val accents = mapOf('á' to 'a', 'à' to 'a', 'â' to 'a', 'ã' to 'a', 'é' to 'e', 'ê' to 'e', 'í' to 'i', 'ó' to 'o', 'ô' to 'o',
        'õ' to 'o', 'ú' to 'u', 'ü' to 'u', 'ç' to 'c')
    private val nonWord = Regex("[^a-z0-9]")
    private val spaces = Regex("\\s+")
    private fun norm(w: String): String =
        Normalizer.normalize(w, Normalizer.Form.NFC).lowercase().map { accents[it] ?: it }.joinToString("").replace(nonWord, "")

    private fun distance(a: String, b: String): Int {
        val d = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = d[0]
            d[0] = i
            for (j in 1..b.length) {
                val keep = d[j]
                d[j] = minOf(d[j] + 1, d[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = keep
            }
        }
        return d[b.length]
    }
    /** The recognizer's revision of the same word ("The" -> "Te"), not a new word. */
    private fun revised(a: String, b: String) = a == b || distance(a, b) <= maxOf(1, maxOf(a.length, b.length) / 3)

    /** [text] without the already-sent [sent] at its front; null = it does not start with it (a new recognition session). */
    fun cutCarriedOver(text: String, sent: String): String? {
        val said = text.trim().split(spaces).filter { it.isNotEmpty() }
        val old = sent.trim().split(spaces).map(::norm).filter { it.isNotEmpty() }
        if (old.size < 2) return null
        val words = said.map(::norm)
        var k = 0
        while (k < old.size && k < words.size && words[k] == old[k]) k++
        if (k < old.size - 1) return null
        var rest = said.drop(k)
        // the last old word revised ("The?" -> "Te.")
        if (k == old.size - 1 && rest.isNotEmpty() && revised(norm(rest[0]), old[k])) rest = rest.drop(1)
        return rest.joinToString(" ")
    }

    // what was sent last (one recognizer at a time)
    private var sentText = ""

    /** The recognizer's text just went out as a request. */
    fun noteSentSpeech(text: String) {
        sentText = text.trim()
    }

    /** A new recognizer result without what was already sent ("" = nothing new yet). */
    fun withoutCarriedOver(text: String): String {
        if (sentText.isEmpty() || text.isEmpty()) return text
        val cut = cutCarriedOver(text, sentText)
        if (cut == null) {
            sentText = "" // a new session: its text is all new
            return text
        }
        if (cut != text.trim()) runCatching { Log.i("STT", "[STT] carried over from the last request, cut: \"$text\" -> \"$cut\"") }
        return cut
    }
}
