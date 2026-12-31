package com.cerniera.nodo

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** The date reader, against the phrases the preview was checked with (14 Nov 2026, a Saturday). */
class WordsTest {
    private val z = ZoneId.of("Europe/London")
    private val now = LocalDateTime.of(2026, 11, 14, 10, 15).atZone(z).toInstant().toEpochMilli()
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = LocalDateTime.of(y, mo, d, h, mi).atZone(z).toInstant().toEpochMilli()

    private fun check(input: String, text: String, due: Long?) {
        val p = Words.parse(input, now, z)
        assertEquals(input, text, p.text)
        assertEquals(input, due, p.due)
    }

    @Test fun weekdayAndBareHour() = check("Friday 9 call Delta", "Call Delta", at(2026, 11, 20, 9, 0))
    @Test fun tomorrowAt3pm() = check("call the bank tomorrow at 3pm", "Call the bank", at(2026, 11, 15, 15, 0))
    @Test fun inMinutes() = check("in 20 min check oven", "Check oven", now + 20 * MIN)
    @Test fun nextWeek() = check("Chase filing next week", "Chase filing", at(2026, 11, 16, 9, 0))
    @Test fun dateAndTime() = check("Dentist 17 Nov 10:30", "Dentist", at(2026, 11, 17, 10, 30))
    @Test fun tonightAlone() = check("ring mum tonight", "Ring mum", at(2026, 11, 14, 19, 0))
    @Test fun noTime() = check("Pay rent", "Pay rent", null)
    @Test fun atFiveIsAfternoon() = check("gym at 5", "Gym", at(2026, 11, 14, 17, 0))
    @Test fun pastTimeIsTomorrow() = check("vitamins 8am", "Vitamins", at(2026, 11, 15, 8, 0))
    @Test fun nextFriday() = check("next friday renew insurance", "Renew insurance", at(2026, 11, 27, 9, 0))

    @Test fun weekdaysSkipTheWeekend() {
        val fri = at(2026, 11, 20, 9, 0)
        assertEquals(at(2026, 11, 23, 9, 0), Knot.nextTurn(fri, Knot.WEEKDAYS, fri, z))
    }

    @Test fun whenLines() {
        assertEquals("In 40 min", Words.whenLine(Knot(1, "x", now + 40 * MIN), now, z))
        assertEquals("Tomorrow 09:00", Words.whenLine(Knot(1, "x", at(2026, 11, 15, 9, 0)), now, z))
        assertEquals("2 h overdue", Words.whenLine(Knot(1, "x", now - 2 * HOUR - 10 * MIN), now, z))
    }

    // ---- Fluido: moments in the words --------------------------------------------------------

    @Test fun whenImHome() {
        val c = Words.cue("when I'm home, water the plants")
        assertEquals(true, c.home); assertEquals("Water the plants", c.text)
    }

    @Test fun homeAtTheEnd() {
        val c = Words.cue("Water the plants when I get home")
        assertEquals(true, c.home); assertEquals("Water the plants", c.text)
    }

    @Test fun whenIGetIn() {
        assertEquals(true, Words.cue("Put the bins out when I get in").home)
    }

    @Test fun nextTimeIOpenAnApp() {
        val c = Words.cue("next time I open Spotify add the new album")
        assertEquals(false, c.home); assertEquals("Spotify", c.app); assertEquals("Add the new album", c.text)
    }

    @Test fun whenImInAnApp() {
        val c = Words.cue("Reply to Sam when I'm in WhatsApp")
        assertEquals("WhatsApp", c.app); assertEquals("Reply to Sam", c.text)
    }

    @Test fun noMomentLeavesTheWords() {
        val c = Words.cue("Friday 9 call the bank")
        assertEquals(false, c.home); assertEquals(null, c.app); assertEquals("Friday 9 call the bank", c.text)
    }

    @Test fun workingAtHomeIsNotAMoment() {
        assertEquals(false, Words.cue("Work at home tomorrow").home)
    }

    // ---- Alla lettera (22 Dec 2026): times as they're really written -------------------------

    /** [marked] is the line with what should glow in square brackets; [due] is read at [from]. */
    private fun reads(marked: String, text: String, due: Long?, from: Long = now, repeat: String? = null) {
        val raw = marked.replace("[", "").replace("]", "")
        val r = Words.read(raw, from, z) { if (it.equals("Spotify", true)) "app:spotify|Spotify" else null }
        val glow = StringBuilder(raw).also { b -> r.spans.reversed().forEach { b.insert(it.last + 1, "]"); b.insert(it.first, "[") } }
        assertEquals(marked, glow.toString())
        assertEquals(marked, text, r.text)
        assertEquals(marked, due?.let { Words.dateLine(it, z) + " " + Words.hm(it, z) }, r.due?.let { Words.dateLine(it, z) + " " + Words.hm(it, z) })
        assertEquals(marked, due, r.due)
        assertEquals(marked, repeat, r.repeat)
    }
    private val afternoon = at(2026, 11, 14, 14, 0)
    private val late = at(2026, 11, 14, 21, 40)

