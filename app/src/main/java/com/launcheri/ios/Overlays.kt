package com.launcheri.ios

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.StateListDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.ceil
import kotlin.math.min

class MenuEntry(val title: String, val danger: Boolean = false, val action: () -> Unit)

fun dp(v: Int): Int = Cfg.dp(v).toInt()
fun dpf(v: Float): Int = Cfg.dp(v).toInt()

object Dlg {
    fun theme(): Int = if (Cfg.dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
    fun toast(c: Context, s: String) = Toast.makeText(c, s, Toast.LENGTH_SHORT).show()
    fun pressed(): StateListDrawable = StateListDrawable().also {
        it.addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(0x33808080))
        it.addState(intArrayOf(), ColorDrawable(0))
    }
}

/** Glass context menu anchored to an icon. */
class MenuLayer(ctx: Context, anchor: RectF, entries: List<MenuEntry>, private val onGone: () -> Unit) : FrameLayout(ctx) {
    init {
        setOnClickListener { dismiss() }
        val panel = GlassPanel(ctx)
        panel.radiusPx = Cfg.dp(18f); panel.transp = 0.2f; panel.shadowAmt = 0.8f
        val col = LinearLayout(ctx); col.orientation = LinearLayout.VERTICAL
        col.setPadding(0, dp(6), 0, dp(6))
        for ((i, e) in entries.withIndex()) {
            if (i > 0) { val ln = View(ctx); ln.setBackgroundColor(Cfg.line); col.addView(ln, LinearLayout.LayoutParams(-1, 1).also { it.setMargins(dp(14), 0, dp(14), 0) }) }
            val t = TextView(ctx)
            t.text = e.title; t.textSize = 16f
            t.setTextColor(if (e.danger) 0xFFFF453A.toInt() else Cfg.text)
            t.setPadding(dp(18), dp(13), dp(18), dp(13))
            t.background = Dlg.pressed()
            t.setOnClickListener { dismiss(); e.action() }
            col.addView(t, LinearLayout.LayoutParams(-1, -2))
        }
        panel.addView(col, FrameLayout.LayoutParams(-1, -2))
        val dm = ctx.resources.displayMetrics
        val pw = dp(236)
        col.measure(MeasureSpec.makeMeasureSpec(pw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        val ph = col.measuredHeight
        val x = (anchor.centerX() - pw / 2f).toInt().coerceIn(dp(12), dm.widthPixels - pw - dp(12))
        var y = (anchor.bottom + dp(12)).toInt()
        if (y + ph > dm.heightPixels - dp(24)) y = (anchor.top - ph - dp(12)).toInt().coerceAtLeast(dp(40))
        val lp = FrameLayout.LayoutParams(pw, ph); lp.leftMargin = x; lp.topMargin = y
        addView(panel, lp)
        panel.alpha = 0f; panel.scaleX = 0.8f; panel.scaleY = 0.8f
        panel.pivotX = anchor.centerX() - x; panel.pivotY = if (y > anchor.top) 0f else ph.toFloat()
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(170).start()
    }

    fun dismiss() {
        val p = parent as? ViewGroup ?: return
        p.removeView(this); onGone()
    }
}

/** Open folder: glass panel with an editable name and the real apps inside. */
class FolderView(ctx: Context, val folder: FolderItem, anchor: RectF,
                 private val onLaunch: (AppInfo, IconView) -> Unit,
                 private val onLong: (AppInfo, IconView) -> Unit,
                 private val onClosed: (String) -> Unit) : FrameLayout(ctx) {
    private val title: EditText
    private val panel = GlassPanel(ctx)
    private var closing = false

    init {
        setBackgroundColor(Color.argb((Cfg.dim * 255).toInt().coerceIn(0, 255), 0, 0, 0))
        isClickable = true
        setOnClickListener { close() }
        val dm = ctx.resources.displayMetrics
        val pw = min(dm.widthPixels - dp(40), dp(360))
        val inner = pw - dp(32)
        val cols = Cfg.folderCols
        val rows = ceil(folder.keys.size / cols.toFloat()).toInt().coerceAtLeast(1)
        val cellW = inner / cols.toFloat()
        val cellH = cellW * 1.22f
        panel.radiusPx = Cfg.dp(Cfg.folderRadius); panel.transp = 1f - Cfg.folderOpacity; panel.shadowAmt = 0.9f
        panel.isClickable = true
        val col = LinearLayout(ctx); col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(10), dp(16), dp(16))
        title = EditText(ctx)
        title.setText(folder.name); title.textSize = 20f; title.gravity = Gravity.CENTER
        title.setTextColor(Cfg.text); title.background = null; title.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        title.imeOptions = EditorInfo.IME_ACTION_DONE; title.setSingleLine(true)
        title.setOnEditorActionListener { v, _, _ ->
            (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0); v.clearFocus(); true
        }
        col.addView(title, LinearLayout.LayoutParams(-1, dp(48)))
        val g = GridPage(ctx)
        g.cols = cols; g.rows = rows; g.fixedCellH = cellH
        for (k in folder.keys) {
            val a = AppRepo.byKey[k] ?: continue
            val iv = IconView(ctx)
            iv.bind(AppItem(k), true)
            iv.setOnClickListener { onLaunch(a, iv) }
            iv.setOnLongClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); onLong(a, iv); true }
            g.addView(iv)
        }
        col.addView(g, LinearLayout.LayoutParams(-1, (cellH * rows).toInt()))
        panel.addView(col, FrameLayout.LayoutParams(-1, -2))
        val lp = FrameLayout.LayoutParams(pw, -2); lp.gravity = Gravity.CENTER
        addView(panel, lp)
        alpha = 0f
        panel.scaleX = 0.4f; panel.scaleY = 0.4f
        panel.post {
            val loc = IntArray(2); panel.getLocationInWindow(loc)
            panel.pivotX = anchor.centerX() - loc[0] + panel.translationX; panel.pivotY = anchor.centerY() - loc[1]
            animate().alpha(1f).setDuration(200).start()
            panel.animate().scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(Transitions.interpolator()).start()
        }
    }

    fun close() {
        if (closing) return
        closing = true
        val name = title.text.toString().trim().ifEmpty { "Folder" }
        animate().alpha(0f).setDuration(170).start()
        panel.animate().scaleX(0.5f).scaleY(0.5f).setDuration(190).withEndAction {
            (parent as? ViewGroup)?.removeView(this)
            onClosed(name)
        }.start()
    }
}

