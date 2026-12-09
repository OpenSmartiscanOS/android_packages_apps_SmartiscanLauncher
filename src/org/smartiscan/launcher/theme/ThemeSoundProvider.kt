package org.smartiscan.launcher.theme

import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import org.smartiscan.sdk.theme.ThemeManager
import java.io.FileNotFoundException

/**
 * content://org.smartiscan.theme/sound/<key> (THEME-SPEC 6): the sounds of the current theme for RingtoneManager
 * (the default ringtone, notification and alarm the theme picker sets). Read-only and open to every app (whoever
 * plays a ringtone opens it); only sound.* keys of the current theme, served from the compiled theme.
 */
class ThemeSoundProvider : ContentProvider() {
    override fun onCreate() = true

    private fun key(uri: Uri): String {
        val segs = uri.pathSegments
        val k = if (segs.size == 2 && segs[0] == "sound") segs[1] else ""
        if (!KEY.matches(k)) throw FileNotFoundException("not a theme sound: $uri")
        return k
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        if (mode != "r") throw SecurityException("read only")
        val k = key(uri)
        return ThemeManager.from(context!!).openSound(k) ?: throw FileNotFoundException("the theme has no $k")
    }

    override fun getType(uri: Uri): String? = "audio/ogg"

    /** Title for the ringtone pickers: the key's middle part (ringtone, notification, alarm). */
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val k = key(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, MediaStore.MediaColumns.TITLE)
        val title = k.split('.').getOrNull(1) ?: k
        return MatrixCursor(cols).apply { addRow(cols.map { if (it == OpenableColumns.SIZE) null else title }) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0

    companion object {
        const val AUTHORITY = "org.smartiscan.theme"
        private val KEY = Regex("^sound(\\.[a-z0-9_]{1,32}){1,3}$")

        fun uri(key: String): Uri = Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("sound").appendPath(key).build()
    }
}
