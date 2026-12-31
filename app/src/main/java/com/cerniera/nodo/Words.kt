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
     * [spans] is where the understood words sit in what was typed, so they can glow (Alla lettera).
     */
    class Parsed(val text: String, val due: Long?, val repeat: String? = null, val spans: List<IntRange> = emptyList())

    /** Everything read from a line: its words, its time or its moment ([cue], as [Knot.cue]), its repeat. */
    class Read(val text: String, val due: Long?, val cue: String?, val repeat: String?, val spans: List<IntRange>) {
        val understood get() = due != null || cue != null || repeat != null
    }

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
    class Cued(val text: String, val home: Boolean, val app: String?, val unfold: Boolean = false)

    private val HOME_RE = Regex("""(?:^|\s|,)(?:when|once|as\s+soon\s+as)\s+(?:i'm|i\s+am|i\s+get|i\s+arrive|i'm\s+back|i\s+get\s+back)\s+(?:back\s+)?home\b|(?:^|\s|,)(?:when|once)\s+i\s+get\s+in\b|(?:^|\s|,)(?:when|once)\s+(?:back\s+)?home\b""", I)
    private val APP_RE = Regex("""(?:^|\s|,)(?:when|next\s+time|the\s+next\s+time|whenever)\s+i(?:'m|\s+am)?\s+(?:open|opening|in|on|use|using|go\s+(?:in)?to)\s+([\w+.&'-]+(?-i:\s+[A-Z][\w+.&'-]*)?)""", I)

    /**
     * Spiegato (31 Dec 2026): "when I unfold", "next time I open the Fold", "at the next unfold". A
     * tablecloth is unfolded too, and a phone book opened, so neither counts.
     */
    private const val THINGS = "the|my|a|an|this|that|these|those|some|his|her|our|your|their"
    private const val PHONE = """(?:the|my)\s+(?:screen|fold(?!\s+(?:taskbar|motion|widgets)\b)|phone(?!\s+(?:app|apps|bill|box|case|contract|settings|book(?!\s+(?:$THINGS)))\b))"""
    private val UNFOLD_RE = Regex("""(?:^|\s|,)(?:(?:when|once|as\s+soon\s+as|whenever|(?:the\s+)?next\s+time)\s+i\s+(?:next\s+)?(?:unfold(?:\s+(?:it|$PHONE)|(?!\s+(?:$THINGS)\b))|open\s+(?:up\s+)?$PHONE)|(?:(?:on|at)\s+)?(?:the|my)\s+next\s+unfold)\b""", I)

    private class CueAt(val range: IntRange, val home: Boolean, val app: String?, val unfold: Boolean = false)
    private fun cueAt(typed: String): CueAt? {
        // Some keyboards curl the apostrophe in "I'm"
        val raw = typed.replace('’', '\'')
        return HOME_RE.find(raw)?.let { CueAt(it.range, true, null) }
            ?: UNFOLD_RE.find(raw)?.let { CueAt(it.range, false, null, unfold = true) }
            ?: APP_RE.find(raw)?.let { CueAt(it.range, false, it.groupValues[1].trim()) }
    }

    // Tidy the joins a moment leaves behind: "water the plants", not ", water the plants"
    private fun tidy(t: String): String {
        val s = t.replace(Regex("""^[\s,:;-]+|[\s,:;-]+$"""), "").replace(Regex("""\s{2,}"""), " ").replace(Regex("""^(to|then)\s+""", I), "")
        return if (s.isEmpty()) "" else s[0].uppercase() + s.substring(1)
    }

    fun cue(raw: String): Cued {
        val c = cueAt(raw) ?: return Cued(raw, false, null)
        return Cued(tidy(raw.removeRange(c.range)), c.home, c.app, c.unfold)
    }

    /**
     * The whole line, read once: what the typing field shows as it is typed, and what is tied when
     * it is done, so the two can never differ. [app] turns an app's name as typed into its cue, or
     * null when no such app is installed (the words are then left as they were). [unfold] says whether
     * an unfold can be heard on this phone; where it can't, those words are left too.
     */
    fun read(raw: String, now: Long, z: ZoneId = ZoneId.systemDefault(), unfold: () -> Boolean = { false }, app: (String) -> String? = { null }): Read {
        val c = cueAt(raw)
        val cue = c?.let { if (it.home) Knot.HOME else if (it.unfold) Knot.UNFOLD.takeIf { unfold() } else app(it.app!!) }
        if (c == null || cue == null) return parse(raw, now, z).let { Read(it.text, it.due, null, it.repeat, it.spans) }
        val p = parse(raw.replaceRange(c.range, " ".repeat(c.range.count())), now, z)
        // A time given as well wins, as it always has
        return Read(tidy(p.text), p.due, if (p.due == null) cue else null, p.repeat, join(p.spans + listOf(c.range), raw))
    }

    /** Spans without the spaces at their ends, in order, those that touch made one. */
    private fun join(spans: List<IntRange>, raw: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        for (r in spans.sortedBy { it.first }) {
            var a = r.first.coerceAtLeast(0); var b = r.last.coerceAtMost(raw.length - 1)
            while (a <= b && (raw[a].isWhitespace() || raw[a] == ',')) a++
            while (b >= a && (raw[b].isWhitespace() || raw[b] == ',')) b--
            if (a > b) continue
            val last = out.lastOrNull()
            if (last != null && (last.last + 1 until a).all { raw[it].isWhitespace() }) out[out.size - 1] = last.first..maxOf(last.last, b)
            else out += a..b
        }
        return out
    }

    // ---- Alla lettera (22 Dec 2026): times as they're really written ---------------------------

    private val NUMS = listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
    private const val NW = "one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve"
    private fun num(s: String): Int = s.toIntOrNull() ?: (NUMS.indexOf(s.lowercase()) + 1)
    private const val WD = "monday|mon|tuesday|tues|tue|wednesday|weds|wed|thursday|thurs|thur|thu|friday|fri|saturday|sat|sunday|sun"
    /** "sat nav" and "sun cream" are things, not days. */
    private const val WD_END = """\b(?!\s+(?:nav|navs|cream|lotion|hat|tan|bed|lounger|dried)\b)"""
    private const val MON = "january|jan|february|feb|march|mar|april|apr|may|june|jun|july|jul|august|aug|september|sept|sep|october|oct|november|nov|december|dec"
    private const val TOM = "tomorrow|tommorow|tomorow|tommorrow|tmrw|tmr|tomoz|2moro"
    private const val MER = """(?:\s*(am|pm|a\.m\.?|p\.m\.?))"""
    private const val UNIT = "minutes?|mins?|hours?|hrs?|days?|weeks?|fortnights?|months?|years?"
    private const val QTY = """\d+(?:\.\d+)?|half\s+an?|a\s+couple\s+of|couple\s+of|an?|$NW"""
    /** What a lone number is counting when it isn't an hour: "3 people", "10 min", "5 Oak Street". */
    private const val COUNTS = """(?![:./-]?\d)(?!x\b)(?!\s*(?:%|(?:min|mins|minutes?|m|h|hrs?|hours?|d|days?|w|weeks?|months?|years?|kg|g|km|miles?|litres?|people|times|percent|of)\b))(?!\s+\w+\s+(?:street|st|road|rd|lane|avenue|ave|close|drive|crescent)\b)"""
    private const val END = """(?![\w])"""

    private enum class Part { MORNING, AFTERNOON, EVENING, NIGHT }

    /**
     * Which half of the day a clock time means, in minutes from the start of its day (past 1440 is
     * the small hours of the next). [soft] is true where the words leave it open and the hour alone
     * decided, so a time already gone can mean the evening instead.
     */
    private class Clock(val min: Int, val soft: Boolean)

    /** [h] is 0 to 23 with [m] minutes; [digital] was written "7:30", not "half 7". */
    private fun clock(h: Int, m: Int, mer: String?, part: Part?, literal: Boolean = false, digital: Boolean = false): Clock {
        val pm = mer?.lowercase()?.startsWith("p")
        fun at(hh: Int, soft: Boolean = false) = Clock(hh * 60 + m, soft)
        if (pm != null && h in 1..12) {
            val hh = h % 12 + if (pm) 12 else 0
            // "tonight 1am" is after midnight
            return at(if (part == Part.NIGHT && hh < 5) hh + 24 else hh)
        }
        if (literal || h > 12 || h == 0) return at(h)
        return when (part) {
            Part.MORNING -> at(h)
            Part.AFTERNOON -> at(if (h < 12) h + 12 else 12)
            Part.EVENING -> at(h + 12)
            Part.NIGHT -> at(if (h == 12 || h < 5) h % 12 + 24 else h + 12)
            // On its own: 1 to 7 is the afternoon. Written with its minutes, 6:00 and 7:30 stay the morning
            null -> if (h == 12) at(12) else if (h <= (if (digital) 5 else 7)) at(h + 12) else at(h, soft = true)
        }
    }

    /**
     * Reads a time out of [raw] and returns the words left over, with where the understood ones sat.
     * A date with no time is 09:00; 1 to 7 without am or pm reads as the afternoon; a time already
     * past today is the evening's if the words allow it ("at 9" typed at two), else tomorrow's. No
     * time at all leaves [Parsed.due] null, so the knot stays where it was tied.
     *
     * Understood words are blanked, never removed, so every place in [s] is still a place in [raw].
     */
    fun parse(raw: String, now: Long, z: ZoneId = ZoneId.systemDefault()): Parsed {
        val lead = raw.length - raw.trimStart().length
        var s = " " + raw.trim() + " "
        val n = zdt(now, z); val today = n.toLocalDate()
        val spans = ArrayList<IntRange>()
        /** Where a day or a part of the day was read: a bare hour beside one is its time. */
        val anchors = ArrayList<IntRange>()
        fun take(r: IntRange, put: String = "") {
            spans += (r.first - 1 + lead)..(r.last - 1 + lead)
            s = s.replaceRange(r, put.padEnd(r.count()))
        }
        // "today's paper" and "monday.com" name a thing, not a time
        val name = Regex("""['’]s\b|\.[a-z]""", I)
        fun named(r: MatchResult) = r.range.last + 1 < s.length && s[r.range.last].isLetter() && name.matchesAt(s, r.range.last + 1)
        fun find(re: String, ok: (MatchResult) -> Boolean = { true }) = Regex(re, I).findAll(s).firstOrNull { !named(it) && ok(it) }
        fun cut(re: String, ok: (MatchResult) -> Boolean = { true }): MatchResult? = find(re, ok)?.also { take(it.range) }
        fun day(re: String, ok: (MatchResult) -> Boolean = { true }): MatchResult? = cut(re, ok)?.also { anchors += it.range }
        fun g(r: MatchResult, i: Int) = r.groupValues[i].takeIf { it.isNotEmpty() }
        fun wdOf(w: String) = DayOfWeek.of(listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun").indexOf(w.lowercase().take(3)) + 1)
        fun coming(w: String) = today.with(TemporalAdjusters.next(wdOf(w)))
        fun dayOf(w: String) = when { w.startsWith("tod", true) -> today; w.startsWith("to", true) || w.startsWith("tm", true) || w.startsWith("2") -> today.plusDays(1); else -> coming(w) }

        // ---- Ricorrenza (11 Dec 2026): repeats in the words ---------------------------------
        var repeat: String? = null
        var dom: Int? = null
        var date: LocalDate? = null
        // "every Tuesday and Thursday", "on Mondays", "every mon, wed & fri": one day is weekly, more
        // are chosen days. The phrase gives way to its first coming day, so "every Friday 9" still
        // reads its hour. A single "on Friday" is a date, not a repeat, and is left alone.
        val dayWord = "(?:$WD)s?"
        find("""\s(every|each|on)\s+($dayWord(?:\s*(?:,|and|&|\+)?\s*\b$dayWord)*)\b""") { r ->
            val tokens = Regex("""\b$dayWord\b""", I).findAll(r.groupValues[2]).map { it.value.lowercase() }.toList()
            r.groupValues[1].lowercase() != "on" || tokens.map { it.take(3) }.toSet().size > 1 || tokens.any { it.endsWith("days") }
        }?.let { r ->
            val names = Regex("""\b$dayWord\b""", I).findAll(r.groupValues[2]).map { wdOf(it.value).value }.toSortedSet()
            repeat = if (names.size == 1) Knot.WEEKLY else Knot.daysOf(names)
            // TemporalAdjusters.next below never lands on today, so neither does the first turn
            val first = names.minByOrNull { (it - n.dayOfWeek.value + 6) % 7 }!!
            take(r.range, " " + DN[first - 1].lowercase())
        }
        if (repeat == null) {
            val forms = listOf(
                Knot.FORTNIGHTLY to """\s(?:every|each)\s+(?:(?:2|two|other|second)\s+weeks?|fortnight)\b|\s(?:fortnightly|bi-?weekly)\s*$""",
                Knot.WEEKDAYS to """\s(?:every|each)\s+(?:week\s*day|weekday)s?\b|\son\s+weekdays\b""",
                Knot.DAILY to """\s(?:every|each)\s+(?:single\s+)?day\b|\severy\s*day\b|\sdaily\s*$""",
                Knot.WEEKLY to """\s(?:every|each)\s+week\b|\sweekly\s*$""",
                Knot.MONTHLY to """\s(?:every|each)\s+month\b|\smonthly\s*$""",
                Knot.YEARLY to """\s(?:every|each)\s+year\b|\s(?:yearly|annually)\s*$""",
            )
            for ((kind, re) in forms) if (cut(re) != null) { repeat = kind; break }
        }
        // "every morning", "every night at 10": daily, and the part of the day is read below
        if (repeat == null) find("""\s(every|each)\s+(?:morning|afternoon|evening|night)\b""")?.let { r ->
            repeat = Knot.DAILY; take(r.range.first..r.groups[1]!!.range.last)
            s = s.replaceRange(r.groups[1]!!.range.first, r.groups[1]!!.range.first + 4, "this")
        }

        // ---- How far off: "in 20 min", "in a fortnight", "an hour from now" -----------------
        var rel: Long? = null          // minutes and hours: an instant
        var far: ZonedDateTime? = null // days and longer: a day, at this time unless one is given
        fun ahead(qty: String, unit: String, half: Boolean, more: Int) {
            val q = qty.lowercase().trim().let { w -> when { w.startsWith("half") -> 0.5; w.contains("couple") -> 2.0; w == "a" || w == "an" -> 1.0; else -> w.toDoubleOrNull() ?: num(w).toDouble() } } + if (half) 0.5 else 0.0
            if (q > 5000) return
            val u = unit.lowercase()
            when {
                u.startsWith("mo") -> far = n.plusMonths(q.toLong()).plusDays(((q % 1) * 30).toLong())
                u[0] == 'm' -> rel = (q * MIN).toLong()
                u[0] == 'h' -> rel = (q * HOUR).toLong() + more * MIN
                u[0] == 'y' -> far = n.plusMonths((q * 12).toLong())
                else -> { val d = q * when (u[0]) { 'd' -> 1; 'w' -> 7; else -> 14 }; far = n.plusDays(d.toLong()).plusHours(((d % 1) * 24).toLong()) }
            }
        }
        val quarters = cut("""\sin\s+(?:about\s+)?(?:(an?|three)\s+)?quarters?\s+of\s+an\s+hour\b""")
        if (quarters != null) rel = (if (quarters.groupValues[1].equals("three", true)) 45 else 15) * MIN
        else cut("""\sin\s+(\d{1,2})\s*h\s*(\d{2})(?:\s*m(?:in(?:ute)?s?)?)?\b""")?.let { r -> rel = num(r.groupValues[1]) * HOUR + r.groupValues[2].toInt() * MIN }
            ?: cut("""\sin\s+(?:about\s+|around\s+)?($QTY)(\s+and\s+a\s+half)?\s*($UNIT|m|h|d|w)\b(?:['’]s?\s+time|\s+time)?(?:(\s+and\s+a\s+half)\b|\s+(?:and\s+)?(\d{1,2})\s*(?:m|mins?|minutes?)\b)?""")
                ?.let { r -> ahead(r.groupValues[1], r.groupValues[3], r.groupValues[2].isNotEmpty() || r.groupValues[4].isNotEmpty(), g(r, 5)?.toInt() ?: 0) }
            ?: cut("""\s($QTY)\s*($UNIT)\s+from\s+now\b""")?.let { r -> ahead(r.groupValues[1], r.groupValues[2], false, 0) }
        far?.let { date = it.toLocalDate() }
        val timed = rel == null

        // ---- The day ------------------------------------------------------------------------
        var part: Part? = null
        /** The day is this one, said as such: with no hour, and its usual hour gone, it means soon. */
        var soon = false
        if (timed && date == null) {
            // "a week on Friday", "a fortnight today", "two weeks tomorrow"; "Friday week", "tomorrow week"
            day("""\s(an?|one|two|three|four|\d)\s+(weeks?|fortnight)\s+(?:on\s+|from\s+)?(today|$TOM|$WD)$WD_END""")?.let { r ->
                val k = r.groupValues[1].let { if (it.lowercase().startsWith("a")) 1 else num(it) } * if (r.groupValues[2].startsWith("f", true)) 2 else 1
                date = dayOf(r.groupValues[3]).plusWeeks(k.toLong())
            } ?: day("""\s(?:on\s+)?(today|$TOM|$WD)\s+(week|fortnight)\b(?!\s+\d)""")?.let { r ->
                date = dayOf(r.groupValues[1]).plusWeeks(if (r.groupValues[2].startsWith("f", true)) 2 else 1)
            }
        }
        // A day of the month: "on the 1st", "every 15th", "the 1st of every month" (repeats monthly)
        if (timed && date == null) {
            val r = day("""\s(?:(?:$WD)\s+)?(?:(?:on|by)\s+)?(every|each|the)\s+(\d{1,2})(?:st|nd|rd|th)\b(?!\s+(?:of\s+)?(?:$MON)\b)(\s+of(?:\s+(?:every|each|the)\s+month)?\b)?""") { it.groupValues[2].toInt() in 1..31 }
            if (r != null) {
                dom = r.groupValues[2].toInt()
                if (r.groupValues[1].lowercase() != "the" || r.groupValues[3].contains("month", true)) repeat = Knot.MONTHLY
            } else if (repeat == Knot.MONTHLY) cut("""\s+on\s*$""")
        }
        if (dom != null) {
            // The next such day still to come (today counts until the time passes), on a short month its last day
            fun on(m: LocalDate) = m.withDayOfMonth(minOf(dom!!, m.lengthOfMonth()))
            val thisMonth = on(today.withDayOfMonth(1))
            date = if (thisMonth.isBefore(today)) on(today.withDayOfMonth(1).plusMonths(1)) else thisMonth
        } else if (timed && date == null) {
            fun month(w: String) = MN.indexOfFirst { it.equals(w.take(3), true) } + 1
            fun of(y: String?, mo: Int, d: Int): LocalDate? {
                val year = y?.toInt()?.let { if (it < 100) 2000 + it else it }
                // 29 Feb waits for a year that has one
                return (0..8).firstNotNullOfOrNull { i -> runCatching { LocalDate.of((year ?: n.year) + i, mo, d) }.getOrNull()?.takeIf { year != null || !it.isBefore(today) } }
            }
            var found: LocalDate? = null
            val by = """(?:(?:on|by)\s+)?"""
            when {
                day("""\s$by(?:the\s+)?day\s+after\s+tomorrow\b""") != null -> date = today.plusDays(2)
                day("""\s${by}today\b""") != null -> { date = today; soon = true }
                day("""\s(?:by\s+)?tonight\b""") != null -> { date = today; soon = true; part = Part.NIGHT }
                day("""\s$by(?:$TOM)\b""") != null -> date = today.plusDays(1)
                day("""\s$by(?:(?:$WD),?\s+)?(?:the\s+)?(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?($MON)\b(?:,?\s+(20\d\d))?""") { r ->
                    found = of(g(r, 3), month(r.groupValues[2]), r.groupValues[1].toInt()); found != null } != null -> date = found
                day("""\s$by(?:(?:$WD),?\s+)?($MON)\s+(?:the\s+)?(\d{1,2})(?:st|nd|rd|th)?\b(?![:.]\d)(?:,?\s+(20\d\d))?""") { r ->
                    found = of(g(r, 3), month(r.groupValues[1]), r.groupValues[2].toInt()); found != null } != null -> date = found
                day("""\s(on\s+|by\s+)?(?:(?:$WD),?\s+)?(\d{1,2})/(\d{1,2})(?:/(20\d\d|\d\d))?(?![\w/])""") { r ->
                    // "1/2 cup" is a half; "17/11" and "on 1/2" are days
                    found = of(g(r, 4), r.groupValues[3].toInt(), r.groupValues[2].toInt())
                    found != null && (g(r, 1) != null || g(r, 4) != null || r.groupValues[2].length + r.groupValues[3].length > 2) } != null -> date = found
                day("""\s(?:(?:at|on|over)\s+the|this|at)\s+weekend\b""") != null -> date = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)).let { if (it == today && n.hour >= 9) today.plusDays(1) else it }
                day("""\snext\s+weekend\b""") != null -> date = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusDays(5)
                day("""\snext\s+month\b""") != null -> date = today.withDayOfMonth(1).plusMonths(1)
                day("""\s${by}next\s+week\b""") != null -> {
                    // "next week", its Monday; "Friday next week", "next week on Friday", that day of it
                    val w = day("""\s$by($WD)$WD_END""")
                    date = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).plusDays(w?.let { wdOf(it.groupValues[1]).value - 1L } ?: 0L)
                }
                else -> day("""\s$by(?:this\s+(?:coming\s+)?|(next)\s+)?($WD)$WD_END""")?.let { r ->
                    date = coming(r.groupValues[2]).let { if (r.groupValues[1].isNotEmpty()) it.plusWeeks(1) else it }
                }
            }
        }

        // ---- The part of the day: "tomorrow morning", "8 at night", "this evening", "first thing" -
        var usual: Int? = if (part == Part.NIGHT) 19 * 60 else null
        if (timed) {
            fun beside(r: MatchResult) = anchors.any { a -> s.substring(minOf(a.last + 1, r.range.first), r.range.first).isBlank() && a.last < r.range.first }
            val first = day("""\s(?:at\s+)?first\s+thing(?:\s+in\s+the\s+morning)?\b""")
            if (first != null) { part = Part.MORNING; usual = 8 * 60 }
            // "night" alone is too common a word ("night cream"): it needs its "at", its "this", or its day
            val r = if (part == Part.NIGHT) null else day("""\s(in\s+the\s+|this\s+|at\s+)?(morning|afternoon|evening|night)\b""") {
                (it.groupValues[2].lowercase() != "night" || g(it, 1) != null || beside(it)) && !s.substring(0, it.range.first).endsWith("good", true) }
            if (r != null) {
                part = Part.valueOf(r.groupValues[2].uppercase())
                if (first == null) usual = when (part!!) { Part.MORNING -> 9; Part.AFTERNOON -> 14; Part.EVENING -> 18; Part.NIGHT -> 19 } * 60
                if (r.groupValues[1].startsWith("this", true) && date == null && part != Part.MORNING && repeat == null) { date = today; soon = true }
            }
        }

        // ---- The clock ------------------------------------------------------------------------
        var c: Clock? = null
        if (timed) {
            val pre = """((?:at|by|for|from|@)\s+)?(?:(?:about|around|roughly)\s+)?"""
            val hour = """(1[0-2]|[1-9]|$NW)"""
            fun after(r: MatchResult) = anchors.any { a -> a.last < r.range.first && s.substring(a.last + 1, r.range.first).isBlank() }
            /** "half 3", "ten to 4": minutes [off] from the hour [h], round a twelve-hour face. */
            fun face(h: String, off: Int, mer: String?): Clock {
                val t = (num(h) % 12 * 60 + off + 720) % 720
                // "quarter to 12 pm" is said of the hour it approaches, but its own half of the day is the other
                val turned = mer != null && num(h) == 12 && off < 0
                val m = if (turned) (if (mer!!.startsWith("p", true)) "am" else "pm") else mer
                return clock(if (t < 60) 12 else t / 60, t % 60, m, part)
            }
            val ok24 = { h: String, m: String -> h.toInt() < 24 && m.toInt() < 60 }
            cut("""\s${pre}half(?:[\s-]*past)?[\s-]*$hour$MER?$END$COUNTS""")?.let { r -> c = face(r.groupValues[2], 30, g(r, 3)) }
            if (c == null) cut("""\s$pre(?:an?\s+)?quarter\s+(to|till|before|past|after)\s+$hour$MER?$END$COUNTS""")?.let { r ->
                c = face(r.groupValues[3], if (r.groupValues[2].lowercase() in listOf("past", "after")) 15 else -15, g(r, 4)) }
            if (c == null) cut("""\s$pre(five|ten|twenty(?:[\s-]*five)?|5|10|20|25)(\s*(?:mins?|minutes?))?\s+(to|past)\s+$hour$MER?$END$COUNTS""") { r ->
                // "read 5 to 10 pages" is a count; "at 5 to 10", "tomorrow 5 to 10" and "ten to nine" are times
                !r.groupValues[4].equals("to", true) || !r.groupValues[2][0].isDigit() || g(r, 3) != null || g(r, 1) != null || after(r)
            }?.let { r ->
                val w = r.groupValues[2].lowercase()
                val m = w.toIntOrNull() ?: when { w == "five" -> 5; w == "ten" -> 10; w.endsWith("five") -> 25; else -> 20 }
                c = face(r.groupValues[5], if (r.groupValues[4].equals("to", true)) -m else m, g(r, 6))
            }
            if (c == null) cut("""\s$pre(\d{1,2})[:.](\d{2})$MER?$END(?!\s*(?:%|(?:kg|km|miles?|litres?|m)\b))""") { ok24(it.groupValues[2], it.groupValues[3]) }?.let { r ->
                val h = r.groupValues[2]
                c = clock(h.toInt(), r.groupValues[3].toInt(), g(r, 4), part, literal = h.startsWith("0"), digital = true) }
            if (c == null) cut("""\s$pre$hour$MER(?:-?ish)?$END""")?.let { r -> c = clock(num(r.groupValues[2]), 0, r.groupValues[3], part) }
            if (c == null) cut("""\s$pre$hour\s*o['’]?\s?clock\b""")?.let { r -> c = clock(num(r.groupValues[2]), 0, null, part) }
            if (c == null) cut("""\s(?:at\s+)?(\d{2})(\d{2})\s?(?:hrs|hours|h)\b|\s(?:at|by)\s+(\d{2})(\d{2})\b""") { r ->
                ok24(r.groupValues[1] + r.groupValues[3], r.groupValues[2] + r.groupValues[4]) }?.let { r ->
                c = clock((r.groupValues[1] + r.groupValues[3]).toInt(), (r.groupValues[2] + r.groupValues[4]).toInt(), null, part, literal = true) }
            if (c == null) cut("""\s(?:(?:at|by)\s+)?(noon|midday|midnight|lunch\s?time)\b|\s(?:at|by)\s+(?:the\s+)?(end\s+of\s+(?:the\s+)?day)\b""")?.let { r ->
                c = Clock(when (r.groupValues[1].lowercase().take(3)) { "mid" -> if (r.groupValues[1].endsWith("night", true)) 1440 else 720; "noo" -> 720; "lun" -> 750; else -> 1020 }, false) }
            // An hour with its "at", or with its "ish"
            if (c == null) cut("""\s(?:at|@)\s*(?:(?:about|around|roughly)\s+)?(\d{1,2}|$NW)(?:ish)?\b$COUNTS""") { num(it.groupValues[1]) < 24 }?.let { r ->
                c = clock(num(r.groupValues[1]), 0, null, part, literal = r.groupValues[1].startsWith("0")) }
            if (c == null) cut("""\s(?:(?:by|around|about)\s+)?(1[0-2]|[1-9])ish\b|\s(?:by|around|about)\s+(1[0-2]|[1-9])(?=\s*(?:,|$))""")?.let { r ->
                c = clock((r.groupValues[1] + r.groupValues[2]).toInt(), 0, null, part) }
            // A bare hour beside its day: "tomorrow 3", "Friday 9 call the bank", "10 tonight", "6 in the morning"
            if (c == null) for (a in anchors.sortedBy { it.first }) {
                val f = Regex("""\s*,?\s*(?:(?:by|around|about)\s+)?(?:(\d{1,2})\b$COUNTS|($NW)(?=\s*(?:,|$)))""", I).matchAt(s, a.last + 1)
                if (f != null && num(f.groupValues[1] + f.groupValues[2]) < 24) {
                    val w = f.groupValues[1] + f.groupValues[2]; take(f.range); c = clock(num(w), 0, null, part, literal = w.startsWith("0")); break
                }
                val said = raw.getOrNull(a.first + lead) != null && raw.substring((a.first - 1 + lead).coerceAtLeast(0), (a.last + lead).coerceAtMost(raw.length)).trim().lowercase()
                    .let { it.startsWith("to") || it.startsWith("tm") || it.startsWith("in the") || it.startsWith("at night") || it.startsWith("this") }
                if (!said) continue
                val b = Regex("""\s(1[0-2]|[1-9])\s*$""").find(s.substring(0, a.first)) ?: continue
                // "take 2 tonight" is two tablets; "10 tonight" is ten o'clock
                val h = b.groupValues[1].toInt(); if (h < 5 && !raw.substring((a.first - 1 + lead).coerceAtLeast(0)).trimStart().startsWith("in the", true)) continue
                take(b.range); c = clock(h, 0, null, part); break
            }
        }
        // The repeat said last, once the time is gone: "pay rent monthly 9am"
        if (repeat == null) {
            for ((kind, re) in listOf(Knot.FORTNIGHTLY to """\s(?:fortnightly|bi-?weekly)\s*$""", Knot.DAILY to """\sdaily\s*$""",
                    Knot.WEEKLY to """\sweekly\s*$""", Knot.MONTHLY to """\smonthly\s*$""", Knot.YEARLY to """\s(?:yearly|annually)\s*$"""))
                if (cut(re) != null) { repeat = kind; break }
        }

        // ---- The moment -----------------------------------------------------------------------
        val said = c?.min ?: usual
        fun on(d: LocalDate, min: Int) = d.plusDays(min / 1440L).atTime(LocalTime.of(min % 1440 / 60, min % 60)).atZone(z)
        fun evening() = c?.takeIf { it.soft && repeat == null }?.let { on(today, it.min + 720) }?.takeIf { it.isAfter(n) }
        val due: Long? = when {
            rel != null -> now + rel!!
            far != null -> (if (said == null) far!! else on(date!!, said)).toInstant().toEpochMilli()
            date != null -> {
                var t = on(date!!, said ?: (9 * 60))
                if (!t.isAfter(n)) t = when {
                    // A day of this month whose time has passed today: the next month's
                    dom != null -> on(today.withDayOfMonth(1).plusMonths(1).let { it.withDayOfMonth(minOf(dom!!, it.lengthOfMonth())) }, said ?: (9 * 60))
                    c != null -> evening()?.takeIf { date == today } ?: t
                    // "today" or "tonight", its usual hour gone: the next full hour at least half an hour off
                    soon -> n.plusMinutes(30).truncatedTo(ChronoUnit.HOURS).plusHours(1)
                    else -> t
                }
                t.toInstant().toEpochMilli()
            }
            said != null -> {
                var t = on(today, said)
                if (!t.isAfter(n)) t = evening() ?: on(today.plusDays(1), said)
                t.toInstant().toEpochMilli()
            }
            else -> null
        }
        // Weekdays or chosen days given only a time: the first turn waits for one of those days
        val onDays = repeat?.let { Knot.days(it) }.orEmpty()
        val first = if (due != null && onDays.isNotEmpty()) {
            var t = zdt(due, z); while (t.dayOfWeek.value !in onDays) t = t.plusDays(1); t.toInstant().toEpochMilli()
        } else due
        var text = s.replace(Regex("""\s{2,}"""), " ").replace(" ,", ",").trim()
        // The joins an understood word leaves behind; words with nothing read out of them stay as typed
        if (spans.isNotEmpty()) text = text.replace(Regex("""[\s,:;-]+$|^[\s,:;-]+"""), "").replace(Regex("""(?:^|\s+)(at|on|by)$""", I), "").replace(Regex("""^(at|on|by)\s+""", I), "").trim()
        return Parsed(if (text.isEmpty()) "" else text[0].uppercase() + text.substring(1), first, repeat, join(spans, raw))
    }
}
