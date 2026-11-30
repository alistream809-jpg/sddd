package com.launcheri.ios

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color

object K {
    const val COLS = "cols"; const val ROWS = "rows"; const val LABELS = "labels"; const val DOTS = "dots"
    const val PAGE_FX = "page_fx"; const val SWIPE_SEARCH = "swipe_search"; const val LOCK = "lock_layout"
    const val WALL_SRC = "wall_src"; const val WALL_DIM = "wall_dim"
    const val ICON_SIZE = "icon_size"; const val ICON_RADIUS = "icon_radius"; const val ICON_SHADOW = "icon_shadow"
    const val ICON_SPACING = "icon_spacing"; const val ICON_OPACITY = "icon_opacity"; const val ICON_BLUR = "icon_blur"
    const val ICON_GLASS = "icon_glass"; const val LABEL_SIZE = "label_size"; const val USE_PACK = "use_pack"
    const val GLASS_INT = "glass_int"; const val GLASS_TRANSP = "glass_transp"; const val GLASS_REFL = "glass_refl"
    const val GLASS_DYN = "glass_dyn"; const val GLASS_BACKDROP = "glass_backdrop"; const val GLASS_BLUR = "glass_blur"
    const val WIN_BLUR = "win_blur"; const val DIM = "dim"
    const val ANIM_ON = "anim_on"; const val ANIM_OPEN = "anim_open"; const val ANIM_CLOSE = "anim_close"
    const val ANIM_SPEED = "anim_speed"; const val ANIM_DUR = "anim_dur"; const val ANIM_SMOOTH = "anim_smooth"
    const val ANIM_BLUR = "anim_blur"; const val SYS_SCALE = "sys_scale"
    const val DOCK_ON = "dock_on"; const val DOCK_SLOTS = "dock_slots"; const val DOCK_GLASS = "dock_glass"
    const val DOCK_SIZE = "dock_size"; const val DOCK_MARGIN = "dock_margin"; const val DOCK_RADIUS = "dock_radius"
    const val FOLDER_COLS = "folder_cols"; const val FOLDER_OPACITY = "folder_opacity"
    const val FOLDER_CLOSE = "folder_close"; const val FOLDER_RADIUS = "folder_radius"
    const val THEME = "theme"; const val ACCENT = "accent"; const val LABEL_COLOR = "label_color"
    const val HIGH_REFRESH = "high_refresh"; const val REDUCE_FX = "reduce_fx"
    // internal change signals
    const val OV_REV = "ov_rev"; const val WALL_REV = "wall_rev"; const val APPS_REV = "apps_rev"; const val RESTORED = "restored"
}

object Prefs {
    lateinit var sp: SharedPreferences

    val defaults: Map<String, Any> = mapOf(
        K.COLS to 4, K.ROWS to 6, K.LABELS to true, K.DOTS to true, K.PAGE_FX to 1, K.SWIPE_SEARCH to true,
        K.LOCK to false, K.WALL_SRC to 0, K.WALL_DIM to 10,
        K.ICON_SIZE to 60, K.ICON_RADIUS to 23, K.ICON_SHADOW to 35, K.ICON_SPACING to 55, K.ICON_OPACITY to 100,
        K.ICON_BLUR to 0, K.ICON_GLASS to true, K.LABEL_SIZE to 11, K.USE_PACK to true,
        K.GLASS_INT to 65, K.GLASS_TRANSP to 55, K.GLASS_REFL to 65, K.GLASS_DYN to true, K.GLASS_BACKDROP to true,
        K.GLASS_BLUR to 28, K.WIN_BLUR to 60, K.DIM to 22,
        K.ANIM_ON to true, K.ANIM_OPEN to 0, K.ANIM_CLOSE to 0, K.ANIM_SPEED to 100, K.ANIM_DUR to 420,
        K.ANIM_SMOOTH to 70, K.ANIM_BLUR to 50, K.SYS_SCALE to false,
        K.DOCK_ON to true, K.DOCK_SLOTS to 4, K.DOCK_GLASS to true, K.DOCK_SIZE to 100, K.DOCK_MARGIN to 12,
        K.DOCK_RADIUS to 30,
        K.FOLDER_COLS to 3, K.FOLDER_OPACITY to 55, K.FOLDER_CLOSE to true, K.FOLDER_RADIUS to 30,
        K.THEME to 0, K.ACCENT to 0, K.LABEL_COLOR to 0, K.HIGH_REFRESH to true, K.REDUCE_FX to false
    )

