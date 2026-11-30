package com.launcheri.ios

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.graphics.*
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import java.io.File
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max

/** Real-time tilt based light source for glass highlights (accelerometer, only while the launcher is visible). */
object Light : SensorEventListener {
    @JvmField var tx = 0f
    @JvmField var ty = 0f
    private val views: MutableSet<View> = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private var sm: SensorManager? = null
    private var running = false

    fun add(v: View) { views.add(v) }
    fun remove(v: View) { views.remove(v) }

    fun start(ctx: Context) {
        if (running || !Cfg.dynamic || Cfg.reduce) return
        val m = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val s = m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        m.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
        sm = m; running = true
    }

    fun stop() {
        if (!running) return
        sm?.unregisterListener(this); running = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val nx = (-e.values[0] / 6f).coerceIn(-1f, 1f)
        val ny = (e.values[2] / 8f - 0.25f).coerceIn(-1f, 1f)
        val sx = tx + (nx - tx) * 0.2f
        val sy = ty + (ny - ty) * 0.2f
        if (abs(sx - tx) + abs(sy - ty) > 0.012f) {
            tx = sx; ty = sy
            for (v in views.toList()) v.invalidate()
        }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}

/** Window / view blur helpers (Android 12+ uses the compositor, older versions fall back gracefully). */
object Fx {
    fun supported(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        return try { (ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).isCrossWindowBlurEnabled } catch (e: Throwable) { false }
    }

    fun windowBlur(a: Activity, px: Int) {
        if (Build.VERSION.SDK_INT >= 31) try { a.window.setBackgroundBlurRadius(px.coerceAtLeast(0)) } catch (e: Throwable) {}
    }

    fun viewBlur(v: View, px: Float) {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                if (px < 0.5f) v.setRenderEffect(null)
                else v.setRenderEffect(RenderEffect.createBlurEffect(px, px, Shader.TileMode.CLAMP))
            } catch (e: Throwable) {}
        }
    }

    fun maxWindowBlurPx(): Int = (120 * Cfg.density / 2.6f).toInt()
}

fun boxBlur(bmp: Bitmap, r: Int): Bitmap {
    if (r <= 0) return bmp
    val w = bmp.width; val h = bmp.height
    var a = IntArray(w * h); var b = IntArray(w * h)
    bmp.getPixels(a, 0, w, 0, 0, w, h)
    // each pass blurs along rows and writes transposed; two passes = full 2D box blur; repeat twice for a smooth falloff
    repeat(2) {
        blurPass(a, b, w, h, r)
        blurPass(b, a, h, w, r)
    }
    return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
}

private fun blurPass(s: IntArray, d: IntArray, w: Int, h: Int, r: Int) {
    val div = 2 * r + 1
    for (y in 0 until h) {
        var ca = 0; var cr = 0; var cg = 0; var cb = 0
        val row = y * w
        for (i in -r..r) {
            val p = s[row + i.coerceIn(0, w - 1)]
            ca += p ushr 24; cr += (p shr 16) and 255; cg += (p shr 8) and 255; cb += p and 255
        }
        for (x in 0 until w) {
            d[x * h + y] = ((ca / div) shl 24) or ((cr / div) shl 16) or ((cg / div) shl 8) or (cb / div)
            val o = s[row + (x - r).coerceIn(0, w - 1)]
            val n = s[row + (x + r + 1).coerceIn(0, w - 1)]
            ca += (n ushr 24) - (o ushr 24)
            cr += ((n shr 16) and 255) - ((o shr 16) and 255)
            cg += ((n shr 8) and 255) - ((o shr 8) and 255)
            cb += (n and 255) - (o and 255)
        }
    }
}

fun cropTo(src: Bitmap, tw: Int, th: Int): Bitmap {
    val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
    val sc = max(tw / src.width.toFloat(), th / src.height.toFloat())
    val m = Matrix()
    m.setScale(sc, sc)
    m.postTranslate((tw - src.width * sc) / 2f, (th - src.height * sc) / 2f)
    Canvas(out).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG))
    return out
}

/** Wallpaper source used for real backdrop blur behind glass surfaces. */
object Backdrop {
    @Volatile var src: Bitmap? = null
    @Volatile var status: String = "Loading"
    var screenW = 1080
    var screenH = 2400
    private val cache = HashMap<Int, Bitmap>()

