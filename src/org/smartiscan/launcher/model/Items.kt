package org.smartiscan.launcher.model

import android.content.ComponentName
import android.os.UserHandle

/** Where an item lives. */
object Container {
    const val DESKTOP = -100L
    const val DOCK = -101L
}

/** Something in a cell: an app, a folder of apps, or a pinned shortcut (A11 C0935i and subclasses). */
sealed class Item {
    abstract var id: Long
    abstract var container: Long
    /** Page index on the desktop; unused in the dock and in folders. */
    abstract var page: Int
    /** Cell index on the page (row * cols + col), the slot in the dock, the position in a folder. */
    abstract var cell: Int
    abstract var title: String

    data class App(
        override var id: Long,
        override var container: Long,
        override var page: Int,
        override var cell: Int,
        override var title: String,
        val component: ComponentName,
        val user: UserHandle,
    ) : Item()

    data class Shortcut(
        override var id: Long,
        override var container: Long,
        override var page: Int,
        override var cell: Int,
        override var title: String,
        val packageName: String,
        val shortcutId: String,
        val user: UserHandle,
    ) : Item()

    data class Folder(
        override var id: Long,
        override var container: Long,
        override var page: Int,
        override var cell: Int,
        override var title: String,
        val items: MutableList<Item> = ArrayList(),
    ) : Item()
}

/** A desktop page (A11 "板块"): title, and whether it is hidden (eye) or locked. */
data class Page(
    var title: String = "",
    var hidden: Boolean = false,
    var locked: Boolean = false,
)
