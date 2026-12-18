package com.cerniera.nodo

import android.content.Context
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Tenuta ("hold; grip", 18 Dec 2026): a knot's weight decides how firmly it holds you.
 *
 *  - **Light** speaks once, when it comes due.
 *  - **Firm** comes back once, 15 minutes later, if it was swiped away or left.
 *  - **Tight** comes back after 15 minutes, then 30, then every hour, until it is tied off or moved.
 *    Between 22:00 and 07:00 it waits for the morning, unless it was tied for that same night.
 *
 * Late Tight knots share one return: the freshest of them sets the pace and the rest come with it,
 * so three of them never mean three buzzes.
 *
 * What each late knot has said is kept apart from the knots themselves, keyed to the time it was
 * due. Move the knot and its record no longer fits, so it starts afresh without anyone clearing it.
 */
object Tenuta {
    /** A knot due at [due] last spoke at [said] and has come back [count] times since it came due. */
    class Hold(val due: Long, val said: Long, val count: Int)

    /** The next return: when, and which knots speak together. */
    class Plan(val at: Long, val ids: Set<Int>)

    private const val LAST = 60 * MIN
    /** Returns this close together become one. */
    private const val TOGETHER = 5 * MIN
    /** A return later than this was held up (the phone off, or asleep): the hour it is now decides. */
    private const val STALE = 10 * MIN
    private val NIGHT: LocalTime = LocalTime.of(22, 0)
    private val MORNING: LocalTime = LocalTime.of(7, 0)

    /** How long a Tight knot waits after its [count]th return. Firm waits the first of these, once. */
    fun gap(count: Int): Long = when (count) { 0 -> 15 * MIN; 1 -> 30 * MIN; else -> LAST }

    // ---- The rules, with no phone in them (TenutaTest) -----------------------------------------

    private fun zdt(t: Long, z: ZoneId) = ZonedDateTime.ofInstant(Instant.ofEpochMilli(t), z)

    /** The night [t] falls in, named by the day it began, or null by day. */
    fun nightOf(t: Long, z: ZoneId = ZoneId.systemDefault()): LocalDate? {
        val d = zdt(t, z)
        return when {
            d.toLocalTime() >= NIGHT -> d.toLocalDate()
            d.toLocalTime() < MORNING -> d.toLocalDate().minusDays(1)
            else -> null
        }
    }

    private fun morningAfter(night: LocalDate, z: ZoneId) = night.plusDays(1).atTime(MORNING).atZone(z).toInstant().toEpochMilli()

    /** The record that still fits [k]: it is late, and hasn't moved since it spoke. */
    fun of(k: Knot, holds: Map<Int, Hold>, now: Long): Hold? =
        holds[k.id]?.takeIf { it.due == k.due && k.done == null && k.cue == null && !k.pending && k.due <= now }

    private fun firmAt(k: Knot, h: Hold?): Long? = if (k.weight == 2 && h != null && h.count == 0) h.said + gap(0) else null

    private fun pace(hs: Collection<Hold>, now: Long): Long {
        val at = hs.maxOf { it.said } + gap(hs.minOf { it.count })
        return if (now - at > STALE) now else at
    }

    /** The Tight knots' shared return. */
    private fun tight(knots: List<Knot>, holds: Map<Int, Hold>, now: Long, z: ZoneId): Plan? {
        val all = knots.filter { it.weight == 3 }.mapNotNull { k -> of(k, holds, now)?.let { k to it } }
        if (all.isEmpty()) return null
        val everyone = all.map { it.first.id }.toSet()
        val at = pace(all.map { it.second }, now)
        val night = nightOf(at, z) ?: return Plan(at, everyone)
        val morning = morningAfter(night, z)
        // Only what was tied for this same night may speak during it, at its own pace
        val own = all.filter { nightOf(it.first.due, z) == night }
        if (own.isNotEmpty()) {
            val t = pace(own.map { it.second }, now)
            if (t < morning) return Plan(t, own.map { it.first.id }.toSet())
        }
        return Plan(morning, everyone)
    }

    /** What speaks next, and when; null when nothing is waiting to come back. */
    fun plan(knots: List<Knot>, holds: Map<Int, Hold>, now: Long, z: ZoneId = ZoneId.systemDefault()): Plan? {
        val t = tight(knots, holds, now, z)
        val firm = knots.mapNotNull { k -> firmAt(k, of(k, holds, now))?.let { k.id to it } }
        val at = listOfNotNull(t?.at, firm.minOfOrNull { it.second }).minOrNull() ?: return null
        val reach = maxOf(at, now) + TOGETHER
        val ids = firm.filter { it.second <= reach }.map { it.first }.toMutableSet()
        // A Tight return never joins early across the edge of the night it is waiting out
        if (t != null && (t.at <= at || (t.at <= reach && nightOf(at, z) == nightOf(t.at, z)))) ids += t.ids
        return Plan(at, ids)
    }

