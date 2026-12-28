package com.ptachlasp.praxis.companion.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class CoreTest {
    private val note = """
        ---
        praxis: reminders
        ---
        Praxis writes this note for its phone app.

        ```json
        {
          "version": 1,
          "reminders": [
            { "id": "Work.md|Call the bank|2026-11-20 13:45", "when": "2026-11-20 13:45", "title": "Call the bank", "project": "Home", "path": "Work.md", "line": 3, "start": "2026-11-20 14:00" },
            { "id": "Home.md|Gym|2026-11-21 06:30", "when": "2026-11-21 06:30", "title": "Gym", "path": "Home.md", "line": 1, "occurrence": "2026-11-21" },
            { "id": "bad", "when": "not a time", "title": "x", "path": "", "line": 0 }
          ],
          "projects": [ { "short": "GDN", "shorts": ["GDN"], "title": "Community garden", "colour": "purple" } ],
          "settings": { "weekStart": 1, "clock12": false, "monthFirst": false, "remindTime": "09:00", "linkDates": false }
        }
        ```
    """.trimIndent()

    private val zone = ZoneId.of("Europe/London")
    private fun ms(s: String) = Moments.toMillis(s, zone)!!

    @Test fun readsTheNote() {
        val data = RemindersNote.read(note)!!
        assertEquals(listOf("Call the bank", "Gym"), data.reminders.map { it.title })
        assertEquals("2026-11-20 14:00", data.reminders[0].start)
        assertEquals("2026-11-21", data.reminders[1].occurrence)
        assertEquals("Home", data.reminders[0].project)
        assertTrue(data.extras.contains("Community garden"))
        assertNull(RemindersNote.read("# nothing here"))
        assertNull(RemindersNote.read("```json\n{\"version\": 2, \"reminders\": []}\n```"))
    }

    @Test fun plansAlarmsAndCatchUp() {
        val all = RemindersNote.read(note)!!.reminders
        // Before both: two alarms.
        var p = Planner.plan(all, ms("2026-11-20 12:00"), emptyMap(), emptySet(), emptyMap())
        assertEquals(setOf("Work.md|Call the bank|2026-11-20 13:45", "Home.md|Gym|2026-11-21 06:30"), p.alarms.keys)
        assertTrue(p.showNow.isEmpty())
        // Phone off until 15:00: the bank one is shown now (missed), the gym one still an alarm.
        p = Planner.plan(all, ms("2026-11-20 15:00"), emptyMap(), emptySet(), emptyMap())
        assertEquals(listOf("Call the bank"), p.showNow.map { it.title })
        // Already gone off: not again.
        p = Planner.plan(all, ms("2026-11-20 15:00"), mapOf(all[0].id to ms("2026-11-20 13:45")), emptySet(), emptyMap())
        assertTrue(p.showNow.isEmpty())
        // More than 12 hours late: dropped.
        p = Planner.plan(all, ms("2026-11-21 02:00"), emptyMap(), emptySet(), emptyMap())
        assertTrue(p.showNow.isEmpty())
        // Ticked off here: nothing.
        p = Planner.plan(all, ms("2026-11-20 12:00"), emptyMap(), setOf(all[0].id), emptyMap())
        assertEquals(setOf(all[1].id), p.alarms.keys)
        // Snoozed to 16:00.
        p = Planner.plan(all, ms("2026-11-20 15:00"), mapOf(all[0].id to ms("2026-11-20 13:45")), emptySet(), mapOf(all[0].id to ms("2026-11-20 16:00")))
        assertEquals(ms("2026-11-20 16:00"), p.alarms[all[0].id]!!.second)
    }

    @Test fun mergesAppRemindersOnceInTheNote() {
        val noteList = RemindersNote.read(note)!!.reminders
        val local = listOf(
            Reminder("local|pxa-1|2026-11-20 13:45", "2026-11-20 13:45", "Call the bank", block = "pxa-1"),
            Reminder("local|pxa-2|2026-11-20 18:00", "2026-11-20 18:00", "Call Tim", block = "pxa-2"),
        )
        assertEquals(listOf("Call the bank", "Gym", "Call Tim"), Planner.merge(noteList, local).map { it.title })
    }

    @Test fun writesInboxFiles() {
        val id = InboxFiles.newId("pxa")
        assertTrue(Regex("^pxa-[0-9a-z]{10}$").matches(id))
        assertEquals(
            "---\npraxis: inbox\ntype: task\nid: pxa-1\nadded: 2026-11-25\n---\n- [ ] Call Tim 2026-11-25 17:00\n",
            InboxFiles.task("pxa-1", "2026-11-25", "- [ ] Call Tim 2026-11-25 17:00"),
        )
        val r = Reminder("x", "2026-11-25 16:45", "Ring \"Sam\"", path = "Work/A.md", line = 4, occurrence = "2026-11-25")
        assertEquals(
            "---\npraxis: inbox\ntype: done\nid: pxd-1\npath: \"Work/A.md\"\ntitle: \"Ring \\\"Sam\\\"\"\nline: 4\noccurrence: 2026-11-25\n---\n",
            InboxFiles.done("pxd-1", r),
        )
        val pending = InboxFiles.task("pxa-1", "2026-11-25", "- [ ] Call Tim 2026-11-25 17:00")
        assertEquals(
            "---\npraxis: inbox\ntype: task\nid: pxa-1\nadded: 2026-11-25\n---\n- [x] Call Tim 2026-11-25 17:00 ✓2026-11-25\n",
            InboxFiles.tickPending(pending, "2026-11-25"),
        )
    }

    @Test fun describesTimes() {
        val now = ms("2026-11-25 20:00")
        assertEquals("17:00", Moments.describe("2026-11-25 17:00", now, zone = zone))
        assertEquals("Tomorrow 09:00", Moments.describe("2026-11-26 09:00", now, zone = zone))
        assertEquals("Fri 27 Nov", Moments.describe("2026-11-27", now, zone = zone))
        assertEquals("5 pm", Moments.describe("2026-11-25 17:00", now, clock12 = true, zone = zone))
        assertNotNull(Moments.toMillis("2026-11-25 17:00"))
    }

    @Test fun noteFallsBackToTheOldPath() {
        val files = mutableMapOf("Praxis reminders.md" to "old")
        assertEquals("old", InboxFiles.readNote("Praxis") { files[it] })
        files["Praxis/reminders.md"] = "new"
        assertEquals("new", InboxFiles.readNote("Praxis") { files[it] })
        assertNull(InboxFiles.readNote("Praxis") { null })
    }

    @Test fun praxisFolderCanBeElsewhere() {
        val files = mapOf("Tools/Praxis/reminders.md" to "moved", "Praxis/reminders.md" to "left behind")
        assertEquals("moved", InboxFiles.readNote("Tools/Praxis") { files[it] })
        assertEquals("Tools/Praxis/inbox", InboxFiles.inbox("Tools/Praxis"))
        assertEquals("Tools/Praxis", InboxFiles.cleanFolder(" /Tools/ Praxis/ "))
        assertEquals("Praxis", InboxFiles.cleanFolder(" "))
        for (bad in listOf("../outside", ".obsidian", "a:b", "a\\b", "x/../y")) assertNull(bad, InboxFiles.cleanFolder(bad))
    }

    @Test fun widgetFileAndResults() {
        val text = InboxFiles.widget("w-1", "Today \"now\"", "not done\nhappening today\n")
        assertTrue(text.startsWith("---\npraxis: widget\nid: w-1\ntitle: \"Today \\\"now\\\"\"\n---\n"))
        assertTrue(text.endsWith("```praxis\nnot done\nhappening today\n```\n"))
        val withWidgets = note.replace("\"settings\":", "\"widgets\": { \"w-1\": { \"title\": \"Today\", \"groups\": [ { \"rows\": [ { \"title\": \"Call\" } ] } ], \"matched\": 1 } },\n  \"settings\":")
        val data = RemindersNote.read(withWidgets)
        assertNotNull(data)
        val w = org.json.JSONObject(data!!.extras).optJSONObject("widgets")?.optJSONObject("w-1")
        assertEquals(1, w?.optInt("matched"))
        assertEquals("Call", w?.optJSONArray("groups")?.optJSONObject(0)?.optJSONArray("rows")?.optJSONObject(0)?.optString("title"))
    }

    @Test
    fun listWaitsForItsNewQuery() {
        val cfg = org.json.JSONObject().put("id", "w-1").put("query", "not done\nhappens today\ngroup by priority")
        assertTrue("not run yet", ListQuery.pending(cfg, null))
        val old = org.json.JSONObject().put("query", "not done\nhappens today")
        assertTrue("results for the old query", ListQuery.pending(cfg, old))
        val now = org.json.JSONObject().put("query", "  not done\r\n\nhappens today \ngroup by priority\n")
        assertFalse("same query, other spacing", ListQuery.pending(cfg, now))
        assertFalse("no list set up", ListQuery.pending(null, null))
        assertEquals("not done, happens today, group by priority", ListQuery.summary(cfg.optString("query")))
    }
}
