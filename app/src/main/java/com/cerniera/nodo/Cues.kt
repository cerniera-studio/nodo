package com.cerniera.nodo

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager

/**
 * Fluido in Nodo (18 Nov 2026): knots that untie themselves by moment rather than time.
 *
 *  - **Home.** Nodo learns home as a Wi-Fi network, once, when you say "I'm home now" in its
 *    settings. After that the phone tells Nodo whenever Wi-Fi connects (a network request with a
 *    pending intent, so nothing runs in between), and if it is home's, the home knots come due.
 *    Android shows a Wi-Fi network's name only with location permission, and to an app that's
 *    closed only with location "Allow all the time" (19 Nov 2026: chosen for usability; nothing
 *    is tracked, Nodo only reads the network's name when Wi-Fi connects).
 *  - **The backup.** Opening Nodo on home's Wi-Fi unties the home knots that were tied away from
 *    home, in case the phone didn't wake Nodo. Knots tied at home wait for the next arrival.
 *  - **An app.** The family's apps that can see the app in front (Fold Taskbar) ask Nodo which
 *    apps knots are waiting for ([CueProvider]) and tell it when one opens ([CueReceiver]).
 *  - **The next unfold** (Spiegato, 31 Dec 2026). Fold Taskbar times how long the phone was folded
 *    and says so when it is opened and unlocked; after [A_WHILE] or more, the knots that wait for
 *    it come due. Opened sooner, they go on waiting.
 *
 * When a moment comes, each knot waiting for it arrives as a notification and moves to now on the
 * thread, an ordinary knot again.
 */
object Cues {
    private const val WIFI = "com.cerniera.nodo.WIFI"
    private val HERS = listOf("home_wifi", "wifi_note", "home_seen", "home_known", "home_away")

    /**
     * What Nodo knows of home, in a file of its own so a backup to the cloud can leave it behind
     * (res/xml/backup.xml). Until 24 Dec 2026 it lay among the knots: moved out once.
     */
    private fun prefs(c: Context): android.content.SharedPreferences {
        val place = c.getSharedPreferences("place", Context.MODE_PRIVATE)
        if (!place.contains("moved")) synchronized(this) {
            if (!place.contains("moved")) {
                val old = Store.store(c); val all = old.all
                val e = place.edit(); val gone = old.edit()
                HERS.forEach { k ->
                    when (val v = all[k]) {
                        is String -> e.putString(k, v)
                        is Long -> e.putLong(k, v)
                        is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
                    }
                    gone.remove(k)
                }
                if (e.putBoolean("moved", true).commit()) gone.apply()
            }
        }
        return place
    }

    /** Fold Taskbar: the only app that can tell Nodo when another opens. */
    private const val TELLER = "com.fergusonconsultancy.foldtaskbar"

    /** Whether anything on this phone can say when an app opens. Without it, a knot tied to one would wait for ever. */
    fun hearsApps(c: Context) = runCatching { c.packageManager.getPackageInfo(TELLER, 0) }.isSuccess

    /** How long folded counts as a while (Mechack, 31 Dec 2026): a quick look at the big screen isn't settling down to it. */
    const val A_WHILE = 30 * MIN

    /**
     * Whether an unfold can be heard: a phone with a hinge, and a Fold Taskbar that says it tells
     * (older ones don't). Without either, a knot tied to one would wait for ever.
     */
    fun hearsUnfold(c: Context) = runCatching {
        c.packageManager.getApplicationInfo(TELLER, PackageManager.GET_META_DATA).metaData?.getBoolean("com.cerniera.tells.unfold") == true && folds(c)
    }.getOrDefault(false)

    /** A hinge, by its sensor. The emulator that walks Nodo through its paces has none, and is let by. */
    private fun folds(c: Context) = (BuildConfig.DEBUG && android.os.Build.HARDWARE == "ranchu") ||
        c.getSystemService(android.hardware.SensorManager::class.java)?.getDefaultSensor(android.hardware.Sensor.TYPE_HINGE_ANGLE) != null

