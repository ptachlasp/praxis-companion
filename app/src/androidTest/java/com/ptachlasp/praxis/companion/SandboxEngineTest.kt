package com.ptachlasp.praxis.companion

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 0.3.0: assets/lists.js in Android's own JavaScriptEngine. Needs a phone or an emulator. */
@RunWith(AndroidJUnit4::class)
@org.junit.FixMethodOrder(org.junit.runners.MethodSorters.NAME_ASCENDING)
class SandboxEngineTest {
    /** The engine by itself, then lists.js loaded and called with next to nothing. */
    @Test fun aStarts() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue(androidx.javascriptengine.JavaScriptSandbox.isSupported())
        SandboxEngine.patience = 40
        androidx.javascriptengine.JavaScriptSandbox.createConnectedInstanceAsync(context).get(600, java.util.concurrent.TimeUnit.SECONDS).use { box ->
            box.createIsolate().use { assertEquals("ok", it.evaluateJavaScriptAsync("'o' + 'k'").get(600, java.util.concurrent.TimeUnit.SECONDS)) }
        }
        Log.i("PraxisTest", "the engine works")
        SandboxEngine.use(context) { assertEquals("[\"\"]", it("digest", """[{"path":"a.md","text":"words"}]""")) }
        Log.i("PraxisTest", "lists.js works")
    }

    @Test fun runsAListOverABigVault() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        SandboxEngine.patience = 40
        val t0 = System.currentTimeMillis()
        val words = "Some words about nothing much, to make the note as long as a real one. ".repeat(10)
        val rows = SandboxEngine.use(context) { call ->
            Log.i("PraxisTest", "engine ready in ${System.currentTimeMillis() - t0} ms")
            val t1 = System.currentTimeMillis()
            val notes = StringBuilder()
            var n = 0
            for (batch in (0 until 1000).chunked(50)) {
                val input = JSONArray()
                for (i in batch) input.put(JSONObject().put("path", "N$i.md").put("text", "---\ntags: [a]\n---\n$words\n- [ ] Café “task” $i 2026-12-28\n- [x] Done $i\n    - [ ] sub\n"))
                val got = JSONArray(call("digest", input.toString()))
                for ((k, i) in batch.withIndex()) notes.append(if (n++ == 0) "" else ",").append("[\"N$i.md\",").append(got.getString(k)).append("]")
            }
            Log.i("PraxisTest", "1,000 notes read in ${System.currentTimeMillis() - t1} ms, ${notes.length} characters")
            val t2 = System.currentTimeMillis()
            val rest = JSONObject().put("today", "2026-12-28").put("language", "en-GB").put("folder", "Praxis").put("paths", JSONArray()).put("inbox", JSONArray())
                .put("lists", JSONArray().put(JSONObject().put("id", "w").put("title", "T").put("query", "not done\nhappens today\nlimit 5"))).toString()
            val out = JSONObject(call("run", rest.dropLast(1) + ",\"notes\":[$notes]}"))
            Log.i("PraxisTest", "list run in ${System.currentTimeMillis() - t2} ms")
            assertEquals(3000, out.getInt("tasks"))
            out.getJSONObject("results").getJSONObject("w")
        }
        assertEquals(1000, rows.getInt("matched"))
        assertTrue(rows.toString(), "Café “task”" in rows.toString())
        // Again: closed properly the first time, so a second one can be opened.
        SandboxEngine.use(context) { it("digest", "[]") }.let { assertEquals("[]", it) }
    }
}
