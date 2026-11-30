package com.launcheri.ios

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.ComponentName
import android.content.Context
import android.graphics.*
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

class PackIcon(val file: String, val label: String, val pkgs: List<String>)

/** Loads real icons: user image > icon pack > system icon, with blur applied, cached and decoded off the main thread. */
object IconProvider {
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val exec = Executors.newFixedThreadPool(2)
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 12).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val packCache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    val pack: List<PackIcon> by lazy {
        val out = ArrayList<PackIcon>()
        try {
            app.assets.open("iconpack/index.tsv").bufferedReader().useLines { lines ->
                for (l in lines) {
                    val p = l.split("\t")
                    if (p.size >= 2) out.add(PackIcon(p[0], p[1], if (p.size > 2 && p[2].isNotBlank()) p[2].split(",") else emptyList()))
                }
            }
        } catch (e: Exception) {}
        out
    }
    private val packFiles: Map<String, ByteArray> by lazy {
        val m = HashMap<String, ByteArray>()
        try {
            java.util.zip.ZipInputStream(app.assets.open("iconpack.zip")).use { z ->
                var en = z.nextEntry
                while (en != null) {
                    if (!en.isDirectory) m[en.name] = z.readBytes()
                    en = z.nextEntry
                }
            }
        } catch (e: Exception) {}
        m
    }
    private val pkgMap: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (pi in pack) for (pk in pi.pkgs) if (!m.containsKey(pk)) m[pk] = pi.file
        m
    }

    fun init(c: Context) { app = c.applicationContext }
    fun clear() { cache.evictAll() }

    private fun key(a: AppInfo) = a.key + "|" + Cfg.iconBlur + "|" + Overrides.stamp(a.key) + "|" + Cfg.usePack
    fun peek(a: AppInfo): Bitmap? = cache.get(key(a))

    fun load(a: AppInfo, cb: (Bitmap) -> Unit) {
        val k = key(a)
        val hit = cache.get(k)
        if (hit != null) { cb(hit); return }
        exec.execute {
            val b = try { build(a) } catch (e: Throwable) { Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888).also { it.eraseColor(0xFF8E8E93.toInt()) } }
            cache.put(k, b)
            main.post { cb(b) }
        }
    }

    fun packBitmap(file: String): Bitmap? {
        packCache.get(file)?.let { return it }
        return try {
            val bytes = packFiles[file] ?: return null
            val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val w = src.width; val h = src.height
            var bg = src.getPixel(w / 2, 4)
            if (Color.alpha(bg) < 200) bg = src.getPixel(4, h / 2)
            if (Color.alpha(bg) < 200) bg = Color.BLACK
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            c.drawColor(bg or 0xFF000000.toInt())
            c.drawBitmap(src, 0f, 0f, null)
            packCache.put(file, out)
            out
        } catch (e: Exception) { null }
    }

    private fun build(a: AppInfo): Bitmap {
        val s = 192
        var bmp: Bitmap? = null
        val cf = Overrides.customFile(app, a.key)
        if (cf.exists()) bmp = BitmapFactory.decodeFile(cf.path)
        if (bmp == null) {
            val pf = Overrides.pack(a.key) ?: (if (Cfg.usePack) pkgMap[a.pkg] else null)
            if (pf != null) bmp = packBitmap(pf)
        }
        if (bmp == null) bmp = systemIcon(a, s)
        if (Cfg.iconBlur > 0) bmp = boxBlur(bmp, Cfg.iconBlur)
        return bmp
    }

    private fun systemIcon(a: AppInfo, s: Int): Bitmap {
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val d = try { app.packageManager.getActivityIcon(ComponentName(a.pkg, a.cls)) } catch (e: Exception) { null }
        if (d == null) { c.drawColor(0xFF8E8E93.toInt()); return out }
        if (Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable) {
            val o = (s * 0.25f).toInt()
            d.background?.let { it.setBounds(-o, -o, s + o, s + o); it.draw(c) }
            d.foreground?.let { it.setBounds(-o, -o, s + o, s + o); it.draw(c) }
        } else {
            c.drawColor(0xFFF2F2F7.toInt())
            val inset = (s * 0.12f).toInt()
            d.setBounds(inset, inset, s - inset, s - inset); d.draw(c)
        }
        return out
    }

    fun avgColor(b: Bitmap?): Int {
        if (b == null) return Color.GRAY
        return try { Bitmap.createScaledBitmap(b, 1, 1, true).getPixel(0, 0) or 0xFF000000.toInt() } catch (e: Exception) { Color.GRAY }
    }
}

