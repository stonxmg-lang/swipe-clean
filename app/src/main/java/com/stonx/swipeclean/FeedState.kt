package com.stonx.swipeclean

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The feed: every photo and video in random order, shuffled again on each launch.
 * Deleting removes the item from the feed; "restore" brings back the last deleted one
 * at the current position.
 */
class FeedState(private val repo: MediaRepo) {

    var loading by mutableStateOf(true)
        private set
    val items = mutableStateListOf<MediaItem>()
    val trash = mutableStateListOf<TrashEntry>()

    /** Page the user is on; kept in sync by the feed screen. */
    var current by mutableIntStateOf(0)

    /** Set when the feed should jump to a page (after a restore); the screen clears it. */
    var scrollTo by mutableStateOf<Int?>(null)

    var message by mutableStateOf<String?>(null)

    /** Deleted in this session, newest last: what the restore button brings back. */
    private val deleted = ArrayDeque<TrashEntry>()
    var restorable by mutableIntStateOf(0)
        private set

    val trashSize: Long get() = trash.sumOf { it.size }

    suspend fun load() {
        loading = true
        val all = withContext(Dispatchers.IO) { repo.queryAll().shuffled() }
        val t = withContext(Dispatchers.IO) { repo.loadTrash() }
        items.clear(); items.addAll(all)
        trash.clear(); trash.addAll(t)
        loading = false
    }

    suspend fun deleteCurrent() {
        val index = current
        val item = items.getOrNull(index) ?: return
        val entry = withContext(Dispatchers.IO) { repo.moveToTrash(item) } ?: run {
            message = "تعذّر نقل الملف إلى السلة"
            return
        }
        items.removeAt(index)
        trash.add(0, entry)
        deleted.addLast(entry)
        restorable = deleted.size
        saveTrash()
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
        val list = trash.toList()
        withContext(Dispatchers.IO) {
            repo.deleteForever(list)
            repo.saveTrash(emptyList())
        }
        trash.clear()
        deleted.clear()
        restorable = 0
    }

    private suspend fun restoreHere(entry: TrashEntry) {
        val path = withContext(Dispatchers.IO) { repo.restore(entry) } ?: run {
            message = "تعذّر استرجاع الملف"
            return
        }
        trash.remove(entry)
        saveTrash()
        val at = current.coerceIn(0, items.size)
        items.add(at, MediaItem(-1, path, entry.isVideo, entry.date))
        scrollTo = at
    }

    private suspend fun saveTrash() {
        val snapshot = trash.toList()
        withContext(Dispatchers.IO) { repo.saveTrash(snapshot) }
    }
}
