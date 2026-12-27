package com.cerniera.nodo

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cerniera.kit.Kit

/**
 * One system alarm per knot still to come. Exact when the phone allows it (Alarms & reminders,
 * SCHEDULE_EXACT_ALARM, granted once from Nodo's settings), otherwise the nearest the system will
 * give. When a knot comes due it arrives as a notification with Done, 15 min and the Later that fits
 * where you are and the hour (Proroga). What happens after that is the knot's weight to decide (Tenuta): one more alarm, shared, brings ignored knots back.
 */
object Reminders {
    const val CHANNEL = "knots"
    private const val FIRE = "com.cerniera.nodo.FIRE"
    private const val RETURN = "com.cerniera.nodo.RETURN"
    /** Knots that speak together are one group in the shade, with one buzz from its summary. */
    private const val GROUP = "late"
    private const val SUMMARY = 1_000_000

    fun canExact(c: Context) = c.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    fun channel(c: Context) {
        c.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Knots coming due", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A knot on the thread has reached now"
                enableVibration(true)
            })
    }

    private fun pending(c: Context, id: Int, flags: Int = PendingIntent.FLAG_UPDATE_CURRENT): PendingIntent? =
        PendingIntent.getBroadcast(c, id, Intent(c, ReminderReceiver::class.java).setAction(FIRE).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or flags)

    private fun returnPending(c: Context) = PendingIntent.getBroadcast(c, 0, Intent(c, ReturnReceiver::class.java).setAction(RETURN),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /**
     * Sets an alarm for every knot still to come and cancels the alarms of knots that are gone or
     * done; then the one alarm for returns. [seen]: Nodo is open, so a knot whose own alarm was lost
     * counts as having spoken: you're looking at it.
     */
    fun arm(c: Context, knots: List<Knot>, seen: Boolean = false) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val prefs = c.getSharedPreferences("nodo", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        // A knot waiting for a moment has no alarm: the moment unties it (Cues.kt)
        val want = knots.filter { !it.pending && it.done == null && it.cue == null && it.due > now }
        val was = prefs.getStringSet("armed", emptySet())!!.mapNotNull { it.toIntOrNull() }.toSet()
        // Late without having spoken. Its alarm may still be on its way (the phone held it back): leave
        // that alone. One that never had an alarm was put in the past by hand, so it starts from here
        val first = Tenuta.begins(c)
        val quiet = Tenuta.unspoken(knots, Tenuta.holds(c), now)
        val coming = if (first) emptyList() else quiet.filter { it.id in was && !(seen && now - it.due > 2 * MIN) }
        Tenuta.said(c, quiet - coming.toSet(), now) { k, _ -> if (first && k.weight == 2) 1 else 0 }
        val keep = (want + coming).map { it.id }.toSet()
        (was - keep).forEach { id -> pending(c, id, PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() } }
        val exact = canExact(c)
        android.util.Log.i("Nodo", "arming ${want.size} knot(s), exact=$exact")
        for (k in want) {
            val pi = pending(c, k.id) ?: continue
            runCatching {
                if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, k.due, pi)
                else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, k.due, pi)
            }.onFailure { android.util.Log.w("Nodo", "could not arm knot ${k.id}", it) }
        }
        prefs.edit().putStringSet("armed", keep.map { it.toString() }.toSet()).apply()
        Tenuta.tidy(c, knots, now)
        clear(c, knots, now)
        armReturn(c, knots)
    }

    /** The one alarm that brings ignored knots back, at the next return; none when nothing waits. */
    fun armReturn(c: Context, knots: List<Knot>) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = returnPending(c)
        val plan = Tenuta.plan(knots, Tenuta.holds(c), System.currentTimeMillis())
        if (plan == null) { am.cancel(pi); return }
        android.util.Log.i("Nodo", "next return ${Words.hm(plan.at)}: ${plan.ids.size} knot(s)")
        runCatching {
            if (canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, plan.at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, plan.at, pi)
        }.onFailure { android.util.Log.w("Nodo", "could not arm the return", it) }
    }

    /** Takes down the notifications of knots that were tied off, moved or untied inside Nodo. */
    private fun clear(c: Context, knots: List<Knot>, now: Long) = runCatching {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return@runCatching
        val late = knots.filter { it.done == null && it.cue == null && it.due <= now + 2000 }.map { it.id }.toSet()
        nm.activeNotifications.filter { it.id < SUMMARY && it.id !in late }.map { it.id }.toSet()
            .takeIf { it.isNotEmpty() }?.let { gone -> gone.forEach { nm.cancel(it) }; regroup(c, gone) }
    }

    /** Takes down one knot's notification, and its name from the summary it came under. */
    fun dismiss(c: Context, id: Int) {
        c.getSystemService(NotificationManager::class.java)?.cancel(id)
        regroup(c, setOf(id))
    }

    /** The summary says only what is still under it, without another buzz; with nothing under it, it goes. */
    private fun regroup(c: Context, gone: Set<Int>) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            val all = nm.activeNotifications
            if (all.none { it.id == SUMMARY }) return
            val left = all.filter { it.id != SUMMARY && it.id !in gone && it.notification.group == GROUP }
                .map { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString() }
            if (left.isEmpty()) nm.cancel(SUMMARY) else summary(c, if (left.size == 1) left[0] else "${left.size} knots still tied", left, quiet = true)
        }
    }

    /** Knots coming back: one speaks for itself; several arrive together under one summary. */
    fun speak(c: Context, ks: List<Knot>, title: String, line: (Knot) -> String) {
        if (ks.size == 1) { notify(c, ks[0], line(ks[0])); regroup(c, setOf(ks[0].id)); return }
        ks.forEach { notify(c, it, line(it), together = true) }
        summary(c, title, ks.map { it.text }, quiet = false)
    }

    private fun summary(c: Context, title: String, names: List<String>, quiet: Boolean) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        val open = PendingIntent.getActivity(c, SUMMARY, Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat).setColor(Kit.Fixed.CHAMPAGNE)
            .setContentTitle(title).setContentText(names.joinToString(", "))
            .setStyle(Notification.InboxStyle().setBigContentTitle(title).also { s -> names.forEach { s.addLine(it) } })
            .setCategory(Notification.CATEGORY_REMINDER)
            .setGroup(GROUP).setGroupSummary(true).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(quiet)
            .build()
        runCatching { nm.notify(SUMMARY, n) }.onFailure { android.util.Log.w("Nodo", "notify failed", it) }
    }

    /** After a restart or an update: knots that came due meanwhile arrive together, once. */
    fun catchUp(c: Context, off: Boolean) {
        if (!Tenuta.begun(c)) return
        val now = System.currentTimeMillis()
        val ks = Tenuta.unspoken(Store.load(c), Tenuta.holds(c), now).sortedBy { it.due }
        if (ks.isEmpty()) return
        android.util.Log.i("Nodo", "${ks.size} knot(s) came due unsaid")
        speak(c, ks, Tenuta.missedTitle(ks.size, off)) { k ->
            "Came due " + (if (Words.dayStart(k.due) == Words.dayStart(now)) "" else Words.dayName(k.due) + " ") + Words.hm(k.due) + if (off) " · phone was off" else ""
        }
        Tenuta.said(c, ks, now)
    }

    fun arm(c: Context) = arm(c, Store.load(c))

    /** The notification for a knot that has reached now. */
    fun notify(c: Context, k: Knot, why: String? = null, together: Boolean = false) {
        channel(c)
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        fun action(label: String, what: String, mins: Int = 0, at: Long = 0L): Notification.Action {
            val pi = PendingIntent.getBroadcast(c, k.id * 8 + what.length + mins,
                Intent(c, ActionReceiver::class.java).setAction(what).putExtra("id", k.id).putExtra("mins", mins).putExtra("at", at),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            return Notification.Action.Builder(null, label, pi).build()
        }
        val third = Proroga.fits(System.currentTimeMillis(), Cues.away(c))
        android.util.Log.i("Nodo", "knot ${k.id} offers ${third.label}")
        val open = PendingIntent.getActivity(c, k.id, Intent(c, MainActivity::class.java).putExtra("knot", k.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(Kit.Fixed.CHAMPAGNE)
            .setContentTitle(k.text)
            .setContentText(why ?: ("Now · " + Words.hm(k.due)))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setWhen(k.due).setShowWhen(true)
            .setContentIntent(open)
            .setAutoCancel(true)
            .addAction(action("Done", ActionReceiver.DONE))
            .addAction(action("15 min", ActionReceiver.LATER, 15))
            .addAction(when (third.kind) {
                Proroga.Kind.HOME -> action(third.label, ActionReceiver.HOME)
                Proroga.Kind.MORNING -> action(third.label, ActionReceiver.MORNING, at = third.at)
                Proroga.Kind.HOUR -> action(third.label, ActionReceiver.LATER, 60)
            })
            .apply { if (together) setGroup(GROUP).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY) }
            .build()
        runCatching { nm.notify(k.id, n) }.onFailure { android.util.Log.w("Nodo", "notify failed", it) }
    }
}

/** A knot's alarm has gone off: say so, unless it was done in the meantime. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getIntExtra("id", -1)
        val knots = Store.load(c)
        val k = knots.firstOrNull { it.id == id }
        android.util.Log.i("Nodo", "knot $id came due: ${if (k == null) "gone" else if (k.done != null) "already done" else "notifying"}")
        if (k != null && k.done == null) {
            val now = System.currentTimeMillis()
            Tenuta.said(c, listOf(k), now)
            // Firm and Tight say when they'll be back
            Reminders.notify(c, k, "Now · " + Words.hm(k.due) + Tenuta.tail(Tenuta.next(k, knots, Tenuta.holds(c), now)))
            Reminders.armReturn(c, knots)
        }
        Store.outside()
        // The knot is now overdue: the widget shows it against now
        NodoWidget.refresh(c)
    }
}

/** Tenuta: an ignored knot comes back. Late Tight knots come back together, with one buzz. */
class ReturnReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val knots = Store.load(c); val now = System.currentTimeMillis()
        val plan = Tenuta.plan(knots, Tenuta.holds(c), now)
        if (plan != null && plan.at <= now + 30_000L) {
            val ks = knots.filter { it.id in plan.ids }.sortedBy { it.due }
            android.util.Log.i("Nodo", "${ks.size} knot(s) came back")
            Tenuta.returned(c, ks, now)
            val holds = Tenuta.holds(c)
            Reminders.speak(c, ks, "${ks.size} knots still tied") { k ->
                "Still tied · was " + (if (Words.dayStart(k.due) == Words.dayStart(now)) "" else Words.dayName(k.due) + " ") + Words.hm(k.due) + Tenuta.tail(Tenuta.next(k, knots, holds, now))
            }
        }
        Reminders.armReturn(c, knots)
        Store.outside()
    }
}

