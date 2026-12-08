package org.smartiscan.launcher.model

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import org.smartiscan.launcher.layout.GridMode

/**
 * First-boot layout (A11 C0941o: res arrays dock_apps_<N> and app_display_order_<N>). A11 names fixed
 * packages; here each A11 entry is a role resolved through the standard intents, so the layout follows
 * whatever app holds the role (LineageOS apps now, org.smartiscan.* apps later). Entries without an
 * Android role (app store, notes, weather, recorder, the sidebar, ...) are skipped.
 */
object DefaultLayout {
    enum class Role(val intent: () -> Intent?) {
        PHONE({ Intent(Intent.ACTION_DIAL) }),
        // the default browser role: whoever opens web links
        BROWSER({ Intent(Intent.ACTION_VIEW, android.net.Uri.parse("http://")).addCategory(Intent.CATEGORY_BROWSABLE) }),
        MMS({ main(Intent.CATEGORY_APP_MESSAGING) }),
        GALLERY({ main(Intent.CATEGORY_APP_GALLERY) }),
        MUSIC({ main(Intent.CATEGORY_APP_MUSIC) }),
        CAMERA({ Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA) }),
        CALENDAR({ main(Intent.CATEGORY_APP_CALENDAR) }),
        SETTINGS({ Intent(Settings.ACTION_SETTINGS) }),
        CALCULATOR({ main(Intent.CATEGORY_APP_CALCULATOR) }),
        EMAIL({ main(Intent.CATEGORY_APP_EMAIL) }),
        CLOCK({ Intent(AlarmClock.ACTION_SHOW_ALARMS) }),
        CONTACTS({ main(Intent.CATEGORY_APP_CONTACTS) }),
        FILES({ main(Intent.CATEGORY_APP_FILES) }),
        WEATHER({ main(Intent.CATEGORY_APP_WEATHER) }),
    }

    private fun main(category: String) = Intent(Intent.ACTION_MAIN).addCategory(category)

    /** A11 dock_apps_<N>: phone, browser, messages (+ the sidebar in the 16/20 grids, not available). */
    val DOCK = listOf(Role.PHONE, Role.BROWSER, Role.MMS)

    /** A11 PAGE_1_<N>, the entries that have an Android role, in A11 order. */
    fun pageOrder(grid: GridMode): List<Role> = when (grid) {
        GridMode.G9, GridMode.G12 -> listOf(
            Role.CAMERA, Role.GALLERY, Role.CALENDAR, Role.CLOCK, Role.MUSIC, Role.SETTINGS, Role.EMAIL,
            Role.CALCULATOR, Role.WEATHER, Role.FILES, Role.CONTACTS,
        )
        GridMode.G16, GridMode.G20 -> listOf(
            Role.GALLERY, Role.MUSIC, Role.CAMERA, Role.CALENDAR, Role.SETTINGS, Role.CALCULATOR, Role.EMAIL,
            Role.CLOCK, Role.WEATHER, Role.FILES, Role.CONTACTS,
        )
    }

    /** Package holding [role], or null. */
    fun resolve(context: Context, role: Role): String? {
        val intent = role.intent() ?: return null
        val ri = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) ?: return null
        val pkg = ri.activityInfo?.packageName ?: return null
        // the resolver itself means "no default"
        return if (pkg == "android") null else pkg
    }

}
