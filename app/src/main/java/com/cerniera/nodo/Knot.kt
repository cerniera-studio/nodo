package com.cerniera.nodo

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * A knot on the thread: one thing to remember. [due] and [done] are epoch milliseconds.
 * [weight] is 1 (Light), 2 (Firm) or 3 (Tight, a double knot). [repeat] is one of the repeats
 * below; marking a repeating knot done ties a fresh one at its next turn.
 */
class Knot(
    var id: Int,
    var text: String,
    var due: Long,
    var weight: Int = 1,
    var done: Long? = null,
    var repeat: String = NONE,
    /** Tied but not yet named: a new knot waiting for its words. Never stored. */
    var pending: Boolean = false,
    /**
     * Fluido (18 Nov 2026): a knot that waits for a moment rather than a time. [HOME] ("when I'm
     * home"), "app:<package>|<name>" ("when I open Spotify"), or [UNFOLD] ("when I unfold", Spiegato,
     * 31 Dec 2026: the phone opened after [Cues.A_WHILE] folded). It unties itself when that moment
     * comes, and becomes an ordinary knot at now. Null: a knot in time.
     */
    var cue: String? = null,
) {
    val open get() = done == null
    val waiting get() = done == null && cue != null
    fun late(now: Long) = done == null && cue == null && due < now

    companion object {
        const val HOME = "home"
        const val UNFOLD = "unfold"
        fun app(pkg: String, name: String) = "app:$pkg|$name"
        /** The package an app cue waits for, or null. */
        fun appOf(cue: String?) = cue?.takeIf { it.startsWith("app:") }?.removePrefix("app:")?.substringBefore('|')
        /** "When you're home", "When you next unfold", "When you open Spotify". */
        fun cueLine(cue: String) = when (cue) { HOME -> "When you're home"; UNFOLD -> "When you next unfold"; else -> "When you open " + cue.substringAfter('|') }
        /** The same moment once it has come, for the notification. */
        fun cueCame(cue: String) = when (cue) { HOME -> "You're home"; UNFOLD -> "You've unfolded"; else -> "Opened " + cue.substringAfter('|') }

        /*
         * Repeats. Stored as one word, with what it needs after a colon:
         *   none · daily · weekdays · weekly · fortnightly
         *   monthly:<day of month>   "monthly:31" lands on the 31st, or the month's last day when shorter
         *   yearly:<month>-<day>     "yearly:2-29" lands on 29 Feb, or 28 Feb outside leap years
         *   days:<ISO days>          "days:135" is Monday, Wednesday and Friday
         * The day kept in monthly and yearly is the one the knot was first set to, so a knot on the
         * 31st that falls on 30 Nov goes back to 31 Dec rather than drifting to the 30th for good.
         * Ricorrenza (11 Dec 2026) added fortnightly, monthly, yearly and days; "weekdays" stays as
         * written for knots tied before it, and reads as days:12345.
         */
        const val NONE = "none"
        const val DAILY = "daily"
        const val WEEKDAYS = "weekdays"
        const val WEEKLY = "weekly"
        const val FORTNIGHTLY = "fortnightly"
        const val MONTHLY = "monthly"
        const val YEARLY = "yearly"
        const val DAYS = "days"

        /** The kinds offered in a knot's detail, in order. */
        val KINDS = listOf(NONE, DAILY, WEEKDAYS, WEEKLY, FORTNIGHTLY, MONTHLY, YEARLY, DAYS)
        val KIND_NAMES = listOf("Once", "Daily", "Mon–Fri", "Weekly", "Every 2 weeks", "Monthly", "Yearly", "Days")

        fun kind(repeat: String) = repeat.substringBefore(':')

        /** The ISO days (1 Monday … 7 Sunday) a repeat falls on, for weekdays and chosen days. */
        fun days(repeat: String): Set<Int> = when (kind(repeat)) {
            WEEKDAYS -> (1..5).toSet()
            DAYS -> repeat.substringAfter(':', "").mapNotNull { it.digitToIntOrNull()?.takeIf { d -> d in 1..7 } }.toSet()
            else -> emptySet()
        }

        /** A repeat of [kind] for a knot due at [due]: monthly and yearly keep its day; days start on its weekday. */
        fun repeatFor(kind: String, due: Long, zone: ZoneId = ZoneId.systemDefault()): String {
            val d = ZonedDateTime.ofInstant(Instant.ofEpochMilli(due), zone)
            return when (kind) {
                MONTHLY -> "$MONTHLY:${d.dayOfMonth}"
                YEARLY -> "$YEARLY:${d.monthValue}-${d.dayOfMonth}"
                DAYS -> daysOf(setOf(d.dayOfWeek.value))
                else -> kind
            }
        }

        /** Chosen days as a repeat: none chosen is no repeat; all five weekdays is Mon–Fri; all seven is daily. */
        fun daysOf(set: Set<Int>): String = when {
            set.isEmpty() -> NONE
            set == (1..7).toSet() -> DAILY
            set == (1..5).toSet() -> WEEKDAYS
            else -> DAYS + ":" + set.sorted().joinToString("")
        }

        private fun lastDay(d: ZonedDateTime) = d.toLocalDate().lengthOfMonth()

        /** The next turn of a repeating knot after [due], later than [now]. */
        fun nextTurn(due: Long, repeat: String, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
            val kind = kind(repeat)
            if (kind == NONE) return null
            val start = ZonedDateTime.ofInstant(Instant.ofEpochMilli(due), zone)
            val arg = repeat.substringAfter(':', "")
            val on = days(repeat)
            if ((kind == WEEKDAYS || kind == DAYS) && on.isEmpty()) return null
            var d = start
            var turns = 0L
            do {
                turns++
                d = when (kind) {
                    DAILY -> d.plusDays(1)
                    WEEKLY -> d.plusWeeks(1)
                    FORTNIGHTLY -> d.plusWeeks(2)
                    // Counted from the start each time, so a short month never shifts the day kept
                    MONTHLY -> {
                        val day = arg.toIntOrNull() ?: start.dayOfMonth
                        val m = start.plusMonths(turns).withDayOfMonth(1)
                        m.withDayOfMonth(minOf(day, lastDay(m)))
                    }
                    YEARLY -> {
                        val (mo, day) = arg.split('-').let { (it.getOrNull(0)?.toIntOrNull() ?: start.monthValue) to (it.getOrNull(1)?.toIntOrNull() ?: start.dayOfMonth) }
                        val y = start.plusYears(turns).withDayOfMonth(1).withMonth(mo.coerceIn(1, 12))
                        y.withDayOfMonth(minOf(day, lastDay(y)))
                    }
                    WEEKDAYS, DAYS -> { var n = d.plusDays(1); while (n.dayOfWeek.value !in on) n = n.plusDays(1); n }
                    else -> return null
                }
            } while (d.toInstant().toEpochMilli() <= now && turns < 100_000)
            return d.toInstant().toEpochMilli()
        }

        private val DN = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        private val MN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        private fun ordinal(n: Int) = "$n" + if (n in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

        /** The repeat in words, for the detail: "Every month on the 31st", "Every Mon, Wed and Fri". */
        fun repeatLine(repeat: String): String? {
            val arg = repeat.substringAfter(':', "")
            return when (kind(repeat)) {
                DAILY -> "Every day"
                WEEKDAYS -> "Every Mon to Fri"
                WEEKLY -> "Every week"
                FORTNIGHTLY -> "Every 2 weeks"
                MONTHLY -> arg.toIntOrNull()?.let { "Every month on the ${ordinal(it)}" + (if (it > 28) ", or its last day" else "") } ?: "Every month"
                YEARLY -> arg.split('-').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 }
                    ?.let { (m, d) -> "Every year on $d ${MN[(m - 1).coerceIn(0, 11)]}" + (if (m == 2 && d == 29) ", or 28 Feb" else "") } ?: "Every year"
                DAYS -> days(repeat).sorted().map { DN[it - 1] }.let { if (it.size > 1) "Every " + it.dropLast(1).joinToString(", ") + " and " + it.last() else if (it.isNotEmpty()) "Every " + it[0] else null }
                else -> null
            }
        }
    }
}

/** Snaps a time to a sensible step: 5 minutes within two hours, 15 within a day, 30 beyond. */
fun snap(t: Long, now: Long): Long {
    val d = t - now
    val step = if (d < 2 * HOUR) 5 * MIN else if (d < DAY) 15 * MIN else 30 * MIN
    return Math.round(t.toDouble() / step).toLong() * step
}

const val MIN = 60_000L
const val HOUR = 60 * MIN
const val DAY = 24 * HOUR