/** A home screen / dock / folder icon rendered by hand: size, radius, opacity, shadow, glass, label are all driven by settings. */
class IconView(ctx: Context) : View(ctx) {
    var item: Item? = null
    var app: AppInfo? = null
    var withLabel = true
    var sizeScale = 1f
    var dragRequest: (() -> Unit)? = null
    var labelOverride: Int? = null
    var labelText = ""
    private var bmp: Bitmap? = null
    private var minis: Array<Bitmap?> = arrayOfNulls(9)
    private var miniKeys: List<String> = emptyList()
    private val rect = RectF()
    private val ip = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private var shader: BitmapShader? = null
    private var shBmp: Bitmap? = null
    private var shRect = RectF()
    private var longFired = false
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var cachedLabel = ""
    private var cachedFor = ""
    private var cachedW = 0
    private var cachedSize = 0f

    init { tp.textAlign = Paint.Align.CENTER; isClickable = true; isLongClickable = true }

    fun bind(it: Item, labels: Boolean) {
        item = it; withLabel = labels
        when (it) {
            is AppItem -> {
                val a = AppRepo.byKey[it.key]; app = a
                if (a != null) {
                    labelText = Overrides.label(a)
                    bmp = IconProvider.peek(a)
                    if (bmp == null) IconProvider.load(a) { b -> if (app === a) { bmp = b; invalidate() } }
                }
            }
            is FolderItem -> {
                labelText = it.name
                miniKeys = it.keys.take(9)
                minis = arrayOfNulls(9)
                for ((i, k) in miniKeys.withIndex()) {
                    val a = AppRepo.byKey[k] ?: continue
                    minis[i] = IconProvider.peek(a)
                    if (minis[i] == null) IconProvider.load(a) { b -> if (miniKeys.getOrNull(i) == k) { minis[i] = b; invalidate() } }
                }
            }
        }
        invalidate()
    }

    private fun computeRect() {
        val size = Cfg.dp(Cfg.iconSize) * sizeScale
        val labelH = if (withLabel) Cfg.dp(Cfg.labelSp) * 1.45f + Cfg.dp(5f) else 0f
        val top = (height - (size + labelH)) / 2f
        val left = (width - size) / 2f
        rect.set(left, top, left + size, top + size)
    }

    fun iconRadius(): Float = rect.width() * Cfg.iconRadius.coerceAtMost(0.5f)

    /** Icon rectangle in window coordinates (used as the origin of open/close animations). */
    fun iconRectInWindow(out: RectF) {
        computeRect()
        val l = IntArray(2); getLocationInWindow(l)
        out.set(rect); out.offset(l[0].toFloat(), l[1].toFloat())
    }

    fun currentBitmap(): Bitmap? = bmp

    fun iconRectLocal(): RectF { computeRect(); return RectF(rect) }

