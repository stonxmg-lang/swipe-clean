package com.stonx.swipeclean

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The feed: every photo and video in random order, shuffled again on each launch.
 * Deleting removes the item from the feed; "restore" brings back the last deleted one
 * at the current position.
 */
class FeedState(private val repo: MediaRepo) {

    var loading by mutableStateOf(true)
        private set
    /** Every photo and video, in this launch's order. */
    val all = mutableStateListOf<MediaItem>()

    /** What the feed shows: [all], or one category of it. */
    val items = mutableStateListOf<MediaItem>()
    var filter by mutableStateOf<CategoryKey>(CategoryKey.All)
        private set
    val trash = mutableStateListOf<TrashEntry>()
    val vault = mutableStateListOf<VaultEntry>()
    var showVaultInMove by mutableStateOf(repo.isVaultShownInMove())
        private set

    /** Page the user is on; kept in sync by the feed screen. */
    var current by mutableIntStateOf(0)

    /** Set when the feed should jump to a page (after a restore); the screen clears it. */
    var scrollTo by mutableStateOf<Int?>(null)

    var message by mutableStateOf<String?>(null)

    /** The message is good news (dark) rather than a problem (red). [messageSeq] restarts its timer. */

    var messageOk by mutableStateOf(false)

    var messageSeq by mutableStateOf(0)


    fun say(text: String, ok: Boolean) {

        message = text

        messageOk = ok

        messageSeq++

    }

    /** Deleted in this session, newest last: what the restore button brings back. */
    private val deleted = ArrayDeque<TrashEntry>()
    var restorable by mutableIntStateOf(0)
        private set

    val trashSize: Long get() = trash.sumOf { it.size }
    val vaultSize: Long get() = vault.sumOf { it.size }

    val currentItem: MediaItem? get() = items.getOrNull(current)

    /** Favorites (the ❤️ button and double tap), by file path. Saved. */
    val liked = mutableStateMapOf<String, Boolean>()

    /** The user's own categories, and which one each file was moved to. Saved. */
    val customCategories = mutableStateListOf<Category>()
    val assigned = mutableStateMapOf<String, String>()

    /** Private notes per file path. */
    val notes = mutableStateMapOf<String, List<Note>>()

    // ---------- favorites and categories ----------

    /** Adds to favorites; already there → nothing changes. */
    fun like(path: String) {
        if (liked[path] == true) return
        liked[path] = true
        saveCategories()
    }

    fun toggleLike(path: String) {
        if (liked.remove(path) == null) liked[path] = true
        saveCategories()
    }

    fun matches(item: MediaItem, key: CategoryKey): Boolean {
        val p = item.path.lowercase()
        return when (key) {
            CategoryKey.All -> true
            CategoryKey.Favorites -> liked[item.path] == true
            CategoryKey.Videos -> item.isVideo
            CategoryKey.Screenshots -> "/screenshots/" in p
            CategoryKey.Camera -> "/dcim/camera/" in p
            CategoryKey.Downloads -> "/download/" in p
            CategoryKey.Cinema -> item.isVideo && assigned[item.path] == CategoryKey.CINEMA.id
            is CategoryKey.Custom -> assigned[item.path] == key.category.id
        }
    }

    fun itemsOf(key: CategoryKey): List<MediaItem> =
        if (key == CategoryKey.All) all.toList() else all.filter { matches(it, key) }

    /** Shows only [key] in the feed, starting at [startPath] when given. */
    fun openCategory(key: CategoryKey, startPath: String? = null) {
        val list = itemsOf(key)
        filter = key
        items.clear()
        items.addAll(list)
        scrollTo = startPath?.let { p -> list.indexOfFirst { it.path == p } }?.takeIf { it >= 0 } ?: 0
    }

    /** Back to everything, staying on the file that is on screen. */
    fun showAll() = openCategory(CategoryKey.All, currentItem?.path)

    /** A file that just appeared (a finished download): next in the feed when on "All". */
    fun addFile(path: String, isVideo: Boolean) {
        if (all.any { it.path == path }) return
        val item = MediaItem(-1, path, isVideo, System.currentTimeMillis())
        all.add(0, item)
        if (filter == CategoryKey.All || matches(item, filter)) items.add((current + 1).coerceAtMost(items.size), item)
    }

    fun categoryOf(path: String): Category? = assigned[path]?.let { id ->
        if (id == CategoryKey.CINEMA.id) CategoryKey.CINEMA else customCategories.firstOrNull { it.id == id }
    }

    fun createCategory(name: String): Category? {
        val n = name.trim()
        if (n.isEmpty()) return null
        customCategories.firstOrNull { it.name == n }?.let { return it }
        val c = Category(System.currentTimeMillis().toString(36), n)
        customCategories.add(c)
        saveCategories()
        return c
    }

    fun renameCategory(c: Category, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        val i = customCategories.indexOfFirst { it.id == c.id }
        if (i < 0) return
        val renamed = c.copy(name = n)
        customCategories[i] = renamed
        if (filter == CategoryKey.Custom(c)) filter = CategoryKey.Custom(renamed)
        saveCategories()
    }