    fun init(c: Context) {
        if (!::sp.isInitialized) sp = c.applicationContext.getSharedPreferences("launcheri", Context.MODE_PRIVATE)
    }

    fun int(k: String): Int = sp.getInt(k, defaults[k] as Int)
    fun bool(k: String): Boolean = sp.getBoolean(k, defaults[k] as Boolean)

    fun set(k: String, v: Any) {
        val e = sp.edit()
        when (v) {
            is Int -> e.putInt(k, v)
            is Boolean -> e.putBoolean(k, v)
            is String -> e.putString(k, v)
            is Long -> e.putLong(k, v)
        }
        e.apply()
    }

    fun bump(k: String) = sp.edit().putLong(k, System.currentTimeMillis()).apply()

    fun resetSettings() {
        val e = sp.edit()
        for (k in defaults.keys) e.remove(k)
        e.apply()
    }
}

object Cfg {
    val density: Float = Resources.getSystem().displayMetrics.density
    fun dp(v: Float): Float = v * density
    fun dp(v: Int): Float = v * density

    val ACCENTS = intArrayOf(0xFF0A84FF.toInt(), 0xFF5E5CE6.toInt(), 0xFFFF375F.toInt(), 0xFFFF9F0A.toInt(), 0xFF30D158.toInt(), 0xFF40C8E0.toInt())
    val ACCENT_NAMES = arrayOf("Blue", "Indigo", "Pink", "Orange", "Green", "Teal")
    val OPEN_NAMES = arrayOf("iOS Zoom In", "Icon Expansion", "Smooth Scale", "Fade In", "Slide Up", "Blur Reveal", "Liquid Glass Reveal")
    val CLOSE_NAMES = arrayOf("iOS Zoom Out", "Icon Return", "Smooth Collapse", "Fade Out", "Slide Down", "Blur Exit", "Liquid Glass Exit")

    var cols = 4; var rows = 6; var showLabels = true; var dots = true; var pageFx = 1; var swipeSearch = true
    var lock = false; var wallCustom = false; var wallDim = 0.1f
    var iconSize = 60f; var iconRadius = 0.23f; var iconShadow = 0.35f; var iconSpacing = 0.55f; var iconOpacity = 1f
    var iconBlur = 0; var iconGlass = true; var labelSp = 11f; var usePack = true
    var glassInt = 0.65f; var glassTransp = 0.55f; var glassRefl = 0.65f; var dynamic = true; var glassBackdrop = true; var glassBlurR = 6
    var winBlur = 0.6f; var dim = 0.22f
    var animOn = true; var animOpen = 0; var animClose = 0; var animSpeed = 1f; var animDur = 420; var animSmooth = 0.7f
    var animBlur = 0.5f; var sysScale = false
    var dockOn = true; var dockSlots = 4; var dockGlass = true; var dockSize = 1f; var dockMargin = 12f; var dockRadius = 30f
    var folderCols = 3; var folderOpacity = 0.55f; var folderClose = true; var folderRadius = 30f
    var dark = true; var accent = ACCENTS[0]; var labelColorMode = 0
    var highRefresh = true; var reduce = false

    // derived colors
    var bg = 0; var card = 0; var text = 0; var sub = 0; var line = 0

