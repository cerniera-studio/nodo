package com.cerniera.nodo

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Nodo's words: reading a time out of what you type ("Friday 9 call the bank") and saying when a
 * knot is due ("In 40 min", "Tomorrow 09:00"). All on the phone, no model and no network.
 */
object Words {
    private val DN = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val MN = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /**
     * [repeat] is a repeat read from the words ("every month", "every Tue and Thu"), or null. A
     * monthly or yearly one comes without its day: the caller keeps the knot's own (Knot.repeatFor).
     */
    class Parsed(val text: String, val due: Long?, val repeat: String? = null)

    private fun zdt(t: Long, z: ZoneId) = ZonedDateTime.ofInstant(Instant.ofEpochMilli(t), z)
    fun dayStart(t: Long, z: ZoneId = ZoneId.systemDefault()) = zdt(t, z).toLocalDate().atStartOfDay(z).toInstant().toEpochMilli()
    fun hm(t: Long, z: ZoneId = ZoneId.systemDefault()) = zdt(t, z).let { "%02d:%02d".format(it.hour, it.minute) }
    fun dayName(t: Long, z: ZoneId = ZoneId.systemDefault()) = DN[zdt(t, z).dayOfWeek.value - 1]
    fun dateLine(t: Long, z: ZoneId = ZoneId.systemDefault()) = zdt(t, z).let { "${DN[it.dayOfWeek.value - 1]} ${it.dayOfMonth} ${MN[it.monthValue - 1]}" }

    /** When a knot is due (or was done), as a short line under its words. */
    fun whenLine(k: Knot, now: Long, z: ZoneId = ZoneId.systemDefault()): String {
        if (k.done == null) k.cue?.let { return Knot.cueLine(it) }
        k.done?.let { d -> return "Done " + (if (dayStart(d, z) == dayStart(now, z)) hm(d, z) else dayName(d, z) + " " + hm(d, z)) }
        val d = k.due - now
        if (d < 0) {
            val a = -d
            return when {
                a < HOUR -> "${maxOf(1, Math.round(a / MIN.toDouble()).toInt())} min overdue"
                a < DAY -> "${Math.round(a / HOUR.toDouble())} h overdue"
                else -> "Overdue since ${dayName(k.due, z)}"
            }
        }
        if (d < HOUR) return "In ${maxOf(1, Math.round(d / MIN.toDouble()).toInt())} min"
        val days = ChronoUnit.DAYS.between(zdt(now, z).toLocalDate(), zdt(k.due, z).toLocalDate())
        return when {
            days == 0L -> "Today ${hm(k.due, z)}"
            days == 1L -> "Tomorrow ${hm(k.due, z)}"
            days < 7 -> "${dayName(k.due, z)} ${hm(k.due, z)}"
            else -> "${dateLine(k.due, z)} · ${hm(k.due, z)}"
        }
    }

    private val I = RegexOption.IGNORE_CASE

    /**
     * A moment in the words, Fluido (18 Nov 2026): "when I'm home, water the plants" or "next time I
     * open Spotify add the album". Rules only; the phone's model can take over later, with these as
     * the fallback. [app] is the app's name as typed, for the activity to find among installed apps.
     */
    class Cued(val text: String, val home: Boolean, val app: String?)

    private val HOME_RE = Regex("""(?:^|\s|,)(?:when|once|as\s+soon\s+as)\s+(?:i'm|i\s+am|i\s+get|i\s+arrive|i'm\s+back|i\s+get\s+back)\s+(?:back\s+)?home\b|(?:^|\s|,)(?:when|once)\s+i\s+get\s+in\b|(?:^|\s|,)(?:when|once)\s+(?:back\s+)?home\b""", I)
    private val APP_RE = Regex("""(?:^|\s|,)(?:when|next\s+time|the\s+next\s+time|whenever)\s+i(?:'m|\s+am)?\s+(?:open|opening|in|on|use|using|go\s+(?:in)?to)\s+([\w+.&'-]+(?-i:\s+[A-Z][\w+.&'-]*)?)""", I)

