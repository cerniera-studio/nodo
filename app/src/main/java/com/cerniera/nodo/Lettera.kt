package com.cerniera.nodo

import android.animation.ValueAnimator
import android.text.Editable
import android.text.Spanned
import android.text.TextPaint
import android.text.TextWatcher
import android.text.style.CharacterStyle
import android.text.style.UpdateAppearance
import android.widget.EditText
import com.cerniera.kit.Kit
import com.cerniera.kit.blend
import com.cerniera.kit.px
import com.cerniera.kit.withAlpha

/**
 * Alla lettera (22 Dec 2026): the words Nodo has understood glow as they are typed, so a misreading
 * shows before the knot is tied. The line is read again at every letter by the same reader that
 * ties the knot ([Words.read]), so what glows is exactly what will be acted on.
 *
 * The glow is the thread's own champagne. It kindles when words are first understood, flares once,
 * and settles; words that stop making sense cool back to ivory. Nothing redraws once it has settled.
 */
class Lettera(private val field: EditText, private val read: (String) -> Words.Read, private val heard: (Words.Read) -> Unit) : TextWatcher {

    /** One understood stretch of the line. [heat] is how far it has turned champagne, [flare] the light of its kindling. */
    private inner class Glow : CharacterStyle(), UpdateAppearance {
        var heat = 0f; var flare = 1f; var cooling = false
        override fun updateDrawState(tp: TextPaint) {
            tp.color = blend(Kit.Fixed.IVORY, Kit.Fixed.CHAMPAGNE, heat)
            val r = reach * heat * (0.55f + 0.45f * flare)
            if (r > 0.1f) tp.setShadowLayer(r, 0f, 0f, withAlpha(Kit.Fixed.CHAMPAGNE, heat * (0.5f + 0.4f * flare)))
        }
    }

    private val reach = field.context.px(9).toFloat()
    private var fire: ValueAnimator? = null
    private var last = 0L

    init {
        // An invisible shadow on the field itself widens what it lets show, so a glow at the
        // line's edge isn't cut off square
        field.setShadowLayer(reach, 0f, 0f, 0)
        field.addTextChangedListener(this)
    }

    override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun afterTextChanged(e: Editable) {
        val r = read(e.toString())
        val old = e.getSpans(0, e.length, Glow::class.java).toMutableList()
        for (w in r.spans) {
            // A stretch that grows ("tomorrow" into "tomorrow 3") is the same glow, a little wider
            val g = old.firstOrNull { e.getSpanStart(it) <= w.last && e.getSpanEnd(it) > w.first }?.also { old -= it } ?: Glow()
            g.cooling = false
            e.setSpan(g, w.first, w.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for (g in old) if (e.getSpanEnd(g) > e.getSpanStart(g)) g.cooling = true else e.removeSpan(g)
        burn()
        heard(r)
    }

    private fun burn() {
        if (fire?.isRunning == true) return
        last = 0L
        fire = ValueAnimator.ofFloat(0f, 1f).apply {
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { step() }
            start()
        }
        // With the phone's animations off the glow simply is
        if (!ValueAnimator.areAnimatorsEnabled()) { fire?.cancel(); settle() }
    }

    private fun step() {
        val now = android.os.SystemClock.uptimeMillis()
        val f = if (last == 0L) 1f else ((now - last) / 16.7f).coerceIn(0.2f, 4f)
        last = now
        val e = field.text
        var alight = false
        if (field.isAttachedToWindow || field.parent != null) for (g in e.getSpans(0, e.length, Glow::class.java)) {
            val to = if (g.cooling) 0f else 1f
            val was = g.heat + g.flare
            g.heat += (to - g.heat) * (1f - Math.pow(0.8, f.toDouble()).toFloat())
            if (kotlin.math.abs(to - g.heat) < 0.01f) g.heat = to
            if (g.heat > 0.6f) { g.flare *= Math.pow(0.93, f.toDouble()).toFloat(); if (g.flare < 0.01f) g.flare = 0f }
            if (g.cooling && g.heat == 0f) { e.removeSpan(g); continue }
            if (g.heat + g.flare != was) { alight = true; touch(e, g) }
        }
        if (!alight) { fire?.cancel(); fire = null }
    }

    private fun settle() {
        val e = field.text
        for (g in e.getSpans(0, e.length, Glow::class.java)) if (g.cooling) e.removeSpan(g) else { g.heat = 1f; g.flare = 0f; touch(e, g) }
    }

    /** Setting a span again where it already is redraws its words, and only them. */
    private fun touch(e: Editable, g: Glow) = e.setSpan(g, e.getSpanStart(g), e.getSpanEnd(g), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
}