class AppHolder(val v: IconView) : RecyclerView.ViewHolder(v)

class AppAdapter(private val cellH: Int, private val click: (AppInfo, IconView) -> Unit, private val long: (AppInfo, IconView) -> Unit) : RecyclerView.Adapter<AppHolder>() {
    var data: List<AppInfo> = emptyList()
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppHolder {
        val v = IconView(parent.context)
        v.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, cellH)
        return AppHolder(v)
    }
    override fun getItemCount() = data.size
    override fun onBindViewHolder(h: AppHolder, position: Int) {
        val a = data[position]
        h.v.bind(AppItem(a.key), true)
        h.v.setOnClickListener { click(a, h.v) }
        h.v.setOnLongClickListener { it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); long(a, h.v); true }
    }
}

/** App library with live search over the real installed applications. */
class DrawerView(ctx: Context, topInset: Int, bottomInset: Int,
                 private val onLaunch: (AppInfo, IconView) -> Unit,
                 private val onLong: (AppInfo, IconView) -> Unit,
                 private val onWeb: (String) -> Unit,
                 private val onFrame: (Float) -> Unit,
                 private val onClosed: () -> Unit) : FrameLayout(ctx) {
    private val search = EditText(ctx)
    private val web = TextView(ctx)
    private val adapter: AppAdapter
    private val list = RecyclerView(ctx)
    private val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private var closing = false
    private var prog = 0f

    init {
        isClickable = true
        val dm = ctx.resources.displayMetrics
        val cellH = (dm.widthPixels / Cfg.cols * 1.3f).toInt()
        adapter = AppAdapter(cellH, onLaunch, onLong)
        val bar = GlassPanel(ctx); bar.radiusPx = Cfg.dp(24f); bar.transp = 0.35f; bar.shadowAmt = 0.3f
        search.hint = "Search apps"; search.textSize = 17f; search.setTextColor(Cfg.text); search.setHintTextColor(Cfg.sub)
        search.background = null; search.setSingleLine(true); search.imeOptions = EditorInfo.IME_ACTION_SEARCH
        search.setPadding(dp(18), 0, dp(12), 0)
        bar.addView(search, FrameLayout.LayoutParams(-1, -1))
        val barLp = FrameLayout.LayoutParams(-1, dp(48)); barLp.topMargin = topInset + dp(12); barLp.leftMargin = dp(16); barLp.rightMargin = dp(86)
        addView(bar, barLp)
        val cancel = TextView(ctx); cancel.text = "Cancel"; cancel.textSize = 16f; cancel.setTextColor(Cfg.accent); cancel.gravity = Gravity.CENTER
        cancel.setOnClickListener { close() }
        val cLp = FrameLayout.LayoutParams(dp(70), dp(48), Gravity.TOP or Gravity.END); cLp.topMargin = topInset + dp(12); cLp.rightMargin = dp(8)
        addView(cancel, cLp)
        web.textSize = 16f; web.setTextColor(Cfg.accent); web.setPadding(dp(20), dp(12), dp(20), dp(12)); web.visibility = GONE
        web.background = Dlg.pressed()
        web.setOnClickListener { onWeb(search.text.toString().trim()) }
        val wLp = FrameLayout.LayoutParams(-1, -2); wLp.topMargin = topInset + dp(66)
        addView(web, wLp)
        list.layoutManager = GridLayoutManager(ctx, Cfg.cols)
        list.adapter = adapter
        list.clipToPadding = false
        list.setPadding(dp(8), 0, dp(8), bottomInset + dp(24))
        list.overScrollMode = OVER_SCROLL_NEVER
        val lLp = FrameLayout.LayoutParams(-1, -1); lLp.topMargin = topInset + dp(72)
        addView(list, lLp)
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { filter(s?.toString() ?: "") }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        search.setOnEditorActionListener { _, _, _ ->
            val q = search.text.toString().trim()
            val first = adapter.data.firstOrNull()
            if (first != null) onLaunch(first, IconView(ctx)) else if (q.isNotEmpty()) onWeb(q)
            true
        }
        filter("")
    }

    fun clearQuery(): Boolean {
        if (search.text.isNotEmpty()) { search.setText(""); return true }
        return false
    }

    private fun filter(q: String) {
        val nq = norm(q.trim())
        val all = AppRepo.apps
        adapter.data = (if (nq.isEmpty()) all else all.filter { norm(Overrides.label(it)).contains(nq) || it.pkg.lowercase().contains(nq) })
            .sortedBy { norm(Overrides.label(it)) }
        adapter.notifyDataSetChanged()
        if (nq.isEmpty()) web.visibility = GONE else { web.visibility = VISIBLE; web.text = "Search the web for \u201C" + q.trim() + "\u201D" }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.argb((Cfg.dim * 255 * prog).toInt().coerceIn(0, 255), if (Cfg.dark) 0 else 255, if (Cfg.dark) 0 else 255, if (Cfg.dark) 0 else 255))
    }

    init { setWillNotDraw(false) }

    fun open(focus: Boolean) {
        translationY = resources.displayMetrics.heightPixels * 0.08f; alpha = 0f
        val a = ValueAnimator.ofFloat(0f, 1f)
        a.duration = 280; a.interpolator = Transitions.interpolator()
        a.addUpdateListener {
            prog = it.animatedValue as Float
            alpha = prog; translationY = (1f - prog) * resources.displayMetrics.heightPixels * 0.08f
            invalidate(); onFrame(prog)
        }
        a.start()
        if (focus) post { search.requestFocus(); imm.showSoftInput(search, 0) }
    }

    fun close() {
        if (closing) return
        closing = true
        imm.hideSoftInputFromWindow(windowToken, 0)
        val a = ValueAnimator.ofFloat(prog, 0f)
        a.duration = 220
        a.addUpdateListener {
            prog = it.animatedValue as Float
            alpha = prog; translationY = (1f - prog) * resources.displayMetrics.heightPixels * 0.08f
            invalidate(); onFrame(prog)
        }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(an: android.animation.Animator) { (parent as? ViewGroup)?.removeView(this@DrawerView); onClosed() }
        })
        a.start()
    }
}

