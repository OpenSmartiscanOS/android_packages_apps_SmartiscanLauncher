package org.smartiscan.launcher

import android.app.Activity
import android.os.Bundle
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher

/** The home screen (A11 com.smartisanos.launcher.Launcher). */
class Launcher : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        // Back on the home screen does nothing (it must not finish the home activity)
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {}
        setContentView(FrameLayout(this))
    }
}
