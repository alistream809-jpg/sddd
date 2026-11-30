package com.launcheri.ios

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

class AppInfo(val key: String, val pkg: String, val cls: String, val label: String)

fun norm(s: String): String {
    val t = Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    val sb = StringBuilder()
    for (ch in t) {
        if (Character.getType(ch) == Character.NON_SPACING_MARK.toInt()) continue
        sb.append(if (ch == '\u0131') 'i' else ch)
    }
    return sb.toString()
}

object AppRepo {
    @Volatile var apps: List<AppInfo> = emptyList()
    @Volatile var byKey: Map<String, AppInfo> = emptyMap()

    fun load(ctx: Context) {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val out = ArrayList<AppInfo>()
        for (ri in pm.queryIntentActivities(i, 0)) {
            val ai = ri.activityInfo ?: continue
            out.add(AppInfo(ai.packageName + "/" + ai.name, ai.packageName, ai.name, ri.loadLabel(pm).toString()))
        }
        out.sortWith(compareBy<AppInfo> { norm(Overrides.label(it)) })
        apps = out
        byKey = out.associateBy { it.key }
    }
}

object Overrides {
    private fun safe(key: String) = key.replace(Regex("[^A-Za-z0-9._-]"), "_")
    fun dir(ctx: Context): File = File(ctx.filesDir, "icons").also { it.mkdirs() }
    fun customFile(ctx: Context, key: String) = File(dir(ctx), safe(key) + ".png")

    fun label(app: AppInfo): String = Prefs.sp.getString("ol:" + app.key, null) ?: app.label
    fun hasLabel(key: String) = Prefs.sp.contains("ol:$key")
    fun setLabel(key: String, v: String) { Prefs.sp.edit().putString("ol:$key", v).apply(); Prefs.bump(K.OV_REV) }
    fun pack(key: String): String? = Prefs.sp.getString("op:$key", null)
    fun setPack(ctx: Context, key: String, file: String) {
        customFile(ctx, key).delete()
        Prefs.sp.edit().putString("op:$key", file).remove("oi:$key").apply(); Prefs.bump(K.OV_REV)
    }
    fun markCustom(key: String) { Prefs.sp.edit().putLong("oi:$key", System.currentTimeMillis()).remove("op:$key").apply(); Prefs.bump(K.OV_REV) }
    fun stamp(key: String): String = Prefs.sp.getLong("oi:$key", 0L).toString() + (pack(key) ?: "")
    fun reset(ctx: Context, key: String) {
        customFile(ctx, key).delete()
        Prefs.sp.edit().remove("ol:$key").remove("op:$key").remove("oi:$key").apply(); Prefs.bump(K.OV_REV)
    }
    fun resetAll(ctx: Context) {
        dir(ctx).listFiles()?.forEach { it.delete() }
        val e = Prefs.sp.edit()
        for (k in Prefs.sp.all.keys) if (k.startsWith("ol:") || k.startsWith("op:") || k.startsWith("oi:")) e.remove(k)
        e.apply(); Prefs.bump(K.OV_REV)
    }
}

sealed class Item { abstract val id: String }
class AppItem(val key: String) : Item() { override val id: String get() = key }
class FolderItem(override val id: String, var name: String, val keys: MutableList<String>) : Item()

object LayoutStore {
    val home = ArrayList<Item>()
    val dock = ArrayList<Item>()
    val hidden = HashSet<String>()

    private fun itemJson(i: Item): JSONObject = when (i) {
        is AppItem -> JSONObject().put("a", i.key)
        is FolderItem -> JSONObject().put("f", i.id).put("n", i.name).put("k", JSONArray(i.keys))
    }

    private fun parseItem(o: JSONObject): Item? {
        if (o.has("a")) return AppItem(o.getString("a"))
        if (o.has("f")) {
            val ks = o.getJSONArray("k"); val l = ArrayList<String>()
            for (n in 0 until ks.length()) l.add(ks.getString(n))
            return FolderItem(o.getString("f"), o.optString("n", "Folder"), l)
        }
        return null
    }

    fun save() {
        val o = JSONObject()
        o.put("home", JSONArray().also { a -> home.forEach { a.put(itemJson(it)) } })
        o.put("dock", JSONArray().also { a -> dock.forEach { a.put(itemJson(it)) } })
        o.put("hidden", JSONArray(hidden.toList()))
        Prefs.sp.edit().putString("layout", o.toString()).apply()
    }

    fun load(): Boolean {
        val s = Prefs.sp.getString("layout", null) ?: return false
        return try {
            val o = JSONObject(s)
            home.clear(); dock.clear(); hidden.clear()
            val h = o.getJSONArray("home"); for (n in 0 until h.length()) parseItem(h.getJSONObject(n))?.let { home.add(it) }
            val d = o.getJSONArray("dock"); for (n in 0 until d.length()) parseItem(d.getJSONObject(n))?.let { dock.add(it) }
            val hd = o.optJSONArray("hidden"); if (hd != null) for (n in 0 until hd.length()) hidden.add(hd.getString(n))
            true
        } catch (e: Exception) { false }
    }

    private fun defaultDock(ctx: Context): List<String> {
        val pm = ctx.packageManager
        val out = ArrayList<String>()
        val intents = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
            Intent("android.media.action.STILL_IMAGE_CAMERA")
        )
        for (i in intents) {
            val ri = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY) ?: continue
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == "android") continue
            val app = AppRepo.apps.firstOrNull { it.pkg == pkg } ?: continue
            if (app.key !in out) out.add(app.key)
        }
        return out
    }

    /** Loads the saved layout (or builds a first-run layout from really installed apps) and syncs it with installed apps. */
    fun sync(ctx: Context) {
        val had = load()
        if (!had) {
            home.clear(); dock.clear(); hidden.clear()
            for (k in defaultDock(ctx).take(Cfg.dockSlots)) dock.add(AppItem(k))
        }
        val valid = AppRepo.byKey
        fun clean(list: MutableList<Item>) {
            val iter = list.listIterator()
            while (iter.hasNext()) {
                val x = iter.next()
                if (x is AppItem) { if (!valid.containsKey(x.key)) iter.remove() }
                else if (x is FolderItem) {
                    x.keys.removeAll { k -> !valid.containsKey(k) }
                    if (x.keys.isEmpty()) iter.remove() else if (x.keys.size == 1) iter.set(AppItem(x.keys[0]))
                }
            }
        }
        clean(home); clean(dock)
        hidden.retainAll(valid.keys)
        val used = HashSet<String>()
        for (i in home + dock) { if (i is AppItem) used.add(i.key) else if (i is FolderItem) used.addAll(i.keys) }
        for (a in AppRepo.apps) if (a.key !in used && a.key !in hidden) home.add(AppItem(a.key))
        normalize()
        save()
    }

    fun normalize() {
        while (dock.size > Cfg.dockSlots) home.add(dock.removeAt(dock.size - 1))
    }

    fun removeItem(item: Item) {
        home.removeAll { it.id == item.id }
        dock.removeAll { it.id == item.id }
    }

    fun removeKeyEverywhere(key: String) {
        removeItem(AppItem(key))
        for (list in listOf(home, dock)) {
            val iter = list.listIterator()
            while (iter.hasNext()) {
                val x = iter.next()
                if (x is FolderItem && x.keys.remove(key)) {
                    if (x.keys.isEmpty()) iter.remove() else if (x.keys.size == 1) iter.set(AppItem(x.keys[0]))
                }
            }
        }
    }

    fun newFolderId() = UUID.randomUUID().toString()
}
