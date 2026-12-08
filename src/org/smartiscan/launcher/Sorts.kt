package org.smartiscan.launcher

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.smartiscan.launcher.model.Item
import java.text.Collator

/**
 * Edit mode sorts (A11 confirm_sort_by_*): usage count (UsageStats launch count, last 30 days, most first),
 * colour (hue of the icon's average colour), install time (oldest first), category (ApplicationInfo
 * category, then name). Folders go after the apps, by name. TODO(verify): the A11 orders.
 */
object Sorts {
    fun comparator(ctx: Context, kind: Launcher.SortKind): Comparator<Item> {
        val collator = Collator.getInstance()
        val byName = Comparator<Item> { a, b -> collator.compare(a.title, b.title) }
        val pm = ctx.packageManager
        fun pkg(i: Item) = (i as? Item.App)?.component?.packageName
        val key: (Item) -> Double = when (kind) {
            Launcher.SortKind.USAGE -> {
                val usm = ctx.getSystemService(UsageStatsManager::class.java)
                val end = System.currentTimeMillis()
                val counts = HashMap<String, Int>()
                try {
                    usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, end - 30L * 86400000L, end)?.forEach {
                        counts[it.packageName] = (counts[it.packageName] ?: 0) + it.appLaunchCount
                    }
                } catch (e: Exception) {
                }
                ({ i -> -(counts[pkg(i)] ?: 0).toDouble() })
            }
            Launcher.SortKind.INSTALL -> ({ i ->
                try { pm.getPackageInfo(pkg(i) ?: "", 0).firstInstallTime.toDouble() } catch (e: Exception) { Double.MAX_VALUE }
            })
            Launcher.SortKind.CATEGORY -> ({ i ->
                try { pm.getApplicationInfo(pkg(i) ?: "", 0).category.let { if (it < 0) 99.0 else it.toDouble() } } catch (e: Exception) { 100.0 }
            })
            Launcher.SortKind.COLOR -> {
                val cache = HashMap<String, Double>()
                ({ i -> pkg(i)?.let { p -> cache.getOrPut(p) { hue(pm, p) } } ?: 400.0 })
            }
        }
        return Comparator<Item> { a, b ->
            val fa = a is Item.Folder
            val fb = b is Item.Folder
            when {
                fa != fb -> if (fa) 1 else -1
                fa -> byName.compare(a, b)
                else -> key(a).compareTo(key(b)).takeIf { it != 0 } ?: byName.compare(a, b)
            }
        }
    }

    private fun hue(pm: PackageManager, pkg: String): Double = try {
        val d = pm.getApplicationIcon(pkg)
        val b = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, 16, 16)
        d.draw(Canvas(b))
        var r = 0L; var g = 0L; var bl = 0L; var n = 0L
        for (y in 0 until 16) for (x in 0 until 16) {
            val c = b.getPixel(x, y)
            if (Color.alpha(c) < 128) continue
            r += Color.red(c); g += Color.green(c); bl += Color.blue(c); n++
        }
        if (n == 0L) 400.0 else {
            val hsv = FloatArray(3)
            Color.RGBToHSV((r / n).toInt(), (g / n).toInt(), (bl / n).toInt(), hsv)
            // greys after the colours
            if (hsv[1] < 0.15f) 360.0 + hsv[2] else hsv[0].toDouble()
        }
    } catch (e: Exception) {
        400.0
    }
}
