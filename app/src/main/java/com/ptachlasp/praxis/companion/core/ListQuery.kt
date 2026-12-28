package com.ptachlasp.praxis.companion.core

import org.json.JSONObject

/** A home-screen list's query against the results Praxis wrote for it (0.1.2). Pure. */
object ListQuery {
    /** A query as lines, without blank ones or spaces at the ends, for comparing. */
    fun normal(q: String?): String = q.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /** Waiting for Praxis: set up but not run yet, or changed here and the results are for the old query. */
    fun pending(cfg: JSONObject?, res: JSONObject?): Boolean =
        cfg != null && (res == null || normal(res.optString("query")) != normal(cfg.optString("query")))

    /** The query on one line, for under the list's title. */
    fun summary(q: String?): String = normal(q).replace("\n", ", ")
}
