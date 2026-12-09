package org.smartiscan.launcher.recents

import android.content.ComponentName
import android.content.Intent
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.util.Log

/**
 * Swipe up from an app to the desktop (P1.2, A11 WindowTransformSwipeHandler.doingSwipeUpToHomeAnimation): the
 * window flies into the app's icon on the desktop. A16 Launcher3 asks a third-party home for the icon with the
 * gesture navigation contract (GestureNavContract, extras of the home intent); we answer with the icon square on
 * screen, hide that icon while the window lands and show it again when Launcher3 says the animation ended.
 * Apps not on the shown page or in the dock get no answer (Launcher3 then flies to the screen centre).
 */
class HomeGestureContract(private val find: (ComponentName) -> Target?) {
    /** The icon of an app on screen: its square in screen px, [hide] / [show] around the landing. */
    class Target(val rect: RectF, val hide: () -> Unit, val show: () -> Unit)

    private val main = Handler(Looper.getMainLooper())
    private var shown: (() -> Unit)? = null
    private val showNow = Runnable { shown?.invoke(); shown = null }
    private val finished = Messenger(Handler(Looper.getMainLooper()) { showNow.run(); true })

    /** From Launcher.onNewIntent; removes the contract extras. */
    fun onHomeIntent(intent: Intent) {
        val extras = intent.getBundleExtra(EXTRA_GESTURE_CONTRACT) ?: return
        intent.removeExtra(EXTRA_GESTURE_CONTRACT)
        @Suppress("DEPRECATION")
        val component = extras.getParcelable<ComponentName>(Intent.EXTRA_COMPONENT_NAME) ?: return
        @Suppress("DEPRECATION")
        val callback = extras.getParcelable<Message>(EXTRA_REMOTE_CALLBACK) ?: return
        val reply = callback.replyTo ?: return
        // the previous landing, if still pending
        main.removeCallbacks(showNow)
        showNow.run()
        val target = find(component) ?: return
        target.hide()
        shown = target.show
        main.postDelayed(showNow, LANDING_TIMEOUT_MS)
        val data = Bundle().apply {
            putParcelable(EXTRA_ICON_POSITION, target.rect)
            putParcelable(EXTRA_ON_FINISH_CALLBACK, Message.obtain().apply { replyTo = finished })
        }
        val msg = Message.obtain().apply {
            copyFrom(callback)
            setData(data)
        }
        try {
            reply.send(msg)
        } catch (e: Exception) {
            Log.w(TAG, "icon position not sent", e)
            main.removeCallbacks(showNow)
            showNow.run()
        }
    }

    companion object {
        private const val TAG = "SmtHomeContract"
        // GestureNavContract (Launcher3) keys
        const val EXTRA_GESTURE_CONTRACT = "gesture_nav_contract_v1"
        const val EXTRA_ICON_POSITION = "gesture_nav_contract_icon_position"
        const val EXTRA_REMOTE_CALLBACK = "android.intent.extra.REMOTE_CALLBACK"
        const val EXTRA_ON_FINISH_CALLBACK = "gesture_nav_contract_finish_callback"
        /** Show the icon again even if the end never comes. */
        const val LANDING_TIMEOUT_MS = 1500L
    }
}
