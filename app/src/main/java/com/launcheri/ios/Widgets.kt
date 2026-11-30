package com.launcheri.ios

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

/** iOS style animated switch. */
class SwitchView(ctx: Context) : View(ctx) {
    var onChange: ((Boolean) -> Unit)? = null
    private var t = 0f
    var checked = false
        set(v) { field = v; t = if (v) 1f else 0f; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    init {
        isClickable = true
        setOnClickListener {
            checked = !checked
            t = if (checked) 0f else 1f
            val a = ValueAnimator.ofFloat(t, if (checked) 1f else 0f)
            a.duration = 170
            a.addUpdateListener { t = it.animatedValue as Float; invalidate() }
            a.start()
            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            onChange?.invoke(checked)
        }
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(dp(51), dp(31))

    override fun onDraw(c: Canvas) {
        val off = if (Cfg.dark) 0xFF39393D.toInt() else 0xFFE5E5EA.toInt()
        p.color = blend(off, Cfg.accent, t)
        r.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(r, height / 2f, height / 2f, p)
        val rad = height / 2f - Cfg.dp(2f)
        val cx = lerp(height / 2f, width - height / 2f, t)
        p.color = 0x33000000; c.drawCircle(cx, height / 2f + Cfg.dp(1.2f), rad, p)
        p.color = Color.WHITE; c.drawCircle(cx, height / 2f, rad, p)
    }

    private fun blend(a: Int, b: Int, k: Float): Int = Color.argb(255,
        (Color.red(a) + (Color.red(b) - Color.red(a)) * k).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * k).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).toInt())
}

/** Smooth custom slider. */
class SliderView(ctx: Context) : View(ctx) {
    var min = 0
    var max = 100
    var value = 0
        set(v) { field = v; invalidate() }
    var onChange: ((Int) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(android.view.View.MeasureSpec.getSize(w), dp(38))

    override fun onDraw(c: Canvas) {
        val pad = Cfg.dp(14f)
        val cy = height / 2f
        val th = Cfg.dp(5f)
        val frac = if (max > min) (value - min).toFloat() / (max - min) else 0f
        val x = pad + (width - 2 * pad) * frac
        p.color = if (Cfg.dark) 0xFF39393D.toInt() else 0xFFD8D8DD.toInt()
        r.set(pad, cy - th / 2, width - pad, cy + th / 2); c.drawRoundRect(r, th, th, p)
        p.color = Cfg.accent
        r.set(pad, cy - th / 2, x, cy + th / 2); c.drawRoundRect(r, th, th, p)
        p.color = 0x33000000; c.drawCircle(x, cy + Cfg.dp(1.5f), Cfg.dp(13f), p)
        p.color = Color.WHITE; c.drawCircle(x, cy, Cfg.dp(12f), p)
    }

    private fun upd(x: Float) {
        val pad = Cfg.dp(14f)
        val f = ((x - pad) / (width - 2 * pad)).coerceIn(0f, 1f)
        val v = (min + f * (max - min)).roundToInt()
        if (v != value) { value = v; onChange?.invoke(v) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); upd(e.x) }
            MotionEvent.ACTION_MOVE -> upd(e.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent?.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }
}

class BackView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Cfg.dp(2.6f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    override fun onDraw(c: Canvas) {
        p.color = Cfg.accent
        val cx = width / 2f; val cy = height / 2f; val s = Cfg.dp(7f)
        path.reset(); path.moveTo(cx + s * 0.5f, cy - s * 1.4f); path.lineTo(cx - s * 0.7f, cy); path.lineTo(cx + s * 0.5f, cy + s * 1.4f)
        c.drawPath(path, p)
    }
}

class ChevronView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = Cfg.dp(2f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(dp(14), dp(20))
    override fun onDraw(c: Canvas) {
        p.color = Cfg.sub
        val cx = width / 2f; val cy = height / 2f; val s = Cfg.dp(4.5f)
        path.reset(); path.moveTo(cx - s * 0.5f, cy - s * 1.3f); path.lineTo(cx + s * 0.6f, cy); path.lineTo(cx - s * 0.5f, cy + s * 1.3f)
        c.drawPath(path, p)
    }
}
