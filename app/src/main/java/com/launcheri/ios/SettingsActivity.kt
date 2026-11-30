package com.launcheri.ios

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Live preview that uses the very same icon, glass and transition code as the home screen. */
class PreviewCard(ctx: Context) : FrameLayout(ctx) {
    private val glass = GlassPanel(ctx)
    private val row = LinearLayout(ctx)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val loc = IntArray(2)
    private var tv: TransitionView? = null

    init {
        setWillNotDraw(false)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, Cfg.dp(18f)) }
        }
        clipToOutline = true
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(dp(8), dp(6), dp(8), dp(6))
        glass.addView(row, FrameLayout.LayoutParams(-1, -2))
        val lp = FrameLayout.LayoutParams(-1, -2); lp.gravity = Gravity.CENTER; lp.leftMargin = dp(16); lp.rightMargin = dp(16)
        addView(glass, lp)
        refresh()
    }

    fun refresh() {
        glass.radiusPx = Cfg.dp(Cfg.dockRadius.coerceAtLeast(16f))
        glass.transp = Cfg.glassTransp
        row.removeAllViews()
        for (a in AppRepo.apps.take(4)) {
            val iv = IconView(context)
            iv.bind(AppItem(a.key), true)
            row.addView(iv, LinearLayout.LayoutParams(0, (Cfg.dp(Cfg.iconSize) + Cfg.dp(Cfg.labelSp) * 1.6f + dp(18)).toInt(), 1f))
        }
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, MeasureSpec.makeMeasureSpec(dp(210), MeasureSpec.EXACTLY))
    }

    override fun onDraw(c: Canvas) {
        val src = Backdrop.src
        if (src != null) {
            getLocationOnScreen(loc)
            c.save(); c.translate(-loc[0].toFloat(), -loc[1].toFloat())
            c.drawBitmap(src, null, RectF(0f, 0f, Backdrop.screenW.toFloat(), Backdrop.screenH.toFloat()), p)
            c.restore()
        } else {
            p.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), Cfg.accent, 0xFF5E5CE6.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p); p.shader = null
        }
    }

    fun play(open: Boolean) {
        val iv = row.getChildAt(0) as? IconView ?: return
        val r = RectF(); iv.iconRectInWindow(r)
        val l = IntArray(2); getLocationInWindow(l)
        r.offset(-l[0].toFloat(), -l[1].toFloat())
        tv?.let { it.anim?.cancel(); removeView(it) }
        val style = if (open) Cfg.animOpen else Cfg.animClose
        tv = Transitions.run(this, r, iv.currentBitmap(), iv.iconRadius(), open, style, null) {
            postDelayed({ tv?.let { removeView(it) }; tv = null }, if (open) 600L else 0L)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Light.add(this) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Light.remove(this) }
}

