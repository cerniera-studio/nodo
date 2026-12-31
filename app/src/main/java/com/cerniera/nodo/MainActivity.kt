package com.cerniera.nodo

import com.cerniera.kit.Tier
import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.cerniera.kit.Card
import com.cerniera.kit.Crash
import com.cerniera.kit.Kit
import com.cerniera.kit.Row
import com.cerniera.kit.Segmented
import com.cerniera.kit.Sheet
import com.cerniera.kit.Toggle
import com.cerniera.kit.endValue
import com.cerniera.kit.pressable
import com.cerniera.kit.primary
import com.cerniera.kit.px
import com.cerniera.kit.rounded
import com.cerniera.kit.text
import com.cerniera.kit.withAlpha
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Nodo: reminders as knots on one thread, the crease as now. The thread fills the glass; the line
 * for a new knot, a knot's detail and the settings come forward only when asked for.
 */
class MainActivity : Activity(), ThreadView.Listener {
    private lateinit var feel: Feel
    private lateinit var root: FrameLayout
    private lateinit var thread: ThreadView
    private lateinit var scrim: View
    private lateinit var panel: FrameLayout
    private lateinit var permit: TextView
    private var knots: MutableList<Knot> = mutableListOf()
    /** The thread as Nodo last read or wrote it: what [join] tells the two sides' changes apart by. */
    private var base: List<Knot> = emptyList()
    private var open: Int? = null
    /** The open knot's text field, so an edit in progress survives the panel being rebuilt. */
    private var whatField: EditText? = null
    private var tieField: EditText? = null
    private var tieKnot: Knot? = null
    private var insets = intArrayOf(0, 0, 0, 0)

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (Crash.show(this, "Nodo")) return
        // Opened from the widget: it learns where it sits from the tap
        NodoWidget.seatFrom(this, intent)
        // Visconti, always: the thread is drawn for the dark
        Kit.dark = true
        window.setDecorFitsSystemWindows(false)
        @Suppress("DEPRECATION")      // Android 15 and later leave the bars clear by themselves; 12 to 14 need telling
        run { window.statusBarColor = 0; window.navigationBarColor = 0 }
        feel = Feel.get(this)