    fun blurred(r: Int): Bitmap? {
        val s = src ?: return null
        if (r <= 0) return s
        synchronized(cache) { return cache.getOrPut(r) { boxBlur(s, r) } }
    }

    fun reload(ctx: Context, done: () -> Unit) {
        val app = ctx.applicationContext
        val dm = app.resources.displayMetrics
        screenW = dm.widthPixels; screenH = dm.heightPixels
        Thread {
            var bmp: Bitmap? = null
            var st = ""
            val tw = max(1, screenW / 5); val th = max(1, screenH / 5)
            try {
                val f = File(app.filesDir, "wall.jpg")
                if (Cfg.wallCustom && f.exists()) {
                    val b = decodeFile(f, screenW, screenH)
                    if (b != null) bmp = cropTo(b, tw, th)
                    st = if (bmp != null) "Custom wallpaper" else "Custom wallpaper could not be read"
                } else {
                    val wm = WallpaperManager.getInstance(app)
                    val d = wm.drawable ?: wm.peekDrawable()
                    if (d != null && d.intrinsicWidth > 0 && d.intrinsicHeight > 0) {
                        val out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
                        val sc = max(tw / d.intrinsicWidth.toFloat(), th / d.intrinsicHeight.toFloat())
                        val w2 = d.intrinsicWidth * sc; val h2 = d.intrinsicHeight * sc
                        d.setBounds(((tw - w2) / 2).toInt(), ((th - h2) / 2).toInt(), ((tw + w2) / 2).toInt(), ((th + h2) / 2).toInt())
                        d.draw(Canvas(out))
                        bmp = out; st = "System wallpaper"
                    } else st = "System wallpaper is not readable (live wallpaper). Choose a custom wallpaper for backdrop blur."
                }
            } catch (e: Throwable) {
                st = "System wallpaper access is blocked on this device. Choose a custom wallpaper for backdrop blur."
            }
            synchronized(cache) { cache.clear() }
            src = bmp; status = st
            android.os.Handler(android.os.Looper.getMainLooper()).post { done() }
        }.start()
    }
}

fun decodeFile(f: File, maxW: Int, maxH: Int): Bitmap? {
    val o = BitmapFactory.Options(); o.inJustDecodeBounds = true
    BitmapFactory.decodeFile(f.path, o)
    var s = 1
    while (o.outWidth / (s * 2) >= maxW && o.outHeight / (s * 2) >= maxH) s *= 2
    val o2 = BitmapFactory.Options(); o2.inSampleSize = s
    return BitmapFactory.decodeFile(f.path, o2)
}

/** The Liquid Glass renderer: translucent tint, backdrop blur, reflections, specular light that follows device tilt, rim light and soft shadow. */
object Glass {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val tmp = RectF()
    private val loc = IntArray(2)
    private val mtx = Matrix()

    init {
        val cm = ColorMatrix(); cm.setSaturation(1.35f)
        bp.colorFilter = ColorMatrixColorFilter(cm)
    }

    fun shadow(c: Canvas, r: RectF, rad: Float, amt: Float) {
        if (amt <= 0.01f || Cfg.reduce) return
        p.shader = null; p.style = Paint.Style.FILL
        val steps = 5
        val spread = Cfg.dp(10f) * amt.coerceAtLeast(0.3f)
        for (i in steps downTo 1) {
            val f = i / steps.toFloat()
            val grow = spread * f
            val a = (30f * amt * (1.25f - f)).toInt().coerceIn(0, 255)
            p.color = Color.argb(a, 0, 0, 0)
            tmp.set(r.left - grow * 0.6f, r.top - grow * 0.1f + spread * 0.45f, r.right + grow * 0.6f, r.bottom + grow * 0.9f + spread * 0.45f)
            c.drawRoundRect(tmp, rad + grow * 0.6f, rad + grow * 0.6f, p)
        }
    }

    private fun drawBackdrop(c: Canvas, r: RectF, rad: Float, host: View) {
        val bmp = Backdrop.blurred(Cfg.glassBlurR) ?: return
        host.getLocationOnScreen(loc)
        mtx.setScale(Backdrop.screenW.toFloat() / bmp.width, Backdrop.screenH.toFloat() / bmp.height)
        mtx.postTranslate(-loc[0].toFloat(), -loc[1].toFloat())
        val sh = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        sh.setLocalMatrix(mtx)
        bp.shader = sh
        c.drawRoundRect(r, rad, rad, bp)
        bp.shader = null
    }

