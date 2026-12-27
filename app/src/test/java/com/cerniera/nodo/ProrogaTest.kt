package com.cerniera.nodo

import com.cerniera.nodo.Proroga.Kind
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Proroga (27 Dec 2026): the third button on a knot's notification. Sun 27 Dec 2026 unless said. */
class ProrogaTest {
    private val z = ZoneId.of("Europe/London")
    private fun at(h: Int, m: Int = 0, d: Int = 27, mo: Int = 12) = LocalDateTime.of(2026, mo, d, h, m).atZone(z).toInstant().toEpochMilli()
    private fun fits(now: Long, away: Boolean) = Proroga.fits(now, away, z)

    @Test fun outInTheAfternoonIsWhenHome() = fits(at(16), true).let { assertEquals(Kind.HOME, it.kind); assertEquals("When home", it.label) }

    @Test fun inTheAfternoonAtHomeIsAnHour() = fits(at(16), false).let { assertEquals("1 hour", it.label); assertEquals(at(17), it.at) }

    /** His order: home first, then the evening. */
    @Test fun outLateIsStillWhenHome() = assertEquals(Kind.HOME, fits(at(22, 30), true).kind)

    @Test fun fromEightItIsTheMorning() {
        assertEquals("1 hour", fits(at(19, 59), false).label)
        fits(at(20), false).let { assertEquals("Tomorrow 09:00", it.label); assertEquals(at(9, d = 28), it.at) }
        assertEquals(at(9, d = 28), fits(at(23, 59), false).at)
    }

    /** At one in the morning, tomorrow at nine would be a day too late. */
    @Test fun pastMidnightTheMorningIsTodays() {
        fits(at(1), false).let { assertEquals("Today 09:00", it.label); assertEquals(at(9), it.at) }
        assertEquals("1 hour", fits(at(5), false).label)
    }

    @Test fun nineIsNineAcrossTheClocksGoingBack() = assertEquals(at(9, d = 25, mo = 10), fits(at(22, d = 24, mo = 10), false).at)

    @Test fun aButtonPressedLateGivesTheNextMorning() {
        assertEquals(at(9, d = 28), Proroga.morning(at(9, d = 28), at(23), z))
        // Left in the shade overnight, pressed at ten: the morning it promised has gone
        assertEquals(at(9, d = 29), Proroga.morning(at(9, d = 28), at(10, d = 28), z))
        // Two days on, at seven: that morning's nine is still ahead
        assertEquals(at(9, d = 30), Proroga.morning(at(9, d = 28), at(7, d = 30), z))
    }
}
