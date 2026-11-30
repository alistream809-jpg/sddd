package com.launcheri.ios

import android.animation.ValueAnimator
import android.app.Activity
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.DragEvent
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.ceil
import kotlin.math.max

class HomeActivity : Activity() {
    private lateinit var root: FrameLayout
    private lateinit var wall: ImageView
    private lateinit var dimV: View
    private lateinit var content: FrameLayout
    private lateinit var pager: PagerView
    private lateinit var dots: DotsView
    private lateinit var dock: DockView
    private lateinit var layer: FrameLayout
    private var insT = 0
    private var insB = 0
    private val ui = Handler(Looper.getMainLooper())
    private var drawer: DrawerView? = null
    private var folderView: FolderView? = null
    private var folderOpen: FolderItem? = null
    private var menu: MenuLayer? = null
    private var transition: TransitionView? = null
    private var lastLaunch: Launch? = null
    private var returnPending = false
    private var dragItem: Item? = null
    private var lastEdge = 0L
    private var lastBackdrop = 0L
    private var blurAnim: ValueAnimator? = null
    private var overlayBlur = 0f

    class Launch(val key: String, val rect: RectF)

    private val refresh = Runnable { applyPrefs() }
    private val prefL = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> onPref(key ?: "") }
    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { reloadApps() }
    }
    private val endOverlay = Runnable { fadeOutTransition() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this); Cfg.reload(this); IconProvider.init(this)
        setupWindow()
        buildUi()
        Prefs.sp.registerOnSharedPreferenceChangeListener(prefL)
        try {
            registerReceiver(pkgReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED); addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            })
        } catch (e: Exception) {}
        Backdrop.reload(this) { invalidateTree(root) }
        updateWall()
        reloadApps()
    }

    @Suppress("DEPRECATION")
    private fun setupWindow() {
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    }

    @Suppress("DEPRECATION")
    private fun applyBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            val m = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (Cfg.dark) 0 else m, m)
        } else {
            var f = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (!Cfg.dark) f = f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = f
        }
    }

    private fun buildUi() {
        root = FrameLayout(this)
        wall = ImageView(this); wall.scaleType = ImageView.ScaleType.CENTER_CROP; wall.visibility = View.GONE
        dimV = View(this)
        content = FrameLayout(this)
        pager = PagerView(this); dots = DotsView(this); dock = DockView(this)
        content.addView(pager, FrameLayout.LayoutParams(-1, -1))
        content.addView(dots, FrameLayout.LayoutParams(-1, dp(20)).also { it.gravity = Gravity.BOTTOM })
        content.addView(dock, FrameLayout.LayoutParams(-1, 0).also { it.gravity = Gravity.BOTTOM })
        layer = FrameLayout(this)
        root.addView(wall, FrameLayout.LayoutParams(-1, -1))
        root.addView(dimV, FrameLayout.LayoutParams(-1, -1))
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        root.addView(layer, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        applyBars()
        pager.onScroll = { dots.pos = it; dots.invalidate() }
        pager.onSwipeUp = { openDrawer(false) }
        pager.onSwipeDown = { if (Cfg.swipeSearch) openDrawer(true) }
        pager.onLongPress = { x, y -> showHomeMenu(x, y) }
        root.setOnDragListener { _, e -> onDrag(e) }
        root.setOnApplyWindowInsetsListener { _, ins -> readInsets(ins); relayout(); ins }
        relayout()
    }

    @Suppress("DEPRECATION")
    private fun readInsets(ins: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val b = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insT = b.top; insB = b.bottom
        } else { insT = ins.systemWindowInsetTop; insB = ins.systemWindowInsetBottom }
    }

    private fun dockHeight(): Int = if (Cfg.dockOn) (Cfg.dp(Cfg.iconSize) * Cfg.dockSize + Cfg.dp(24f)).toInt() else 0

    private fun relayout() {
        val dockH = dockHeight()
        val dockBottom = insB + Cfg.dp(Cfg.dockMargin).toInt()
        val dl = dock.layoutParams as FrameLayout.LayoutParams
        dl.height = dockH; dl.bottomMargin = dockBottom; dl.leftMargin = dp(14); dl.rightMargin = dp(14)
        dock.layoutParams = dl
        dock.visibility = if (Cfg.dockOn) View.VISIBLE else View.GONE
        dock.radiusPx = Cfg.dp(Cfg.dockRadius); dock.glassOn = Cfg.dockGlass; dock.transp = Cfg.glassTransp
        val dtl = dots.layoutParams as FrameLayout.LayoutParams
        dtl.bottomMargin = dockBottom + dockH + dp(8); dots.layoutParams = dtl
        dots.visibility = if (Cfg.dots) View.VISIBLE else View.GONE
        pager.setPadding(0, insT + dp(10), 0, dockBottom + dockH + dp(34))
    }

    private fun updateWall() {
        dimV.setBackgroundColor(Color.argb((Cfg.wallDim * 255).toInt().coerceIn(0, 255), 0, 0, 0))
        val f = java.io.File(filesDir, "wall.jpg")
        if (Cfg.wallCustom && f.exists()) {
            Thread {
                val dm = resources.displayMetrics
                val b = decodeFile(f, dm.widthPixels, dm.heightPixels)
                runOnUiThread { if (b != null) { wall.setImageBitmap(b); wall.visibility = View.VISIBLE } }
            }.start()
        } else { wall.setImageDrawable(null); wall.visibility = View.GONE }
    }

    private fun reloadApps() {
        Thread {
            AppRepo.load(this)
            runOnUiThread { LayoutStore.sync(this); render() }
        }.start()
    }

    private fun onPref(key: String) {
        if (key == "layout") return
        Cfg.reload(this)
        if (Cfg.iconKeys.contains(key)) IconProvider.clear()
        if (key == K.RESTORED || key == K.APPS_REV) { reloadApps() }
        if (key == K.WALL_SRC || key == K.WALL_REV) { Backdrop.reload(this) { invalidateTree(root) }; updateWall() }
        ui.removeCallbacks(refresh); ui.postDelayed(refresh, 30)
    }

    private fun applyPrefs() {
        applyBars(); relayout(); updateWall(); applyRefresh()
        if (Cfg.dynamic && !Cfg.reduce) Light.start(this) else Light.stop()
        LayoutStore.normalize()
        render()
        invalidateTree(root)
    }

    private fun invalidateTree(v: View) {
        v.invalidate()
        if (v is ViewGroup) for (i in 0 until v.childCount) invalidateTree(v.getChildAt(i))
    }

    @Suppress("DEPRECATION")
    private fun applyRefresh() {
        try {
            val lp = window.attributes
            if (!Cfg.highRefresh) { lp.preferredDisplayModeId = 0; window.attributes = lp; return }
            val d = windowManager.defaultDisplay
            val cur = d.mode
            val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }.maxByOrNull { it.refreshRate }
            if (best != null) { lp.preferredDisplayModeId = best.modeId; window.attributes = lp }
        } catch (e: Throwable) {}
    }

    // ---------- rendering ----------

    private fun render() {
        if (!::pager.isInitialized) return
        val cap = Cfg.cols * Cfg.rows
        val home = LayoutStore.home
        val n = max(1, ceil(home.size / cap.toFloat()).toInt())
        val pages = ArrayList<View>()
        for (p in 0 until n) {
            val g = GridPage(this); g.cols = Cfg.cols; g.rows = Cfg.rows
            for (i in p * cap until minOf(home.size, (p + 1) * cap)) g.addView(makeIcon(home[i], true, 1f))
            pages.add(g)
        }
        pager.setPages(pages, pager.page)
        dots.count = n; dots.pos = pager.page.toFloat(); dots.invalidate()
        dock.removeAllViews()
        for (it in LayoutStore.dock) dock.addView(makeIcon(it, false, Cfg.dockSize))
    }

    private fun makeIcon(item: Item, labels: Boolean, scale: Float): IconView {
        val v = IconView(this)
        v.sizeScale = scale
        v.bind(item, labels && Cfg.showLabels)
        v.setOnClickListener { onItemClick(item, v) }
        v.setOnLongClickListener { onItemLong(item, v); true }
        v.dragRequest = { startDrag(item, v) }
        return v
    }

    private fun onItemClick(item: Item, v: IconView) {
        when (item) {
            is AppItem -> AppRepo.byKey[item.key]?.let { launch(it, v) }
            is FolderItem -> openFolder(item, v)
        }
    }

    // ---------- launching with real transitions ----------

    fun launch(app: AppInfo, v: IconView?) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.pkg, app.cls))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val rect = RectF()
        val dm = resources.displayMetrics
        if (v != null && v.width > 0) v.iconRectInWindow(rect) else { val s = Cfg.dp(Cfg.iconSize); rect.set(dm.widthPixels / 2f - s / 2, dm.heightPixels / 2f - s / 2, dm.widthPixels / 2f + s / 2, dm.heightPixels / 2f + s / 2) }
        val rad = v?.iconRadius() ?: Cfg.dp(14f)
        val bmp = IconProvider.peek(app)
        var opts: Bundle? = null
        var overlay = false
        if (Cfg.animOn) {
            if (Cfg.sysScale && v != null && v.width > 0) {
                val lr = v.iconRectLocal()
                opts = ActivityOptions.makeScaleUpAnimation(v, lr.left.toInt(), lr.top.toInt(), lr.width().toInt(), lr.height().toInt()).toBundle()
            } else { opts = ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle(); overlay = true }
        }
        try { startActivity(intent, opts) } catch (e: Exception) { Dlg.toast(this, "This app cannot be opened"); return }
        lastLaunch = Launch(app.key, RectF(rect))
        if (overlay) {
            clearTransition()
            val style = Cfg.animOpen
            transition = Transitions.run(layer, rect, bmp, rad, true, style, { p -> applyAnimBlur(style, p) }, { ui.postDelayed(endOverlay, 1500) })
        }
    }

    private fun applyAnimBlur(style: Int, p: Float) {
        if (style == 5 || style == 6) {
            Fx.windowBlur(this, (Cfg.animBlur * Fx.maxWindowBlurPx() * p).toInt())
            Fx.viewBlur(content, Cfg.animBlur * Cfg.dp(24f) * p)
        }
    }

    private fun fadeOutTransition() {
        val t = transition ?: return
        t.animate().alpha(0f).setDuration(200).withEndAction { if (transition === t) clearTransition() }.start()
    }

    private fun clearTransition() {
        ui.removeCallbacks(endOverlay)
        transition?.let { it.anim?.cancel(); it.animate().cancel(); layer.removeView(it) }
        transition = null
        Fx.viewBlur(content, 0f)
        Fx.windowBlur(this, (overlayBlur * Cfg.winBlur * Fx.maxWindowBlurPx()).toInt())
    }

    private fun allIcons(): List<IconView> {
        val out = ArrayList<IconView>()
        for (i in 0 until pager.childCount) {
            val g = pager.getChildAt(i) as? GridPage ?: continue
            for (j in 0 until g.childCount) (g.getChildAt(j) as? IconView)?.let { out.add(it) }
        }
        for (j in 0 until dock.childCount) (dock.getChildAt(j) as? IconView)?.let { out.add(it) }
        return out
    }

    private fun playReturn() {
        val l = lastLaunch ?: return
        lastLaunch = null
        if (!Cfg.animOn) return
        val app = AppRepo.byKey[l.key]
        val bmp = app?.let { IconProvider.peek(it) }
        var rect = RectF(l.rect)
        var rad = Cfg.dp(Cfg.iconSize) * Cfg.iconRadius
        val w = resources.displayMetrics.widthPixels
        val target = allIcons().firstOrNull {
            val i = it.item
            (i is AppItem && i.key == l.key) || (i is FolderItem && i.keys.contains(l.key))
        }
        if (target != null && target.width > 0) {
            val r = RectF(); target.iconRectInWindow(r)
            if (r.centerX() in 0f..w.toFloat()) { rect = r; rad = target.iconRadius() }
        }
        clearTransition()
        val style = Cfg.animClose
        transition = Transitions.run(layer, rect, bmp, rad, false, style, { p -> applyAnimBlur(style, p) }, { clearTransition() })
    }

    // ---------- menus ----------

    private fun showMenu(anchor: RectF, entries: List<MenuEntry>) {
        dismissMenu()
        menu = MenuLayer(this, anchor, entries) { menu = null }.also { layer.addView(it, FrameLayout.LayoutParams(-1, -1)) }
    }

    private fun dismissMenu() { menu?.dismiss(); menu = null }

    private fun appInfoIntent(app: AppInfo) = startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.pkg)))
    private fun uninstall(app: AppInfo) = try { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.pkg))) } catch (e: Exception) { Dlg.toast(this, "Cannot uninstall") }

    private fun onItemLong(item: Item, v: IconView) {
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val r = RectF(); v.iconRectInWindow(r)
        val e = ArrayList<MenuEntry>()
        when (item) {
            is AppItem -> {
                val app = AppRepo.byKey[item.key] ?: return
                e.add(MenuEntry("Edit Icon and Name") { IconEditor.show(this, app) })
                if (!Cfg.lock) {
                    val inDock = LayoutStore.dock.any { it.id == item.id }
                    if (inDock) e.add(MenuEntry("Move to Home Screen") { LayoutStore.removeItem(item); LayoutStore.home.add(item); LayoutStore.save(); render() })
                    else if (LayoutStore.dock.size < Cfg.dockSlots) e.add(MenuEntry("Move to Dock") { LayoutStore.removeItem(item); LayoutStore.dock.add(item); LayoutStore.save(); render() })
                    e.add(MenuEntry("Remove from Home Screen") { LayoutStore.removeKeyEverywhere(item.key); LayoutStore.hidden.add(item.key); LayoutStore.save(); render() })
                }
                e.add(MenuEntry("App Info") { appInfoIntent(app) })
                e.add(MenuEntry("Uninstall", true) { uninstall(app) })
            }
            is FolderItem -> {
                e.add(MenuEntry("Open Folder") { openFolder(item, v) })
                if (!Cfg.lock) e.add(MenuEntry("Dissolve Folder", true) {
                    val idx = LayoutStore.home.indexOfFirst { it.id == item.id }
                    val list = if (idx >= 0) LayoutStore.home else LayoutStore.dock
                    val at = if (idx >= 0) idx else LayoutStore.dock.indexOfFirst { it.id == item.id }
                    if (at >= 0) { list.removeAt(at); item.keys.forEachIndexed { n, k -> list.add(at + n, AppItem(k)) }; LayoutStore.normalize(); LayoutStore.save(); render() }
                })
            }
        }
        showMenu(r, e)
    }

    private fun showHomeMenu(x: Float, y: Float) {
        val r = RectF(x, y, x, y)
        showMenu(r, listOf(
            MenuEntry("Launcherİ Settings") { openSettings() },
            MenuEntry("Choose Wallpaper") { ActionActivity.start(this, ActionActivity.WALL) },
            MenuEntry("All Apps") { openDrawer(false) }
        ))
    }

    private fun openSettings() {
        lastLaunch = null
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    // ---------- drawer ----------

    private fun openDrawer(focus: Boolean) {
        if (drawer != null) return
        dismissMenu()
        val d = DrawerView(this, insT, insB,
            { app, v -> val had = drawer; launch(app, v); had?.let { it.visibility = View.INVISIBLE; ui.postDelayed({ closeDrawerNow() }, 400) } },
            { app, v -> drawerMenu(app, v) },
            { q -> webSearch(q) },
            { p -> overlayBlur = p; Fx.windowBlur(this, (p * Cfg.winBlur * Fx.maxWindowBlurPx()).toInt()) },
            { drawer = null; overlayBlur = if (folderView != null) 1f else 0f })
        drawer = d
        layer.addView(d, FrameLayout.LayoutParams(-1, -1))
        d.open(focus)
    }

    private fun closeDrawerNow() {
        drawer?.let { layer.removeView(it) }
        drawer = null; overlayBlur = if (folderView != null) 1f else 0f
        Fx.windowBlur(this, (overlayBlur * Cfg.winBlur * Fx.maxWindowBlurPx()).toInt())
    }

    private fun drawerMenu(app: AppInfo, v: IconView) {
        val r = RectF(); v.iconRectInWindow(r)
        val e = ArrayList<MenuEntry>()
        val onHome = LayoutStore.home.any { it.id == app.key } || LayoutStore.dock.any { it.id == app.key } ||
            (LayoutStore.home + LayoutStore.dock).any { it is FolderItem && it.keys.contains(app.key) }
        if (!onHome) e.add(MenuEntry("Add to Home Screen") { LayoutStore.hidden.remove(app.key); LayoutStore.home.add(AppItem(app.key)); LayoutStore.save(); render(); Dlg.toast(this, "Added") })
        e.add(MenuEntry("Edit Icon and Name") { IconEditor.show(this, app) })
        e.add(MenuEntry("App Info") { appInfoIntent(app) })
        e.add(MenuEntry("Uninstall", true) { uninstall(app) })
        showMenu(r, e)
    }

    private fun webSearch(q: String) {
        try {
            startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))) } catch (e2: Exception) { Dlg.toast(this, "No browser available") }
        }
    }

    // ---------- folders ----------

    private fun openFolder(f: FolderItem, v: IconView) {
        if (folderView != null) return
        dismissMenu()
        val r = RectF(); v.iconRectInWindow(r)
        folderOpen = f
        val fv = FolderView(this, f, r,
            { app, iv -> if (Cfg.folderClose) closeFolder(false); launch(app, iv) },
            { app, iv -> folderMenu(f, app, iv) },
            { name -> f.name = name; LayoutStore.save(); folderView = null; folderOpen = null; overlayBlur = if (drawer != null) 1f else 0f; animateBlur(); render() })
        folderView = fv
        layer.addView(fv, FrameLayout.LayoutParams(-1, -1))
        overlayBlur = 1f; animateBlur()
    }

    private fun closeFolder(animate: Boolean) {
        val fv = folderView ?: return
        if (animate) fv.close() else {
            layer.removeView(fv); folderView = null
            val f = folderOpen; folderOpen = null
            if (f != null) { LayoutStore.save() }
            overlayBlur = if (drawer != null) 1f else 0f; animateBlur(); render()
        }
    }

    private fun animateBlur() {
        blurAnim?.cancel()
        val target = overlayBlur
        val a = ValueAnimator.ofFloat(0f, 1f)
        val start = lastBlur
        a.duration = 220
        a.addUpdateListener { val c = start + (target - start) * (it.animatedValue as Float); lastBlur = c; Fx.windowBlur(this, (c * Cfg.winBlur * Fx.maxWindowBlurPx()).toInt()) }
        blurAnim = a; a.start()
    }
    private var lastBlur = 0f

    private fun folderMenu(f: FolderItem, app: AppInfo, v: IconView) {
        val r = RectF(); v.iconRectInWindow(r)
        val e = ArrayList<MenuEntry>()
        e.add(MenuEntry("Edit Icon and Name") { IconEditor.show(this, app) })
        if (!Cfg.lock) e.add(MenuEntry("Remove from Folder") {
            LayoutStore.removeKeyEverywhere(app.key); LayoutStore.home.add(AppItem(app.key)); LayoutStore.save()
            closeFolder(false)
        })
        e.add(MenuEntry("App Info") { appInfoIntent(app) })
        e.add(MenuEntry("Uninstall", true) { uninstall(app) })
        showMenu(r, e)
    }

    // ---------- drag and drop (rearrange, folders, dock) ----------

    private fun startDrag(item: Item, v: IconView) {
        if (Cfg.lock) return
        dismissMenu()
        dragItem = item
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        v.startDragAndDrop(ClipData.newPlainText("item", item.id), View.DragShadowBuilder(v), null, 0)
        v.alpha = 0.3f
    }

    private fun onDrag(e: DragEvent): Boolean {
        when (e.action) {
            DragEvent.ACTION_DRAG_STARTED -> return dragItem != null
            DragEvent.ACTION_DRAG_LOCATION -> {
                val w = root.width
                val now = System.currentTimeMillis()
                if (now - lastEdge > 700) {
                    if (e.x < dp(34) && pager.page > 0) { lastEdge = now; pager.goTo(pager.page - 1) }
                    else if (e.x > w - dp(34) && pager.page < pager.childCount - 1) { lastEdge = now; pager.goTo(pager.page + 1) }
                }
                return true
            }
            DragEvent.ACTION_DROP -> { handleDrop(e.x, e.y); return true }
            DragEvent.ACTION_DRAG_ENDED -> { dragItem = null; render(); return true }
        }
        return true
    }

    private fun handleDrop(x: Float, y: Float) {
        val item = dragItem ?: return
        val home = LayoutStore.home
        if (Cfg.dockOn && y >= dock.top - dp(10)) {
            val slots = Cfg.dockSlots
            val sw = dock.width / slots.toFloat()
            val idx = ((x - dock.left) / sw).toInt().coerceIn(0, slots - 1)
            val wasInDock = LayoutStore.dock.any { it.id == item.id }
            LayoutStore.removeItem(item)
            if (!wasInDock && LayoutStore.dock.size >= slots) home.add(LayoutStore.dock.removeAt(LayoutStore.dock.size - 1))
            LayoutStore.dock.add(idx.coerceAtMost(LayoutStore.dock.size), item)
            LayoutStore.save(); return
        }
        val page = pager.getChildAt(pager.page) as? GridPage ?: return
        val pl = IntArray(2); page.getLocationOnScreen(pl)
        val rl = IntArray(2); root.getLocationOnScreen(rl)
        val lx = x - (pl[0] - rl[0]); val ly = y - (pl[1] - rl[1])
        val cap = Cfg.cols * Cfg.rows
        val base = pager.page * cap
        val cell = page.cellIndexAt(lx, ly)
        val anchor = home.getOrNull(base + cell)
        if (anchor != null && anchor.id != item.id && page.centerHit(lx, ly)) {
            if (anchor is FolderItem && item is AppItem) {
                LayoutStore.removeItem(item); anchor.keys.add(item.key); LayoutStore.save(); return
            }
            if (anchor is AppItem && item is AppItem) {
                LayoutStore.removeItem(item)
                val ti = home.indexOfFirst { it.id == anchor.id }
                if (ti >= 0) {
                    home[ti] = FolderItem(LayoutStore.newFolderId(), "Folder", mutableListOf(anchor.key, item.key))
                    LayoutStore.save(); return
                }
            }
        }
        LayoutStore.removeItem(item)
        home.add((base + cell).coerceAtMost(home.size), item)
        LayoutStore.save()
    }

    // ---------- lifecycle ----------

    override fun onResume() {
        super.onResume()
        Cfg.reload(this)
        applyBars(); applyRefresh()
        if (Cfg.dynamic && !Cfg.reduce) Light.start(this)
        val now = System.currentTimeMillis()
        if (now - lastBackdrop > 30000) { lastBackdrop = now; Backdrop.reload(this) { invalidateTree(root) } }
        if (returnPending) { returnPending = false; ui.post { playReturn() } }
    }

    override fun onPause() { super.onPause(); Light.stop() }

    override fun onStop() {
        super.onStop()
        clearTransition()
        returnPending = lastLaunch != null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val hadOverlay = menu != null || folderView != null || drawer != null
        dismissMenu()
        if (folderView != null) closeFolder(true)
        drawer?.close()
        if (!hadOverlay && pager.page != 0) pager.goTo(0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            menu != null -> dismissMenu()
            folderView != null -> closeFolder(true)
            drawer != null -> { if (drawer?.clearQuery() != true) drawer?.close() }
            pager.page != 0 -> pager.goTo(0)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        Prefs.sp.unregisterOnSharedPreferenceChangeListener(prefL)
        try { unregisterReceiver(pkgReceiver) } catch (e: Exception) {}
        ui.removeCallbacksAndMessages(null)
        Light.stop()
    }
}