    @Test fun hisOwnWords() {
        reads("bins [tonight at 10]", "Bins", at(2026, 11, 14, 22, 0))
        reads("call the bank [tomorrow 3]", "Call the bank", at(2026, 11, 15, 15, 0))
        reads("[half 3] ring Sam", "Ring Sam", at(2026, 11, 14, 15, 30))
        reads("taxi [quarter to 9]", "Taxi", at(2026, 11, 14, 20, 45))
        reads("renew the pass [in a fortnight]", "Renew the pass", at(2026, 11, 28, 10, 15))
    }

    @Test fun theFaceOfAClock() {
        reads("[half past three] call", "Call", at(2026, 11, 14, 15, 30))
        reads("lunch [half 12]", "Lunch", at(2026, 11, 14, 12, 30))
        reads("lunch [quarter to 1]", "Lunch", at(2026, 11, 14, 12, 45))
        reads("[ten to 4] school run", "School run", at(2026, 11, 14, 15, 50))
        reads("tea [twenty-five past six]", "Tea", at(2026, 11, 14, 18, 25))
        reads("train [tomorrow at a quarter past ten]", "Train", at(2026, 11, 15, 10, 15))
        reads("[quarter to 12 pm] call", "Call", at(2026, 11, 14, 11, 45))
        reads("[tonight at half 11] bed", "Bed", at(2026, 11, 14, 23, 30))
        reads("tea [3 o'clock]", "Tea", at(2026, 11, 14, 15, 0))
        reads("[at 3pm-ish] tea", "Tea", at(2026, 11, 14, 15, 0))
    }

    @Test fun tonight() {
        reads("[10 tonight] bins", "Bins", at(2026, 11, 14, 22, 0))
        reads("[tonight 12] check", "Check", at(2026, 11, 15, 0, 0))
        reads("[tonight at 1] feed", "Feed", at(2026, 11, 15, 1, 0))
        reads("[friday night at 9] curry", "Curry", at(2026, 11, 20, 21, 0))
        // Seven has gone: soon, not already overdue
        reads("ring mum [tonight]", "Ring mum", at(2026, 11, 14, 23, 0), late)
        reads("ring mum [today]", "Ring mum", at(2026, 11, 14, 15, 0), afternoon)
    }

    @Test fun theHalfOfTheDayStillToCome() {
        reads("film [at 9]", "Film", at(2026, 11, 14, 21, 0), afternoon)
        reads("film [at 9]", "Film", at(2026, 11, 15, 9, 0), late)
        reads("alarm [7:30]", "Alarm", at(2026, 11, 15, 7, 30), late)
        reads("run [tomorrow 7:30]", "Run", at(2026, 11, 15, 7, 30))
        reads("school [3:30]", "School", at(2026, 11, 14, 15, 30))
        reads("feed [03:30]", "Feed", at(2026, 11, 15, 3, 30))
        // A repeat keeps its morning
        reads("pills [daily at 9]", "Pills", at(2026, 11, 15, 9, 0), afternoon, Knot.DAILY)
    }

    @Test fun partsOfTheDay() {
        reads("run [tomorrow morning 6]", "Run", at(2026, 11, 15, 6, 0))
        reads("run [6 in the morning]", "Run", at(2026, 11, 15, 6, 0))
        reads("pills [8 at night]", "Pills", at(2026, 11, 14, 20, 0))
        reads("email Dan [first thing tomorrow]", "Email Dan", at(2026, 11, 15, 8, 0))
        reads("pills [every night at 10]", "Pills", at(2026, 11, 14, 22, 0), now, Knot.DAILY)
        reads("send the deck [by end of day]", "Send the deck", at(2026, 11, 14, 17, 0))
        reads("[midnight] feast", "Feast", at(2026, 11, 15, 0, 0))
    }

    @Test fun howFarOff() {
        reads("eggs [in an hour and a half]", "Eggs", now + 90 * MIN)
        reads("eggs [in 1h30]", "Eggs", now + 90 * MIN)
        reads("eggs [in ten minutes]", "Eggs", now + 10 * MIN)
        reads("eggs [in three quarters of an hour]", "Eggs", now + 45 * MIN)
        reads("dentist [in a fortnight at 3]", "Dentist", at(2026, 11, 28, 15, 0))
        reads("service the car [in two weeks' time]", "Service the car", at(2026, 11, 28, 10, 15))
        reads("dentist [in 6 months]", "Dentist", at(2027, 5, 14, 10, 15))
    }