    override fun onDraw(c: Canvas) {
        computeRect()
        val rad = iconRadius()
        val it = item
        if (it is FolderItem) {
            Glass.panel(c, rect, rad, this, true, 0.9f, Cfg.iconShadow, 1f - Cfg.folderOpacity)
            val pad = rect.width() * 0.11f
            val cell = (rect.width() - pad * 2) / 3f
            val m = cell * 0.82f
            for (i in 0 until 9) {
                val b = minis[i] ?: continue
                val l = rect.left + pad + (i % 3) * cell + (cell - m) / 2f
                val t = rect.top + pad + (i / 3) * cell + (cell - m) / 2f
                val dst = RectF(l, t, l + m, t + m)
                clip.reset(); clip.addRoundRect(dst, m * 0.23f, m * 0.23f, Path.Direction.CW)
                c.save(); c.clipPath(clip); c.drawBitmap(b, null, dst, ip); c.restore()
            }
        } else {
            Glass.shadow(c, rect, rad, Cfg.iconShadow)
            val b = bmp
            if (b != null) {
                if (shader == null || shBmp !== b || shRect != rect) {
                    val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                    val m = Matrix()
                    m.setScale(rect.width() / b.width, rect.height() / b.height)
                    m.postTranslate(rect.left, rect.top)
                    sh.setLocalMatrix(m)
                    shader = sh; shBmp = b; shRect = RectF(rect)
                }
                ip.shader = shader
                ip.alpha = (Cfg.iconOpacity * 255).toInt()
                c.drawRoundRect(rect, rad, rad, ip)
                ip.shader = null; ip.alpha = 255
            } else {
                ip.color = 0x33808080
                c.drawRoundRect(rect, rad, rad, ip)
            }
            if (Cfg.iconGlass) Glass.overlay(c, rect, rad, 0.8f)
        }
        if (withLabel && labelText.isNotEmpty()) {
            val ts = Cfg.dp(Cfg.labelSp)
            tp.textSize = ts
            tp.color = labelOverride ?: Cfg.labelColor()
            if (Cfg.labelColorMode != 2 && labelOverride == null) tp.setShadowLayer(Cfg.dp(2.5f), 0f, Cfg.dp(1f), 0x66000000) else tp.clearShadowLayer()
            val avail = width - Cfg.dp(4f)
            if (cachedFor != labelText || cachedW != avail.toInt() || cachedSize != ts) {
                cachedLabel = TextUtils.ellipsize(labelText, tp, avail, TextUtils.TruncateAt.END).toString()
                cachedFor = labelText; cachedW = avail.toInt(); cachedSize = ts
            }
            c.drawText(cachedLabel, width / 2f, rect.bottom + ts * 1.15f + Cfg.dp(3f), tp)
        }
    }

    override fun performLongClick(): Boolean { longFired = true; parent?.requestDisallowInterceptTouchEvent(true); return super.performLongClick() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y; longFired = false; animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start() }
            MotionEvent.ACTION_MOVE -> if (longFired && hypot(e.x - downX, e.y - downY) > slop * 1.5f) {
                longFired = false; dragRequest?.invoke(); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(140).start()
        }
        return super.onTouchEvent(e)
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Light.add(this) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Light.remove(this) }
}

/** One page of the icon grid. Spacing, rows, columns come from settings. */
class GridPage(ctx: Context) : ViewGroup(ctx) {
    var cols = 4
    var rows = 6
    var fixedCellH = 0f
    var cw = 0f; var ch = 0f
    private var gl = 0f; private var gt = 0f

    private fun compute(w: Int, h: Int) {
        val aw = (w - paddingLeft - paddingRight).toFloat()
        val ah = (h - paddingTop - paddingBottom).toFloat()
        val sx = lerp(0.84f, 1f, Cfg.iconSpacing); val sy = lerp(0.8f, 1f, Cfg.iconSpacing)
        cw = aw * sx / cols
        ch = if (fixedCellH > 0f) fixedCellH else min(ah * sy / rows, cw * 1.45f)
        gl = paddingLeft + (aw - cw * cols) / 2f
        gt = paddingTop + max(0f, ah - ch * rows) * 0.3f
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec); val h = MeasureSpec.getSize(hSpec)
        setMeasuredDimension(w, h)
        compute(w, h)
        val cs = MeasureSpec.makeMeasureSpec(cw.toInt(), MeasureSpec.EXACTLY)
        val rs = MeasureSpec.makeMeasureSpec(ch.toInt(), MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(cs, rs)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val x = gl + (i % cols) * cw; val y = gt + (i / cols) * ch
            v.layout(x.toInt(), y.toInt(), (x + cw).toInt(), (y + ch).toInt())
        }
    }

    fun cellIndexAt(x: Float, y: Float): Int {
        val c = ((x - gl) / cw).toInt().coerceIn(0, cols - 1)
        val r = ((y - gt) / ch).toInt().coerceIn(0, rows - 1)
        return r * cols + c
    }

    fun centerHit(x: Float, y: Float): Boolean {
        val idx = cellIndexAt(x, y)
        val cx = gl + (idx % cols + 0.5f) * cw; val cy = gt + (idx / cols + 0.5f) * ch
        return hypot(x - cx, y - cy) < min(cw, ch) * 0.3f
    }
}

