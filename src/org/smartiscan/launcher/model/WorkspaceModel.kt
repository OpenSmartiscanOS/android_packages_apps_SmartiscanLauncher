package org.smartiscan.launcher.model

import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import org.smartiscan.launcher.layout.GridMode
import java.text.Collator
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The desktop: pages of cells and the dock (A11 data.C0928b). Owned by a background thread; the UI
 * gets immutable [Snapshot]s through [Listener]. Every change is written to [LauncherDb] at once.
 */
class WorkspaceModel(private val context: Context) {
    /** What the UI draws. */
    class Snapshot(
        val grid: GridMode,
        val dockSlots: Int,
        val pages: List<Page>,
        /** cells[page][cell], null = empty */
        val cells: List<List<Item?>>,
        val dock: List<Item?>,
    )

    fun interface Listener {
        fun onChanged(snapshot: Snapshot)
    }

    private val thread = HandlerThread("launcher-model").apply { start() }
    private val worker = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Listener>()
    private val db = LauncherDb(context)
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)

    private var grid = GridMode.G20
    private var dockSlots = 4
    private val pages = ArrayList<Page>()
    private val cells = ArrayList<Array<Item?>>()
    private var dock = arrayOfNulls<Item>(4)
    private var nextId = 1L
    private var started = false

    @Volatile
    var snapshot: Snapshot? = null
        private set

    fun addListener(l: Listener) {
        listeners.add(l)
        snapshot?.let { s -> main.post { l.onChanged(s) } }
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    /** Loads the desktop for [grid] with [dockSlots] dock slots (A11 dock_app_count). */
    fun start(grid: GridMode, dockSlots: Int) = worker.post {
        if (started) {
            if (grid != this.grid || dockSlots != this.dockSlots) setGrid(grid, dockSlots)
            return@post
        }
        started = true
        load(grid, dockSlots)
        launcherApps.registerCallback(callback, worker)
        publish()
    }

    /** Changes the grid: items keep their order and flow into the new pages (TODO(verify): A11 reflow). */
    fun setGrid(grid: GridMode, dockSlots: Int) = worker.post {
        if (grid == this.grid && dockSlots == this.dockSlots) return@post
        val order = desktopItemsInOrder()
        val dockItems = dock.filterNotNull()
        this.grid = grid
        this.dockSlots = dockSlots
        dock = arrayOfNulls(dockSlots)
        val overflow = ArrayList<Item>()
        dockItems.forEachIndexed { i, it -> if (i < dockSlots) dock[i] = it.also { x -> x.cell = i } else overflow.add(it) }
        val oldPages = ArrayList(pages)
        pages.clear()
        cells.clear()
        flow(order + overflow)
        // keep titles and flags of pages that still exist
        for (i in pages.indices) if (i < oldPages.size) pages[i] = oldPages[i]
        db.setMeta("grid", grid.cells.toString())
        saveAll()
        publish()
    }

    /** A place for an item: a desktop cell or a dock slot. */
    data class Loc(val container: Long, val page: Int, val cell: Int)

    /**
     * Moves the item at [from] to [to]. An empty target takes it; an occupied desktop cell or dock slot
     * swaps (TODO(verify) stage 6: A11 makes a folder when dropped onto an app). Dropping into the dock
     * inserts at the slot while there is room.
     */
    fun move(from: Loc, to: Loc) = worker.post {
        if (from == to) return@post
        val item = get(from) ?: return@post
        val target = get(to)
        if (to.container == Container.DOCK && from.container != Container.DOCK && target != null) {
            // insert into the dock if a slot is free, shifting the others
            if (dock.count { it != null } >= dockSlots) return@post
            set(from, null)
            val list = dock.filterNotNull().toMutableList()
            list.add(to.cell.coerceAtMost(list.size), item)
            dock = arrayOfNulls(dockSlots)
            list.forEachIndexed { i, it -> dock[i] = it.also { x -> x.container = Container.DOCK; x.cell = i } }
        } else if ((target == null || from.container !in listOf(Container.DESKTOP, Container.DOCK)) && to.container == Container.DESKTOP) {
            // onto an empty cell: to the end of that page (A11 pages have no holes)
            set(from, null)
            if (from.container == Container.DESKTOP) compactPages()
            val page = cells.getOrNull(to.page) ?: run { while (to.page >= cells.size) addPage(); cells[to.page] }
            val free = page.indexOfFirst { it == null }
            if (free < 0) {
                set(from, item)
                return@post
            }
            set(Loc(Container.DESKTOP, to.page, free), item)
        } else {
            set(from, target)
            set(to, item)
        }
        if (from.container == Container.DOCK) compactDock()
        dropEmptyFolders()
        saveAll()
        publish()
    }

    /** Adds an empty page at the end (dragging past the last page). */
    fun addEmptyPage() = worker.post {
        addPage()
        saveAll()
        publish()
    }

    /** Sets the title of page [page] (A11 板块标题, at most 30 characters). */
    fun setPageTitle(page: Int, title: String) = worker.post {
        pages.getOrNull(page)?.title = title.take(30)
        saveAll()
        publish()
    }

    /**
     * Page flags (A11 edit mode: the eye hides a page, the lock locks it). A11 keeps one page state
     * (0 open, 1 hidden, 2 locked): setting one clears the other. Empty pages stay open (A11 Page.w0).
     */
    fun setPageFlags(page: Int, hidden: Boolean? = null, locked: Boolean? = null) = worker.post {
        val p = pages.getOrNull(page) ?: return@post
        if (cells.getOrNull(page)?.all { it == null } != false && (hidden == true || locked == true)) return@post
        hidden?.let { p.hidden = it; if (it) p.locked = false }
        locked?.let { p.locked = it; if (it) p.hidden = false }
        saveAll()
        publish()
    }

    /** Moves [items] (by id) to the end of [page], in the given order (A11 edit mode drop on a page). */
    fun moveToPage(ids: List<Long>, page: Int) = worker.post {
        val moving = ids.mapNotNull { id -> takeOut(id) }
        compactPages()
        while (page >= cells.size) addPage()
        var target = page
        for (item in moving) {
            var free = cells[target].indexOfFirst { it == null }
            while (free < 0) {
                target++
                if (target >= cells.size) addPage()
                free = cells[target].indexOfFirst { it == null }
            }
            set(Loc(Container.DESKTOP, target, free), item)
        }
        saveAll()
        publish()
    }

    /**
     * Makes a folder of [ids] (at least 2 apps or shortcuts; folders among them stay where they are, A11
     * multi_create_folder_*). The folder takes the cell of the first item.
     */
    fun createFolder(ids: List<Long>, title: String) = worker.post {
        val first = ids.firstNotNullOfOrNull { id -> locate(id) } ?: return@post
        val firstLoc = Loc(first.container, first.page, first.cell)
        val members = ids.mapNotNull { id -> locate(id)?.takeIf { it !is Item.Folder } }
        if (members.size < 2) return@post
        for (m in members) takeOut(m.id)
        val folder = Item.Folder(nextId++, firstLoc.container, firstLoc.page, firstLoc.cell, title, members.toMutableList())
        if (get(firstLoc) == null) set(firstLoc, folder) else append(folder)
        saveAll()
        publish()
    }

    /** Sorts the desktop items (not the dock) with [order] (A11 edit mode sort), pages in order. */
    fun sortDesktop(order: Comparator<Item>) = worker.post {
        // A11 HandleIconSort leaves hidden and locked pages alone
        val all = cells.withIndex().filter { (i, _) -> isOpen(i) }.flatMap { it.value.filterNotNull() }.sortedWith(order)
        for ((i, page) in cells.withIndex()) if (isOpen(i)) java.util.Arrays.fill(page, null)
        flow(all, openOnly = true)
        saveAll()
        publish()
    }

    private fun locate(id: Long): Item? {
        for (page in cells) for (it in page) if (it?.id == id) return it
        for (it in dock) if (it?.id == id) return it
        return null
    }

    /** Removes the item with [id] from wherever it is (desktop, dock or a folder) and returns it. */
    private fun takeOut(id: Long): Item? {
        for (page in cells) for (i in page.indices) if (page[i]?.id == id) return page[i].also { page[i] = null }
        for (i in dock.indices) if (dock[i]?.id == id) return dock[i].also { dock[i] = null; compactDock() }
        for (page in cells) for (it in page) if (it is Item.Folder) {
            val c = it.items.indexOfFirst { x -> x.id == id }
            if (c >= 0) return it.items.removeAt(c)
        }
        return null
    }

    /**
     * A pinned shortcut accepted by the launcher (A11 PinShortcutUtil): at the end of the open pages,
     * not twice.
     */
    fun addShortcut(packageName: String, shortcutId: String, title: String, user: UserHandle) = worker.post {
        var exists = false
        forEachItem { it, _ -> if (it is Item.Shortcut && it.packageName == packageName && it.shortcutId == shortcutId && it.user == user) exists = true }
        if (exists) return@post
        append(Item.Shortcut(nextId++, Container.DESKTOP, 0, 0, title, packageName, shortcutId, user))
        saveAll()
        publish()
    }

    /** Renames folder [id] (A11 命名文件夹标题). */
    fun setFolderTitle(id: Long, title: String) = worker.post {
        folderOf(id)?.title = title.take(30)
        saveAll()
        publish()
    }

    /** Drops empty pages at the end, keeping at least one. */
    fun trimPages() = worker.post {
        var changed = false
        while (cells.size > 1 && cells.last().all { it == null } && cells.indices.count { isOpen(it) } > 1) {
            cells.removeAt(cells.size - 1)
            pages.removeAt(pages.size - 1)
            changed = true
        }
        if (changed) {
            saveAll()
            publish()
        }
    }

    private fun folderOf(id: Long): Item.Folder? =
        (cells.flatMap { it.toList() } + dock.toList()).firstOrNull { it?.id == id } as? Item.Folder

    private fun get(l: Loc): Item? = when (l.container) {
        Container.DOCK -> dock.getOrNull(l.cell)
        Container.DESKTOP -> cells.getOrNull(l.page)?.getOrNull(l.cell)
        else -> folderOf(l.container)?.items?.getOrNull(l.cell)
    }

    private fun set(l: Loc, item: Item?) {
        if (l.container != Container.DOCK && l.container != Container.DESKTOP) {
            // a folder: null removes, an item is inserted at the position
            val f = folderOf(l.container) ?: return
            if (item == null) {
                if (l.cell in f.items.indices) f.items.removeAt(l.cell)
            } else {
                f.items.add(l.cell.coerceIn(0, f.items.size), item)
                item.container = f.id
            }
            return
        }
        if (l.container == Container.DOCK) {
            if (l.cell in dock.indices) dock[l.cell] = item
        } else {
            while (l.page >= cells.size) addPage()
            cells[l.page][l.cell] = item
        }
        item?.let { it.container = l.container; it.page = l.page; it.cell = l.cell }
    }

    // ------------------------------------------------------------------ loading

    private fun load(grid: GridMode, dockSlots: Int) {
        this.grid = grid
        this.dockSlots = dockSlots
        pages.clear()
        cells.clear()
        dock = arrayOfNulls(dockSlots)
        val saved = db.meta("grid")?.toIntOrNull()?.let { GridMode.of(it) }
        if (saved == null) {
            createDefault()
            db.setMeta("grid", grid.cells.toString())
            saveAll()
            return
        }
        readDb(saved)
        if (saved != grid) {
            val order = desktopItemsInOrder()
            pages.clear()
            cells.clear()
            flow(order)
            db.setMeta("grid", grid.cells.toString())
        }
        reconcile()
        saveAll()
    }

    private fun readDb(saved: GridMode) {
        val r = db.readableDatabase
        r.rawQuery("SELECT idx, title, hidden, locked FROM pages ORDER BY idx", null).use { c ->
            while (c.moveToNext()) {
                pages.add(Page(c.getString(1) ?: "", c.getInt(2) != 0, c.getInt(3) != 0))
                cells.add(arrayOfNulls(saved.cells))
            }
        }
        val folders = HashMap<Long, Item.Folder>()
        val children = ArrayList<Item>()
        r.rawQuery("SELECT _id, type, container, page, cell, title, component, package, shortcut_id, user_serial FROM items", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                nextId = maxOf(nextId, id + 1)
                val user = userManager.getUserForSerialNumber(c.getLong(9)) ?: continue
                val item: Item = when (c.getInt(1)) {
                    LauncherDb.TYPE_APP -> Item.App(
                        id, c.getLong(2), c.getInt(3), c.getInt(4), c.getString(5) ?: "",
                        ComponentName.unflattenFromString(c.getString(6) ?: "") ?: continue, user,
                    )
                    LauncherDb.TYPE_SHORTCUT -> Item.Shortcut(
                        id, c.getLong(2), c.getInt(3), c.getInt(4), c.getString(5) ?: "",
                        c.getString(7) ?: continue, c.getString(8) ?: continue, user,
                    )
                    else -> Item.Folder(id, c.getLong(2), c.getInt(3), c.getInt(4), c.getString(5) ?: "").also { folders[id] = it }
                }
                children.add(item)
            }
        }
        for (item in children) {
            when (item.container) {
                Container.DESKTOP -> {
                    while (item.page >= pages.size) {
                        pages.add(Page())
                        cells.add(arrayOfNulls(saved.cells))
                    }
                    val slots = cells[item.page]
                    if (item.cell in slots.indices && slots[item.cell] == null) slots[item.cell] = item
                }
                Container.DOCK -> if (item.cell in dock.indices && dock[item.cell] == null) dock[item.cell] = item
                else -> folders[item.container]?.items?.add(item)
            }
        }
        for (f in folders.values) f.items.sortBy { it.cell }
    }

    /** Items that still exist; apps installed while we were not running go to the end. */
    private fun reconcile() {
        val installed = launchableApps()
        val keys = installed.map { key(it.componentName, it.user) }.toHashSet()
        forEachItem { item, remove ->
            if (item is Item.App && key(item.component, item.user) !in keys) remove()
        }
        val present = HashSet<String>()
        forEachItem { item, _ -> if (item is Item.App) present.add(key(item.component, item.user)) }
        for (info in installed) {
            if (key(info.componentName, info.user) !in present) append(newApp(info))
        }
        dropEmptyFolders()
    }

    private fun createDefault() {
        val apps = launchableApps().filter { it.user == Process.myUserHandle() }.toMutableList()
        fun take(role: DefaultLayout.Role): LauncherActivityInfo? {
            val pkg = DefaultLayout.resolve(context, role) ?: return null
            val info = apps.firstOrNull { it.componentName.packageName == pkg } ?: return null
            apps.remove(info)
            return info
        }
        DefaultLayout.DOCK.take(dockSlots).forEachIndexed { i, role ->
            take(role)?.let { dock[i] = newApp(it).apply { container = Container.DOCK; cell = i } }
        }
        compactDock()
        val first = DefaultLayout.pageOrder(grid).mapNotNull { take(it) }
        val collator = Collator.getInstance(Locale.getDefault())
        val rest = apps.sortedWith { a, b -> collator.compare(a.label.toString(), b.label.toString()) }
        flow((first + rest).map { newApp(it) })
        if (pages.isEmpty()) addPage()
    }

    // ------------------------------------------------------------------ helpers

    private fun launchableApps(): List<LauncherActivityInfo> =
        launcherApps.profiles.flatMap { user -> launcherApps.getActivityList(null, user) }
            .filter { it.componentName.packageName != context.packageName }

    private fun newApp(info: LauncherActivityInfo) = Item.App(
        nextId++, Container.DESKTOP, 0, 0, info.label.toString(), info.componentName, info.user,
    )

    private fun key(c: ComponentName, user: UserHandle) = c.flattenToShortString() + "#" + user.hashCode()

    private fun addPage(): Array<Item?> {
        pages.add(Page())
        return arrayOfNulls<Item>(grid.cells).also { cells.add(it) }
    }

    /** Lays [items] out from the first page, filling pages in order ([openOnly]: skipping hidden and locked pages). */
    private fun flow(items: List<Item>, openOnly: Boolean = false) {
        var p = -1
        var slot = grid.cells
        for (item in items) {
            if (slot >= grid.cells) {
                p++
                while (openOnly && p < cells.size && !isOpen(p)) p++
                if (p >= cells.size) addPage()
                slot = 0
            }
            item.container = Container.DESKTOP
            item.page = p
            item.cell = slot
            cells[p][slot++] = item
        }
    }

    /**
     * First free cell after the last used one of the open pages (A11 puts new apps at the end, never
     * on a hidden or locked page).
     */
    private fun append(item: Item) {
        if (cells.isEmpty()) addPage()
        var lastPage = cells.indices.lastOrNull { i -> isOpen(i) && cells[i].any { it != null } } ?: 0
        var c = cells[lastPage].indexOfLast { it != null } + 1
        while (c >= grid.cells || !isOpen(lastPage)) {
            lastPage++
            if (lastPage >= cells.size) addPage()
            c = cells[lastPage].indexOfFirst { it == null }.let { if (it < 0) grid.cells else it }
        }
        val p = lastPage
        item.container = Container.DESKTOP
        item.page = p
        item.cell = c
        cells[p][c] = item
    }

    private fun desktopItemsInOrder(): List<Item> = cells.flatMap { it.filterNotNull() }

    private fun compactDock() {
        val list = dock.filterNotNull()
        dock = arrayOfNulls(dockSlots)
        list.forEachIndexed { i, it -> dock[i] = it.also { x -> x.cell = i } }
    }

    private inline fun forEachItem(action: (Item, () -> Unit) -> Unit) {
        for (page in cells) for (i in page.indices) {
            val item = page[i] ?: continue
            action(item) { page[i] = null }
            if (item is Item.Folder) {
                val it = item.items.iterator()
                while (it.hasNext()) action(it.next()) { it.remove() }
            }
        }
        for (i in dock.indices) {
            val item = dock[i] ?: continue
            action(item) { dock[i] = null }
            if (item is Item.Folder) {
                val it = item.items.iterator()
                while (it.hasNext()) action(it.next()) { it.remove() }
            }
        }
    }

    /** A folder with one app left becomes that app; an empty one goes (A11). */
    private fun dropEmptyFolders() {
        fun fix(item: Item?): Item? {
            if (item !is Item.Folder) return item
            return when (item.items.size) {
                0 -> null
                1 -> item.items[0].also { it.container = item.container; it.page = item.page; it.cell = item.cell }
                else -> item
            }
        }
        for (page in cells) for (i in page.indices) page[i] = fix(page[i])
        for (i in dock.indices) dock[i] = fix(dock[i])
    }

    private fun saveAll() {
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            w.delete("items", null, null)
            w.delete("pages", null, null)
            pages.forEachIndexed { i, p ->
                w.insert("pages", null, ContentValues().apply {
                    put("idx", i)
                    put("title", p.title)
                    put("hidden", if (p.hidden) 1 else 0)
                    put("locked", if (p.locked) 1 else 0)
                })
            }
            fun write(item: Item) {
                val v = ContentValues()
                v.put("_id", item.id)
                v.put("container", item.container)
                v.put("page", item.page)
                v.put("cell", item.cell)
                v.put("title", item.title)
                when (item) {
                    is Item.App -> {
                        v.put("type", LauncherDb.TYPE_APP)
                        v.put("component", item.component.flattenToString())
                        v.put("user_serial", userManager.getSerialNumberForUser(item.user))
                    }
                    is Item.Shortcut -> {
                        v.put("type", LauncherDb.TYPE_SHORTCUT)
                        v.put("package", item.packageName)
                        v.put("shortcut_id", item.shortcutId)
                        v.put("user_serial", userManager.getSerialNumberForUser(item.user))
                    }
                    is Item.Folder -> {
                        v.put("type", LauncherDb.TYPE_FOLDER)
                        v.put("user_serial", 0)
                    }
                }
                w.insert("items", null, v)
                if (item is Item.Folder) item.items.forEachIndexed { i, child ->
                    child.container = item.id
                    child.cell = i
                    write(child)
                }
            }
            for (page in cells) for (item in page) item?.let { write(it) }
            for (item in dock) item?.let { write(it) }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
    }

    /** A11 pages have no holes: items keep their order and close up from the first cell. */
    private fun compactPages() {
        for ((p, page) in cells.withIndex()) {
            val list = page.filterNotNull()
            for (i in page.indices) page[i] = list.getOrNull(i)?.also { it.page = p; it.cell = i; it.container = Container.DESKTOP }
            // A11 Page.w0: a page that became empty is open again
            if (list.isEmpty()) pages.getOrNull(p)?.let { it.hidden = false; it.locked = false }
        }
    }

    /** Neither hidden nor locked. */
    private fun isOpen(page: Int): Boolean = pages.getOrNull(page)?.let { !it.hidden && !it.locked } ?: true

    private fun publish() {
        dropEmptyFolders()
        compactPages()
        // the desktop shows only open pages: keep one (TODO(verify) A11 with every page hidden or locked)
        if (cells.indices.none { isOpen(it) }) addPage()
        val s = Snapshot(
            grid, dockSlots, pages.map { it.copy() },
            cells.map { page -> page.map { copy(it) } }, dock.map { copy(it) },
        )
        snapshot = s
        main.post { for (l in listeners) l.onChanged(s) }
    }

    private fun copy(item: Item?): Item? = when (item) {
        null -> null
        is Item.App -> item.copy()
        is Item.Shortcut -> item.copy()
        is Item.Folder -> item.copy(items = item.items.mapNotNull { copy(it) }.toMutableList())
    }

    // ------------------------------------------------------------------ package changes

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            forEachItem { item, remove ->
                if ((item is Item.App && item.component.packageName == packageName && item.user == user) ||
                    (item is Item.Shortcut && item.packageName == packageName && item.user == user)
                ) remove()
            }
            dropEmptyFolders()
            saveAll()
            publish()
        }

        override fun onPackageAdded(packageName: String, user: UserHandle) = changed()

        override fun onPackageChanged(packageName: String, user: UserHandle) = changed()

        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = changed()

        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) {
            if (!replacing) changed()
        }

        /** Shortcuts no longer pinned (the app removed or disabled them) leave the desktop. */
        override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<android.content.pm.ShortcutInfo>, user: UserHandle) {
            val pinned = try {
                launcherApps.getShortcuts(LauncherApps.ShortcutQuery().setPackage(packageName)
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), user)
                    ?.filter { it.isEnabled }?.map { it.id }?.toSet()
            } catch (e: Exception) {
                null
            } ?: return
            var removed = false
            forEachItem { item, remove ->
                if (item is Item.Shortcut && item.packageName == packageName && item.user == user && item.shortcutId !in pinned) {
                    remove(); removed = true
                }
            }
            if (!removed) return
            dropEmptyFolders()
            saveAll()
            publish()
        }

        private fun changed() {
            reconcile()
            saveAll()
            publish()
        }
    }

}
