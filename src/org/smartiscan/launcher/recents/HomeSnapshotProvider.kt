package org.smartiscan.launcher.recents

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/**
 * content://org.smartiscan.launcher.homesnapshot/home: the latest [HomeSnapshot] (PNG, read only) for the
 * Smartisan recents. Guarded by org.smartiscan.permission.HOME_SNAPSHOT (signature|privileged, declared
 * by SmartiscanPlatform): the desktop picture shows the user's apps, so only the system recents reads it.
 */
class HomeSnapshotProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read only")
        if (uri.pathSegments != listOf("home")) throw FileNotFoundException(uri.toString())
        val f = File(File(context!!.filesDir, "recents"), HomeSnapshot.FILE)
        if (!f.isFile) throw FileNotFoundException("no snapshot yet")
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri) = "image/png"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
}