class DotsView(ctx: Context) : View(ctx) {
    var count = 1
    var pos = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        if (count <= 1) return
        val gap = Cfg.dp(14f); val r = Cfg.dp(3.2f)
        val x0 = (width - gap * (count - 1)) / 2f
        for (i in 0 until count) {
            val near = (1f - abs(i - pos)).coerceIn(0f, 1f)
            p.color = Color.WHITE
            p.alpha = (110 + 145 * near).toInt()
            c.drawCircle(x0 + i * gap, height / 2f, r * (0.85f + 0.3f * near), p)
        }
    }
}

class PagerView(ctx: Context) : FrameLayout(ctx) {
    var position = 0f
    var page = 0
    var onPage: ((Int) -> Unit)? = null
    var onScroll: ((Float) -> Unit)? = null
    var onSwipeUp: (() -> Unit)? = null
    var onSwipeDown: (() -> Unit)? = null
    var onLongPress: ((Float, Float) -> Unit)? = null
    private var anim: ValueAnimator? = null
    private var mode = 0
    private var downX = 0f; private var downY = 0f; private var lastX = 0f
    private var vt: VelocityTracker? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val lp = Runnable { onLongPress?.invoke(downX, downY) }

    fun setPages(v: List<View>, keep: Int) {
        anim?.cancel()
        removeAllViews()
        for (x in v) addView(x, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        page = keep.coerceIn(0, max(0, childCount - 1)); position = page.toFloat()
        applyPos()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { super.onLayout(changed, l, t, r, b); applyPos() }

    fun applyPos() {
        val w = width.toFloat()
        if (w == 0f) return
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val o = i - position; val ao = min(abs(o), 1f)
            if (abs(o) >= 1.02f) { v.visibility = INVISIBLE; continue }
            v.visibility = VISIBLE
            v.translationX = o * w
            when (Cfg.pageFx) {
                1 -> { val s = 1f - 0.14f * ao; v.scaleX = s; v.scaleY = s; v.alpha = 1f - 0.65f * ao; v.rotationY = 0f }
                2 -> { v.cameraDistance = 12000f * Cfg.density; v.pivotX = if (o > 0) 0f else w; v.pivotY = height / 2f; v.rotationY = -o * 30f; v.alpha = 1f - 0.5f * ao; v.scaleX = 1f; v.scaleY = 1f }
                else -> { v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f; v.rotationY = 0f }
            }
        }
        onScroll?.invoke(position)
    }

    fun goTo(i: Int, animate: Boolean = true) {
        val target = i.coerceIn(0, max(0, childCount - 1))
        anim?.cancel()
        page = target
        if (!animate || width == 0) { position = target.toFloat(); applyPos(); onPage?.invoke(page); return }
        val a = ValueAnimator.ofFloat(position, target.toFloat())
        a.duration = 320; a.interpolator = DecelerateInterpolator(1.6f)
        a.addUpdateListener { position = it.animatedValue as Float; applyPos() }
        a.addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(an: Animator) { onPage?.invoke(page) } })
        anim = a; a.start()
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; mode = 0
                anim?.cancel()
                vt?.recycle(); vt = VelocityTracker.obtain(); vt?.addMovement(e)
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(e)
                if (mode == 0) {
                    val dx = e.x - downX; val dy = e.y - downY
                    if (abs(dx) > slop && abs(dx) > abs(dy)) mode = 1
                    else if (abs(dy) > slop * 1.6f && abs(dy) > abs(dx)) mode = 2
                    if (mode != 0) removeCallbacks(lp)
                }
                return mode != 0
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        vt?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (vt == null) vt = VelocityTracker.obtain()
                downX = e.x; downY = e.y; lastX = e.x
                postDelayed(lp, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (mode == 0 && (abs(e.x - downX) > slop || abs(e.y - downY) > slop)) {
                    removeCallbacks(lp)
                    mode = if (abs(e.x - downX) > abs(e.y - downY)) 1 else 2
                }
                if (mode == 1 && width > 0) {
                    position = (position - (e.x - lastX) / width).coerceIn(-0.25f, (childCount - 1) + 0.25f)
                    applyPos()
                }
                lastX = e.x
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(lp)
                if (mode == 1) {
                    vt?.computeCurrentVelocity(1000)
                    val vx = vt?.xVelocity ?: 0f
                    val t = if (abs(vx) > 700f) { if (vx < 0) floor(position).toInt() + 1 else ceil(position).toInt() - 1 } else position.roundToInt()
                    goTo(t)
                } else if (mode == 2 && e.actionMasked == MotionEvent.ACTION_UP) {
                    val dy = e.y - downY
                    if (dy < -Cfg.dp(60f)) onSwipeUp?.invoke() else if (dy > Cfg.dp(60f)) onSwipeDown?.invoke()
                }
                mode = 0
                vt?.recycle(); vt = null
            }
        }
        return true
    }
}