    /** Removes the category; its files stay on the phone, just without a category. */
    fun deleteCategory(c: Category) {
        customCategories.removeAll { it.id == c.id }
        assigned.entries.removeAll { it.value == c.id }
        if (filter == CategoryKey.Custom(c)) showAll()
        saveCategories()
    }

    /** Moves [paths] to [c] (out of any other category), or out of their category when null. */
    fun moveBatchTo(paths: Collection<String>, c: Category?) {
        if (paths.isEmpty()) return
        paths.forEach { path ->
            if (c == null) assigned.remove(path) else assigned[path] = c.id
        }
        saveCategories()
    }

    /** Moves the file to [c] (out of any other category), or out of its category when null. */
    fun moveTo(path: String, c: Category?) = moveBatchTo(listOf(path), c)

    private fun renamePath(old: String, new: String) {
        if (old == new) return
        notes.remove(old)?.let { notes[new] = it; saveNotes() }
        assigned.remove(old)?.let { assigned[new] = it }
        liked.remove(old)?.let { liked[new] = it }
        saveCategories()
    }

    private fun forgetPaths(paths: Collection<String>) {
        var changed = false
        paths.forEach {
            if (assigned.remove(it) != null) changed = true
            if (liked.remove(it) != null) changed = true
        }
        if (changed) saveCategories()
    }

    private fun saveCategories() {
        val d = CategoryData(customCategories.toList(), assigned.toMap(), liked.keys.toSet())
        repo.saveCategories(d) // small file; written right away so nothing is lost
    }

    suspend fun addNote(path: String, text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        notes[path] = notes[path].orEmpty() + Note(t, System.currentTimeMillis())
        saveNotes()
    }

    suspend fun deleteNote(path: String, note: Note) {
        notes[path] = notes[path].orEmpty() - note
        saveNotes()
    }

    suspend fun editNote(path: String, note: Note, text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        notes[path] = notes[path].orEmpty().map { if (it == note) it.copy(text = t) else it }
        saveNotes()
    }

    private fun saveNotes() = repo.saveNotes(notes.toMap())

    suspend fun load() {
        loading = true
        // Newest photo or video first, then everything else in random order.
        val all = withContext(Dispatchers.IO) {
            val found = repo.queryAll()
            val newest = found.maxByOrNull { it.date }
            listOfNotNull(newest) + (found - setOfNotNull(newest)).shuffled()
        }
        val t = withContext(Dispatchers.IO) {
            val loaded = repo.loadTrash()
            repo.fixIndexedTrash(loaded).also { if (it != loaded) repo.saveTrash(it) }
        }
        val v = withContext(Dispatchers.IO) {
            val loaded = repo.loadVault()
            repo.fixIndexedVault(loaded).also { if (it != loaded) repo.saveVault(it) }
        }
        val n = withContext(Dispatchers.IO) { repo.loadNotes() }
        val cats = withContext(Dispatchers.IO) { repo.loadCategories() }
        this.all.clear(); this.all.addAll(all)
        filter = CategoryKey.All
        items.clear(); items.addAll(all)
        customCategories.clear(); customCategories.addAll(cats.custom)
        assigned.clear(); assigned.putAll(cats.assign)
        liked.clear(); cats.favorites.forEach { liked[it] = true }
        trash.clear(); trash.addAll(t)
        vault.clear(); vault.addAll(v)
        showVaultInMove = withContext(Dispatchers.IO) { repo.isVaultShownInMove() }
        notes.clear(); notes.putAll(n)
        // Comments on files that are neither on the phone, trash, nor vault (deleted for good) are dropped.
        val keptHidden = t.map { it.originalPath }.toSet() + v.map { it.originalPath }.toSet()
        val orphans = notes.keys.filter { it !in keptHidden && !File(it).exists() }
        if (orphans.isNotEmpty()) {
            orphans.forEach { notes.remove(it) }
            saveNotes()
        }
        // Same for favorites and categories.
        forgetPaths((assigned.keys + liked.keys).filter { it !in keptHidden && !File(it).exists() })
        loading = false
    }

    suspend fun deleteBatch(selected: List<MediaItem>): Int {
        if (selected.isEmpty()) return 0
        val moved = withContext(Dispatchers.IO) { selected.mapNotNull { repo.moveToTrash(it) } }
        if (moved.isEmpty()) {
            say("تعذّر نقل الملفات إلى السلة", ok = false)
            return 0
        }
        val movedPaths = moved.map { it.originalPath }.toSet()
        items.removeAll { it.path in movedPaths }
        all.removeAll { it.path in movedPaths }
        trash.addAll(0, moved)
        moved.forEach { deleted.addLast(it) }
        restorable = deleted.size
        saveTrash()
        if (moved.size == 1) say("تم النقل إلى سلة المحذوفات", ok = true)
        else say("تم نقل ${moved.size} ملف إلى سلة المحذوفات", ok = true)
        return moved.size
    }