    /** The phone was opened after [folded] ms: knots waiting for that come due if it was a while. Returns how many. */
    fun unfolded(c: Context, folded: Long): Int {
        android.util.Log.i("Nodo", "unfolded after ${folded / MIN} min")
        return if (folded >= A_WHILE) fire(c, Knot.UNFOLD) else 0
    }

    private var known: List<Pair<String, String>> = emptyList()
    private var knownAt = 0L

    /** The installed apps by name, kept for a minute: the line is read at every letter, and asking takes a while. */
    @Synchronized fun apps(c: Context): List<Pair<String, String>> {
        val now = android.os.SystemClock.elapsedRealtime()
        if (known.isEmpty() || now - knownAt > MIN) {
            val pm = c.packageManager
            known = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinctBy { it.first }
            knownAt = now
        }
        return known
    }

    /** An installed app whose name matches what was typed: exact first, then the start of a name. */
    fun findApp(c: Context, name: String): Pair<String, String>? = runCatching {
        // Google Play's Nodo may be the only Cerniera app on the phone: the words then stay as written
        if (!hearsApps(c)) return null
        val apps = apps(c)
        val n = name.trim().lowercase()
        apps.firstOrNull { it.second.lowercase() == n }
            ?: apps.filter { it.second.lowercase().startsWith(n) }.minByOrNull { it.second.length }
            // "Spotify Music" typed, "Spotify" installed
            ?: apps.firstOrNull { n.startsWith(it.second.lowercase() + " ") }
    }.getOrNull()

    /**
     * A moment has come: [what] is "home", "unfold" or "app:<package>". Every open knot waiting for it is
     * notified and moved to now. Returns how many.
     */
    fun fire(c: Context, what: String, only: Set<Int>? = null): Int = synchronized(Store) {
        val knots = Store.load(c)
        val now = System.currentTimeMillis()
        val due = knots.filter { k ->
            val cue = k.cue
            k.done == null && cue != null && (only == null || k.id in only) &&
                (cue == what || (what.startsWith("app:") && Knot.appOf(cue) == what.removePrefix("app:")))
        }
        if (due.isEmpty()) return@synchronized 0
        val why = Knot.cueCame(due[0].cue!!)
        due.forEach { it.cue = null; it.due = now }
        // Several at one moment arrive together, with one buzz
        Reminders.speak(c, due, "$why: ${due.size} knots") { why }
        Tenuta.said(c, due, now)
        Store.save(c, knots)
        android.util.Log.i("Nodo", "moment $what untied ${due.size} knot(s)")
        due.size
    }

    /** Packages that knots are waiting for, for the apps that can see what's in front. */
    fun waitingApps(c: Context): Set<String> = Store.load(c).mapNotNull { if (it.done == null) Knot.appOf(it.cue) else null }.toSet()

    /** What Fold Taskbar should listen for: those apps, and the next unfold when a knot waits for it. */
    fun waitingFor(c: Context): Set<String> = waitingApps(c) + if (Store.load(c).any { it.waiting && it.cue == Knot.UNFOLD }) setOf(Knot.UNFOLD) else emptySet()

    // ---- Home, by its Wi-Fi ------------------------------------------------------------------

    fun homeNetwork(c: Context): String? = prefs(c).getString("home_wifi", null)
    fun lastHome(c: Context): Long = prefs(c).getLong("home_seen", 0L)
    fun lastWifi(c: Context): String = prefs(c).getString("wifi_note", "").orEmpty()

    fun canReadWifi(c: Context) = c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Location "Allow all the time": what lets Nodo read the Wi-Fi's name while it is closed. */
    fun canReadInBackground(c: Context) = canReadWifi(c) && c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun locationOn(c: Context) = runCatching { c.getSystemService(android.location.LocationManager::class.java)?.isLocationEnabled ?: true }.getOrDefault(true)
    @Suppress("DEPRECATION")
    fun wifiOn(c: Context) = runCatching { c.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled ?: true }.getOrDefault(true)