        // The emulator's walk speaks to Nodo through its intent. Google Play's version hears none of it,
        // or any app on the phone could empty the thread or tie a knot
        if (BuildConfig.DEBUG) when (intent?.getStringExtra("seed")) {
            "examples" -> Store.save(this, Store.examples())
            // Mechack's own case on the Fold: one knot on the thread
            "one" -> Store.save(this, mutableListOf(Knot(1, "Run bath", System.currentTimeMillis() + 50 * MIN)))
            "none" -> Store.save(this, mutableListOf())
        }
        take()
        // Test only (22 Nov 2026): the widget at the family's size matrix, written to files/matrix-<tag>-WxH.png,
        // and, with the examples, the picker's preview on the family's one canvas (960 px at 2.625 px per dp)
        if (BuildConfig.DEBUG) intent?.getStringExtra("matrix")?.let { tag ->
            val ground = com.cerniera.kit.Ground.flat(0xFF1B211E.toInt())
            val now = System.currentTimeMillis()
            for (sz in listOf("192x164", "255x164", "255x267", "255x361", "128x267", "177x226", "177x300", "177x480", "385x226", "385x480", "560x300", "300x120", "110x110",
                // One column: the cover on its side (24 Dec 2026)
                "72x360", "96x380", "130x420", "72x200", "340x170", "248x184", "260x260", "430x536")) {
                val (w, h) = sz.split("x").map { it.toFloat() }
                val b = Painter.draw(this, w, h, 2.625f, com.cerniera.kit.Finish.VETRO, ground, knots, now, 24f).bitmap
                java.io.File(filesDir, "matrix-$tag-$sz.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
            if (tag == "examples") {
                val pv = Painter.draw(this, 255f, 164f, 2.625f, com.cerniera.kit.Finish.CARBONIO, com.cerniera.kit.Ground.flat(0xFF16191A.toInt()), knots, now, 24f).bitmap
                val out = android.graphics.Bitmap.createBitmap(960, 960, android.graphics.Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(out).drawBitmap(pv, ((960 - pv.width) / 2).toFloat(), ((960 - pv.height) / 2).toFloat(), null)
                java.io.File(filesDir, "preview_nodo.png").outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }

        root = FrameLayout(this).apply { setBackgroundColor(Kit.Fixed.VISCONTI_GROUND) }
        thread = ThreadView(this, feel, this)
        root.addView(thread, FrameLayout.LayoutParams(-1, -1))
        scrim = View(this).apply { setBackgroundColor(0x59050807); alpha = 0f; visibility = View.GONE; setOnClickListener { closeDetail() } }
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        panel = FrameLayout(this).apply { visibility = View.GONE; elevation = px(6).toFloat() }
        root.addView(panel, FrameLayout.LayoutParams(-2, -2))
        permit = text("", 13f, Kit.Fixed.IVORY, 500).apply {
            setPadding(px(14), px(9), px(16), px(9))
            background = rounded(0xFF1C2522.toInt(), px(18).toFloat(), withAlpha(Kit.Fixed.ROSSO, 0.6f), px(1))
            visibility = View.GONE; pressable()
            setOnClickListener { askPermits() }
        }
        root.addView(permit, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        root.setOnApplyWindowInsetsListener { _, i ->
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insets = intArrayOf(b.left, b.top, b.right, b.bottom)
            // The keyboard: the line being typed docks above it, and the thread gathers above the line
            val k = i.getInsets(WindowInsets.Type.ime()).bottom
            if (k != keys) { keys = k; root.post { redock() } }
            (permit.layoutParams as FrameLayout.LayoutParams).bottomMargin = b.bottom + px(14)
            i
        }
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) root.post { redock() } }
        setContentView(root)
        thread.knots = knots
        if (BuildConfig.DEBUG) record()
        root.viewTreeObserver.addOnGlobalLayoutListener { heedBack() }
        handle(intent)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); NodoWidget.seatFrom(this, i); if (::thread.isInitialized) handle(i) }

    /** From a notification or the widget: a knot's id. */
    private fun handle(i: Intent?) {
        i ?: return
        if (BuildConfig.DEBUG && rehearse(i)) return
        val id = i.getIntExtra("knot", -1)
        if (id >= 0) root.post { knots.firstOrNull { it.id == id }?.let { tapped(it) } }
    }

    /** The emulator's walk-through (open, add, type and the rest), in debug builds only. True when it took the intent. */
    private fun rehearse(i: Intent): Boolean {
        val hooks = listOf("add", "age", "cue", "open", "type")
        if (hooks.none { i.hasExtra(it) }) return false
        i.getStringExtra("add")?.let { s ->
            val p = read(s)
            knots += Knot(Store.newId(knots), p.text, p.due ?: System.currentTimeMillis() + HOUR, cue = p.cue).also { repeatFrom(it, p.repeat); it.weight = i.getIntExtra("weight", 1) }; changed()
        }
        // Test only (Tenuta): late knots as if they last spoke this many minutes earlier, after so many returns
        if (i.hasExtra("age")) { Tenuta.age(this, i.getIntExtra("age", 0), if (i.hasExtra("returns")) i.getIntExtra("returns", 0) else null); Reminders.armReturn(this, knots); thread.kick() }
        // The emulator test sends a moment as the family's apps will
        i.getStringExtra("cue")?.let { what -> Cues.fire(this, what); join(); thread.kick() }
        root.post {
            when {
                i.getStringExtra("open") == "notice" -> locationNotice({}, {})
                i.getStringExtra("open") == "settings" -> settings()
                i.getStringExtra("open") == "widget" -> widgetSheet()
                i.getStringExtra("open") == "scene" -> scene()
                // Test only: ask the launcher to place the widget, as "Add to home screen" does
                i.getStringExtra("open") == "pin" -> getSystemService(android.appwidget.AppWidgetManager::class.java)
                    ?.requestPinAppWidget(android.content.ComponentName(this, NodoWidget::class.java), null, null)
                // Test only (Alla lettera): words typed a letter at a time, into a new knot or the next one's detail
                i.getStringExtra("type") != null -> {
                    if (i.getStringExtra("open") == "next") { next()?.let { tapped(it) }; whatField?.let { f -> f.requestFocus(); f.setSelection(f.text.length); showKeys(f) } }
                    else Knot(Store.newId(knots), "", snap(System.currentTimeMillis() + 5 * HOUR, System.currentTimeMillis()), pending = true).let { knots += it; thread.kick(); tie(it) }
                    i.getStringExtra("type")!!.forEachIndexed { n, ch -> root.postDelayed({ (tieField ?: whatField)?.append(ch.toString()) }, 900L + n * 70L) }
                }
                i.getStringExtra("open") == "next" -> knots.filter { it.done == null }.minByOrNull { it.due }?.let { tapped(it) }
            }
        }
        return true
    }

    override fun onResume() {
        super.onResume()
        // After a crash Nodo opens on the report alone (Crash.show): nothing else exists yet
        if (!::thread.isInitialized) return
        // Done or Later may have been pressed on a notification while Nodo was away
        if (tieField != null) join() else { take(); thread.knots = knots; open?.let { id -> knots.firstOrNull { it.id == id }?.let { showDetail(it) } ?: closeDetail() } }
        Reminders.arm(this, knots, seen = true)
        permits()
        // The backup for home: opened on home's Wi-Fi, knots tied away from home come due
        Thread {
            if (Cues.checkHere(applicationContext) > 0) Store.outside()
        }.start()
        root.post { if (thread.lowerHalfFree() && open == null && tieField == null) showNext() }
    }

    override fun onStart() { super.onStart(); Store.watcher = { outside() } }
    override fun onStop() { Store.watcher = null; super.onStop() }

    /** The stored thread, afresh. */
    private fun take() { base = Store.load(this); knots = base.map { Weave.copy(it) }.toMutableList() }

    /** What changed in the stored thread, brought into the one in hand. */
    private fun join() {
        val named = tieKnot?.id
        synchronized(Store) { val stored = Store.load(this); Weave.join(base, knots, stored); base = stored }
        // A knot still being named isn't stored yet: if its number was taken meanwhile, the line follows it
        tieKnot?.let { k -> if (k.id != named) { thread.worded = k.id; tieField?.let { f -> heard(k, read(f.text.toString())) } } }
    }

    /** Saves the thread in hand, never over a change made outside it. */
    private fun keep() = synchronized(Store) { join(); Store.save(this, knots); base = Store.load(this) }

    /** The thread changed outside Nodo (Done in the shade, a knot coming back): take it up where it stands. */
    private fun outside() {
        if (!::thread.isInitialized) return
        if (thread.held()) { root.postDelayed({ if (Store.watcher != null) outside() }, 400); return }
        join(); thread.renew(knots)
        if (tieField != null) return
        open?.let { id -> val k = knots.firstOrNull { it.id == id }; if (k != null && (k.done == null || panelTransient)) refreshDetail(k)
            else { closeDetail(); if (!panelTransient && next() == null) { open = null; panel.visibility = View.GONE } } }
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        // After a crash Nodo opens on the report alone (Crash.show): nothing else exists yet
        if (!::thread.isInitialized) return
        // Folding or turning: the thread lays itself out again, and the detail follows it. Half way
        // through a word, the keyboard comes back with the line
        if (keys > 0) root.postDelayed({ (tieField ?: whatField?.takeIf { it.hasFocus() })?.let { if (keys == 0) showKeys(it) } }, 450)
        root.post {
            when {
                // Tying a knot: the field follows its knot to the thread's new place, text and all
                tieField != null -> redock()
                // Half way through a word in the same shape: leave the line as it is, only see that it sits right
                whatField?.hasFocus() == true && panel.visibility == View.VISIBLE && thread.shape == laidFor -> {
                    if (stowed == null) knots.firstOrNull { it.id == open }?.let { place(it) }
                    redock()
                }
                thread.lowerHalfFree() -> (open?.let { id -> knots.firstOrNull { it.id == id } } ?: next())?.let { showDetail(it) }
                open != null && panelTransient -> knots.firstOrNull { it.id == open }?.let { showDetail(it) } ?: closeDetail()
                else -> closeDetail()
            }
        }
    }

    // ---- Back closes what came forward -----------------------------------------------------

    /** What Back would close now: the settings, the line being typed, or a knot's detail. */
    private fun forward() = ::thread.isInitialized && (settingsSheet?.closing == false || tieField != null || (open != null && panelTransient))

    private fun back() {
        when {
            settingsSheet?.closing == false -> settingsSheet?.dismiss()
            tieField != null -> endTie()
            open != null && panelTransient -> closeDetail()
        }
    }

    /** Android 13 and later: registered only while there is something to close, so otherwise Back shows home beneath as it goes. */
    private var closes: Any? = null

    /** Looked at after every layout, since whatever comes forward or goes away is laid out. */
    private fun heedBack() {
        if (Build.VERSION.SDK_INT < 33) return
        val held = closes as OnBackInvokedCallback?
        if (forward() && held == null) closes = OnBackInvokedCallback { back(); root.post { heedBack() } }
            .also { onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
        else if (!forward() && held != null) { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(held); closes = null }
    }

    @Deprecated("Android 12 only: later ones ask heedBack")
    override fun onBackPressed() { if (forward()) back() else @Suppress("DEPRECATION") super.onBackPressed() }

    // ---- The thread's listener -------------------------------------------------------------

    override fun changed() { keep(); thread.kick(); open?.let { id -> knots.firstOrNull { it.id == id }?.let { refreshDetail(it) } } }

    override fun tapped(k: Knot) { showDetail(k) }

    override fun tying() = tieField != null

    override fun tie(k: Knot) {
        tieKnot = k
        Thread { Cues.apps(applicationContext) }.start()
        val f = EditText(this).apply {
            hint = "Tomorrow half 3 call the bank"
            textSize = 16f
            setTextColor(Kit.Fixed.IVORY); setHintTextColor(0xFF85887F.toInt())
            typeface = Kit.sans(context, 400)
            background = rounded(0xFF1C2522.toInt(), px(24).toFloat(), Kit.Fixed.CHAMPAGNE, px(1))
            setPadding(px(18), px(9), px(18), px(9)); minHeight = px(LINE); gravity = Gravity.CENTER_VERTICAL
            line()
            contentDescription = "What to remember"
            setOnEditorActionListener { _, action, ev -> if (action == EditorInfo.IME_ACTION_DONE || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { endTie(); true } else false }
        }
        Lettera(f, ::read) { r -> heard(k, r); f.stateDescription = thread.said }
        tieField = f
        // Turned on the main screen, the detail in the lower half gives its place to the line
        panel.visibility = View.GONE; panel.removeAllViews(); whatField = null
        permit.visibility = View.GONE
        thread.reading = null; thread.worded = k.id
        val (lp, foot) = dock()
        root.addView(f, lp); thread.room = foot
        // The line comes out of the knot it belongs to
        val from = thread.at(k)
        f.alpha = 0f; f.animate().alpha(1f).setDuration(Kit.QUICK).start()
        settle(f, from.x - px(30), from.y - px(LINE) / 2)
        f.requestFocus()
        f.postDelayed({ showKeys(f) }, 60)
    }

    // ---- Alla lettera: the line being typed (22 Dec 2026) ----------------------------------

    private val LINE = 48
    /** The keyboard's height, 0 when it is away. */
    private var keys = 0
    /** The detail while its words are being typed: only the line shows, docked. Holds what was put away. */
    private var stowed: Map<View, Int>? = null
    /** The shape the detail was last built for. */
    private var laidFor: ThreadView.Shape? = null
    private var lastSaid: String? = null

    /** What the typing fields share: one line, the glass left in view when turned, the thread's own colours. */
    private fun EditText.line() {
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        // Turned, Android would cover the screen with a field of its own and hide the thread
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        textCursorDrawable = android.graphics.drawable.GradientDrawable().apply { setColor(Kit.Fixed.CHAMPAGNE); setSize(px(2), 0) }
        highlightColor = withAlpha(Kit.Fixed.CHAMPAGNE, 0.3f)
    }

    private fun showKeys(f: View) { getSystemService(InputMethodManager::class.java)?.showSoftInput(f, 0) }

    /** The line, read: its words, its time or moment, its repeat. An app Nodo can't find leaves the words as they were. */
    private fun read(raw: String) = Words.read(raw, System.currentTimeMillis(), unfold = { Cues.hearsUnfold(this) }) { name -> Cues.findApp(this, name)?.let { Knot.app(it.first, it.second) } }

    /** The words so far, for [k]: the knot slides to the moment they give, with a soft tick when it changes. */
    private fun heard(k: Knot, r: Words.Read) {
        thread.reading = if (!r.understood) null else Knot(k.id, k.text, r.due ?: k.due, k.weight, null, k.repeat, k.pending, r.cue ?: if (r.due == null) k.cue else null).also { repeatFrom(it, r.repeat) }
        val said = if (r.understood) (if (thread.worded == k.id) thread.said else Words.whenLine(thread.reading!!, System.currentTimeMillis())) else null
        if (said != null && said != lastSaid) feel.tick(0.35f)
        lastSaid = said
        write(1200)
    }

    /**
     * Where the line sits while it is typed, and the foot of the room it leaves the thread: above the
     * keyboard, the width of the cover; on the main screen upright in the half that holds what's to
     * come, clear of the crease; turned, centred.
     */
    private fun dock(): Pair<FrameLayout.LayoutParams, Int> {
        val (l, _, r, b) = insets.toList()
        val w = root.width; val wide = w - l - r - px(24)
        val lp = FrameLayout.LayoutParams(wide, -2, Gravity.BOTTOM or Gravity.START)
        lp.leftMargin = l + px(12)
        when (thread.shape) {
            ThreadView.Shape.COVER_P -> {}
            ThreadView.Shape.MAIN_P -> { lp.width = w / 2 - px(48); lp.leftMargin = w / 2 + px(24) }
            // Beside the thread, at its height, which then runs out of the line
            ThreadView.Shape.COVER_L -> {
                val foot = root.height - maxOf(b, keys)
                lp.width = ((w - l - r) * thread.LINE_SHARE).toInt()
                lp.bottomMargin = root.height - (thread.lineMiddle(foot) + px(LINE) / 2f).toInt()
                return lp to foot
            }
            ThreadView.Shape.MAIN_L -> { lp.width = minOf(wide, px(560)); lp.leftMargin = l + (w - l - r - lp.width) / 2 }
        }
        lp.bottomMargin = maxOf(b + px(14), keys + px(10))
        return lp to root.height - lp.bottomMargin - px(LINE + 8)
    }

    /** Glides [v] from where it is seen (or from a given place) to where it has just been laid. */
    private fun settle(v: View, fromX: Float = v.x, fromY: Float = v.y) {
        v.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(x: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                v.removeOnLayoutChangeListener(this)
                v.translationX = fromX - l; v.translationY = fromY - t
                v.animate().translationX(0f).translationY(0f).setDuration(Kit.GLIDE).setInterpolator(Kit.ease).start()
            }
        })
        v.requestLayout()
    }

    /** The keyboard came, went or changed, or the glass turned: the line and the thread take their places again. */
    private fun redock() {
        val f = tieField
        if (f != null) { val (lp, foot) = dock(); settle(f); f.layoutParams = lp; thread.room = foot; write(900) } else quieten()
    }

    /**
     * A knot's detail while its words are being typed: everything but the line steps back, the line
     * docks above the keyboard, and the thread is left in view for the knot to slide along.
     */
    private fun quieten() {
        if (!::thread.isInitialized || tieField != null) return
        val k = open?.let { id -> knots.firstOrNull { it.id == id } }
        val f = whatField
        val typing = k != null && f != null && keys > 0 && f.hasFocus() && panel.visibility == View.VISIBLE
        val body = f?.parent as? LinearLayout
        if (typing && body != null) {
            if (stowed == null) {
                stowed = (0 until body.childCount).map { body.getChildAt(it) }.filter { it !== f }.associateWith { it.visibility }
                stowed!!.keys.forEach { it.visibility = View.GONE }
                body.setPadding(px(18), px(5), px(18), px(5))
            }
            val (lp, foot) = dock()
            settle(panel); panel.layoutParams = lp
            thread.room = foot; thread.worded = k!!.id
            scrim.animate().alpha(0f).setDuration(Kit.QUICK).withEndAction(null).start()
        } else {
            val was = stowed
            thread.worded = null
            if (was != null) {
                stowed = null
                was.forEach { (v, vis) -> v.visibility = vis }
                body?.setPadding(px(18), px(16), px(18), px(14))
                if (k != null) { settle(panel); place(k); if (panelTransient) scrim.animate().alpha(1f).setDuration(Kit.SETTLE).start() }
            }
        }
        write(900)
    }

    override fun endTie() {
        val f = tieField ?: return; val k = tieKnot
        tieField = null; tieKnot = null
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(f.windowToken, 0)
        root.removeView(f)
        val p = read(f.text.toString())
        if (k != null) {
            if (p.text.isEmpty()) { knots.remove(k); feel.slip() }
            else {
                k.text = p.text; p.due?.let { k.due = it; feel.tick() }; k.pending = false
                repeatFrom(k, p.repeat)
                // A moment in the words ("when I'm home"): the knot waits for it, unless a time was given too
                if (p.cue != null) { k.cue = p.cue; feel.tick() }
                Store.setSeenHint(this)
            }
        }
        // The knot is where its words put it: the thread opens out again around it
        thread.reading = null; thread.worded = null; lastSaid = null
        permits()
        if (k != null) changed()
        if (thread.lowerHalfFree()) showNext()
        // The first knot tied is when a notification first means something: Android asks then, once
        if (k != null && p.text.isNotEmpty() && !Store.askedNotes(this)) askNotes()
    }

    // ---- A knot's detail ------------------------------------------------------------------

    /** Transient everywhere but the main screen turned, where the lower half always holds a knot. */
    private val panelTransient get() = !thread.lowerHalfFree()

    private fun next() = knots.filter { it.done == null }.minByOrNull { it.due }

    private fun showNext() { next()?.let { showDetail(it) } }

    private fun showDetail(k: Knot) {
        if (tieField != null) endTie()
        // Turning or folding rebuilds the panel: keep what was being typed into this knot
        val carry = whatField?.takeIf { open == k.id && it.hasFocus() }?.let { it.text.toString() to it.selectionEnd }
        open = k.id; thread.selected = k.id
        stowed = null; laidFor = thread.shape; thread.reading = null; lastSaid = null
        panel.removeAllViews()
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xFF19211E.toInt(), px(26).toFloat(), withAlpha(Kit.Fixed.CHAMPAGNE, 0.18f), px(1))
            setPadding(px(18), px(16), px(18), px(14))
            isClickable = true
        }
        fill(body, k)
        carry?.let { (t, at) -> whatField?.apply { requestFocus(); setText(t); setSelection(at.coerceIn(0, t.length)) } }
        val maxH = (root.height * (if (thread.shape == ThreadView.Shape.COVER_P) 0.72f else 1f)).toInt()
        val scroll = object : ScrollView(this) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxOf(px(120), maxH - px(32) - insets[1] - insets[3]), MeasureSpec.AT_MOST))
        }.apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(body) }
        panel.addView(scroll, FrameLayout.LayoutParams(-1, -2))
        place(k)
        if (panel.visibility != View.VISIBLE) {
            panel.visibility = View.VISIBLE; panel.alpha = 0f; panel.translationY = px(14).toFloat()
            panel.animate().alpha(1f).translationY(0f).setDuration(Kit.GLIDE).setInterpolator(Kit.ease).start()
        }
        if (panelTransient) { scrim.visibility = View.VISIBLE; scrim.animate().alpha(1f).setDuration(Kit.SETTLE).start() }
        else { scrim.alpha = 0f; scrim.visibility = View.GONE }
        quieten()
    }

    private fun refreshDetail(k: Knot) { if (open == k.id && panel.visibility == View.VISIBLE) showDetail(k) }

    /** Where the detail goes: the half away from the knot, the lower half, or the foot of the cover. */
    private fun place(k: Knot) {
        val lp = FrameLayout.LayoutParams(-1, -2)
        val (l, t, r, b) = insets.toList()
        val w = root.width; val h = root.height
        when (thread.shape) {
            ThreadView.Shape.MAIN_L -> { lp.gravity = Gravity.TOP; lp.leftMargin = l + px(28); lp.rightMargin = r + px(28); lp.topMargin = h / 2 + px(20); lp.height = h / 2 - px(20) - px(20) - b }
            ThreadView.Shape.MAIN_P -> {
                val onRight = thread.at(k).x > w / 2
                lp.width = w / 2 - px(48); lp.gravity = Gravity.BOTTOM or Gravity.START
                lp.leftMargin = if (onRight) l + px(24) else w / 2 + px(24); lp.bottomMargin = b + px(24)
            }
            ThreadView.Shape.COVER_L -> { lp.width = minOf(px(460), (w * 0.52f).toInt()); lp.gravity = Gravity.END or Gravity.CENTER_VERTICAL; lp.rightMargin = r + px(16); lp.topMargin = t + px(12); lp.bottomMargin = b + px(12) }
            ThreadView.Shape.COVER_P -> { lp.gravity = Gravity.BOTTOM; lp.leftMargin = l + px(12); lp.rightMargin = r + px(12); lp.bottomMargin = b + px(14) }
        }
        panel.layoutParams = lp
    }

    private fun closeDetail() {
        if (thread.lowerHalfFree()) { showNext(); return }
        open = null; thread.selected = null; thread.reading = null; thread.worded = null; stowed = null
        whatField?.let { if (it.hasFocus()) getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken, 0) }; whatField = null
        panel.animate().alpha(0f).translationY(px(10).toFloat()).setDuration(Kit.QUICK).withEndAction { panel.visibility = View.GONE; panel.removeAllViews() }.start()
        scrim.animate().alpha(0f).setDuration(Kit.QUICK).withEndAction { scrim.visibility = View.GONE }.start()
    }

    private fun label(s: String) = text(s.uppercase(), 10.5f, 0xFF6E716A.toInt(), 500).apply { letterSpacing = 0.2f; setPadding(0, px(14), 0, px(7)) }

    private fun fill(body: LinearLayout, k: Knot) {
        val now = System.currentTimeMillis()
        val what = EditText(this).apply {
            whatField = this
            setText(k.text); textSize = 20f; setTextColor(Kit.Fixed.IVORY); typeface = Kit.sans(context, 400)
            background = null; setPadding(0, px(2), 0, px(6)); line()
            contentDescription = "Reminder"
            fun commit() {
                val p = read(text.toString())
                getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0); clearFocus()
                // Tied: the panel is built again from the knot, not from the words just read
                whatField = null
                if (p.text.isNotEmpty() && (p.text != k.text || p.understood)) {
                    k.text = p.text; p.due?.let { k.due = it; k.done = null; k.cue = null }
                    repeatFrom(k, p.repeat)
                    if (p.cue != null) { k.cue = p.cue; k.done = null }
                }
                changed()
            }
            setOnEditorActionListener { _, a, ev -> if (a == EditorInfo.IME_ACTION_DONE || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { if (whatField === this) commit(); true } else false }
        }
        body.addView(what, LinearLayout.LayoutParams(-1, -2))
        body.addView(View(this).apply { setBackgroundColor(withAlpha(Kit.Fixed.CHAMPAGNE, 0.18f)) }, LinearLayout.LayoutParams(-1, px(1)))
        // An overdue knot that will come back says when, beside how late it is
        fun due() = System.currentTimeMillis().let { n -> Words.whenLine(k, n) + Tenuta.tail(Tenuta.next(k, knots, Tenuta.holds(this), n)) }
        val whenText = text(due(), 13.5f, if (k.late(now)) 0xFFFF6A6F.toInt() else Kit.Fixed.CHAMPAGNE, 400).apply { setPadding(0, px(8), 0, 0) }
        body.addView(whenText)
        // Alla lettera: words typed here glow and move the knot just as a new knot's do
        Lettera(what, ::read) { r ->
            heard(k, r)
            val say = thread.reading?.let { Words.whenLine(it, System.currentTimeMillis()) }
            whenText.text = say ?: due(); what.stateDescription = say
            whenText.setTextColor(if ((thread.reading ?: k).late(System.currentTimeMillis())) 0xFFFF6A6F.toInt() else Kit.Fixed.CHAMPAGNE)
        }

        body.addView(label("Later"))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun offer(name: String, lit: Boolean = false, go: () -> Unit) = chips.addView(chip(name) { feel.tick(); go(); k.done = null; changed() }.also { selectChip(it, lit) },
            LinearLayout.LayoutParams(-2, -2).apply { if (chips.childCount > 0) marginStart = px(6) })
        later(now).forEachIndexed { i, (name, t) ->
            // Spiegato: beside the short waits, in sight on the cover, and lit while the knot waits for it
            if (i == 2 && (k.cue == Knot.UNFOLD || Cues.hearsUnfold(this))) offer("Next unfold", lit = k.cue == Knot.UNFOLD) { k.cue = Knot.UNFOLD }
            offer(name) { k.due = snap(t, System.currentTimeMillis()); k.cue = null }
        }
        // The chips' 48 dp for the finger reaches into the space round them, so the row stands no taller
        body.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(chips) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = -px(6); bottomMargin = -px(6) })

        // Tenuta: what the weight means, in one quiet line. Turned, on either screen, it sits beside the
        // heading instead of under the choice, so Done is no further down than it was
        val grip = text(Tenuta.words(k.weight), 12.5f, 0xFFA9A496.toInt(), 400)
        val beside = thread.shape == ThreadView.Shape.COVER_L || thread.shape == ThreadView.Shape.MAIN_L
        if (beside) body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
            addView(label("Weight"))
            addView(grip.apply { gravity = Gravity.END; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(px(12), 0, 0, px(6)) }, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(-1, -2))
        else body.addView(label("Weight"))
        body.addView(Segmented(this, listOf("Light", "Firm", "Tight"), k.weight - 1) { i ->
            k.weight = i + 1
            for (j in 0..i) body.postDelayed({ feel.tick(0.5f + j * 0.25f) }, j * 60L)
            grip.text = Tenuta.words(k.weight)
            // Weighed while already late: it holds from now, not from when it first spoke
            if (k.late(System.currentTimeMillis())) Tenuta.said(this, listOf(k))
            keep(); thread.kick()
            whenText.text = due()
        })
        if (!beside) body.addView(grip.apply { setPadding(0, px(6), 0, 0) })
        body.addView(label("Repeat"))
        repeatChooser(body, k)

        val acts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(16), 0, 0) }
        acts.addView(primary(if (k.done != null) "Not done" else "Done") {
            if (k.done != null) { k.done = null; feel.slip(); if (k.due < System.currentTimeMillis()) k.due = snap(System.currentTimeMillis() + HOUR, System.currentTimeMillis()) }
            else { Store.done(knots, k); feel.cinch() }
            keep(); thread.kick()
            if (panelTransient) closeDetail() else showNext()
        }.apply { setPadding(px(22), px(11), px(22), px(11)); textSize = 14.5f })
        acts.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        fun ghost(s: String, go: () -> Unit) = text(s, 14f, 0xFFA9A496.toInt(), 400).apply { setPadding(px(10), px(10), px(10), px(10)); pressable(); setOnClickListener { go() } }
        acts.addView(ghost("Untie") {
            knots.remove(k); feel.slip(); keep(); thread.kick()
            if (panelTransient) closeDetail() else { open = null; showNext(); if (next() == null) { panel.visibility = View.GONE } }
        })
        if (panelTransient) acts.addView(ghost("Close") { closeDetail() })
        body.addView(acts)
    }

    // ---- Ricorrenza: repeats (11 Dec 2026) -------------------------------------------------

    /** A repeat read from the words onto [k]: monthly and yearly keep the day the knot now sits on. */
    private fun repeatFrom(k: Knot, read: String?) {
        val r = read ?: return
        k.repeat = when (Knot.kind(r)) { Knot.MONTHLY, Knot.YEARLY -> Knot.repeatFor(Knot.kind(r), k.due); else -> r }
    }

    /**
     * The repeat chips: Once, Daily, Mon–Fri, Weekly, Every 2 weeks, Monthly, Yearly, Days. They
     * scroll sideways as Later's do, so the cover keeps them on one line. Days opens a row of seven
     * under them; below, one quiet line says the repeat in words ("Every month on the 31st…").
     */
    private fun repeatChooser(body: LinearLayout, k: Knot) {
        val kinds = Knot.KINDS
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, px(6), 0, 0) }
        val line = text("", 12.5f, 0xFFA9A496.toInt(), 400).apply { setPadding(0, px(6), 0, 0) }
        val days = mutableSetOf<Int>()
        // Days keeps its row open even while one weekday-set happens to match a preset
        var daysOpen = Knot.kind(k.repeat) == Knot.DAYS
        fun chosen() = if (daysOpen) Knot.DAYS else Knot.kind(k.repeat).let { if (it in kinds) it else Knot.NONE }
        lateinit var paint: () -> Unit
        fun set(r: String) { k.repeat = r; keep(); thread.kick(); paint() }

        kinds.forEachIndexed { i, kind ->
            chips.addView(chip(Knot.KIND_NAMES[i]) {
                feel.tick()
                if (kind == Knot.DAYS) {
                    daysOpen = true
                    days.clear(); days += Knot.days(k.repeat).ifEmpty { Knot.days(Knot.repeatFor(Knot.DAYS, k.due)) }
                    set(Knot.daysOf(days))
                } else { daysOpen = false; set(Knot.repeatFor(kind, k.due)) }
            }, LinearLayout.LayoutParams(-2, -2).apply { if (i > 0) marginStart = px(6) })
        }
        val dn = listOf("M", "T", "W", "T", "F", "S", "S"); val full = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        for (d in 1..7) dayRow.addView(chip(dn[d - 1], round = true) {
            if (d in days) { if (days.size > 1) { days -= d; feel.tick(0.5f) } } else { days += d; feel.tick(0.8f) }
            set(Knot.daysOf(days))
        }.apply { contentDescription = full[d - 1] }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (d > 1) marginStart = px(4) })

        paint = {
            val c = chosen()
            for (i in 0 until chips.childCount) selectChip(chips.getChildAt(i) as TextView, kinds[i] == c)
            if (daysOpen) { days.clear(); days += Knot.days(k.repeat) }
            for (d in 1..7) selectChip(dayRow.getChildAt(d - 1) as TextView, d in days)
            dayRow.visibility = if (daysOpen) View.VISIBLE else View.GONE
            val words = Knot.repeatLine(k.repeat)
            line.text = words ?: ""; line.visibility = if (words == null) View.GONE else View.VISIBLE
        }
        paint()
        val scroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(chips) }
        body.addView(scroll); body.addView(dayRow, LinearLayout.LayoutParams(-1, -2)); body.addView(line)
        // Bring the chosen chip into view, so a monthly knot doesn't open with Monthly off the edge
        scroll.post { chips.getChildAt(kinds.indexOf(chosen()).coerceAtLeast(0))?.let { scroll.scrollTo(maxOf(0, it.left - px(24)), 0) } }
    }

    /** A chip as Later's, with a 48 dp tap target round a 36 dp pill (Collaudo's tap rule). */
    private fun chip(s: String, round: Boolean = false, go: () -> Unit) = text(s, 13.5f, Kit.Fixed.IVORY, 400).apply {
        gravity = Gravity.CENTER; minHeight = px(48); minWidth = if (round) px(40) else 0
        setPadding(if (round) 0 else px(13), 0, if (round) 0 else px(13), 0)
        pressable(); setOnClickListener { go() }
    }

    private fun selectChip(t: TextView, on: Boolean) {
        val pill = rounded(if (on) withAlpha(Kit.Fixed.CHAMPAGNE, 0.2f) else 0xFF101613.toInt(), px(18).toFloat(),
            withAlpha(Kit.Fixed.CHAMPAGNE, if (on) 0.7f else 0.18f), px(1))
        // An inset background brings its insets in as padding: keep the chip's own
        val (l, r) = t.paddingLeft to t.paddingRight
        t.background = android.graphics.drawable.InsetDrawable(pill, 0, px(6), 0, px(6))
        t.setPadding(l, 0, r, 0)
        t.setTextColor(if (on) Kit.Fixed.CHAMPAGNE else Kit.Fixed.IVORY)
        t.isSelected = on
    }

    private fun later(now: Long): List<Pair<String, Long>> {
        val z = ZoneId.systemDefault(); val today = LocalDate.now(z)
        fun at(d: LocalDate, h: Int) = d.atTime(h, 0).atZone(z).toInstant().toEpochMilli()
        val out = mutableListOf("+15 min" to now + 15 * MIN, "+1 h" to now + HOUR)
        if (at(today, 19) > now + HOUR) out += "Tonight" to at(today, 19)
        out += "Tomorrow 09:00" to at(today.plusDays(1), 9)
        out += "Monday 09:00" to at(today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)), 9)
        return out
    }

    // ---- Fluido: knots that wait for a moment ----------------------------------------------

    private var settingsSheet: Sheet? = null
    private val ASK_HOME = 41
    private val ASK_ALWAYS = 42
    /** Location given back after it was turned off for Nodo: then "Allow all the time" too. */
    private val ASK_FINE = 43

    // ---- Settings: a tap on the name ------------------------------------------------------

    override fun settings() {
        if (tieField != null) endTie()
        settingsSheet = Sheet.show(this, "Nodo", onClose = { root.post { heedBack() } }) { s ->
            // How it works (30 Nov 2026): folded, first in the sheet, rather than at its foot. The
            // thread's notes from the doctrine card join it; the doctrine now lives on the site only.
            s.body.addView(howItWorks("Tying, moving and finishing knots", listOf(
                "Pull the loose end" to "A knot forms under your finger. Type what to remember, with its time as you'd say it: \"tonight at 10\", \"tomorrow 3\", \"half 3\", \"quarter to 9\", \"in a fortnight\".",
                "The words that glow" to "Are the ones Nodo has read as a time, a place or a repeat. The knot slides to that moment as you type, with the time beside it, so you can see it's right before you tie it. On its own, 1 to 7 is the afternoon; an hour already gone this morning means this evening.",
                "Drag a knot" to "Along the thread to move it; across the crease to mark it done. The thread follows the finger while its neighbours slide to make room.",
                "Stretch the thread" to "Spread today out or squeeze next week in. It eases back on its own.",
                "Tap a knot" to "Later, weight, repeat, done or untie. The detail comes forward only then.",
                "Weight" to "How firmly a knot holds you. Light speaks once. Firm comes back once, 15 minutes later, if you ignore it. Tight comes back after 15 minutes, then 30, then every hour, until you tie it off or move it; from 22:00 to 07:00 it waits for morning, unless it was tied for that night. Late Tight knots come back together. Each return draws the knot closer to the crease and the thread beside it taut.",
                "While the phone was off" to "Knots that came due then arrive together, once, when it's back on.",
                "Repeats" to "Type them in the words (\"every month\", \"on the 1st of every month\", \"every Tue and Thu\", \"every other week\") or choose one in a knot's detail. A monthly knot keeps its day; in a shorter month it falls on the last day.",
                "Moving fast" to "The day marks and times drop first, then the words, leaving knots sized by weight.",
            )))
            val ctx = this
            // One settings order for every Cerniera app (29 Nov 2026), as in Fold Widgets
            val order = com.cerniera.kit.SettingsOrder.Check.of(ctx)
            order.at("Access", Tier.ACCESS)
            s.body.addView(label("Access"))
            val exact = Reminders.canExact(ctx)
            val notes = notificationsOn()
            s.body.addView(Card(ctx).apply {
                row(Row(ctx, "On time", if (exact) "Knots arrive at their minute." else "Without Alarms & reminders, Android may deliver a knot a few minutes late.",
                    endValue(if (exact) "Allowed" else "Allow", if (exact) Kit.MUTED else Kit.CHAMPAGNE)) {
                    if (!exact) startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                })
                row(Row(ctx, "Notifications", if (notes) "A knot reaching now says so, with Done and Later." else "Off: knots will come due silently.",
                    endValue(if (notes) "On" else "Turn on", if (notes) Kit.MUTED else Kit.CHAMPAGNE)) {
                    startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                })
            })
            order.at("Moments", Tier.APP)
            s.body.addView(label("Moments"))
            s.body.addView(Card(ctx).apply {
                val home = Cues.homeNetwork(ctx)
                val waitingHome = knots.count { it.waiting && it.cue == Knot.HOME }
                val homeNote = if (home == null) "Type \"when I'm home, water the plants\" and the knot waits for home. Set home while you're on its Wi-Fi. Android asks for location, then for \"Allow all the time\", so Nodo can read the network's name while it's closed."
                    else "Home is the Wi-Fi \"$home\"." + (if (waitingHome > 0) " $waitingHome waiting." else "") + Cues.lastWifi(ctx).let { if (it.isEmpty()) "" else " Last Wi-Fi: $it." }
                row(Row(ctx, "Home", homeNote, endValue(if (home == null) "I'm home now" else "Forget", if (home == null) Kit.CHAMPAGNE else Kit.MUTED)) {
                    if (home != null) { Cues.forgetHome(ctx); settingsSheet?.dismiss(); settings() }
                    else if (!Cues.canReadWifi(ctx)) requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), ASK_HOME)
                    else setHomeNow()
                })
                // What stops home being noticed, said plainly, with the one tap that fixes it
                Cues.problem(ctx)?.let { p ->
                    val (title, note, action) = when (p) {
                        Cues.Problem.NO_PERMISSION -> Triple("Location is off for Nodo", "Nodo can't read the Wi-Fi's name, so it can't tell you're home.", "Allow")
                        Cues.Problem.NOT_ALWAYS -> Triple("Only while Nodo is open", "Choose \"Allow all the time\" so Nodo notices home while it's closed. It only reads the Wi-Fi's name when Wi-Fi connects; nothing is tracked.", "Allow")
                        Cues.Problem.LOCATION_OFF -> Triple("Location is off", "Android hides Wi-Fi names while location is off, so home can't be noticed.", "Turn on")
                        Cues.Problem.WIFI_OFF -> Triple("Wi-Fi is off", "Home is noticed when the phone joins its Wi-Fi.", "Turn on")
                    }
                    row(Row(ctx, title, note, endValue(action, Kit.CHAMPAGNE)) { fixHome(p) })
                }
                val apps = knots.filter { it.waiting }.mapNotNull { k -> k.cue?.takeIf { it.startsWith("app:") }?.substringAfter('|') }.distinct()
                // Only Fold Taskbar can say when an app opens: without it Nodo doesn't offer to wait for one
                val hears = Cues.hearsApps(ctx)
                if (hears || apps.isNotEmpty()) row(Row(ctx, "Apps", if (!hears) "Waiting for " + apps.joinToString(", ") + ", but only Fold Taskbar can say when an app opens, and it isn't on this phone. Give the knot a time instead."
                    else if (apps.isEmpty()) "Type \"next time I open Spotify, add the album\" and the knot waits for that app. Fold Taskbar tells Nodo when it opens."
                    else "Waiting for " + apps.joinToString(", ") + ". Fold Taskbar tells Nodo when one opens.", null))
                // Spiegato: the same, for the next unfold
                val unfolds = Cues.hearsUnfold(ctx); val forUnfold = knots.count { it.waiting && it.cue == Knot.UNFOLD }
                if (unfolds || forUnfold > 0) row(Row(ctx, "Unfolding", (if (forUnfold > 0) "$forUnfold waiting. " else "") +
                    if (unfolds) "Type \"when I unfold, book the train\", or choose Next unfold in a knot's Later. It comes due when you open the phone after ${Cues.A_WHILE / MIN} minutes or more folded. Fold Taskbar tells Nodo."
                    else "Only an up-to-date Fold Taskbar can say when the phone is unfolded. Update it, or give the knot a time instead.", null))
            })
            order.at("On the home screen", Tier.LOOK)
            s.body.addView(label("On the home screen"))
            widgetCard(s.body)
            order.at("Feel", Tier.LOOK)
            s.body.addView(label("Feel"))
            s.body.addView(Card(ctx).apply {
                row(Row(ctx, "Sound", "Ticks, the crease, a knot pulled tight, the thread plucked. Quiet when the phone is on silent.",
                    Toggle(ctx, Store.sound(ctx)) { Store.setSound(ctx, it); if (it) feel.tick() }))
                row(Row(ctx, "Haptics", "The same moments, felt.", Toggle(ctx, Store.haptics(ctx)) { Store.setHaptics(ctx, it); if (it) feel.cinch() }))
            })
            order.at("Privacy", Tier.NOTES)
            s.body.addView(label("Privacy"))
            s.body.addView(Card(ctx).apply {
                row(Row(ctx, "Privacy policy", "Nodo has no internet access. Your knots stay on this phone, and in its backup if you keep one.", endValue("Read", Kit.CHAMPAGNE)) { privacy() })
            })
        }
    }

    // ---- The widget ------------------------------------------------------------------------

    /**
     * The widget: a live picture of it over a banded ground, then its look. With Fold Widgets
     * installed it follows Fold Widgets' look by default (finish, corners, glass images); otherwise,
     * or with following off, Nodo's own choices of the same: eleven finishes, four corners, an image for
     * each screen's glass. Then Add to home screen.
     */
    private fun widgetCard(into: LinearLayout) {
        val ctx = this
        val d = resources.displayMetrics.density
        val pic = android.widget.ImageView(ctx).apply { scaleType = android.widget.ImageView.ScaleType.FIT_XY }
        val bands = Finishes.stripes()
        fun draw() {
            val look = Look.read(ctx)
            val w = 300f; val h = 150f
            val out = android.graphics.Bitmap.createBitmap((w * d).toInt(), (h * d).toInt(), android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(out)
            cv.drawBitmap(bands, null, android.graphics.RectF(0f, 0f, w * d, h * d), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            val inner = Painter.draw(ctx, w - 24f, h - 24f, d, look.finish, com.cerniera.kit.Ground.of(bands, 0, true), knots, System.currentTimeMillis(), look.radius.toFloat()).bitmap
            cv.drawBitmap(inner, null, android.graphics.RectF(12f * d, 12f * d, (w - 12f) * d, (h - 12f) * d), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            pic.setImageBitmap(out)
        }
        draw()
        into.addView(text("The thread, as a widget: overdue knots against now, and the next one with Done. It never shows calendar events; the Agenda widget keeps those.", 13.5f, Kit.MUTED, 400),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(12) })
        into.addView(pic, LinearLayout.LayoutParams(px(300), px(150)).apply { bottomMargin = px(16) })

        val lookBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        fun fill() {
            lookBox.removeAllViews()
            if (Look.foldWidgets(ctx)) {
                // One look for every Cerniera widget (26 Nov 2026): chosen in Fold Widgets, nowhere else
                val now = Look.read(ctx)
                val corner = Look.CORNERS.firstOrNull { it.second == now.radius }?.first ?: "${now.radius} dp"
                lookBox.addView(Card(ctx).apply {
                    row(Row(ctx, "Fold Widgets' look",
                        "Every Cerniera widget wears the same finish, corners and glass: ${now.finish.short}, $corner corners. Change them in Fold Widgets.",
                        endValue("Open", Kit.CHAMPAGNE)) {
                        packageManager.getLaunchIntentForPackage(com.cerniera.kit.Family.HOST)?.let { startActivity(it) }
                    })
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(6) })
                return
            }
            lookBox.addView(label("Finish"))
            lookBox.addView(Finishes.grid(ctx, Store.widgetFinish(ctx)) { f -> feel.tick(); Store.setWidgetFinish(ctx, f); draw() })
            lookBox.addView(label("Corners"))
            lookBox.addView(Segmented(ctx, Look.CORNERS.map { it.first }, Look.CORNERS.indexOfFirst { it.second == Look.radius(ctx) }.coerceAtLeast(0)) { i ->
                Look.setRadius(ctx, Look.CORNERS[i].second); draw()
            })
            lookBox.addView(label("Glass"))
            lookBox.addView(Card(ctx).apply {
                for ((screen, name) in listOf("cover" to "Cover screen image", "main" to "Main screen image")) {
                    val set = Look.ownImage(ctx, screen) != null
                    row(Row(ctx, name, if (set) "Your own image is used behind the glass on this screen"
                        else "The glass takes your wallpaper's colours. Choose the image you use as this screen's wallpaper and the glass shows it.",
                        endValue(if (set) "Clear" else "Choose", Kit.CHAMPAGNE)) {
                        if (set) { Look.setOwnImage(ctx, screen, null); fill(); draw() }
                        else { pendingImage = screen; startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 20) }
                    })
                }
            })
        }
        fill()
        refillLook = { fill(); draw() }
        into.addView(lookBox)

        into.addView(Card(ctx).apply {
            val wm = getSystemService(android.appwidget.AppWidgetManager::class.java)
            if (wm?.isRequestPinAppWidgetSupported == true) row(Row(ctx, "Add to home screen", "Your launcher asks where to put it.", endValue("Add", Kit.CHAMPAGNE)) {
                wm.requestPinAppWidget(android.content.ComponentName(ctx, NodoWidget::class.java), null, null)
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14) })
    }

    private var pendingImage: String? = null
    private var refillLook: (() -> Unit)? = null

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data; val screen = pendingImage
        if (requestCode == 20 && resultCode == RESULT_OK && uri != null && screen != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            Look.setOwnImage(this, screen, uri.toString())
            refillLook?.invoke()
        }
        pendingImage = null
    }

    /**
     * The widget at one size, drawn at its true size in dp and shown whole (for the emulator's
     * photographs): --es size 820x780. Without a size, the four everyday sizes at once.
     */
    private fun widgetSheet() {
        val d = resources.displayMetrics.density
        val now = System.currentTimeMillis()
        intent?.getStringExtra("radius")?.toIntOrNull()?.let { Look.setRadius(this, it) }
        intent?.getStringExtra("finish")?.let { n -> runCatching { com.cerniera.kit.Finish.valueOf(n) }.getOrNull()?.let { Store.setWidgetFinish(this, it) } }
        // Over the banded ground the finish tiles use, so the glass shows what it does to detail
        val bands = Finishes.stripes()
        val bandGround = com.cerniera.kit.Ground.of(bands, 0, true)
        val wanted = intent?.getStringExtra("size")?.split("x")?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 2 }
        val sizes = if (wanted != null) listOf(wanted[0] to wanted[1]) else listOf(150f to 150f, 160f to 340f, 370f to 170f, 520f to 220f)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(12), insets[1] + px(12), px(12), px(12)); gravity = Gravity.CENTER }
        sizes.forEach { (w, h) ->
            col.addView(text("${w.toInt()} × ${h.toInt()} dp", 12f, Kit.MUTED, 500))
            col.addView(android.widget.ImageView(this).apply {
                setImageBitmap(Painter.draw(this@MainActivity, w, h, d, Store.widgetFinish(this@MainActivity), bandGround, knots, now, Look.radius(this@MainActivity).toFloat()).bitmap)
                background = android.graphics.drawable.BitmapDrawable(resources, bands)
                adjustViewBounds = true; scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(-1, if (wanted != null) -1 else px(h.toInt())).apply { topMargin = px(6); bottomMargin = px(12) })
        }
        root.addView(FrameLayout(this).apply { setBackgroundColor(0xFF3A4A44.toInt()); addView(ScrollView(this@MainActivity).apply { isFillViewport = true; addView(col) }); isClickable = true }, FrameLayout.LayoutParams(-1, -1))
    }

    /**
     * Test only: a home screen made up for comparing finishes. The wallpaper at [wall] fills the
     * screen as a launcher would, and the widget sits on it in each of [finishes], one below the
     * other, each reading the slice of wallpaper truly behind it: --es wall /sdcard/Download/x.jpg
     * --es finishes GOCCIA,CRISTALLO,VETRO
     */
    private fun scene() {
        val d = resources.displayMetrics.density
        val sw = resources.displayMetrics.widthPixels; val sh = resources.displayMetrics.heightPixels
        val src = android.graphics.BitmapFactory.decodeFile(intent?.getStringExtra("wall") ?: return) ?: return
        val wall = android.graphics.Bitmap.createBitmap(sw, sh, android.graphics.Bitmap.Config.ARGB_8888)
        val k = maxOf(sw / src.width.toFloat(), sh / src.height.toFloat())
        android.graphics.Canvas(wall).apply { translate((sw - src.width * k) / 2f, (sh - src.height * k) / 2f); scale(k, k); drawBitmap(src, 0f, 0f, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)) }
        val fins = (intent?.getStringExtra("finishes") ?: "GOCCIA,CRISTALLO,VETRO").split(",").mapNotNull { runCatching { com.cerniera.kit.Finish.valueOf(it.trim()) }.getOrNull() }
        val now = System.currentTimeMillis()
        val wDp = minOf(380f, sw / d - 32f); val hDp = 180f
        val gap = ((sh / d - 80f - fins.size * hDp) / (fins.size + 1)).coerceAtLeast(12f)
        val out = wall.copy(android.graphics.Bitmap.Config.ARGB_8888, true); val cv = android.graphics.Canvas(out)
        val label = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { typeface = Kit.sans(this@MainActivity, 600); textSize = 12f * d; color = 0xFFFFFFFF.toInt(); setShadowLayer(4f * d, 0f, 0f, 0xCC000000.toInt()); letterSpacing = 0.12f }
        fins.forEachIndexed { i, f ->
            val left = (sw - wDp * d) / 2f; val top = (40f + gap + i * (hDp + gap)) * d
            val m = 0.15f * minOf(wDp, hDp) * d
            // The slice behind the widget, with what lies just beyond each edge, as Backdrop cuts it
            val sx = (left - m).toInt(); val sy = (top - m).toInt()
            val cw = (wDp * d + 2 * m).toInt(); val ch = (hDp * d + 2 * m).toInt()
            val slice = android.graphics.Bitmap.createBitmap(cw, ch, android.graphics.Bitmap.Config.ARGB_8888)
            android.graphics.Canvas(slice).drawBitmap(wall, -sx.toFloat(), -sy.toFloat(), null)
            val s = com.cerniera.kit.Backdrop.INNER_WIDTH / (wDp * d)
            val small = android.graphics.Bitmap.createScaledBitmap(slice, (cw * s).toInt(), (ch * s).toInt(), true)
            val ground = com.cerniera.kit.Ground.of(small, (m * s).toInt(), true)
            val pic = Painter.draw(this, wDp, hDp, d, f, ground, knots, now, Look.radius(this).toFloat()).bitmap
            cv.drawBitmap(pic, null, android.graphics.RectF(left, top, left + wDp * d, top + hDp * d), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            cv.drawText(f.short.uppercase(), left + 4f * d, top - 8f * d, label)
        }
        root.addView(android.widget.ImageView(this).apply { setImageBitmap(out); scaleType = android.widget.ImageView.ScaleType.FIT_XY; isClickable = true }, FrameLayout.LayoutParams(-1, -1))
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
    }

    private fun notificationsOn() = getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() == true

    /** Only what's needed, only when it's missing: a small pill at the foot. */
    private fun permits() {
        val exact = Reminders.canExact(this); val notes = notificationsOn()
        permit.text = when { !notes -> "Notifications are off · Turn on"; !exact -> "Reminders may be late · Allow"; else -> "" }
        permit.visibility = if (permit.text.isEmpty() || knots.none { it.done == null }) View.GONE else View.VISIBLE
    }

    /** Android's own question about notifications. False when it can't be put (allowed, or refused before). */
    private fun askNotes(): Boolean {
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false
        if (Store.askedNotes(this) && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) return false
        Store.setAskedNotes(this)
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        return true
    }

    private fun askPermits() {
        if (!notificationsOn()) { if (!askNotes()) startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
        else if (!Reminders.canExact(this)) startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults); permits()
        if (requestCode == ASK_HOME && Cues.canReadWifi(this)) setHomeNow()
        if (requestCode == ASK_FINE) { if (Cues.canReadWifi(this) && !Cues.canReadInBackground(this)) askAlways() else { settingsSheet?.dismiss(); settings() } }
        if (requestCode == ASK_ALWAYS) {
            // Refused (or asked too often): Android no longer offers it here, so open Nodo's own page
            if (!Cues.canReadInBackground(this) && !shouldShowRequestPermissionRationale(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)) appSettings()
            settingsSheet?.dismiss(); settings()
        }
    }

    private fun setHomeNow() {
        val name = Cues.setHome(this)
        android.widget.Toast.makeText(this, if (name != null) "Home is \"$name\"" else "Couldn't read this Wi-Fi's name. Check Wi-Fi and location are on.", android.widget.Toast.LENGTH_LONG).show()
        // Step two: "Allow all the time", which Android shows on its own page
        if (name != null && !Cues.canReadInBackground(this)) askAlways()
        else { settingsSheet?.dismiss(); settings() }
    }

    /** "Allow all the time", never before saying what it is for. */
    private fun askAlways() = locationNotice(::askAndroid) { settingsSheet?.dismiss(); settings() }

    /**
     * Said before Android asks for location all the time (24 Dec 2026, as in Fold Widgets): what is
     * read, when and why, and that it goes nowhere, with the way out as plain as the way on. Google
     * Play requires it; it is fair to say it anyway.
     */
    private fun locationNotice(agree: () -> Unit, not: () -> Unit) {
        val dialog = android.app.Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        var agreed = false
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(24), px(24), px(24), px(18))
            addView(text("Location, all the time", 24f, Kit.INK, displayFace = true))
            fun words(t: String) = addView(text(t, 14.5f, Kit.INK, 400).apply { setPadding(0, px(12), 0, 0) })
            words("Nodo uses location data to tell when you're home, for knots that wait until then, even when the app is closed or not in use.")
            words("It only reads the name of the Wi-Fi the phone joins, which Android counts as location. Where you are is never worked out, kept or sent: Nodo has no internet access.")
            words("Android asks next: choose \"Allow all the time\". Without it, those knots come due when you open Nodo at home.")
            addView(text("Privacy policy", 14f, Kit.CHAMPAGNE, 500).apply {
                gravity = Gravity.CENTER_VERTICAL; minHeight = px(48); pressable(); setOnClickListener { privacy() }
            })
            addView(LinearLayout(context).apply {
                gravity = Gravity.END
                addView(primary("Not now", filled = false) { dialog.dismiss() }, LinearLayout.LayoutParams(-2, -2))
                addView(primary("Continue") { agreed = true; dialog.dismiss() }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(12) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
        }
        dialog.setContentView(ScrollView(this).apply {
            background = rounded(Kit.SURFACE, px(24).toFloat(), Kit.HAIRLINE, px(1)); clipToOutline = true; isVerticalScrollBarEnabled = false; addView(page)
        })
        dialog.setOnDismissListener { if (!isFinishing) { if (agreed) agree() else not() } }
        dialog.window?.apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
            // Sized to the window, so split screen and the cover keep it whole
            setLayout(minOf(root.width - px(32), px(440)), -2)
        }
        dialog.show()
    }

    private fun privacy() { runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://cerniera-studio.github.io/privacy/nodo.html"))) } }

    private fun askAndroid() = requestPermissions(arrayOf(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION), ASK_ALWAYS)

    private fun appSettings() = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    private fun fixHome(p: Cues.Problem) = when (p) {
        Cues.Problem.NO_PERMISSION -> requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION), ASK_FINE)
        Cues.Problem.NOT_ALWAYS -> askAlways()
        Cues.Problem.LOCATION_OFF -> startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        Cues.Problem.WIFI_OFF -> startActivity(Intent(Settings.Panel.ACTION_WIFI))
    }

    // ---- For the shapes test: where the parts that must be in view ended up -------------------

    private fun record() {
        root.viewTreeObserver.addOnGlobalLayoutListener(ViewTreeObserver.OnGlobalLayoutListener { if (thread.height > 0) write(400) })
    }

    private val writing = Runnable {
        val o = IntArray(2).also { thread.getLocationInWindow(it) }
        val boxes = thread.parts().entries.joinToString(", ") { (k, r) -> "\"$k\": [${(r.left + o[0]).toInt()}, ${(r.top + o[1]).toInt()}, ${(r.right + o[0]).toInt()}, ${(r.bottom + o[1]).toInt()}]" }
        // The open knot's field, for the windows test: where it is and what it holds; and the line
        // being typed, with what has been read from it
        fun box(f: EditText) = IntArray(2).also { f.getLocationInWindow(it) }.let { p -> "\"box\": [${p[0]}, ${p[1]}, ${p[0] + f.width}, ${p[1] + f.height}], \"text\": ${org.json.JSONObject.quote(f.text.toString())}" }
        val what = whatField?.takeIf { it.isAttachedToWindow }?.let { ", \"what\": {${box(it)}}" } ?: ""
        val line = (tieField ?: whatField?.takeIf { stowed != null })?.takeIf { it.isAttachedToWindow }?.let { f ->
            ", \"line\": {${box(f)}, \"said\": ${org.json.JSONObject.quote(thread.said ?: "")}, \"read\": ${thread.reading != null}, \"keys\": $keys}" } ?: ""
        val json = "{\"shape\": \"${thread.shape}\", \"rotation\": ${display?.rotation ?: 0}, \"origin\": [${o[0]}, ${o[1]}], \"view\": [${thread.width}, ${thread.height}], " +
            "\"insets\": [${insets[0]}, ${insets[1]}, ${insets[2]}, ${insets[3]}], \"parts\": {$boxes}$what$line}"
        runCatching { java.io.File(filesDir, "layout.json").writeText(json) }
    }
    private var due = false; private var again = false
    /** Records soon. Asked again before then, it records once more after: the last state is always kept, and never put off for ever. */
    private fun write(after: Long) {
        // It holds the words being typed, so only the emulator's builds ever write it down
        if (!BuildConfig.DEBUG) return
        if (due) { again = true; return }
        due = true
        root.postDelayed({ due = false; writing.run(); if (again) { again = false; write(400) } }, after)
    }
}

/** How it works (30 Nov 2026): a folded card of plain notes, near the top of the page. */
fun android.content.Context.howItWorks(sub: String, notes: List<Pair<String, String>>): android.view.View =
    com.cerniera.kit.Fold(this, "How it works", sub).apply {
        val ctx = this@howItWorks
        notes.forEachIndexed { i, (name, words) ->
            body.addView(ctx.text(name, 15f, Kit.INK, 500), android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.px(if (i == 0) 2 else 14) })
            body.addView(ctx.text(words, 13.5f, Kit.MUTED, 400), android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = ctx.px(3) })
        }
    }