/** Per-app icon, name and icon pack customization. All results are persisted and applied to the home screen immediately. */
object IconEditor {
    fun show(a: Activity, app: AppInfo) {
        val items = arrayOf("Choose image from gallery", "Choose from icon pack", "Change name", "Reset icon and name")
        AlertDialog.Builder(a, Dlg.theme()).setTitle(Overrides.label(app)).setItems(items) { _, w ->
            when (w) {
                0 -> ActionActivity.start(a, ActionActivity.ICON, app.key)
                1 -> pickPack(a, app)
                2 -> rename(a, app)
                3 -> { Overrides.reset(a, app.key); Dlg.toast(a, "Reset") }
            }
        }.show()
    }

    fun rename(a: Activity, app: AppInfo) {
        val et = EditText(a); et.setText(Overrides.label(app)); et.setSelectAllOnFocus(true); et.setSingleLine(true)
        AlertDialog.Builder(a, Dlg.theme()).setTitle("Name").setView(et)
            .setPositiveButton("Save") { _, _ ->
                val t = et.text.toString().trim()
                if (t.isEmpty() || t == app.label) Prefs.sp.edit().remove("ol:" + app.key).apply().also { Prefs.bump(K.OV_REV) } else Overrides.setLabel(app.key, t)
            }.setNegativeButton("Cancel", null).show()
    }