    suspend fun deleteCurrent() {
        val index = current
        val item = items.getOrNull(index) ?: return
        val entry = withContext(Dispatchers.IO) { repo.moveToTrash(item) } ?: run {
            say("تعذّر نقل الملف إلى السلة", ok = false)
            return
        }
        items.removeAt(index)
        all.removeAll { it.path == item.path }
        trash.add(0, entry)
        deleted.addLast(entry)
        restorable = deleted.size
        saveTrash()
        say("تم النقل إلى سلة المحذوفات", ok = true)
    }

    suspend fun restoreLast() {
        val entry = deleted.removeLastOrNull() ?: return
        restorable = deleted.size
        restoreHere(entry)
    }

    /** Restore one file picked in the trash screen. */
    suspend fun restoreFromTrash(entry: TrashEntry) {
        deleted.remove(entry)
        restorable = deleted.size
        restoreHere(entry)
    }

    suspend fun emptyTrash() {
        val all = trash.toList()
        val failed = withContext(Dispatchers.IO) {
            repo.deleteForever(all).also { repo.saveTrash(it) }
        }
        val gone = all - failed.toSet()
        trash.clear()
        trash.addAll(failed)
        deleted.removeAll { it in gone }
        restorable = deleted.size
        // A file deleted for good takes its comments, favorite and category with it.
        if (gone.map { notes.remove(it.originalPath) != null }.any { it }) saveNotes()
        forgetPaths(gone.map { it.originalPath })
        message = if (failed.isEmpty()) "تم حذف ${gone.size} ملف نهائيًا من الجهاز"
        else "انحذف ${gone.size}، وتعذّر حذف ${failed.size} (باقية في السلة)"
    }

    private suspend fun restoreHere(entry: TrashEntry) {
        val path = withContext(Dispatchers.IO) { repo.restore(entry) } ?: run {
            say("تعذّر استرجاع الملف", ok = false)
            return
        }
        trash.remove(entry)
        saveTrash()
        renamePath(entry.originalPath, path)
        val restored = MediaItem(-1, path, entry.isVideo, entry.date)
        val at = current.coerceIn(0, items.size)
        val inAll = items.getOrNull(at)?.let { here -> all.indexOfFirst { it.path == here.path } }?.takeIf { it >= 0 } ?: 0
        all.add(inAll, restored)
        items.add(at, restored)
        scrollTo = at
    }

    private suspend fun saveTrash() {
        val snapshot = trash.toList()
        withContext(Dispatchers.IO) { repo.saveTrash(snapshot) }
    }

    // ---------- private vault ----------

    fun hasVaultPassword(): Boolean = repo.hasVaultPassword()

    fun setVaultPassword(password: String) = repo.setVaultPassword(password)

    fun verifyVaultPassword(password: String): Boolean = repo.verifyVaultPassword(password)

    fun setVaultShownInMove(show: Boolean) {
        showVaultInMove = show
        repo.setVaultShownInMove(show)
    }

    suspend fun moveToVault(item: MediaItem): Boolean = moveBatchToVault(listOf(item)) > 0

    suspend fun moveBatchToVault(selected: List<MediaItem>): Int {
        if (selected.isEmpty()) return 0
        val moved = withContext(Dispatchers.IO) { selected.mapNotNull { repo.moveToVault(it) } }
        if (moved.isEmpty()) {
            say("تعذّر نقل الملف إلى الخزانة الخاصة", ok = false)
            return 0
        }
        val movedPaths = moved.map { it.originalPath }.toSet()
        items.removeAll { it.path in movedPaths }
        all.removeAll { it.path in movedPaths }
        vault.addAll(0, moved)
        saveVault()
        if (moved.size == 1) say("تم النقل إلى الخزانة الخاصة 🔒", ok = true)
        else say("تم نقل ${moved.size} ملف للخزانة الخاصة 🔒", ok = true)
        return moved.size
    }

    suspend fun restoreFromVault(entry: VaultEntry): Boolean = restoreBatchFromVault(listOf(entry)) > 0

    suspend fun restoreBatchFromVault(entries: List<VaultEntry>): Int {
        if (entries.isEmpty()) return 0
        var count = 0
        for (entry in entries) {
            val path = withContext(Dispatchers.IO) { repo.restore(entry) } ?: continue
            vault.remove(entry)
            renamePath(entry.originalPath, path)
            val restored = MediaItem(-1, path, entry.isVideo, entry.date)
            all.add(0, restored)
            if (filter == CategoryKey.All || matches(restored, filter)) items.add(0, restored)
            count++
        }
        if (count > 0) saveVault()
        return count
    }

    suspend fun deleteFromVaultForever(entries: List<VaultEntry>): Int {
        if (entries.isEmpty()) return 0
        val failed = withContext(Dispatchers.IO) { repo.deleteForever(entries) }
        val gone = entries - failed.toSet()
        vault.removeAll(gone.toSet())
        saveVault()
        val gonePaths = gone.map { it.originalPath }
        if (gonePaths.map { notes.remove(it) != null }.any { it }) saveNotes()
        forgetPaths(gonePaths)
        return gone.size
    }

    private suspend fun saveVault() {
        val snapshot = vault.toList()
        withContext(Dispatchers.IO) { repo.saveVault(snapshot) }
    }
}
