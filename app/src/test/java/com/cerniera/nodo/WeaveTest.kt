package com.cerniera.nodo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two hands on one thread: a change made outside Nodo while it holds the knots (24 Dec 2026). */
class WeaveTest {
    private fun k(id: Int, text: String = "k$id", due: Long = 100L * id, done: Long? = null, repeat: String = Knot.NONE, cue: String? = null, pending: Boolean = false) =
        Knot(id, text, due, 1, done, repeat, pending, cue)
    private fun list(vararg ks: Knot) = ks.map { Weave.copy(it) }.toMutableList()

    @Test fun homeKnotUntiedWhileAnotherIsMoved() {
        val base = list(k(1, cue = Knot.HOME), k(2)); val mine = list(*base.toTypedArray()); val stored = list(*base.toTypedArray())
        stored[0].cue = null; stored[0].due = 555
        val hand = mine[1]; hand.due = 900
        Weave.join(base, mine, stored)
        assertNull(mine[0].cue); assertEquals(555L, mine[0].due)
        assertEquals(900L, mine[1].due); assertSame(hand, mine[1])
    }

    @Test fun bothOnTheSameKnot() {
        val base = list(k(1, cue = Knot.HOME)); val mine = list(base[0]); val stored = list(base[0])
        stored[0].cue = null; stored[0].due = 555
        mine[0].cue = null; mine[0].due = 900; mine[0].text = "new words"
        Weave.join(base, mine, stored)
        assertEquals(900L, mine[0].due); assertEquals("new words", mine[0].text); assertNull(mine[0].cue)
    }

    @Test fun doneElsewhereStaysDone() {
        val base = list(k(1), k(2)); val mine = list(*base.toTypedArray()); val stored = list(*base.toTypedArray())
        stored[0].done = 77; mine[0].text = "edited"
        Weave.join(base, mine, stored)
        assertEquals(77L, mine[0].done); assertEquals("edited", mine[0].text)
    }

    @Test fun aRepeatFinishedElsewhereIsTiedOnce() {
        val base = list(k(1, repeat = Knot.DAILY)); val mine = list(base[0]); val stored = list(base[0])
        Store.done(stored, stored[0], 200); Store.done(mine, mine[0], 200)
        Weave.join(base, mine, stored)
        assertEquals(2, mine.size); assertEquals(1, mine.count { it.done == null })
        // Its repeat went with the new knot, even if the hand had just chosen another
        val late = list(base[0]).also { it[0].repeat = Knot.WEEKLY }
        Weave.join(base, late, stored)
        assertEquals(Knot.NONE, late.first { it.id == 1 }.repeat)
    }

    @Test fun newKnotsWithTheSameNumberBothStay() {
        val base = list(k(1)); val mine = list(base[0]); val stored = list(base[0])
        val typing = k(2, "", pending = true); mine += typing; stored += k(2, "from outside")
        Weave.join(base, mine, stored)
        assertEquals(3, mine.size); assertEquals(3, mine.map { it.id }.toSet().size)
        assertTrue(mine.any { it === typing && it.id == 3 }); assertEquals("from outside", mine.first { it.id == 2 }.text)
    }

    @Test fun untiedStaysUntied() {
        val base = list(k(1), k(2)); val mine = list(base[0]); val stored = list(*base.toTypedArray())
        stored[1].due = 555
        Weave.join(base, mine, stored)
        assertEquals(listOf(1), mine.map { it.id })
    }

    @Test fun goneFromTheStoreGoesUnlessInUse() {
        val base = list(k(1), k(2)); val mine = list(*base.toTypedArray()); mine[1].due = 900
        Weave.join(base, mine, mutableListOf())
        assertEquals(listOf(2), mine.map { it.id })
    }

    @Test fun nothingChangedNothingMoves() {
        val base = list(k(1), k(2, done = 5), k(3, cue = Knot.HOME)); val mine = list(*base.toTypedArray())
        Weave.join(base, mine, list(*base.toTypedArray()))
        assertEquals(base.map { "${it.id}${it.text}${it.due}${it.done}${it.cue}" }, mine.map { "${it.id}${it.text}${it.due}${it.done}${it.cue}" })
    }
}