    fun pickPack(a: Activity, app: AppInfo) {
        val rv = RecyclerView(a)
        rv.layoutManager = GridLayoutManager(a, 4)
        var dialog: AlertDialog? = null
        rv.adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemCount() = IconProvider.pack.size
            override fun onCreateViewHolder(p: ViewGroup, t: Int): RecyclerView.ViewHolder {
                val col = LinearLayout(a); col.orientation = LinearLayout.VERTICAL; col.gravity = Gravity.CENTER_HORIZONTAL
                col.setPadding(dp(4), dp(8), dp(4), dp(4))
                col.layoutParams = RecyclerView.LayoutParams(-1, -2)
                val iv = ImageView(a); iv.scaleType = ImageView.ScaleType.FIT_CENTER
                col.addView(iv, LinearLayout.LayoutParams(dp(56), dp(56)))
                val tv = TextView(a); tv.textSize = 10f; tv.maxLines = 1; tv.gravity = Gravity.CENTER; tv.setTextColor(Cfg.sub)
                tv.ellipsize = android.text.TextUtils.TruncateAt.END
                col.addView(tv, LinearLayout.LayoutParams(-1, -2))
                return object : RecyclerView.ViewHolder(col) {}
            }
            override fun onBindViewHolder(h: RecyclerView.ViewHolder, i: Int) {
                val pi = IconProvider.pack[i]
                val col = h.itemView as LinearLayout
                (col.getChildAt(0) as ImageView).setImageBitmap(IconProvider.packBitmap(pi.file))
                (col.getChildAt(1) as TextView).text = pi.label
                col.setOnClickListener { Overrides.setPack(a, app.key, pi.file); dialog?.dismiss() }
            }
        }
        val wrap = FrameLayout(a); wrap.addView(rv, FrameLayout.LayoutParams(-1, dp(420)))
        dialog = AlertDialog.Builder(a, Dlg.theme()).setTitle("Icon pack").setView(wrap).setNegativeButton("Cancel", null).show()
    }
}
