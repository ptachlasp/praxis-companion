package com.ptachlasp.praxis.companion

import android.content.Context
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptSandbox
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Runs Praxis's list code (assets/lists.js, from web/lists.ts). Takes and gives JSON as text. */
interface ListEngine {
    /** Opens the engine for one piece of work; `call` runs one of the functions in `PraxisLists`. */
    fun <T> use(context: Context, work: (call: (function: String, input: String) -> String) -> T): T

    /** This phone can't run the code at all (not just this time). */
    class Unsupported : Exception()
}

/**
 * Android's JavaScriptEngine (0.3.0): the phone's own WebView code in a separate process, with no page
 * and nothing it can reach. Made for background work; it's closed again after each run.
 */
object SandboxEngine : ListEngine {
    private const val START_SECONDS = 20L
    private const val CALL_SECONDS = 90L

    /** Times the waits above, for a test on a slow emulated phone. */
    var patience = 1L

    override fun <T> use(context: Context, work: (call: (String, String) -> String) -> T): T {
        if (!JavaScriptSandbox.isSupported()) throw ListEngine.Unsupported()
        val code = context.assets.open("lists.js").use { it.readBytes().toString(Charsets.UTF_8) }
        val sandbox = JavaScriptSandbox.createConnectedInstanceAsync(context.applicationContext).get(START_SECONDS * patience, TimeUnit.SECONDS)
        return sandbox.use {
            // Without this, a vault's worth of text can't be handed over in one go.
            if (!sandbox.isFeatureSupported(JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT)) throw ListEngine.Unsupported()
            sandbox.createIsolate(IsolateStartupParameters()).use { isolate ->
                val loaded = isolate.evaluateJavaScriptAsync("$code\n;typeof PraxisLists").get(START_SECONDS * patience, TimeUnit.SECONDS)
                check(loaded == "object") { "lists.js didn't load: $loaded" }
                work { function, input ->
                    isolate.evaluateJavaScriptAsync("PraxisLists.$function(${JSONObject.quote(input)})").get(CALL_SECONDS * patience, TimeUnit.SECONDS)
                }
            }
        }
    }
}
