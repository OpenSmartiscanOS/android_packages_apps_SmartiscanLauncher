package org.smartiscan.launcher

import android.app.Activity
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.util.Log

/**
 * A11 PinShortcutActivity / PinShortcutUtil: a pinned shortcut request (ShortcutManager.requestPinShortcut).
 * A11 takes shortcuts only from a few apps (PinShortcutUtil whitelist: WeChat, Alipay, contacts, browser,
 * settings; contacts without asking); the others are refused without a word. That is
 * Settings.Secure smartiscan_launcher_pin_whitelist = 1; the default 0 (user 2026-12-08) lets every app ask. The user confirms in the A11
 * dialog (提示 / pin_shortcut_message); the shortcut goes to the end of the open pages. App widgets are not
 * supported (A11 has none).
 */
class PinShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val la = getSystemService(LauncherApps::class.java)
        val request = try {
            la.getPinItemRequest(intent)
        } catch (e: Exception) {
            null
        }
        val info = request?.shortcutInfo
        if (request == null || request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT || info == null || !request.isValid) {
            finish()
            return
        }
        val pkg = info.`package`
        val whitelist = Settings.Secure.getInt(contentResolver, LauncherSettings.PIN_WHITELIST, 0) == 1
        if (whitelist && pkg !in allowed()) {
            Log.i(TAG, "pin shortcut refused for $pkg (A11 whitelist)")
            finish()
            return
        }
        val title = (info.shortLabel ?: info.longLabel ?: "").toString()
        val accept = {
            if (request.accept()) {
                val model = (application as LauncherApp).model
                // loads the desktop if the launcher has not yet (a no-op otherwise)
                val grid = LauncherSettings.grid(contentResolver)
                model.start(grid, LauncherSettings.dockSlots(grid))
                model.addShortcut(pkg, info.id, title, info.userHandle)
            }
            finish()
        }
        // A11: the contacts app is not asked
        if (whitelist && pkg == role(Intent.CATEGORY_APP_CONTACTS)) {
            accept()
            return
        }
        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            pkg
        }
        org.smartiscan.ui.app.AlertDialog.Builder(this)
            .setTitle(R.string.pin_shortcut_title)
            .setMessage(getString(R.string.pin_shortcut_message, app, title))
            .setPositiveButton(R.string.ok) { _, _ -> accept() }
            .setNegativeButton(R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    /** A11 PinShortcutUtil packages: WeChat, Alipay, and the contacts, browser and settings apps of this system. */
    private fun allowed(): Set<String> = setOfNotNull(
        "com.tencent.mm", "com.eg.android.AlipayGphone",
        role(Intent.CATEGORY_APP_CONTACTS),
        // the default browser (CATEGORY_APP_BROWSER is not declared by every browser)
        packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("http://")), PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.takeIf { it != "android" },
        packageManager.resolveActivity(Intent(Settings.ACTION_SETTINGS), 0)?.activityInfo?.packageName,
    )

    private fun role(category: String): String? =
        packageManager.resolveActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category), 0)?.activityInfo?.packageName

    companion object {
        private const val TAG = "SmtLauncher"
    }
}