class SettingsActivity : Activity() {
    private lateinit var frame: FrameLayout
    private val stack = ArrayList<String>()
    private var preview: PreviewCard? = null
    private val prefL = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> onPref(key ?: "") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this); Cfg.reload(this); IconProvider.init(this)
        if (AppRepo.apps.isEmpty()) AppRepo.load(this)
        if (Backdrop.src == null) Backdrop.reload(this) { preview?.invalidate() }
        frame = FrameLayout(this)
        setContentView(frame)
        Prefs.sp.registerOnSharedPreferenceChangeListener(prefL)
        show("root", true)
    }

    override fun onDestroy() { super.onDestroy(); Prefs.sp.unregisterOnSharedPreferenceChangeListener(prefL) }

    override fun onResume() { super.onResume(); Light.start(this) }
    override fun onPause() { super.onPause(); Light.stop() }

    private fun onPref(key: String) {
        if (key == "layout") return
        Cfg.reload(this)
        if (Cfg.iconKeys.contains(key)) IconProvider.clear()
        if (key == K.WALL_SRC || key == K.WALL_REV) { Backdrop.reload(this) { preview?.invalidate() } }
        if (key == K.THEME || key == K.ACCENT) { frame.post { show(stack.last(), false) }; return }
        preview?.refresh()
    }

    @Suppress("DEPRECATION")
    private fun styleBars() {
        window.statusBarColor = Cfg.bg; window.navigationBarColor = Cfg.bg
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Cfg.bg))
        if (Build.VERSION.SDK_INT >= 30) {
            val m = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (Cfg.dark) 0 else m, m)
        } else {
            var f = 0
            if (!Cfg.dark) f = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = f
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (stack.size > 1) { stack.removeAt(stack.size - 1); show(stack.last(), false) } else finish()
    }

    // ---------- building blocks ----------

    private fun tv(t: String, sp: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(this); v.text = t; v.textSize = sp; v.setTextColor(color)
        if (bold) v.setTypeface(v.typeface, android.graphics.Typeface.BOLD)
        return v
    }

    private fun card(col: LinearLayout): LinearLayout {
        val c = LinearLayout(this); c.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable(); bg.setColor(Cfg.card); bg.cornerRadius = Cfg.dp(14f)
        c.background = bg
        val lp = LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(8); lp.bottomMargin = dp(8)
        col.addView(c, lp)
        return c
    }

    private fun divider(card: LinearLayout) {
        val d = View(this); d.setBackgroundColor(Cfg.line)
        card.addView(d, LinearLayout.LayoutParams(-1, 1).also { it.leftMargin = dp(16) })
    }

    private fun section(col: LinearLayout, t: String) {
        val v = tv(t.uppercase(), 12f, Cfg.sub); v.setPadding(dp(16), dp(14), 0, dp(2)); col.addView(v)
    }

    private fun addRow(card: LinearLayout, v: View) {
        if (card.childCount > 0) divider(card)
        card.addView(v, LinearLayout.LayoutParams(-1, -2))
    }

    private fun labelBlock(label: String, desc: String?): LinearLayout {
        val b = LinearLayout(this); b.orientation = LinearLayout.VERTICAL
        b.addView(tv(label, 16f, Cfg.text))
        if (!desc.isNullOrEmpty()) b.addView(tv(desc, 12.5f, Cfg.sub))
        return b
    }

    private fun switchRow(card: LinearLayout, label: String, desc: String?, key: String) {
        val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(16), dp(12), dp(16), dp(12))
        r.addView(labelBlock(label, desc), LinearLayout.LayoutParams(0, -2, 1f))
        val s = SwitchView(this); s.checked = Prefs.bool(key)
        s.onChange = { Prefs.set(key, it) }
        r.addView(s)
        r.setOnClickListener { s.performClick() }
        addRow(card, r)
    }

    private fun sliderRow(card: LinearLayout, label: String, key: String, min: Int, max: Int, unit: String) {
        val r = LinearLayout(this); r.orientation = LinearLayout.VERTICAL
        r.setPadding(dp(16), dp(12), dp(16), dp(4))
        val top = LinearLayout(this); top.orientation = LinearLayout.HORIZONTAL
        top.addView(tv(label, 16f, Cfg.text), LinearLayout.LayoutParams(0, -2, 1f))
        val vt = tv("${Prefs.int(key)}$unit", 15f, Cfg.sub); top.addView(vt)
        r.addView(top)
        val s = SliderView(this); s.min = min; s.max = max; s.value = Prefs.int(key).coerceIn(min, max)
        s.onChange = { vt.text = "$it$unit"; Prefs.set(key, it) }
        r.addView(s, LinearLayout.LayoutParams(-1, dp(38)))
        addRow(card, r)
    }

    private fun choiceRow(card: LinearLayout, label: String, key: String, options: Array<String>) {
        val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(16), dp(14), dp(16), dp(14))
        r.addView(tv(label, 16f, Cfg.text), LinearLayout.LayoutParams(0, -2, 1f))
        val vt = tv(options[Prefs.int(key).coerceIn(0, options.size - 1)], 15f, Cfg.accent); r.addView(vt)
        r.background = Dlg.pressed()
        r.setOnClickListener {
            AlertDialog.Builder(this, Dlg.theme()).setTitle(label)
                .setSingleChoiceItems(options, Prefs.int(key).coerceIn(0, options.size - 1)) { d, w -> Prefs.set(key, w); vt.text = options[w]; d.dismiss() }
                .show()
        }
        addRow(card, r)
    }

    private fun actionRow(card: LinearLayout, label: String, desc: String?, danger: Boolean = false, onClick: () -> Unit) {
        val r = LinearLayout(this); r.orientation = LinearLayout.VERTICAL
        r.setPadding(dp(16), dp(14), dp(16), dp(14))
        r.addView(tv(label, 16f, if (danger) 0xFFFF453A.toInt() else Cfg.accent))
        if (!desc.isNullOrEmpty()) r.addView(tv(desc, 12.5f, Cfg.sub))
        r.background = Dlg.pressed()
        r.setOnClickListener { onClick() }
        addRow(card, r)
    }

    private fun navRow(card: LinearLayout, label: String, desc: String?, target: String) {
        val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(16), dp(14), dp(14), dp(14))
        r.addView(labelBlock(label, desc), LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(ChevronView(this))
        r.background = Dlg.pressed()
        r.setOnClickListener { show(target, true) }
        addRow(card, r)
    }

    private fun infoRow(card: LinearLayout, text: String) {
        val v = tv(text, 13.5f, Cfg.sub); v.setPadding(dp(16), dp(12), dp(16), dp(12)); addRow(card, v)
    }

    private fun confirm(title: String, msg: String, ok: () -> Unit) {
        AlertDialog.Builder(this, Dlg.theme()).setTitle(title).setMessage(msg)
            .setPositiveButton("Continue") { _, _ -> ok() }.setNegativeButton("Cancel", null).show()
    }

    private fun isDefault(): Boolean {
        val ri = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        return ri?.activityInfo?.packageName == packageName
    }

    private fun requestDefault() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 1); return
                }
            }
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (e: Exception) { Dlg.toast(this, "Open Android Settings > Apps > Default apps > Home app") }
    }

    // ---------- screens ----------

    private fun show(id: String, push: Boolean) {
        if (push) stack.add(id)
        Cfg.reload(this); styleBars()
        preview = null
        val sv = ScrollView(this); sv.isVerticalScrollBarEnabled = false
        val col = LinearLayout(this); col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(6), dp(16), dp(40))
        sv.addView(col, FrameLayout.LayoutParams(-1, -2))
        header(col, id)
        when (id) {
            "root" -> root(col)
            "home" -> home(col)
            "icons" -> icons(col)
            "iconlist" -> iconList(col)
            "anim" -> anim(col)
            "glass" -> glass(col)
            "blur" -> blur(col)
            "dock" -> dock(col)
            "folders" -> folders(col)
            "appearance" -> appearance(col)
            "perf" -> perf(col)
            "backup" -> backup(col)
            "about" -> about(col)
        }
        frame.removeAllViews(); frame.addView(sv, FrameLayout.LayoutParams(-1, -1))
    }

    private val titles = mapOf("root" to "Launcherİ", "home" to "Home Screen", "icons" to "Icons", "iconlist" to "App Icons", "anim" to "Animations",
        "glass" to "Liquid Glass", "blur" to "Blur Settings", "dock" to "Dock", "folders" to "Folders", "appearance" to "Appearance",
        "perf" to "Performance", "backup" to "Backup & Restore", "about" to "About Launcherİ")

    private fun header(col: LinearLayout, id: String) {
        if (id == "root") {
            val t = tv(titles[id] ?: "", 34f, Cfg.text, true); t.setPadding(dp(4), dp(14), 0, dp(10)); col.addView(t)
        } else {
            val h = LinearLayout(this); h.orientation = LinearLayout.HORIZONTAL; h.gravity = Gravity.CENTER_VERTICAL
            val b = BackView(this); b.setOnClickListener { onBackPressed() }
            h.addView(b, LinearLayout.LayoutParams(dp(44), dp(48)))
            h.addView(tv(titles[id] ?: "", 22f, Cfg.text, true))
            col.addView(h)
        }
    }

    private fun addPreview(col: LinearLayout) {
        val pc = PreviewCard(this); preview = pc
        val lp = LinearLayout.LayoutParams(-1, -2); lp.topMargin = dp(8); lp.bottomMargin = dp(4)
        col.addView(pc, lp)
    }

    private fun root(col: LinearLayout) {
        val c = card(col)
        if (isDefault()) infoRow(c, "Launcherİ is your default home app.")
        else actionRow(c, "Set Launcherİ as default launcher", "Required for the Home button and gestures to open Launcherİ.") { requestDefault() }
        val n = card(col)
        navRow(n, "Home Screen", "Grid, pages, wallpaper", "home")
        navRow(n, "Icons", "Size, shape, shadow, icon pack", "icons")
        navRow(n, "Animations", "Opening and closing transitions", "anim")
        navRow(n, "Liquid Glass", "Reflections, transparency, lighting", "glass")
        navRow(n, "Blur Settings", "Backdrop and window blur", "blur")
        navRow(n, "Dock", null, "dock")
        navRow(n, "Folders", null, "folders")
        navRow(n, "Appearance", "Theme, accent, labels", "appearance")
        navRow(n, "Performance", "Refresh rate, effects, cache", "perf")
        navRow(n, "Backup & Restore", null, "backup")
        navRow(n, "About Launcherİ", null, "about")
    }

    private fun home(col: LinearLayout) {
        val c = card(col)
        sliderRow(c, "Columns", K.COLS, 3, 6, "")
        sliderRow(c, "Rows", K.ROWS, 4, 8, "")
        switchRow(c, "App labels", null, K.LABELS)
        switchRow(c, "Page indicator", null, K.DOTS)
        choiceRow(c, "Page transition", K.PAGE_FX, arrayOf("Slide", "Zoom", "Rotate"))
        switchRow(c, "Swipe down to search", "Swipe up opens the app library.", K.SWIPE_SEARCH)
        switchRow(c, "Lock layout", "Disables drag, move and remove on the home screen.", K.LOCK)
        section(col, "Wallpaper")
        val w = card(col)
        choiceRow(w, "Source", K.WALL_SRC, arrayOf("System wallpaper", "Custom image"))
        actionRow(w, "Choose custom image", "Picks an image from the gallery and uses it as the Launcherİ wallpaper.") { ActionActivity.start(this, ActionActivity.WALL) }
        sliderRow(w, "Wallpaper dim", K.WALL_DIM, 0, 60, "%")
    }

    private fun icons(col: LinearLayout) {
        addPreview(col)
        val c = card(col)
        sliderRow(c, "Icon size", K.ICON_SIZE, 40, 76, " dp")
        sliderRow(c, "Corner radius", K.ICON_RADIUS, 0, 50, "%")
        sliderRow(c, "Shadow", K.ICON_SHADOW, 0, 100, "%")
        sliderRow(c, "Spacing", K.ICON_SPACING, 0, 100, "%")
        sliderRow(c, "Transparency (opacity)", K.ICON_OPACITY, 20, 100, "%")
        sliderRow(c, "Icon blur", K.ICON_BLUR, 0, 8, " px")
        sliderRow(c, "Label size", K.LABEL_SIZE, 9, 15, " sp")
        switchRow(c, "Liquid Glass on icons", "Reflection, specular light and rim light over every icon.", K.ICON_GLASS)
        switchRow(c, "Use bundled icon pack", "Applies Ibreym icons to matching installed apps.", K.USE_PACK)
        val a = card(col)
        navRow(a, "Customize app icons and names", "Gallery image, icon pack or custom name per app", "iconlist")
        actionRow(a, "Reset all custom icons and names", null, true) { confirm("Reset", "Remove every custom icon and name?") { Overrides.resetAll(this) } }
    }

    private fun iconList(col: LinearLayout) {
        val c = card(col)
        for (app in AppRepo.apps) {
            val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(12), dp(6), dp(12), dp(6))
            val iv = IconView(this); iv.withLabel = false; iv.sizeScale = 44f / Cfg.iconSize
            iv.bind(AppItem(app.key), false)
            r.addView(iv, LinearLayout.LayoutParams(dp(56), dp(56)))
            val b = LinearLayout(this); b.orientation = LinearLayout.VERTICAL
            b.addView(tv(Overrides.label(app), 16f, Cfg.text)); b.addView(tv(app.pkg, 11.5f, Cfg.sub))
            r.addView(b, LinearLayout.LayoutParams(0, -2, 1f).also { it.leftMargin = dp(10) })
            r.background = Dlg.pressed()
            r.setOnClickListener { IconEditor.show(this, app) }
            addRow(c, r)
        }
    }

    private fun anim(col: LinearLayout) {
        addPreview(col)
        val p = card(col)
        actionRow(p, "Play opening animation", "Runs the selected opening transition on the preview icon.") { preview?.play(true) }
        actionRow(p, "Play closing animation", "Runs the selected closing transition back to the preview icon.") { preview?.play(false) }
        val c = card(col)
        switchRow(c, "Animations", "Turns app opening and closing transitions on or off.", K.ANIM_ON)
        choiceRow(c, "Opening animation", K.ANIM_OPEN, Cfg.OPEN_NAMES)
        choiceRow(c, "Closing animation", K.ANIM_CLOSE, Cfg.CLOSE_NAMES)
        sliderRow(c, "Animation speed", K.ANIM_SPEED, 50, 200, "%")
        sliderRow(c, "Animation duration", K.ANIM_DUR, 150, 1200, " ms")
        sliderRow(c, "Transition smoothness", K.ANIM_SMOOTH, 0, 100, "%")
        sliderRow(c, "Blur animation intensity", K.ANIM_BLUR, 0, 100, "%")
        switchRow(c, "System scale-up for opening", "Uses Android's own icon-to-window scale animation instead of the Launcherİ overlay.", K.SYS_SCALE)
        val n = card(col)
        infoRow(n, "Android does not allow a launcher to animate another app's window. Launcherİ draws the opening and closing transition from the icon, and the app appears when it has started. Blur Reveal and Liquid Glass transitions use real blur on Android 12 and newer.")
    }

    private fun glass(col: LinearLayout) {
        addPreview(col)
        val c = card(col)
        sliderRow(c, "Glass intensity", K.GLASS_INT, 0, 100, "%")
        sliderRow(c, "Glass transparency", K.GLASS_TRANSP, 0, 100, "%")
        sliderRow(c, "Reflections", K.GLASS_REFL, 0, 100, "%")
        switchRow(c, "Dynamic lighting", "Specular highlights follow how you tilt the phone.", K.GLASS_DYN)
        switchRow(c, "Backdrop blur", "Blurs the wallpaper behind glass panels.", K.GLASS_BACKDROP)
        sliderRow(c, "Backdrop blur radius", K.GLASS_BLUR, 0, 60, "")
        val n = card(col)
        infoRow(n, "Backdrop status: " + Backdrop.status)
        actionRow(n, "Choose custom wallpaper", "Guarantees backdrop blur on devices that block system wallpaper access.") { ActionActivity.start(this, ActionActivity.WALL) }
    }

    private fun blur(col: LinearLayout) {
        val c = card(col)
        sliderRow(c, "Backdrop blur radius", K.GLASS_BLUR, 0, 60, "")
        sliderRow(c, "Window blur (app library, folders)", K.WIN_BLUR, 0, 100, "%")
        sliderRow(c, "Dim behind overlays", K.DIM, 0, 60, "%")
        sliderRow(c, "Blur animation intensity", K.ANIM_BLUR, 0, 100, "%")
        val n = card(col)
        infoRow(n, if (Fx.supported(this)) "Window blur is available on this device." else "Window blur is not available (requires Android 12 or newer with blur enabled and battery saver off). Backdrop blur and dimming still work.")
    }

    private fun dock(col: LinearLayout) {
        val c = card(col)
        switchRow(c, "Show dock", null, K.DOCK_ON)
        switchRow(c, "Glass background", null, K.DOCK_GLASS)
        sliderRow(c, "Slots", K.DOCK_SLOTS, 3, 6, "")
        sliderRow(c, "Icon size", K.DOCK_SIZE, 70, 130, "%")
        sliderRow(c, "Bottom margin", K.DOCK_MARGIN, 0, 40, " dp")
        sliderRow(c, "Corner radius", K.DOCK_RADIUS, 0, 44, " dp")
    }

    private fun folders(col: LinearLayout) {
        val c = card(col)
        sliderRow(c, "Columns", K.FOLDER_COLS, 2, 4, "")
        sliderRow(c, "Panel opacity", K.FOLDER_OPACITY, 10, 100, "%")
        sliderRow(c, "Corner radius", K.FOLDER_RADIUS, 8, 44, " dp")
        switchRow(c, "Close after opening an app", null, K.FOLDER_CLOSE)
        val n = card(col)
        infoRow(n, "Drag one icon onto another on the home screen to create a folder.")
    }

    private fun appearance(col: LinearLayout) {
        val c = card(col)
        choiceRow(c, "Theme", K.THEME, arrayOf("System", "Light", "Dark"))
        choiceRow(c, "Accent color", K.ACCENT, Cfg.ACCENT_NAMES)
        choiceRow(c, "Label color", K.LABEL_COLOR, arrayOf("Automatic", "White", "Black"))
    }

    private fun perf(col: LinearLayout) {
        val c = card(col)
        switchRow(c, "Highest refresh rate", "Requests the highest refresh rate the display supports for the launcher.", K.HIGH_REFRESH)
        switchRow(c, "Reduce effects", "Turns off shadows and tilt lighting to save battery.", K.REDUCE_FX)
        @Suppress("DEPRECATION")
        val modes = try { windowManager.defaultDisplay.supportedModes.map { Math.round(it.refreshRate) }.distinct().sortedDescending() } catch (e: Exception) { emptyList() }
        infoRow(c, "Display refresh rates: " + (if (modes.isEmpty()) "unknown" else modes.joinToString(", ") + " Hz"))
        val a = card(col)
        actionRow(a, "Clear icon cache", "Reloads every icon from its source.") { IconProvider.clear(); Prefs.bump(K.OV_REV); Dlg.toast(this, "Icon cache cleared") }
        actionRow(a, "Reload app list", "Re-reads installed applications.") { Prefs.bump(K.APPS_REV); Dlg.toast(this, "Reloading") }
        actionRow(a, "Reset all settings", "Restores defaults. Layout, custom icons and names are kept.", true) { confirm("Reset settings", "Restore every setting to its default?") { Prefs.resetSettings() } }
    }

    private fun backup(col: LinearLayout) {
        val c = card(col)
        actionRow(c, "Export backup", "Saves settings, layout, folders, names and custom icons to a file.") { ActionActivity.start(this, ActionActivity.EXPORT) }
        actionRow(c, "Restore backup", "Replaces current settings and layout with a backup file.") { confirm("Restore", "Current settings and layout will be replaced.") { ActionActivity.start(this, ActionActivity.IMPORT) } }
        val n = card(col)
        infoRow(n, "The custom wallpaper image is not included in backups.")
    }

    private fun about(col: LinearLayout) {
        val c = card(col)
        infoRow(c, "Launcherİ 1.0.0\nPackage com.launcheri.ios\nIcon pack: Ibreym Icons by @utgram")
        if (!isDefault()) actionRow(c, "Set as default launcher", null) { requestDefault() }
        section(col, "Platform limitations")
        val n = card(col)
        infoRow(n, "Opening and closing animations are drawn by the launcher. Android does not let a launcher control another app's own window animation.")
        infoRow(n, "Window blur needs Android 12 or newer. Backdrop blur needs readable wallpaper; if the system blocks it, choose a custom wallpaper.")
        infoRow(n, "Android does not let launchers replace the status bar, notification shade or lock screen. Themed (monochrome) system icons are not used.")
    }
}
