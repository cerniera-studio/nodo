package com.cerniera.nodo

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Proroga ("an extension", 27 Dec 2026): the Later that fits. A knot's notification has room for
 * three buttons: Done, 15 min, and one that is chosen as the notification is made.
 *
 *  - **When home**, if you're out and Nodo knows home: the knot waits for home's Wi-Fi.
 *  - **Tomorrow 09:00**, from 20:00. Past midnight, and until 05:00, the same morning is today's.
 *  - **1 hour** otherwise, and whenever Nodo can't tell where you are.
 *
 * In that order (Mechack's), so out in the evening it is still When home. No phone in here: the
 * reading of home is [Cues.away], and any surface that offers a knot's Later can ask the same question.
 */
object Proroga {
    enum class Kind { HOUR, HOME, MORNING }

    /** The button: what it does, what it says, and the time it moves the knot to (0 for home). */
    class Later(val kind: Kind, val label: String, val at: Long)

    private const val EVENING = 20
    private const val NIGHT_ENDS = 5
    private const val NINE = 9
    const val WHEN_HOME = "When home"

    fun fits(now: Long, away: Boolean, z: ZoneId = ZoneId.systemDefault()): Later {
        val t = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), z)
        val today = t.toLocalDate()
        return when {
            away -> Later(Kind.HOME, WHEN_HOME, 0L)
            t.hour >= EVENING -> Later(Kind.MORNING, "Tomorrow 09:00", nine(today.plusDays(1), z))
            t.hour < NIGHT_ENDS -> Later(Kind.MORNING, "Today 09:00", nine(today, z))
            else -> Later(Kind.HOUR, "1 hour", now + HOUR)
        }
    }

    /** The morning a button promised, or the next one if it was pressed after that had gone. */
    fun morning(promised: Long, now: Long, z: ZoneId = ZoneId.systemDefault()): Long {
        if (promised > now) return promised
        val today = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), z).toLocalDate()
        return nine(today, z).takeIf { it > now } ?: nine(today.plusDays(1), z)
    }

    private fun nine(d: LocalDate, z: ZoneId) = d.atTime(NINE, 0).atZone(z).toInstant().toEpochMilli()
}
