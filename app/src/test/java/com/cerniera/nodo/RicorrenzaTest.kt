package com.cerniera.nodo

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Ricorrenza (11 Dec 2026): the new repeats, their turns and the words that set them. Now is Sat 14 Nov 2026, 10:15. */
class RicorrenzaTest {
    private val z = ZoneId.of("Europe/London")
    private val now = LocalDateTime.of(2026, 11, 14, 10, 15).atZone(z).toInstant().toEpochMilli()
    private fun at(y: Int, mo: Int, d: Int, h: Int = 9, mi: Int = 0) = LocalDateTime.of(y, mo, d, h, mi).atZone(z).toInstant().toEpochMilli()

    private fun turn(due: Long, repeat: String, after: Long = due) = Knot.nextTurn(due, repeat, after, z)

    private fun check(input: String, text: String, due: Long?, repeat: String?) {
        val p = Words.parse(input, now, z)
        assertEquals("$input: text", text, p.text)
        assertEquals("$input: due", due, p.due)
        assertEquals("$input: repeat", repeat, p.repeat)
    }

    // ---- Turns ----------------------------------------------------------------------------------

    @Test fun fortnightly() = assertEquals(at(2026, 11, 28), turn(at(2026, 11, 14), Knot.FORTNIGHTLY))

    @Test fun monthlyKeepsItsDayThroughShortMonths() {
        val r = Knot.repeatFor(Knot.MONTHLY, at(2027, 1, 31), z)
        assertEquals("monthly:31", r)
        val feb = turn(at(2027, 1, 31), r)!!
        assertEquals(at(2027, 2, 28), feb)
        // Done on 28 Feb: back to the 31st, not stuck on the 28th
        assertEquals(at(2027, 3, 31), turn(feb, r))
        assertEquals(at(2027, 4, 30), turn(at(2027, 3, 31), r))
    }

    @Test fun monthlyCatchesUpPastNow() = assertEquals(at(2026, 12, 1), turn(at(2026, 9, 1), "monthly:1", now))

    @Test fun yearlyLeapDay() {
        val r = Knot.repeatFor(Knot.YEARLY, at(2028, 2, 29), z)
        assertEquals("yearly:2-29", r)
        val y29 = turn(at(2028, 2, 29), r)!!
        assertEquals(at(2029, 2, 28), y29)
        assertEquals(at(2032, 2, 29), turn(at(2031, 2, 28), r))
    }

    @Test fun chosenDays() {
        // Mon, Wed, Fri: from Wednesday 18 Nov the next is Friday, then Monday
        assertEquals(at(2026, 11, 20), turn(at(2026, 11, 18), "days:135"))
        assertEquals(at(2026, 11, 23), turn(at(2026, 11, 20), "days:135"))
        assertEquals(at(2026, 11, 22), turn(at(2026, 11, 21), "days:7"))
    }

    @Test fun oldWeekdaysStillWork() = assertEquals(at(2026, 11, 23), turn(at(2026, 11, 20), Knot.WEEKDAYS))

    @Test fun daysOf() {
        assertEquals(Knot.NONE, Knot.daysOf(emptySet()))
        assertEquals(Knot.WEEKDAYS, Knot.daysOf((1..5).toSet()))
        assertEquals(Knot.DAILY, Knot.daysOf((1..7).toSet()))
        assertEquals("days:246", Knot.daysOf(setOf(6, 2, 4)))
        assertEquals(setOf(1, 2, 3, 4, 5), Knot.days(Knot.WEEKDAYS))
    }

    @Test fun lines() {
        assertEquals("Every month on the 31st, or its last day", Knot.repeatLine("monthly:31"))
        assertEquals("Every month on the 2nd", Knot.repeatLine("monthly:2"))
        assertEquals("Every year on 29 Feb, or 28 Feb", Knot.repeatLine("yearly:2-29"))
        assertEquals("Every Tue, Thu and Sat", Knot.repeatLine("days:246"))
        assertEquals("Every 2 weeks", Knot.repeatLine(Knot.FORTNIGHTLY))
        assertEquals(null, Knot.repeatLine(Knot.NONE))
    }

    // ---- Words -----------------------------------------------------------------------------------

    @Test fun everyMonth() = check("pay rent every month", "Pay rent", null, Knot.MONTHLY)
    @Test fun firstOfEveryMonth() = check("pay rent on the 1st of every month", "Pay rent", at(2026, 12, 1), Knot.MONTHLY)
    @Test fun everyFifteenth() = check("every 15th check payslip", "Check payslip", at(2026, 11, 15), Knot.MONTHLY)
    @Test fun theFourteenthAtNineHasPassed() = check("meter reading on the 14th", "Meter reading", at(2026, 12, 14), null)
    @Test fun theFourteenthLaterToday() = check("meter reading on the 14th at 6pm", "Meter reading", at(2026, 11, 14, 18, 0), null)
    @Test fun monthlyAtTheEnd() = check("pay the gym monthly", "Pay the gym", null, Knot.MONTHLY)
    @Test fun weeklyInsideTheWordsIsJustAWord() = check("Send the weekly update", "Send the weekly update", null, null)
    @Test fun yearly() = check("renew car insurance every year 20 Mar", "Renew car insurance", at(2027, 3, 20), Knot.YEARLY)
    @Test fun fortnightlyBins() = check("bins out every other week thursday 7pm", "Bins out", at(2026, 11, 19, 19, 0), Knot.FORTNIGHTLY)
    @Test fun everyFridayNine() = check("every Friday 9 call home", "Call home", at(2026, 11, 20, 9, 0), Knot.WEEKLY)
    @Test fun tuesdaysAndThursdays() = check("gym every tue and thu at 7am", "Gym", at(2026, 11, 17, 7, 0), "days:24")
    @Test fun onMondays() = check("on Mondays water the plants", "Water the plants", at(2026, 11, 16, 9, 0), Knot.WEEKLY)
    @Test fun onFridayIsADate() = check("on friday call the bank", "Call the bank", at(2026, 11, 20, 9, 0), null)
    @Test fun everyWeekday() = check("stand-up every weekday at 9:30", "Stand-up", at(2026, 11, 16, 9, 30), Knot.WEEKDAYS)
    @Test fun everyDay() = check("vitamins every day 8am", "Vitamins", at(2026, 11, 15, 8, 0), Knot.DAILY)
}