    @Test fun daysAsWritten() {
        reads("call [a week on Friday]", "Call", at(2026, 11, 27, 9, 0))
        reads("call [Friday week]", "Call", at(2026, 11, 27, 9, 0))
        reads("call [the day after tomorrow 4pm]", "Call", at(2026, 11, 16, 16, 0))
        reads("call [Friday next week 3]", "Call", at(2026, 11, 20, 15, 0))
        reads("party [24/12 at 6]", "Party", at(2026, 12, 24, 18, 0))
        reads("party [Thu 24th of December half 7]", "Party", at(2026, 12, 24, 19, 30))
        reads("dentist [friday 9]", "Dentist", at(2026, 11, 20, 9, 0))
        reads("send the report [by Friday]", "Send the report", at(2026, 11, 20, 9, 0))
    }

    @Test fun momentsGlowToo() {
        reads("[when I'm home], bins", "Bins", null)
        reads("[next time I open Spotify] add the album", "Add the album", null)
        // No such app: the words stay as they were
        reads("next time I open Zebra add stripes", "Next time I open Zebra add stripes", null)
    }

    // ---- Spiegato (31 Dec 2026): the next unfold ----------------------------------------------

    private fun unfolds(line: String, on: Boolean = true) = Words.read(line, now, z, unfold = { on }) { null }

    @Test fun whenIUnfold() {
        for ((line, text) in listOf(
            "when I unfold, book the train" to "Book the train",
            "Book the train when I unfold" to "Book the train",
            "when I next unfold book the train" to "Book the train",
            "next time I unfold my phone book the train" to "Book the train",
            "next time I open the Fold, book the train" to "Book the train",
            "the next time I open up my phone, book the train" to "Book the train",
            "book the train at the next unfold" to "Book the train",
            "as soon as I unfold it, book the train" to "Book the train",
        )) {
            val r = unfolds(line)
            assertEquals(line, Knot.UNFOLD, r.cue); assertEquals(line, text, r.text); assertEquals(line, null, r.due)
        }
        assertEquals("When you next unfold", Words.whenLine(Knot(1, "x", now, cue = Knot.UNFOLD), now, z))
    }

    @Test fun otherThingsUnfoldToo() {
        for (line in listOf("Iron it when I unfold the tablecloth", "Look up Sam when I open the phone book", "Unfold the garden chairs", "Watch the story unfold"))
            assertEquals(line, null, unfolds(line).cue)
    }

    @Test fun anUnfoldNobodyCanHearIsOnlyWords() {
        val r = unfolds("when I unfold, book the train", on = false)
        assertEquals(null, r.cue); assertEquals("when I unfold, book the train", r.text.replaceFirstChar { it.lowercase() })
    }

    @Test fun aTimeBesideTheUnfoldWins() {
        val r = unfolds("when I unfold, book the train tomorrow 3")
        assertEquals(null, r.cue); assertEquals(at(2026, 11, 15, 15, 0), r.due)
    }

    @Test fun numbersThatAreNotTimes() {
        for (t in listOf("Buy 3 stamps", "Read 5 to 10 pages", "Book a table for 4", "Buy 1/2 cup sugar", "Buy 3 marbles", "Update the sat nav",
            "Meet at 5 Oak Street", "Night cream", "Run 3.75 km", "Half marathon training", "Quarter end report", "In case of rain bring a coat",
            "Ten to twelve people", "Read chapter 10", "On time delivery", "Buy today's paper", "Reset the monday.com login", "Good morning message", "At 45 degrees"))
            reads(t, t, null)
        reads("take 2 [tonight]", "Take 2", at(2026, 11, 14, 19, 0))
        reads("[tomorrow] 3 people to call", "3 people to call", at(2026, 11, 15, 9, 0))
    }

    /** The words are read again at every letter: no half-typed line may trip the reader. */
    @Test fun everyLetterOnTheWay() {
        for (line in listOf("tonight at half 11, bins", "a week on friday quarter to 9 dentist", "in 2 hours 15 min eggs", "when I'm home, water the plants", "next time I open the Fold, book the train", "every tue & thu at 7am gym", "31/12/26 23:59 fireworks", "  tomorrow 3  ", "0/0 99:99 at 0 12am", "29 feb half 3"))
            for (i in 0..line.length) for (t in listOf(line.substring(0, i), line.substring(i))) {
                val r = Words.read(t, now, z, unfold = { true }) { "app:x|$it" }
                assertEquals(t, true, r.spans.all { it.first >= 0 && it.last < t.length && !it.isEmpty() })
            }
    }
}