    fun cue(raw: String): Cued {
        var s = raw.trim()
        var home = false; var app: String? = null
        HOME_RE.find(s)?.let { m -> home = true; s = s.removeRange(m.range) }
        if (!home) APP_RE.find(s)?.let { m -> app = m.groupValues[1].trim(); s = s.removeRange(m.range) }
        if (!home && app == null) return Cued(raw, false, null)
        // Tidy the joins the cue leaves behind: "water the plants", not ", water the plants"
        s = s.replace(Regex("""^[\s,:;-]+|[\s,:;-]+$"""), "").replace(Regex("""\s{2,}"""), " ").replace(Regex("""^(to|then)\s+""", I), "")
        return Cued(if (s.isEmpty()) "" else s[0].uppercase() + s.substring(1), home, app)
    }

    /**
     * Reads a time out of [raw] and returns the words left over. A date with no time is 09:00; a time
     * already past today is tomorrow's; 1 to 7 without am or pm reads as the afternoon. No time at
     * all leaves [Parsed.due] null, so the knot stays where it was tied.
     */
    fun parse(raw: String, now: Long, z: ZoneId = ZoneId.systemDefault()): Parsed {
        var s = " " + raw.trim() + " "
        val n = zdt(now, z)
        var date: LocalDate? = null
        var h: Int? = null
        var m = 0
        var rel: Long? = null
        fun cut(re: Regex): MatchResult? = re.find(s)?.also { s = s.replaceRange(it.range, " ") }
        fun ampm(hour: Int, mer: String?): Int = if (mer == null) hour else hour % 12 + (if (mer.lowercase() == "pm") 12 else 0)

        cut(Regex("""\sin\s+(\d+|an?|half an?)\s*(min(?:ute)?s?|m|hours?|hrs?|h|days?|d|weeks?|w)\b""", I))?.let { r ->
            val qs = r.groupValues[1].lowercase()
            val q = if (qs.startsWith("half")) 0.5 else if (qs == "a" || qs == "an") 1.0 else qs.toDouble()
            val unit = when (r.groupValues[2].lowercase()[0]) { 'm' -> MIN; 'h' -> HOUR; 'd' -> DAY; else -> 7 * DAY }
            rel = (q * unit).toLong()
        }
        val wd = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
        var r: MatchResult?

        // ---- Ricorrenza (11 Dec 2026): repeats in the words ---------------------------------
        var repeat: String? = null
        var dom: Int? = null
        val dayWord = """(?:sun|mon|tue|tues|wed|thu|thur|thurs|fri|sat)(?:day|nesday|rsday|urday|sday)?s?"""
        // "every Tuesday and Thursday", "on Mondays", "every mon, wed & fri": one day is weekly, more
        // are chosen days. The phrase gives way to its first coming day, so "every Friday 9" still
        // reads its hour. A single "on Friday" is a date, not a repeat, and is left alone.
        r = Regex("""\s(every|each|on)\s+($dayWord(?:\s*(?:,|and|&|\+)?\s*$dayWord)*)\b""", I).find(s)
        if (r != null) {
            val tokens = Regex(dayWord, I).findAll(r.groupValues[2]).map { it.value.lowercase() }.toList()
            val names = tokens.map { wd.indexOf(it.take(3)) + 1 }.filter { it > 0 }.toSortedSet()
            val meant = r.groupValues[1].lowercase() != "on" || names.size > 1 || tokens.any { it.endsWith("days") }
            if (meant && names.isNotEmpty()) {
                repeat = if (names.size == 1) Knot.WEEKLY else Knot.daysOf(names)
                val today = n.dayOfWeek.value
                // TemporalAdjusters.next below never lands on today, so neither does the first turn
                val first = names.minByOrNull { (it - today + 6) % 7 }!!
                s = s.replaceRange(r.range, " " + wd[first - 1] + " ")
            }
        }
        if (repeat == null) {
            val forms = listOf(
                Knot.FORTNIGHTLY to """\s(?:every|each)\s+(?:2|two|other|second)\s+weeks?\b|\s(?:fortnightly|bi-?weekly)\s*$""",
                Knot.WEEKDAYS to """\s(?:every|each)\s+(?:week\s*day|weekday)s?\b|\son\s+weekdays\b""",
                Knot.DAILY to """\s(?:every|each)\s+(?:single\s+)?day\b|\severy\s*day\b|\sdaily\s*$""",
                Knot.WEEKLY to """\s(?:every|each)\s+week\b|\sweekly\s*$""",
                Knot.MONTHLY to """\s(?:every|each)\s+month\b|\smonthly\s*$""",
                Knot.YEARLY to """\s(?:every|each)\s+year\b|\s(?:yearly|annually)\s*$""",
            )
            for ((kind, re) in forms) if (cut(Regex(re, I)) != null) { repeat = kind; break }
        }
        // A day of the month: "on the 1st", "every 15th", "the 1st of every month" (repeats monthly)
        val ofMonth = """(?!\s+(?:of\s+)?(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec))"""
        r = cut(Regex("""\s(?:on\s+)?(every|each|the)\s+(\d{1,2})(?:st|nd|rd|th)\b$ofMonth(\s+of(?:\s+(?:every|each|the)\s+month)?\b)?""", I))
        if (r != null) {
            val d = r.groupValues[2].toInt()
            if (d in 1..31) {
                dom = d
                if (r.groupValues[1].lowercase() != "the" || r.groupValues[3].contains("month", true)) repeat = Knot.MONTHLY
            }
        }
        if (repeat == Knot.MONTHLY && r == null) cut(Regex("""\s+on\s*$""", I))
        r = if (dom != null) null else cut(Regex("""\s(today|tonight|tomorrow|tmrw)\b""", I))
        if (dom != null) {
            // The next such day still to come (today counts until the time passes), on a short month its last day
            fun on(m: LocalDate) = m.withDayOfMonth(minOf(dom!!, m.lengthOfMonth()))
            val thisMonth = on(n.toLocalDate().withDayOfMonth(1))
            date = if (thisMonth.isBefore(n.toLocalDate())) on(n.toLocalDate().withDayOfMonth(1).plusMonths(1)) else thisMonth
        } else if (r != null) {
            val w = r.groupValues[1].lowercase()
            date = n.toLocalDate().let { if (w.startsWith("tom") || w == "tmrw") it.plusDays(1) else it }
            if (w == "tonight") h = 19
        } else {
            r = cut(Regex("""\snext\s+week\b""", I))
            if (r != null) date = n.toLocalDate().with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            else {
                r = cut(Regex("""\s(?:on\s+)?(next\s+)?(sun|mon|tue|tues|wed|thu|thur|thurs|fri|sat)(?:day|nesday|rsday|urday|sday)?\b""", I))
                if (r != null) {
                    val want = DayOfWeek.of(wd.indexOf(r.groupValues[2].lowercase().take(3)) + 1)
                    var d = n.toLocalDate().with(TemporalAdjusters.next(want))
                    if (r.groupValues[1].isNotEmpty()) d = d.plusWeeks(1)
                    date = d
                    // "Friday 9": a bare hour straight after the day
                    val t = Regex("""^\s*(\d{1,2})(?:[:.](\d{2}))?\s*(am|pm)?\b""", I).find(s)
                    if (t != null && !Regex("""^\s*\d{1,2}\s*(min|h|d|w)""", I).containsMatchIn(s)) {
                        s = s.replaceRange(t.range, " ")
                        var hh = t.groupValues[1].toInt()
                        m = t.groupValues[2].takeIf { it.isNotEmpty() }?.toInt() ?: 0
                        val mer = t.groupValues[3].takeIf { it.isNotEmpty() }
                        hh = if (mer != null) ampm(hh, mer) else if (hh <= 7) hh + 12 else hh
                        h = hh
                    }
                } else {
                    r = cut(Regex("""\s(?:on\s+)?(\d{1,2})(?:st|nd|rd|th)?\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\b""", I))
                    if (r != null) {
                        val month = MN.indexOfFirst { it.equals(r.groupValues[2], true) } + 1
                        var d = runCatching { LocalDate.of(n.year, month, r.groupValues[1].toInt()) }.getOrNull()
                        if (d != null && d.isBefore(n.toLocalDate())) d = d.plusYears(1)
                        date = d
                    }
                }
            }
        }
        if (h == null) {
            r = cut(Regex("""\s(?:at\s+)?(\d{1,2})[:.](\d{2})\s*(am|pm)?\b""", I))
            if (r != null) { h = ampm(r.groupValues[1].toInt(), r.groupValues[3].takeIf { it.isNotEmpty() }); m = r.groupValues[2].toInt() }
            else {
                r = cut(Regex("""\s(?:at\s+)?(\d{1,2})\s*(am|pm)\b""", I))
                if (r != null) h = ampm(r.groupValues[1].toInt(), r.groupValues[2])
                else {
                    r = cut(Regex("""\sat\s+(\d{1,2})\b""", I))
                    if (r != null) { val hh = r.groupValues[1].toInt(); h = if (hh <= 7) hh + 12 else hh }
                    else if (cut(Regex("""\s(noon|midday)\b""", I)) != null) h = 12
                    else {
                        r = cut(Regex("""\s(this\s+)?(morning|afternoon|evening)\b""", I))
                        if (r != null) h = mapOf("morning" to 9, "afternoon" to 14, "evening" to 18)[r.groupValues[2].lowercase()]
                    }
                }
            }
        }
        // The repeat said last, once the time is gone: "pay rent monthly 9am"
        if (repeat == null) {
            for ((kind, re) in listOf(Knot.FORTNIGHTLY to """\s(?:fortnightly|bi-?weekly)\s*$""", Knot.DAILY to """\sdaily\s*$""",
                    Knot.WEEKLY to """\sweekly\s*$""", Knot.MONTHLY to """\smonthly\s*$""", Knot.YEARLY to """\s(?:yearly|annually)\s*$"""))
                if (cut(Regex(re, I)) != null) { repeat = kind; break }
        }
        val hour = h?.coerceIn(0, 23)
        val due: Long? = when {
            rel != null -> now + rel!!
            date != null -> date!!.atTime(LocalTime.of(hour ?: 9, if (hour != null) m.coerceIn(0, 59) else 0)).atZone(z)
                // A day of this month whose time has passed today: the next month's
                .let { if (dom != null && !it.isAfter(n)) date!!.withDayOfMonth(1).plusMonths(1).let { nm -> nm.withDayOfMonth(minOf(dom!!, nm.lengthOfMonth())) }
                    .atTime(LocalTime.of(hour ?: 9, if (hour != null) m.coerceIn(0, 59) else 0)).atZone(z) else it }
                .toInstant().toEpochMilli()
            hour != null -> {
                var t = n.toLocalDate().atTime(LocalTime.of(hour, m.coerceIn(0, 59))).atZone(z)
                if (!t.isAfter(n)) t = t.plusDays(1)
                t.toInstant().toEpochMilli()
            }
            else -> null
        }
        // Weekdays or chosen days given only a time: the first turn waits for one of those days
        val onDays = repeat?.let { Knot.days(it) }.orEmpty()
        val first = if (due != null && onDays.isNotEmpty()) {
            var t = zdt(due, z); while (t.dayOfWeek.value !in onDays) t = t.plusDays(1); t.toInstant().toEpochMilli()
        } else due
        val text = s.replace(Regex("""\s+(at|on|by)\s*$""", I), " ").replace(Regex("""^\s*(at|on|by)\s+""", I), " ")
            .replace(Regex("""\s{2,}"""), " ").trim()
        return Parsed(if (text.isEmpty()) "" else text[0].uppercase() + text.substring(1), first, repeat)
    }
}
