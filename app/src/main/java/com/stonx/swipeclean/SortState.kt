package com.stonx.swipeclean

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Screen state: the queue of items to sort, the trash, and the undo history. */
class SortState(private val repo: MediaRepo) {

    var loading by mutableStateOf(true)
        private set
    var items by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var index by mutableIntStateOf(0)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    val trash = mutableStateListOf<TrashEntry>()

    private val kept = mutableSetOf<String>()

    /** One entry per swipe, in order: the item and, if it was trashed, its trash entry. */
    private val history = ArrayDeque<Pair<MediaItem, TrashEntry?>>()

    val current: MediaItem? get() = items.getOrNull(index)
    val next: MediaItem? get() = items.getOrNull(index + 1)
    val remaining: Int get() = (items.size - index).coerceAtLeast(0)
    val trashSize: Long get() = trash.sumOf { it.size }

    suspend fun load() {
        loading = true
        val all = withContext(Dispatchers.IO) { repo.queryAll() }
        val k = withContext(Dispatchers.IO) { repo.loadKept() }
        val t = withContext(Dispatchers.IO) { repo.loadTrash() }
        kept.clear(); kept.addAll(k)
        items = all.filter { it.path !in kept }
        index = 0
        trash.clear(); trash.addAll(t)
        history.clear(); canUndo = false
        loading = false
    }

    suspend fun keep(item: MediaItem) {
        index++
        kept += item.path
        history.addLast(item to null); canUndo = true
        withContext(Dispatchers.IO) { repo.appendKept(item.path) }
    }

    suspend fun discard(item: MediaItem) {
        index++
        val entry = withContext(Dispatchers.IO) { repo.moveToTrash(item) }
        if (entry == null) {
            message = "تعذّر نقل الملف إلى السلة"
        } else {
            trash.add(0, entry)
            saveTrash()
        }
        history.addLast(item to entry); canUndo = true
    }

    suspend fun undo() {
        val (item, entry) = history.removeLastOrNull() ?: return
        canUndo = history.isNotEmpty()
        if (entry != null) {
            val path = withContext(Dispatchers.IO) { repo.restore(entry) }
            if (path != null) {
                trash.remove(entry)
                saveTrash()
                items = items.toMutableList().also { it[index - 1] = item.copy(id = -1, path = path) }
            }
        } else {
            kept -= item.path
            withContext(Dispatchers.IO) { repo.saveKept(kept) }
        }
        index--
    }

    /** Restore one file from the trash screen; it goes back to the front of the queue. */
    suspend fun restore(entry: TrashEntry) {
        val path = withContext(Dispatchers.IO) { repo.restore(entry) } ?: run {
            message = "تعذّر استرجاع الملف"
            return
        }
        trash.remove(entry)
        saveTrash()
        items = items.toMutableList().also {
            it.add(index, MediaItem(-1, path, entry.isVideo, entry.date))
        }
        history.clear(); canUndo = false
    }

    suspend fun emptyTrash() {
        val list = trash.toList()
        withContext(Dispatchers.IO) {
            repo.deleteForever(list)
            repo.saveTrash(emptyList())
        }
        trash.clear()
        history.clear(); canUndo = false
    }

    private suspend fun saveTrash() {
        val snapshot = trash.toList()
        withContext(Dispatchers.IO) { repo.saveTrash(snapshot) }
    }
}
