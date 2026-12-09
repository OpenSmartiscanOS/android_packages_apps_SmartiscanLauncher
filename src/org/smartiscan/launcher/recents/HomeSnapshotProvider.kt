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
    companion object {
        const val METHOD_ICON_RECT = "icon_rect"
        const val PERMISSION = "org.smartiscan.permission.HOME_SNAPSHOT"
        const val ICON_RECT_TIMEOUT_MS = 100L
        /** Set by the launcher activity: the icon square of a package on screen, main thread. */
        @Volatile var iconFinder: ((String) -> android.graphics.RectF?)? = null
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("read only")
        if (uri.pathSegments != listOf("home")) throw FileNotFoundException(uri.toString())
        val f = File(File(context!!.filesDir, "recents"), HomeSnapshot.FILE)
        if (!f.isFile) throw FileNotFoundException("no snapshot yet")
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /**
     * call("icon_rect", <package>): the square of the app's icon on the shown page or in the dock, screen px
     * ("rect" RectF), or an empty bundle. Launcher3 asks when a swipe up starts in that app, so the window can fly
     * into the icon at once (the gesture contract answer comes only once the desktop is in front). Same
     * permission as the picture.
     */
    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? {
        if (method != METHOD_ICON_RECT || arg == null) return null
        context!!.enforceCallingOrSelfPermission(PERMISSION, "icon position")
        val out = android.os.Bundle()
        val find = iconFinder ?: return out
        val latch = java.util.concurrent.CountDownLatch(1)
        var rect: android.graphics.RectF? = null
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            rect = try { find(arg) } catch (e: Exception) { null }
            latch.countDown()
        }
        latch.await(ICON_RECT_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
        rect?.let { out.putParcelable("rect", it) }
        return out
    }

    override fun getType(uri: Uri) = "image/png"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
}
