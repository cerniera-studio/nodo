package com.cerniera.nodo

import com.cerniera.nodo.Tenuta.Hold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Tenuta (18 Dec 2026): what an ignored knot does next. Fri 18 Dec 2026 unless said. */
class TenutaTest {
    private val z = ZoneId.of("Europe/London")
    private fun at(h: Int, m: Int = 0, d: Int = 18) = LocalDateTime.of(2026, 12, d, h, m).atZone(z).toInstant().toEpochMilli()
    private fun knot(id: Int, w: Int, due: Long) = Knot(id, "k$id", due, w)
    private fun plan(now: Long, holds: Map<Int, Hold>, vararg ks: Knot) = Tenuta.plan(ks.toList(), holds, now, z)

    /** Runs a knot's returns from the moment it first speaks, for [hours], as the alarms would. */
    private fun run(hours: Int, vararg ks: Knot): List<Pair<Long, Set<Int>>> {
        val out = mutableListOf<Pair<Long, Set<Int>>>()
        val holds = HashMap<Int, Hold>()
        val start = ks.minOf { it.due }; var now = start
        while (now <= start + hours * HOUR) {
            ks.filter { it.due == now }.forEach { holds[it.id] = Hold(it.due, now, 0) }
            val p = Tenuta.plan(ks.toList(), holds, now, z)
            if (p != null && p.at <= now) {
                out += now to p.ids
                p.ids.forEach { id -> holds[id] = holds[id]!!.let { Hold(it.due, now, it.count + 1) } }
            }
            now += MIN
        }
        return out
    }

    @Test fun lightSpeaksOnce() = assertTrue(run(48, knot(1, 1, at(10))).isEmpty())

    @Test fun firmComesBackOnce() = assertEquals(listOf(at(10, 15)), run(48, knot(1, 2, at(10))).map { it.first })

    @Test fun tightKeepsComingBack() = assertEquals(
        listOf(at(10, 15), at(10, 45), at(11, 45), at(12, 45), at(13, 45)), run(4, knot(1, 3, at(10))).map { it.first })

    @Test fun tightWaitsForMorning() {
        val r = run(13, knot(1, 3, at(20))).map { it.first }
        assertEquals(listOf(at(20, 15), at(20, 45), at(21, 45), at(7, 0, 19), at(8, 0, 19), at(9, 0, 19)), r)
    }

    @Test fun tiedForTheNightSpeaksInIt() {
        val r = run(3, knot(1, 3, at(23))).map { it.first }
        assertEquals(listOf(at(23, 15), at(23, 45), at(0, 45, 19), at(1, 45, 19)), r)
        // But only that night: the next one it waits out
        assertTrue(run(40, knot(1, 3, at(23))).none { it.first in at(22, 0, 19) until at(7, 0, 20) })
    }

    @Test fun anEveningKnotNeverQuickensTheNightOnes() {
        // 1 waits for morning with no returns yet; 2, tied for the night, keeps its own widening pace
        val r = run(5, knot(1, 3, at(21, 50)), knot(2, 3, at(22, 5))).filter { it.first < at(3, 0, 19) }
        assertEquals(listOf(at(22, 20), at(22, 50), at(23, 50), at(0, 50, 19), at(1, 50, 19), at(2, 50, 19)), r.map { it.first })
        assertTrue(r.all { it.second == setOf(2) })
    }

    @Test fun tightKnotsShareOneReturn() {
        val r = run(6, knot(1, 3, at(10)), knot(2, 3, at(10, 20)), knot(3, 3, at(10, 40)))
        // Once all three are late they only ever speak together
        assertTrue(r.filter { it.first > at(10, 40) }.all { it.second == setOf(1, 2, 3) })
        // and the freshest sets the pace: never closer than 15 minutes, settling to hourly
        assertEquals(listOf(at(10, 55), at(11, 25), at(12, 25), at(13, 25)), r.filter { it.first > at(10, 40) }.take(4).map { it.first })
    }

    @Test fun firmJoinsATightReturnCloseBy() =
        assertEquals(setOf(1, 2), plan(at(10, 5), mapOf(1 to Hold(at(10), at(10), 0), 2 to Hold(at(10, 3), at(10, 3), 0)), knot(1, 3, at(10)), knot(2, 2, at(10, 3)))!!.ids)

    @Test fun movedOrDoneStops() {
        val holds = mapOf(1 to Hold(at(10), at(10), 2))
        assertNotNull(plan(at(11), holds, knot(1, 3, at(10))))
        assertNull("moved", plan(at(11), holds, knot(1, 3, at(15))))
        assertNull("done", plan(at(11), holds, knot(1, 3, at(10)).apply { done = at(10, 30) }))
        assertNull("untied", plan(at(11), holds))
        // Moved, then late again: it starts from the beginning
        assertNull(Tenuta.of(knot(1, 3, at(15)), holds, at(16)))
    }

    @Test fun phoneOffOvernightDoesNotSpeakAtThree() {
        // Its 21:45 return was lost with the phone; switched on at 03:00, it still waits for seven
        assertEquals(at(7, 0, 19), plan(at(3, 0, 19), mapOf(1 to Hold(at(20), at(20, 45), 2)), knot(1, 3, at(20)))!!.at)
    }

    @Test fun overTheClockChange() {
        // Clocks go back 25 Oct 2026: morning is still 07:00 on the wall
        fun oct(d: Int, h: Int) = LocalDateTime.of(2026, 10, d, h, 0).atZone(z).toInstant().toEpochMilli()
        assertEquals(oct(25, 7), plan(oct(24, 23), mapOf(1 to Hold(oct(24, 20), oct(24, 21), 2)), knot(1, 3, oct(24, 20)))!!.at)
    }

    @Test fun whatWasMissed() {
        val ks = listOf(knot(1, 1, at(9)), knot(2, 3, at(10)), knot(3, 1, at(15)), knot(4, 1, at(8)).apply { done = at(8, 30) })
        assertEquals(listOf(1, 2), Tenuta.unspoken(ks, emptyMap(), at(12)).map { it.id })
        assertEquals(listOf(2), Tenuta.unspoken(ks, mapOf(1 to Hold(at(9), at(9), 0)), at(12)).map { it.id })
    }

    @Test fun theNextReturnIsNamed() {
        val k = knot(1, 3, at(10)); val h = mapOf(1 to Hold(at(10), at(10, 15), 1))
        assertEquals(" · back 10:45", Tenuta.tail(Tenuta.next(k, listOf(k), h, at(10, 20), z), z))
        assertEquals("", Tenuta.tail(Tenuta.next(knot(1, 1, at(10)), listOf(k), h, at(10, 20), z), z))
        assertEquals("Firm, after its one return", "", Tenuta.tail(Tenuta.next(knot(1, 2, at(10)), listOf(k), h, at(10, 20), z), z))
    }
}