    /** When [k] comes back, for the line beside its overdue time; null if it won't. */
    fun next(k: Knot, knots: List<Knot>, holds: Map<Int, Hold>, now: Long, z: ZoneId = ZoneId.systemDefault()): Long? {
        val h = of(k, holds, now) ?: return null
        return when (k.weight) {
            2 -> firmAt(k, h)
            3 -> tight(knots, holds, now, z)?.let { if (k.id in it.ids) it.at else nightOf(it.at, z)?.let { n -> morningAfter(n, z) } }
            else -> null
        }?.takeIf { it > now }
    }

    /** How far a knot has been drawn against the crease by its returns, 0 to 1 (full at the fourth). */
    fun pull(k: Knot, holds: Map<Int, Hold>, now: Long): Float = (of(k, holds, now)?.count ?: 0).coerceIn(0, 4) / 4f

    /** Late knots that never spoke, or were moved to a time already gone. */
    fun unspoken(knots: List<Knot>, holds: Map<Int, Hold>, now: Long): List<Knot> =
        knots.filter { it.done == null && it.cue == null && !it.pending && it.due <= now && of(it, holds, now) == null }

    // ---- In words ------------------------------------------------------------------------------

    /** One quiet line under the Weight choice. */
    fun words(weight: Int) = when (weight) {
        3 -> "Keeps coming back until you tie it off or move it"
        2 -> "Comes back once, 15 minutes later, if you ignore it"
        else -> "Speaks once"
    }

    /** " · back 17:10", after an overdue time, or nothing. */
    fun tail(at: Long?, z: ZoneId = ZoneId.systemDefault()) = if (at == null) "" else " · back " + Words.hm(at, z)

    /** "2 knots came due while the phone was off". */
    fun missedTitle(n: Int, off: Boolean) = "$n knots came due" + if (off) " while the phone was off" else ""

    // ---- Kept on the phone ---------------------------------------------------------------------

    private const val KEY = "holds"
    private const val BEGUN = "tenuta"
    @Volatile private var cache: Map<Int, Hold>? = null

    /** Every knot's record. Read once, then kept in memory: the thread asks for it on every frame. */
    fun holds(c: Context): Map<Int, Hold> = cache ?: runCatching {
        val o = JSONObject(Store.store(c).getString(KEY, "{}")!!)
        o.keys().asSequence().associate { id -> o.getJSONObject(id).let { id.toInt() to Hold(it.getLong("due"), it.getLong("said"), it.getInt("count")) } }
    }.getOrDefault(emptyMap()).also { cache = it }

    @Synchronized private fun put(c: Context, m: Map<Int, Hold>) {
        cache = m
        val o = JSONObject()
        m.forEach { (id, h) -> o.put("$id", JSONObject().put("due", h.due).put("said", h.said).put("count", h.count)) }
        Store.store(c).edit().putString(KEY, o.toString()).apply()
    }

    /** [ks] have just spoken (or, with [count], start from that many returns). */
    @Synchronized fun said(c: Context, ks: List<Knot>, now: Long = System.currentTimeMillis(), count: (Knot, Hold?) -> Int = { _, _ -> 0 }) {
        if (ks.isEmpty()) return
        val m = holds(c)
        put(c, m + ks.associate { it.id to Hold(it.due, now, count(it, of(it, m, now))) })
    }

    /** They have come back once more. */
    fun returned(c: Context, ks: List<Knot>, now: Long) = said(c, ks, now) { _, h -> (h?.count ?: 0) + 1 }

    /** Drops the records of knots that are gone, done or moved. */
    @Synchronized fun tidy(c: Context, knots: List<Knot>, now: Long) {
        val m = holds(c); val by = knots.associateBy { it.id }
        val keep = m.filter { (id, _) -> by[id]?.let { of(it, m, now) } != null }
        if (keep.size != m.size) put(c, keep)
    }

    /**
     * True the first time Nodo runs with Tenuta, which installs overnight: knots already late then
     * are taken as having spoken, so nothing old wakes the house.
     */
    fun begins(c: Context): Boolean {
        if (Store.store(c).contains(BEGUN)) return false
        Store.store(c).edit().putLong(BEGUN, System.currentTimeMillis()).apply()
        return true
    }
    fun begun(c: Context) = Store.store(c).contains(BEGUN)

    /** Test only: every record made [mins] older, with [count] returns behind it when given. */
    fun age(c: Context, mins: Int, count: Int?) =
        put(c, holds(c).mapValues { (_, h) -> Hold(h.due, h.said - mins * MIN, count ?: h.count) })
}
