package io.davoice.caragent.car

import java.text.Normalizer

// Which way the driver wants the volume, from their own words (2026-12-09 phone: "The volume is too high..." -> the model called
// set_volume {action: "up"}, twice, 15 -> 18). set_volume corrects an "up" / "down" that contradicts a clear complaint or request.
// Only clear phrases count; a sentence with words for both ways (or none) leaves the model's choice alone. Same rules as the React
// Native car app (src/car/volumeWords.ts, shared fixture volume_direction.json).
object VolumeWords {
    // lower case, no accents, single spaces
    private fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("[\\u0300-\\u036f]"), "").replace(Regex("[’']"), "'").replace(Regex("\\s+"), " ")

    private const val SOUND = "(?:(?:the|o|a|esse|essa|this|that) )?(?:volume|sound|music|radio|it|this|that|som|musica)"
    private val DOWN = listOf(
        "too (?:loud|high)",
        "(?:so|very|really|way) loud",
        "(?:hurts?|hurting) my ears",
        "quieter",
        "softer",
        "(?:turn|bring|put) $SOUND down",
        "(?:turn|bring) down $SOUND",
        "(?:lower|reduce|decrease) $SOUND",
        "volume down",
        "(?:muito|bem|tao) alt[oa]",
        "alt[oa] demais",
        "(?:abaixa|abaixe|abaixar|diminui|diminua|diminuir|reduz|reduza)",
        "(?:baixa|baixe) $SOUND",
        "mais baix[oa]",
        "estourando",
    )
    private val UP = listOf(
        "too (?:low|quiet|soft)",
        "(?:can't|cannot|can not|don't|do not) hear",
        "(?:barely|hardly) hear",
        "louder",
        "(?:turn|crank|pump|bring) $SOUND up",
        "(?:turn|crank|pump) up $SOUND",
        "(?:raise|increase|boost) $SOUND",
        "volume up",
        "(?:muito|bem|tao) baix[oa]",
        "baix[oa] demais",
        "(?:aumenta|aumente|aumentar|sobe|suba|subir)",
        "mais alt[oa]",
        "nao (?:to|estou|consigo|da pra|da para) ouvi(?:ndo|r)",
    )
    private fun any(parts: List<String>) = Regex("(?<![a-z])(?:${parts.joinToString("|")})(?![a-z])")
    private val downRe = any(DOWN)
    private val upRe = any(UP)

    /** "up" / "down" when the words ask clearly for one way, else null. */
    fun volumeDirection(userText: String): String? {
        val t = fold(userText)
        val down = downRe.containsMatchIn(t)
        val up = upRe.containsMatchIn(t)
        return if (down == up) null else if (down) "down" else "up"
    }
}
