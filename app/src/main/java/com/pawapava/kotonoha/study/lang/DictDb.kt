package com.pawapava.kotonoha.study.lang

import android.annotation.SuppressLint
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File

/**
 * A read only dictionary shipped in the APK assets. SQLite cannot open a file inside the APK, so the first
 * use copies it into the app's files once (and again after an update that ships a different file).
 */
class DictDb(private val assetName: String) {
    private var db: SQLiteDatabase? = null
    private var tried = false

    @Synchronized
    fun open(): SQLiteDatabase? {
        if (tried) return db
        tried = true
        val context = appContext ?: return null
        db = try {
            val file = ensureCopied(context)
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        } catch (e: Exception) {
            Log.e("DictDb", "Could not open $assetName", e)
            null
        }
        return db
    }

    private fun ensureCopied(context: Context): File {
        val dir = File(context.noBackupFilesDir, "dict").apply { mkdirs() }
        val file = File(dir, assetName)
        val stamp = File(dir, "$assetName.version")
        val version = appVersion(context)
        if (file.exists() && stamp.exists() && stamp.readText() == version) return file
        val tmp = File(dir, "$assetName.tmp")
        context.assets.open("dict/$assetName").use { input ->
            tmp.outputStream().use { output -> input.copyTo(output, 1 shl 16) }
        }
        file.delete()
        tmp.renameTo(file)
        stamp.writeText(version)
        return file
    }

    @SuppressLint("Recycle")
    inline fun <T> query(sql: String, args: Array<String>, read: (Cursor) -> T): T? {
        val db = open() ?: return null
        return synchronized(this) {
            db.rawQuery(sql, args).use { c -> read(c) }
        }
    }

    companion object {
        @Volatile
        var appContext: Context? = null

        private fun appVersion(context: Context): String {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            return "${info.longVersionCode}-${info.lastUpdateTime}"
        }
    }
}

fun Cursor.str(i: Int): String = if (isNull(i)) "" else getString(i)
fun Cursor.intOrNull(i: Int): Int? = if (isNull(i)) null else getInt(i)
