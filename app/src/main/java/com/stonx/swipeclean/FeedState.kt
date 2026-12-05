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

    val currentItem: MediaItem? get() = items.getOrNull(current)

    /** Liked in this session. What a like does is decided in a later version. */
    val liked = mutableStateMapOf<String, Boolean>()

    /** Private notes per file path. */
    val notes = mutableStateMapOf<String, List<Note>>()

    fun like(path: String) {
        liked[path] = true
    }

    fun toggleLike(path: String) {
        if (liked.remove(path) == null) liked[path] = true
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

    private suspend fun saveNotes() {
        val snapshot = notes.toMap()
        withContext(Dispatchers.IO) { repo.saveNotes(snapshot) }
    }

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
        val n = withContext(Dispatchers.IO) { repo.loadNotes() }
        items.clear(); items.addAll(all)
        trash.clear(); trash.addAll(t)
        notes.clear(); notes.putAll(n)
        // Comments on files that are neither on the phone nor in the trash (deleted for good,
        // e.g. by another app) are dropped. Files in the trash keep theirs for a restore.
        val inTrash = t.map { it.originalPath }.toSet()
        val orphans = notes.keys.filter { it !in inTrash && !File(it).exists() }
        if (orphans.isNotEmpty()) {
            orphans.forEach { notes.remove(it) }
            saveNotes()
        }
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
        val all = trash.toList()
        val failed = withContext(Dispatchers.IO) {
            repo.deleteForever(all).also { repo.saveTrash(it) }
        }
        val gone = all - failed.toSet()
        trash.clear()
        trash.addAll(failed)
        deleted.removeAll { it in gone }
        restorable = deleted.size
        // A file deleted for good takes its comments with it.
        if (gone.map { notes.remove(it.originalPath) != null }.any { it }) saveNotes()
        message = if (failed.isEmpty()) "تم حذف ${gone.size} ملف نهائيًا من الجهاز"
        else "انحذف ${gone.size}، وتعذّر حذف ${failed.size} (باقية في السلة)"
    }

    private suspend fun restoreHere(entry: TrashEntry) {
        val path = withContext(Dispatchers.IO) { repo.restore(entry) } ?: run {
            message = "تعذّر استرجاع الملف"
            return
        }
        trash.remove(entry)
        saveTrash()
        if (path != entry.originalPath) {
            notes.remove(entry.originalPath)?.let { notes[path] = it; saveNotes() }
        }
        val at = current.coerceIn(0, items.size)
        items.add(at, MediaItem(-1, path, entry.isVideo, entry.date))
        scrollTo = at
    }

    private suspend fun saveTrash() {
        val snapshot = trash.toList()
        withContext(Dispatchers.IO) { repo.saveTrash(snapshot) }
    }
}
