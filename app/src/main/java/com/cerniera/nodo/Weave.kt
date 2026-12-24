package com.cerniera.nodo

/**
 * Two hands on one thread (24 Dec 2026). While Nodo is open it holds the knots in memory; a moment
 * coming (home, an app opening) or Done in the shade changes the stored ones underneath it. Saving
 * the copy in memory used to put the old knots back over that change. Now the two are woven
 * together first, knot by knot and part by part, against the thread as both last knew it.
 */
object Weave {
    fun copy(k: Knot) = Knot(k.id, k.text, k.due, k.weight, k.done, k.repeat, k.pending, k.cue)

    private fun same(a: Knot, b: Knot) =
        a.text == b.text && a.due == b.due && a.weight == b.weight && a.done == b.done && a.repeat == b.repeat && a.cue == b.cue

    /**
     * Brings what changed in the store ([stored]) into the knots in hand ([mine]), both having
     * started from [base]. Where both changed the same part of a knot, the hand's change stands.
     * [mine] is changed in place and keeps its own knots, so one being dragged, typed or shown in
     * the detail is still the one on the thread afterwards.
     */
    fun join(base: List<Knot>, mine: MutableList<Knot>, stored: List<Knot>) {
        val was = base.associateBy { it.id }
        val now = stored.associateBy { it.id }
        // Both tied a new knot and gave it the same number: the stored one, whose alarm is set, keeps it
        for (m in mine) {
            if (m.id in was) continue
            val s = now[m.id] ?: continue
            if (m.pending || !same(m, s)) m.id = (mine + stored + base).maxOf { it.id } + 1
        }
        val each = mine.iterator()
        while (each.hasNext()) {
            val m = each.next()
            val b = was[m.id] ?: continue
            val s = now[m.id]
            if (s == null) { if (same(m, b)) each.remove(); continue }
            // Finished elsewhere, its repeat has already passed to the next knot
            val finished = b.done == null && s.done != null
            if (m.text == b.text) m.text = s.text
            if (m.due == b.due) m.due = s.due
            if (m.weight == b.weight) m.weight = s.weight
            if (m.repeat == b.repeat || finished) m.repeat = s.repeat
            if (m.done == b.done) m.done = s.done
            if (m.cue == b.cue) m.cue = s.cue
        }
        val held = mine.map { it.id }.toSet()
        stored.filter { it.id !in was && it.id !in held }.forEach { mine += copy(it) }
    }
}
