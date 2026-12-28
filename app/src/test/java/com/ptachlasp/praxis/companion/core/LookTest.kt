package com.ptachlasp.praxis.companion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/** 0.2.0: the snooze choices, readable colours, and the projects and settings from the note. */
class LookTest {
    private fun at(s: String) = LocalDateTime.parse(s)

    @Test fun snoozeChoicesOnATuesdayAfternoon() {
        assertEquals(
            listOf(
                "10 minutes 2026-12-08 13:25", "30 minutes 2026-12-08 13:45", "1 hour 2026-12-08 14:15", "3 hours 2026-12-08 16:15",
                "This evening 2026-12-08 18:00", "Tomorrow 2026-12-09 08:00", "Monday 2026-12-14 08:00",
            ),
            SnoozeChoices.of(at("2026-12-08T13:15:40"), "08:00").map { "${it.label} ${it.until}" },
        )
    }

    @Test fun snoozeChoicesLeaveOutWhatDoesNotFit() {
        // From 17:00, no "This evening".
        assertTrue(SnoozeChoices.of(at("2026-12-08T17:00:00"), "09:00").none { it.label == "This evening" })
        // On a Sunday, Monday is tomorrow; on a Monday, it's next week's.
        assertTrue(SnoozeChoices.of(at("2026-12-13T10:00:00"), "09:00").none { it.label == "Monday" })
        assertEquals("2026-12-21 09:00", SnoozeChoices.of(at("2026-12-14T10:00:00"), "09:00").last().until)
        // 3 hours and This evening at the same moment: one of them. Over midnight and the year.
        assertTrue(SnoozeChoices.of(at("2026-12-08T15:00:00"), "09:00").none { it.label == "This evening" })
        assertEquals("2027-01-01 00:50", SnoozeChoices.of(at("2026-12-31T23:50:00"), "09:00")[2].until)
        // A setting that can't be read: 09:00.
        assertEquals("2026-12-09 09:00", SnoozeChoices.of(at("2026-12-08T10:00:00"), "nine")[5].until)
    }

    @Test fun inkCanAlwaysBeRead() {
        val colours = listOf(0xE93147, 0xEC7500, 0xE0AC00, 0x08B94E, 0x00BFBC, 0x086DDD, 0x7852EE, 0xD53984, 0x8A8A8A, 0x9B6A3C, 0x444444).map { it or (0xFF shl 24) }
        val white = 0xFFFFFFFF.toInt(); val ink = 0xFF1F1E1C.toInt(); val black = 0xFF2A2927.toInt(); val pale = 0xFFE5E3DF.toInt()
        for (c in colours) {
            for ((surface, text, share) in listOf(Triple(white, ink, 0.12), Triple(0xFFF6F4EF.toInt(), ink, 0.12), Triple(black, pale, 0.2))) {
                val tint = Contrast.mix(c, surface, share)
                assertTrue(Integer.toHexString(c), Contrast.ratio(Contrast.ink(c, tint, text), tint) >= Contrast.READABLE)
            }
        }
        // One that can be read already isn't touched.
        assertEquals(0xFF1B4F9C.toInt(), Contrast.ink(0xFF1B4F9C.toInt(), white, ink))
        assertEquals(21.0, Contrast.ratio(white, 0xFF000000.toInt()), 0.01)
    }

    @Test fun extrasFromTheNote() {
        val e = Extras("""{"projects":[{"short":"Fair","shorts":["Fair","SF"],"title":"Summer fair","colour":"yellow"}],"settings":{"clock12":true,"remindTime":"08:00"}}""")
        assertTrue(e.clock12)
        assertEquals("08:00", e.remindTime)
        assertEquals("Summer fair", e.projectName("sf"))
        assertEquals("Other", e.projectName("Other"))
        assertEquals("yellow", e.colourOf("Summer fair"))
        assertEquals(null, e.colourOf(null))
        assertEquals("09:00", Extras("not json").remindTime)
    }
}
