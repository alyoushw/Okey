package com.example

import com.example.audio.StandingsAnnouncement
import com.example.data.model.Player
import com.example.data.model.ScoringRule
import org.junit.Assert.assertEquals
import org.junit.Test

class StandingsAnnouncementTest {
    @Test fun numbersAreSpokenAsWords() {
        assertEquals("سالب عشرين", StandingsAnnouncement.numberWords(-20))
        assertEquals("ستة وسبعين", StandingsAnnouncement.numberWords(76))
        assertEquals("ثمانين", StandingsAnnouncement.numberWords(80))
        assertEquals("صفر", StandingsAnnouncement.numberWords(0))
        assertEquals("مية وخمسة", StandingsAnnouncement.numberWords(105))
        assertEquals("ألف وميتين وخمسين", StandingsAnnouncement.numberWords(1250))
    }

    @Test fun matchesTheApprovedSampleAndSharesTiedPlaces() {
        val players = listOf(Player(1, "حسين", 0, -20), Player(2, "محمد", 0, 76), Player(3, "حسن", 0, 80))
        assertEquals(
            "نشرة النقاط بعد الجولة الأولى. الأول حسين، سالب عشرين نقطة. الثاني محمد، ستة وسبعين نقطة. " +
                "الثالث حسن، ثمانين نقطة.",
            StandingsAnnouncement.build(players, ScoringRule.LOWEST_WINS, 1)
        )
        val tied = listOf(Player(1, "علي", 0, 10), Player(2, "سارة", 0, 10), Player(3, "نور", 0, 30))
        assertEquals(
            "نشرة النقاط بعد الجولة الثانية. الأول علي وسارة، عشرة نقطة. الثالث نور، ثلاثين نقطة.",
            StandingsAnnouncement.build(tied, ScoringRule.LOWEST_WINS, 2)
        )
    }
}