    val iconKeys = setOf(K.ICON_BLUR, K.USE_PACK, K.OV_REV, K.APPS_REV, K.RESTORED, K.ICON_SIZE)

    fun reload(ctx: Context) {
        val p = Prefs
        cols = p.int(K.COLS); rows = p.int(K.ROWS); showLabels = p.bool(K.LABELS); dots = p.bool(K.DOTS)
        pageFx = p.int(K.PAGE_FX); swipeSearch = p.bool(K.SWIPE_SEARCH); lock = p.bool(K.LOCK)
        wallCustom = p.int(K.WALL_SRC) == 1; wallDim = p.int(K.WALL_DIM) / 100f
        iconSize = p.int(K.ICON_SIZE).toFloat(); iconRadius = p.int(K.ICON_RADIUS) / 100f
        iconShadow = p.int(K.ICON_SHADOW) / 100f; iconSpacing = p.int(K.ICON_SPACING) / 100f
        iconOpacity = p.int(K.ICON_OPACITY) / 100f; iconBlur = p.int(K.ICON_BLUR); iconGlass = p.bool(K.ICON_GLASS)
        labelSp = p.int(K.LABEL_SIZE).toFloat(); usePack = p.bool(K.USE_PACK)
        glassInt = p.int(K.GLASS_INT) / 100f; glassTransp = p.int(K.GLASS_TRANSP) / 100f
        glassRefl = p.int(K.GLASS_REFL) / 100f; dynamic = p.bool(K.GLASS_DYN); glassBackdrop = p.bool(K.GLASS_BACKDROP)
        glassBlurR = (p.int(K.GLASS_BLUR) / 5).coerceAtLeast(0)
        winBlur = p.int(K.WIN_BLUR) / 100f; dim = p.int(K.DIM) / 100f
        animOn = p.bool(K.ANIM_ON); animOpen = p.int(K.ANIM_OPEN); animClose = p.int(K.ANIM_CLOSE)
        animSpeed = p.int(K.ANIM_SPEED) / 100f; animDur = p.int(K.ANIM_DUR); animSmooth = p.int(K.ANIM_SMOOTH) / 100f
        animBlur = p.int(K.ANIM_BLUR) / 100f; sysScale = p.bool(K.SYS_SCALE)
        dockOn = p.bool(K.DOCK_ON); dockSlots = p.int(K.DOCK_SLOTS); dockGlass = p.bool(K.DOCK_GLASS)
        dockSize = p.int(K.DOCK_SIZE) / 100f; dockMargin = p.int(K.DOCK_MARGIN).toFloat(); dockRadius = p.int(K.DOCK_RADIUS).toFloat()
        folderCols = p.int(K.FOLDER_COLS); folderOpacity = p.int(K.FOLDER_OPACITY) / 100f
        folderClose = p.bool(K.FOLDER_CLOSE); folderRadius = p.int(K.FOLDER_RADIUS).toFloat()
        highRefresh = p.bool(K.HIGH_REFRESH); reduce = p.bool(K.REDUCE_FX)
        accent = ACCENTS[p.int(K.ACCENT).coerceIn(0, ACCENTS.size - 1)]
        labelColorMode = p.int(K.LABEL_COLOR)
        val t = p.int(K.THEME)
        val night = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        dark = when (t) { 1 -> false; 2 -> true; else -> night }
        if (dark) {
            bg = 0xFF000000.toInt(); card = 0xFF1C1C1E.toInt(); text = Color.WHITE; sub = 0xFF8E8E93.toInt(); line = 0x33FFFFFF
        } else {
            bg = 0xFFF2F2F7.toInt(); card = Color.WHITE; text = Color.BLACK; sub = 0xFF6C6C70.toInt(); line = 0x22000000
        }
    }

    fun labelColor(): Int = when (labelColorMode) { 1 -> Color.WHITE; 2 -> Color.BLACK; else -> if (dark) Color.WHITE else 0xFF111111.toInt() }
}
