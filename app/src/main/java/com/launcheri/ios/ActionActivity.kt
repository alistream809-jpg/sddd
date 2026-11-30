package com.launcheri.ios

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Headless activity that runs Storage Access Framework pickers (gallery image, wallpaper, backup export/import). */
class ActionActivity : Activity() {
    companion object {
        const val ICON = 1; const val WALL = 2; const val EXPORT = 3; const val IMPORT = 4
        fun start(ctx: Context, mode: Int, key: String = "") {
            val i = Intent(ctx, ActionActivity::class.java).putExtra("mode", mode).putExtra("key", key)
            if (ctx !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        }
    }

    private var mode = 0
    private var key = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this); Cfg.reload(this)
        mode = intent.getIntExtra("mode", 0); key = intent.getStringExtra("key") ?: ""
        if (savedInstanceState != null) return
        try {
            when (mode) {
                ICON, WALL -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 10)
                EXPORT -> startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "launcheri-backup.json"), 11)
                IMPORT -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 12)
                else -> finish()
            }
        } catch (e: Exception) { Dlg.toast(this, "No file picker available"); finish() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) { finish(); return }
        val app = applicationContext
        Thread {
            var msg: String
            try {
                msg = when (mode) {
                    ICON -> saveIcon(app, uri)
                    WALL -> saveWall(app, uri)
                    EXPORT -> export(app, uri)
                    else -> import(app, uri)
                }
            } catch (e: Throwable) { msg = "Failed: " + (e.message ?: "error") }
            runOnUiThread { Dlg.toast(this, msg); finish() }
        }.start()
    }

    private fun decode(ctx: Context, uri: Uri, max: Int): Bitmap? {
        val o = BitmapFactory.Options(); o.inJustDecodeBounds = true
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (o.outWidth / (s * 2) >= max && o.outHeight / (s * 2) >= max) s *= 2
        val o2 = BitmapFactory.Options(); o2.inSampleSize = s
        return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
    }

    private fun saveIcon(ctx: Context, uri: Uri): String {
        val b = decode(ctx, uri, 256) ?: return "Image could not be read"
        val sq = cropTo(b, 256, 256)
        FileOutputStream(Overrides.customFile(ctx, key)).use { sq.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Overrides.markCustom(key)
        return "Icon applied"
    }

    private fun saveWall(ctx: Context, uri: Uri): String {
        val dm = ctx.resources.displayMetrics
        val b = decode(ctx, uri, maxOf(dm.widthPixels, dm.heightPixels)) ?: return "Image could not be read"
        val out = cropTo(b, dm.widthPixels, dm.heightPixels)
        FileOutputStream(File(ctx.filesDir, "wall.jpg")).use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        Prefs.set(K.WALL_SRC, 1)
        Prefs.bump(K.WALL_REV)
        return "Wallpaper applied"
    }

    private fun export(ctx: Context, uri: Uri): String {
        val root = JSONObject(); val p = JSONObject()
        for ((k, v) in Prefs.sp.all) {
            val o = JSONObject()
            when (v) {
                is Boolean -> { o.put("t", "b"); o.put("v", v) }
                is Int -> { o.put("t", "i"); o.put("v", v) }
                is Long -> { o.put("t", "l"); o.put("v", v) }
                is String -> { o.put("t", "s"); o.put("v", v) }
                else -> continue
            }
            p.put(k, o)
        }
        root.put("version", 1); root.put("prefs", p)
        val icons = JSONObject()
        Overrides.dir(ctx).listFiles()?.forEach { icons.put(it.name, Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)) }
        root.put("icons", icons)
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(root.toString().toByteArray()) } ?: return "Could not write file"
        return "Backup saved"
    }

    private fun import(ctx: Context, uri: Uri): String {
        val txt = ctx.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } ?: return "Could not read file"
        val root = JSONObject(txt)
        val p = root.getJSONObject("prefs")
        val e = Prefs.sp.edit().clear()
        for (k in p.keys()) {
            val o = p.getJSONObject(k)
            when (o.getString("t")) {
                "b" -> e.putBoolean(k, o.getBoolean("v"))
                "i" -> e.putInt(k, o.getInt("v"))
                "l" -> e.putLong(k, o.getLong("v"))
                "s" -> e.putString(k, o.getString("v"))
            }
        }
        e.commit()
        Overrides.dir(ctx).listFiles()?.forEach { it.delete() }
        val icons = root.optJSONObject("icons")
        if (icons != null) for (n in icons.keys()) File(Overrides.dir(ctx), File(n).name).writeBytes(Base64.decode(icons.getString(n), Base64.NO_WRAP))
        Prefs.bump(K.RESTORED)
        return "Backup restored"
    }
}