    /** What stops home being noticed right now, in a few words, or null when all is well. */
    enum class Problem { NO_PERMISSION, NOT_ALWAYS, LOCATION_OFF, WIFI_OFF }

    fun problem(c: Context): Problem? = when {
        homeNetwork(c) == null -> null
        !canReadWifi(c) -> Problem.NO_PERMISSION
        !canReadInBackground(c) -> Problem.NOT_ALWAYS
        !locationOn(c) -> Problem.LOCATION_OFF
        !wifiOn(c) -> Problem.WIFI_OFF
        else -> null
    }

    // ---- The backup: knots tied away from home, untied when Nodo opens at home -----------------

    private fun ids(c: Context, key: String) = prefs(c).getStringSet(key, emptySet())!!.mapNotNull { it.toIntOrNull() }.toSet()
    private fun putIds(c: Context, key: String, v: Set<Int>) = prefs(c).edit().putStringSet(key, v.map { it.toString() }.toSet()).apply()

    /** Notes, for each new home knot, whether it was tied away from home. Called on every save. */
    fun classify(c: Context, knots: List<Knot>) {
        val home = knots.filter { it.done == null && it.cue == Knot.HOME }.map { it.id }.toSet()
        val known = ids(c, "home_known"); val away = ids(c, "home_away")
        val fresh = home - known
        if (fresh.isEmpty() && known.all { it in home } && away.all { it in home }) return
        val atHome = homeNetwork(c)?.let { it == currentWifi(c) } ?: false
        putIds(c, "home_known", known.intersect(home) + fresh)
        putIds(c, "home_away", away.intersect(home) + if (atHome) emptySet() else fresh)
    }

    /** Nodo opened: if this is home's Wi-Fi, the knots tied away from home come due. Returns how many. */
    fun checkHere(c: Context): Int {
        val home = homeNetwork(c) ?: return 0
        if (!canReadWifi(c) || currentWifi(c) != home) return 0
        val away = ids(c, "home_away")
        if (away.isEmpty()) return 0
        return fire(c, Knot.HOME, only = away)
    }

    /** The Wi-Fi network the phone is on now, by name, or null (not on Wi-Fi, or its name is hidden from Nodo). */
    @Suppress("DEPRECATION")
    fun currentWifi(c: Context): String? = runCatching {
        val info = c.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo ?: return null
        info.ssid?.trim('"')?.takeIf { it.isNotEmpty() && it != "<unknown ssid>" && it != WifiManager.UNKNOWN_SSID.trim('"') }
    }.getOrNull()

    /** Remembers the Wi-Fi the phone is on as home. Returns its name, or null if it couldn't be read. */
    fun setHome(c: Context): String? {
        val name = currentWifi(c) ?: return null
        prefs(c).edit().putString("home_wifi", name).putLong("home_seen", System.currentTimeMillis()).apply()
        watch(c)
        return name
    }

    fun forgetHome(c: Context) { prefs(c).edit().remove("home_wifi").apply(); watch(c) }

    /**
     * Asks the phone to wake Nodo whenever Wi-Fi connects, while a home is set and a knot waits for
     * it. A pending intent, so Nodo needn't be running. Set again on boot and on every save.
     */
    fun watch(c: Context) {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return
        // The ask made before 24 Dec 2026, addressed to a receiver that is gone from Play's version
        PendingIntent.getBroadcast(c, 77, Intent(WIFI).setClassName(c, "com.cerniera.nodo.CueReceiver"), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_MUTABLE)
            ?.let { old -> runCatching { cm.unregisterNetworkCallback(old) }; old.cancel() }
        val pi = PendingIntent.getBroadcast(c, 77, Intent(c, WifiReceiver::class.java).setAction(WIFI), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        runCatching { cm.unregisterNetworkCallback(pi) }
        val waiting = Store.load(c).any { it.done == null && it.cue == Knot.HOME }
        if (homeNetwork(c) == null || !waiting) return
        runCatching {
            cm.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), pi)
        }.onFailure { android.util.Log.w("Nodo", "could not watch Wi-Fi", it) }
    }

    /** Wi-Fi connected: if it's home's (and home wasn't just seen), the home knots come due. */
    fun wifiChanged(c: Context) {
        val home = homeNetwork(c) ?: return
        val now = System.currentTimeMillis()
        val name = currentWifi(c)
        prefs(c).edit().putString("wifi_note", (name ?: "a network whose name Nodo can't read") + " at " + Words.hm(now)).apply()
        if (name != home) return
        // A brief drop and reconnect at home isn't arriving home
        val seen = lastHome(c)
        prefs(c).edit().putLong("home_seen", now).apply()
        if (now - seen < 20 * MIN) return
        fire(c, Knot.HOME)
    }
}

