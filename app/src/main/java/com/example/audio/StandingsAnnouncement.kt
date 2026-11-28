package com.example.audio

import com.example.data.model.Player
import com.example.data.model.ScoringRule

/** Builds the spoken standings ("النشرة"): numbers as Arabic words, best first, ties share a place. */
object StandingsAnnouncement {
    private val places = listOf("الأول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس")
    private val roundOrdinals = listOf(
        "الأولى", "الثانية", "الثالثة", "الرابعة", "الخامسة",
        "السادسة", "السابعة", "الثامنة", "التاسعة", "العاشرة"
    )

    fun build(players: List<Player>, rule: ScoringRule, roundsPlayed: Int): String {
        val sorted = if (rule == ScoringRule.LOWEST_WINS) players.sortedBy { it.totalScore }
        else players.sortedByDescending { it.totalScore }
        val groups = sorted.groupBy { it.totalScore }.values
        val header = if (roundsPlayed in 1..10) "نشرة النقاط بعد الجولة ${roundOrdinals[roundsPlayed - 1]}."
        else "نشرة النقاط بعد ${numberWords(roundsPlayed)} جولة."
        val lines = mutableListOf(header)
        var place = 0
        for (group in groups) {
            val names = group.joinToString(" و") { it.name.trim() }
            val title = places.getOrElse(place) { "رقم ${numberWords(place + 1)}" }
            lines += "$title $names، ${numberWords(group.first().totalScore)} نقطة."
            place += group.size
        }
        return lines.joinToString(" ")
    }

    private val ones = listOf(
        "صفر", "واحد", "اثنين", "ثلاثة", "أربعة", "خمسة", "ستة", "سبعة", "ثمانية", "تسعة", "عشرة",
        "أحد عشر", "اثني عشر", "ثلاثة عشر", "أربعة عشر", "خمسة عشر", "ستة عشر", "سبعة عشر",
        "ثمانية عشر", "تسعة عشر"
    )
    private val tens = listOf("", "", "عشرين", "ثلاثين", "أربعين", "خمسين", "ستين", "سبعين", "ثمانين", "تسعين")
    private val hundreds = listOf(
        "", "مية", "ميتين", "ثلاثمية", "أربعمية", "خمسمية", "ستمية", "سبعمية", "ثمانمية", "تسعمية"
    )

    /** 76 -> "ستة وسبعين", -20 -> "سالب عشرين", 1250 -> "ألف ومتين وخمسين". */
    fun numberWords(value: Int): String {
        if (value < 0) return "سالب " + numberWords(-value)
        if (value < 20) return ones[value]
        val parts = mutableListOf<String>()
        var rest = value
        if (rest >= 1000) {
            val thousands = rest / 1000
            parts += when (thousands) {
                1 -> "ألف"
                2 -> "ألفين"
                in 3..10 -> numberWords(thousands) + " آلاف"
                else -> numberWords(thousands) + " ألف"
            }
            rest %= 1000
        }
        if (rest >= 100) {
            parts += hundreds[rest / 100]
            rest %= 100
        }
        if (rest > 0) {
            parts += if (rest < 20) ones[rest]
            else if (rest % 10 == 0) tens[rest / 10]
            else "${ones[rest % 10]} و${tens[rest / 10]}"
        }
        return parts.joinToString(" و")
    }
}