/** Done and Later, from the notification, without opening Nodo. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        // A tap on the widget's Done also tells the widget where it sits
        NodoWidget.seatFrom(c, i)
        val id = i.getIntExtra("id", -1)
        synchronized(Store) {
            val knots = Store.load(c)
            val k = knots.firstOrNull { it.id == id } ?: return
            when (i.action) {
                DONE -> Store.done(knots, k)
                LATER -> { k.due = snap(System.currentTimeMillis() + i.getIntExtra("mins", 15) * MIN, System.currentTimeMillis()); k.done = null }
                MORNING -> { k.due = Proroga.morning(i.getLongExtra("at", 0L), System.currentTimeMillis()); k.done = null }
                // Off the clock: it waits for home as if tied "when I'm home"
                HOME -> { k.cue = Knot.HOME; k.done = null }
            }
            Store.save(c, knots)
        }
        Reminders.dismiss(c, id)
        Store.outside()
    }

    companion object {
        const val DONE = "com.cerniera.nodo.DONE"
        const val LATER = "com.cerniera.nodo.LATER"
        const val MORNING = "com.cerniera.nodo.MORNING"
        const val HOME = "com.cerniera.nodo.HOME"
    }
}

/** Alarms don't survive a restart, a clock change or an update: set them again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        // First what was missed, before the alarms are set again and take it as dealt with
        if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == Intent.ACTION_MY_PACKAGE_REPLACED) Reminders.catchUp(c, off = i.action == Intent.ACTION_BOOT_COMPLETED)
        Reminders.arm(c); NodoWidget.refresh(c); Cues.watch(c)
    }
}