    /** Full glass panel (dock, folders, menus, search). */
    fun panel(c: Canvas, r: RectF, rad: Float, host: View?, backdrop: Boolean, strength: Float = 1f, shadowAmt: Float = 0.5f, transp: Float = Cfg.glassTransp) {
        shadow(c, r, rad, shadowAmt)
        if (backdrop && Cfg.glassBackdrop && host != null) drawBackdrop(c, r, rad, host)
        val base = if (Cfg.dark) 0x1C1C1E else 0xFFFFFF
        val a = (((1f - transp) * 0.62f + 0.04f) * strength).coerceIn(0f, 1f)
        p.shader = null; p.style = Paint.Style.FILL
        p.color = base or ((a * 255).toInt().coerceIn(0, 255) shl 24)
        c.drawRoundRect(r, rad, rad, p)
        overlay(c, r, rad, strength)
    }

    /** Reflections, specular highlight and rim light only (used on top of icons and panels). */
    fun overlay(c: Canvas, r: RectF, rad: Float, strength: Float = 1f) {
        val i = Cfg.glassInt * strength
        val refl = Cfg.glassRefl
        val h = r.height(); val w = r.width()
        if (h <= 1f || w <= 1f) return
        p.style = Paint.Style.FILL
        // top reflection
        p.shader = LinearGradient(0f, r.top, 0f, r.top + h * 0.55f, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        p.alpha = (255 * 0.30f * i * (0.3f + 0.7f * refl)).toInt().coerceIn(0, 255)
        c.drawRoundRect(r, rad, rad, p)
        // bottom inner shade
        p.shader = LinearGradient(0f, r.bottom - h * 0.5f, 0f, r.bottom, 0x00000000, Color.BLACK, Shader.TileMode.CLAMP)
        p.alpha = (255 * 0.16f * i).toInt().coerceIn(0, 255)
        c.drawRoundRect(r, rad, rad, p)
        // specular band following tilt
        if (refl > 0.05f) {
            c.save()
            path.reset(); path.addRoundRect(r, rad, rad, Path.Direction.CW); c.clipPath(path)
            val tilt = if (Cfg.dynamic && !Cfg.reduce) Light.tx else 0f
            val cx = r.left + w * (0.5f + tilt * 0.45f)
            val bw = w * 0.5f
            c.rotate(-20f, cx, r.centerY())
            p.shader = LinearGradient(cx - bw / 2, 0f, cx + bw / 2, 0f, intArrayOf(0x00FFFFFF, Color.WHITE, 0x00FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            p.alpha = (255 * 0.20f * i * refl).toInt().coerceIn(0, 255)
            c.drawRect(r.left - w, r.top - h, r.right + w, r.bottom + h, p)
            c.restore()
        }
        // rim light
        val sw = Cfg.dp(1.1f)
        p.style = Paint.Style.STROKE; p.strokeWidth = sw
        p.shader = LinearGradient(0f, r.top, 0f, r.bottom, intArrayOf(Color.WHITE, 0x33FFFFFF, 0x99FFFFFF.toInt()), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        p.alpha = (255 * 0.6f * i * (0.4f + 0.6f * refl)).toInt().coerceIn(0, 255)
        tmp.set(r.left + sw / 2, r.top + sw / 2, r.right - sw / 2, r.bottom - sw / 2)
        c.drawRoundRect(tmp, (rad - sw / 2).coerceAtLeast(0f), (rad - sw / 2).coerceAtLeast(0f), p)
        p.shader = null; p.style = Paint.Style.FILL; p.alpha = 255
    }
}

/** A container that paints a live Liquid Glass surface behind its children. */
open class GlassPanel(ctx: Context) : FrameLayout(ctx) {
    var radiusPx = Cfg.dp(28f)
    var backdropOn = true
    var glassOn = true
    var transp = Cfg.glassTransp
    var shadowAmt = 0.45f
    private val rect = RectF()

    init { setWillNotDraw(false); clipChildren = false }

    override fun onDraw(c: Canvas) {
        if (glassOn) {
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            Glass.panel(c, rect, radiusPx, this, backdropOn, 1f, shadowAmt, transp)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Light.add(this) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Light.remove(this) }
}

fun ViewGroup.lp(w: Int, h: Int) = FrameLayout.LayoutParams(w, h)