/** Wi-Fi connected, from [Cues.watch]. Private to Nodo: no other app can send it. */
class WifiReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pending = goAsync()
        Thread {
            try { Cues.wifiChanged(c); Store.outside() } finally { pending.finish() }
        }.start()
    }
}

/**
 * What Nodo shares, and only with the family's apps, known by their signing certificates (24 Dec
 * 2026; until then by name, and the list of apps with anyone):
 *  - `/apps`: one row (`package`) per app a knot is waiting for, never the words. Read by Fold
 *    Taskbar, so it tells Nodo only about apps that matter. One more row, `unfold`, while a knot
 *    waits for the next unfold.
 *  - `/next`: the knot that matters most, for Momento (Fold Widgets) and Diurno (Sveglia).
 *  - the call `front`, with a package: Fold Taskbar saying that app has opened.
 *  - the call `unfold`, with milliseconds: Fold Taskbar saying the phone is open after so long folded.
 */
class CueProvider : ContentProvider() {
    override fun onCreate() = true

    private fun kin() {
        val c = context ?: throw SecurityException("Nodo isn't ready")
        if (!com.cerniera.kit.Family.isKin(c, callingPackage, android.os.Binder.getCallingUid())) throw SecurityException("Nodo's knots are shared with Cerniera's apps only")
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        kin()
        if (uri.lastPathSegment == "next") return next()
        val out = MatrixCursor(arrayOf("package"))
        context?.let { c -> Cues.waitingFor(c).forEach { out.addRow(arrayOf(it)) }; out.setNotificationUri(c.contentResolver, URI) }
        return out
    }

    /** Anything but null tells Fold Taskbar it was heard. */
    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? {
        if (arg == null || (method != "front" && method != Knot.UNFOLD)) return null
        kin()
        val c = context ?: return null
        // From here on as Nodo itself: the notification and the widget are its own
        val who = android.os.Binder.clearCallingIdentity()
        try { if ((if (method == Knot.UNFOLD) Cues.unfolded(c, arg.toLongOrNull() ?: 0L) else Cues.fire(c, "app:$arg")) > 0) Store.outside() } finally { android.os.Binder.restoreCallingIdentity(who) }
        return android.os.Bundle()
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.dir/vnd.cerniera.cue"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0

    /**
     * The knot that matters most now, for Momento's notes in Fold Widgets (22 Nov 2026): the
     * earliest late knot, else the next one due within two hours, else none. Its words leave Nodo
     * only here ([kin]).
     */
    private fun next(): Cursor {
        val out = MatrixCursor(arrayOf("id", "text", "due", "late", "weight", "late_count"))
        val c = context ?: return out
        val now = System.currentTimeMillis()
        val open = Store.load(c).filter { it.open && it.cue == null && !it.pending }
        val late = open.filter { it.due < now }.sortedBy { it.due }
        val k = late.firstOrNull() ?: open.filter { it.due - now in 0..2 * HOUR }.minByOrNull { it.due }
        k?.let { out.addRow(arrayOf<Any>(it.id, it.text, it.due, if (it.due < now) 1 else 0, it.weight, late.size)) }
        out.setNotificationUri(c.contentResolver, NEXT)
        return out
    }

    companion object {
        val URI: Uri = Uri.parse("content://com.cerniera.nodo.cues/apps")
        val NEXT: Uri = Uri.parse("content://com.cerniera.nodo.cues/next")
    }
}
