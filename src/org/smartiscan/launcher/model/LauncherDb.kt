package org.smartiscan.launcher.model

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** The desktop on disk: items and pages. Accessed from the model thread only. */
class LauncherDb(context: Context) : SQLiteOpenHelper(context, NAME, null, VERSION) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE items (
                _id INTEGER PRIMARY KEY,
                type INTEGER NOT NULL,
                container INTEGER NOT NULL,
                page INTEGER NOT NULL,
                cell INTEGER NOT NULL,
                title TEXT,
                component TEXT,
                package TEXT,
                shortcut_id TEXT,
                user_serial INTEGER NOT NULL DEFAULT 0
            )""",
        )
        db.execSQL("CREATE TABLE pages (idx INTEGER PRIMARY KEY, title TEXT, hidden INTEGER NOT NULL, locked INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS items")
        db.execSQL("DROP TABLE IF EXISTS pages")
        db.execSQL("DROP TABLE IF EXISTS meta")
        onCreate(db)
    }

    fun meta(key: String): String? =
        readableDatabase.rawQuery("SELECT value FROM meta WHERE key=?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    fun setMeta(key: String, value: String) {
        writableDatabase.insertWithOnConflict("meta", null, ContentValues().apply {
            put("key", key)
            put("value", value)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    companion object {
        const val NAME = "launcher.db"
        const val VERSION = 1

        const val TYPE_APP = 0
        const val TYPE_FOLDER = 1
        const val TYPE_SHORTCUT = 2
    }
}