/** Glass dock. Lays icons out evenly. */
class DockView(ctx: Context) : GlassPanel(ctx) {
    override fun onMeasure(wSpec: Int, hSpec: Int) {
        val w = MeasureSpec.getSize(wSpec); val h = MeasureSpec.getSize(hSpec)
        setMeasuredDimension(w, h)
        val sw = slotW(w)
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(sw.toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
    }

    fun slotW(w: Int): Float = (w - Cfg.dp(12f) * 2) / Cfg.dockSlots

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val sw = slotW(width)
        val start = Cfg.dp(12f) + (Cfg.dockSlots - childCount) * sw / 2f
        for (i in 0 until childCount) {
            val x = (start + i * sw).toInt()
            getChildAt(i).layout(x, 0, x + sw.toInt(), height)
        }
    }
}

/** Open / close transition surface. Draws the real icon bitmap expanding from (or collapsing back to) the icon rectangle. */
class TransitionView(ctx: Context) : View(ctx) {
    var style = 0
    var progress = 0f
    val from = RectF()
    var bmp: Bitmap? = null
    var radiusPx = 0f
    var surface = Color.BLACK
    var anim: ValueAnimator? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val r = RectF()
    private val full = RectF()
    private val m = Matrix()

    private fun smooth(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    private fun surfaceDraw(c: Canvas, rc: RectF, rad: Float, a: Float) {
        p.shader = null; p.color = surface; p.alpha = (255 * a).toInt().coerceIn(0, 255)
        c.drawRoundRect(rc, rad, rad, p); p.alpha = 255
    }

    private fun iconDraw(c: Canvas, dst: RectF, rad: Float, a: Float) {
        val b = bmp ?: return
        if (a <= 0.01f) return
        val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        m.setRectToRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), dst, Matrix.ScaleToFit.FILL)
        sh.setLocalMatrix(m)
        p.shader = sh; p.alpha = (255 * a).toInt().coerceIn(0, 255)
        c.drawRoundRect(dst, rad, rad, p)
        p.shader = null; p.alpha = 255
    }

    private fun centered(c: Canvas, rc: RectF, side: Float, a: Float) {
        val s = min(side, min(rc.width(), rc.height()))
        val d = RectF(rc.centerX() - s / 2, rc.centerY() - s / 2, rc.centerX() + s / 2, rc.centerY() + s / 2)
        iconDraw(c, d, s * Cfg.iconRadius.coerceAtMost(0.5f), a)
    }

    private fun mix(a: RectF, b: RectF, t: Float, o: RectF) {
        o.set(lerp(a.left, b.left, t), lerp(a.top, b.top, t), lerp(a.right, b.right, t), lerp(a.bottom, b.bottom, t))
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val t = progress.coerceIn(0f, 1f)
        full.set(0f, 0f, w, h)
        val bump = (4f * t * (1f - t)).coerceIn(0f, 1f)
        when (style) {
            0 -> { mix(from, full, t, r); val rad = lerp(radiusPx, 0f, t); surfaceDraw(c, r, rad, (t * 3f).coerceAtMost(1f)); centered(c, r, from.width() * (1f + 0.9f * t), 1f - (t * 2.2f).coerceAtMost(1f)) }
            1 -> { mix(from, full, t, r); val rad = lerp(radiusPx, 0f, t); surfaceDraw(c, r, rad, smooth(0.35f, 1f, t)); iconDraw(c, r, rad, 1f - smooth(0.4f, 1f, t)) }
            2 -> { val s = lerp(0.84f, 1f, t); r.set(w * (1 - s) / 2, h * (1 - s) / 2, w * (1 + s) / 2, h * (1 + s) / 2); surfaceDraw(c, r, lerp(Cfg.dp(40f), 0f, t), t); centered(c, r, from.width() * 1.5f, bump) }
            3 -> { surfaceDraw(c, full, 0f, t); centered(c, full, from.width() * 1.5f, bump) }
            4 -> { r.set(0f, h * (1 - t), w, h + Cfg.dp(40f)); surfaceDraw(c, r, lerp(Cfg.dp(34f), 0f, t), 1f); centered(c, r, from.width() * 1.5f, bump) }
            5 -> { surfaceDraw(c, full, 0f, t * 0.9f); centered(c, full, from.width() * 1.5f, bump) }
            else -> {
                mix(from, full, t, r); val rad = lerp(radiusPx, Cfg.dp(2f), t)
                surfaceDraw(c, r, rad, 0.55f * t * t)
                Glass.panel(c, r, rad, null, false, (0.4f + 0.6f * t), 0.3f * (1f - t), 0.35f)
                centered(c, r, from.width() * (1f + 0.6f * t), 1f - (t * 1.8f).coerceAtMost(1f))
            }
        }
    }
}

