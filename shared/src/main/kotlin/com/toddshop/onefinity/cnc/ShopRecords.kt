package com.toddshop.onefinity.cnc

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/*
 * Job history (GET /api/history) and maintenance (GET /api/maintenance) from Todd's firmware 3.3+.
 * Times from the controller are Unix seconds; run times and counters are seconds / hours as noted.
 */

data class JobRecord(
    val id: Int,
    val file: String,
    val kind: String,
    val start: Double,
    val end: Double?,
    val runTime: Double,
    val paused: Double,
    val estimate: Double?,
    /** finished, stopped, estop, interrupted or running */
    val outcome: String,
    val line: Int?,
)

data class HistorySpan(val jobs: Int, val seconds: Double)
data class HistoryTotals(val week: HistorySpan, val month: HistorySpan, val all: HistorySpan, val finished: Int)
data class JobHistoryPage(val total: Int, val jobs: List<JobRecord>, val totals: HistoryTotals?)

data class MaintTask(
    val id: Int,
    val name: String,
    /** motion or router */
    val counter: String,
    val hours: Double?,
    val days: Double?,
    val enabled: Boolean,
    val usedHours: Double,
    val daysSince: Double,
    /** 1.0 = due */
    val progress: Double,
    val due: Boolean,
    val snoozed: Boolean,
    /** Due, enabled and not snoozed: what the touchscreen badge counts. */
    val alert: Boolean,
)

data class MaintLogEntry(val name: String, val time: Double, val action: String, val note: String?)

data class MaintSummary(
    val motionHours: Double,
    val routerHours: Double,
    val jobs: Int,
    val tasks: List<MaintTask>,
    val due: Int,
    val log: List<MaintLogEntry>,
    val snoozeDays: List<Int>,
)

/** The controller answered 404: its firmware is older than the feature. */
class FeatureMissing(message: String) : Exception(message)

private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
private fun JsonObject.d(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull
private fun JsonObject.i(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }
private fun JsonObject.b(k: String) = (this[k] as? JsonPrimitive)?.let { it.booleanOrNull ?: (it.doubleOrNull?.let { d -> d != 0.0 }) } ?: false
private fun JsonElement?.obj() = this as? JsonObject

internal fun parseHistory(o: JsonObject): JobHistoryPage {
    val jobs = (o["jobs"] as? JsonArray)?.mapNotNull { el ->
        val j = el.obj() ?: return@mapNotNull null
        JobRecord(
            id = j.i("id") ?: 0, file = j.s("file") ?: "", kind = j.s("kind") ?: "job",
            start = j.d("start") ?: 0.0, end = j.d("end"), runTime = j.d("run_time") ?: 0.0,
            paused = j.d("paused") ?: 0.0, estimate = j.d("estimate"), outcome = j.s("outcome") ?: "",
            line = j.i("line"),
        )
    } ?: emptyList()
    val totals = o["totals"].obj()?.let { t ->
        fun span(k: String) = t[k].obj()?.let { HistorySpan(it.i("jobs") ?: 0, it.d("time") ?: 0.0) } ?: HistorySpan(0, 0.0)
        HistoryTotals(span("week"), span("month"), span("all"), t.i("finished") ?: 0)
    }
    return JobHistoryPage(o.i("total") ?: jobs.size, jobs, totals)
}

internal fun parseMaintenance(o: JsonObject): MaintSummary {
    val c = o["counters"].obj()
    val tasks = (o["tasks"] as? JsonArray)?.mapNotNull { el ->
        val t = el.obj() ?: return@mapNotNull null
        MaintTask(
            id = t.i("id") ?: return@mapNotNull null, name = t.s("name") ?: "", counter = t.s("counter") ?: "motion",
            hours = t.d("hours"), days = t.d("days"), enabled = t.b("enabled"),
            usedHours = t.d("used_hours") ?: 0.0, daysSince = t.d("days_since") ?: 0.0,
            progress = t.d("progress") ?: 0.0, due = t.b("due"), snoozed = t.b("snoozed"), alert = t.b("alert"),
        )
    } ?: emptyList()
    val log = (o["log"] as? JsonArray)?.mapNotNull { el ->
        val e = el.obj() ?: return@mapNotNull null
        MaintLogEntry(e.s("name") ?: "", e.d("time") ?: 0.0, e.s("action") ?: "", e.s("note"))
    } ?: emptyList()
    return MaintSummary(
        motionHours = c?.d("motion") ?: 0.0, routerHours = c?.d("router") ?: 0.0, jobs = c?.i("jobs") ?: 0,
        tasks = tasks, due = o.i("due") ?: tasks.count { it.alert }, log = log,
        snoozeDays = (o["snooze_days"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull } ?: listOf(1, 3, 7),
    )
}