object Transitions {
    fun interpolator(): PathInterpolator {
        val s = Cfg.animSmooth
        return PathInterpolator(lerp(0.33f, 0.16f, s), lerp(0.33f, 1f, s), lerp(0.67f, 0.3f, s), 1f)
    }

    fun duration(): Long = (Cfg.animDur / Cfg.animSpeed).toLong().coerceIn(60L, 3000L)

    fun surfaceFor(b: Bitmap?): Int {
        val avg = IconProvider.avgColor(b)
        val base = if (Cfg.dark) 0xFF101014.toInt() else 0xFFF5F5F7.toInt()
        val k = 0.45f
        val r = (Color.red(avg) * k + Color.red(base) * (1 - k)).toInt()
        val g = (Color.green(avg) * k + Color.green(base) * (1 - k)).toInt()
        val bl = (Color.blue(avg) * k + Color.blue(base) * (1 - k)).toInt()
        return Color.rgb(r, g, bl)
    }

    fun run(host: ViewGroup, rect: RectF, bmp: Bitmap?, radius: Float, open: Boolean, style: Int,
            onFrame: ((Float) -> Unit)?, onEnd: (() -> Unit)?): TransitionView {
        val tv = TransitionView(host.context)
        tv.style = style; tv.from.set(rect); tv.bmp = bmp; tv.radiusPx = radius; tv.surface = surfaceFor(bmp)
        tv.progress = if (open) 0f else 1f
        host.addView(tv, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val a = ValueAnimator.ofFloat(if (open) 0f else 1f, if (open) 1f else 0f)
        a.duration = duration(); a.interpolator = interpolator()
        a.addUpdateListener { tv.progress = it.animatedValue as Float; tv.invalidate(); onFrame?.invoke(tv.progress) }
        a.addListener(object : AnimatorListenerAdapter() {
            var cancelled = false
            override fun onAnimationCancel(an: Animator) { cancelled = true }
            override fun onAnimationEnd(an: Animator) { if (!cancelled) onEnd?.invoke() }
        })
        tv.anim = a
        a.start()
        return tv
    }
}
