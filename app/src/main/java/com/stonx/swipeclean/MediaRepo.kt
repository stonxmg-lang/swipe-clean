package com.stonx.swipeclean

import android.content.ContentUris
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class MediaItem(
    val id: Long,          // MediaStore id, or -1 when unknown (restored from trash)
    val path: String,
    val isVideo: Boolean,
    val date: Long,        // millis
)

/** A private note on a file. Stored only on this phone, never sent anywhere. */
data class Note(val text: String, val at: Long)

data class TrashEntry(
    val trashPath: String,
    val originalPath: String,
    val isVideo: Boolean,
    val date: Long,
    val size: Long,
)

/** All file work: reading the gallery, moving to / from the app's trash, and permanent delete. */
class MediaRepo(private val ctx: Context) {

    private val trashDir = File(Environment.getExternalStorageDirectory(), ".FarzTrash")

    // Kept next to the trash on shared storage, so it survives reinstalling the app.
    private val trashIndex = File(trashDir, "index.json")
    private val notesFile = File(trashDir, "notes.json")

    init {
        trashDir.mkdirs()
        File(trashDir, ".nomedia").let { if (!it.exists()) it.createNewFile() }
        // Move the index from the old private location (versions 1.0 to 1.2).
        File(ctx.filesDir, "trash.json").let { old ->
            if (old.exists() && !trashIndex.exists()) old.copyTo(trashIndex)
            old.delete()
        }
        // The "kept" list is no longer used: every launch shows everything again.
        File(ctx.filesDir, "kept.txt").delete()
        File(trashDir, "kept.txt").delete()
    }

    // ---------- gallery ----------

    /** Every image and video on the device. */
    fun queryAll(): List<MediaItem> {
        val uri = MediaStore.Files.getContentUri("external")
        val cols = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.Files.FileColumns.DATE_TAKEN,
            MediaStore.Files.FileColumns.DATE_ADDED,
        )
        val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE}=? OR ${MediaStore.Files.FileColumns.MEDIA_TYPE}=?"
        val args = arrayOf(
            MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
            MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
        )
        val out = ArrayList<MediaItem>()
        ctx.contentResolver.query(uri, cols, sel, args, null)?.use { c ->
            val iId = c.getColumnIndexOrThrow(cols[0])
            val iPath = c.getColumnIndexOrThrow(cols[1])
            val iType = c.getColumnIndexOrThrow(cols[2])
            val iTaken = c.getColumnIndexOrThrow(cols[3])
            val iAdded = c.getColumnIndexOrThrow(cols[4])
            while (c.moveToNext()) {
                val path = c.getString(iPath) ?: continue
                if (path.contains("/.FarzTrash/")) continue
                if (!File(path).exists()) continue
                val taken = c.getLong(iTaken)
                out += MediaItem(
                    id = c.getLong(iId),
                    path = path,
                    isVideo = c.getInt(iType) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                    date = if (taken > 0) taken else c.getLong(iAdded) * 1000,
                )
            }
        }
        return out
    }

    // ---------- trash ----------

    fun loadTrash(): List<TrashEntry> {
        if (!trashIndex.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(trashIndex.readText())
            (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                TrashEntry(
                    trashPath = o.getString("t"),
                    originalPath = o.getString("o"),
                    isVideo = o.getBoolean("v"),
                    date = o.getLong("d"),
                    size = o.optLong("s"),
                )
            }.filter { File(it.trashPath).exists() }
        }.getOrDefault(emptyList())
    }

    fun saveTrash(list: List<TrashEntry>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().put("t", it.trashPath).put("o", it.originalPath)
                    .put("v", it.isVideo).put("d", it.date).put("s", it.size)
            )
        }
        trashIndex.writeText(arr.toString())
    }

    /** Moves the file into the hidden trash folder. Returns null if it could not be moved. */
    fun moveToTrash(item: MediaItem): TrashEntry? {
        val src = File(item.path)
        if (!src.exists()) return null
        val dest = File(trashDir, "${System.currentTimeMillis()}_${src.name}")
        val size = src.length()
        val moved = src.renameTo(dest) || runCatching {
            src.copyTo(dest)
            src.delete()
        }.getOrDefault(false)
        if (!moved) return null
        forgetInGallery(item.id, item.path)
        return TrashEntry(dest.path, item.path, item.isVideo, item.date, size)
    }

    /** Puts the file back where it came from. Returns the path it was restored to, or null. */
    fun restore(e: TrashEntry): String? {
        val src = File(e.trashPath)
        if (!src.exists()) return null
        var target = File(e.originalPath)
        target.parentFile?.mkdirs()
        if (target.exists()) {
            target = File(target.parentFile, "${target.nameWithoutExtension}_restored.${target.extension}")
        }
        val ok = src.renameTo(target) || runCatching {
            src.copyTo(target)
            src.delete()
        }.getOrDefault(false)
        if (!ok) return null
        scan(target.path)
        return target.path
    }

    fun deleteForever(list: List<TrashEntry>) {
        list.forEach { File(it.trashPath).delete() }
    }

    // ---------- notes (keyed by the file's original path) ----------

    fun loadNotes(): Map<String, List<Note>> {
        if (!notesFile.exists()) return emptyMap()
        return runCatching {
            val o = JSONObject(notesFile.readText())
            o.keys().asSequence().associateWith { key ->
                val arr = o.getJSONArray(key)
                (0 until arr.length()).map {
                    val n = arr.getJSONObject(it)
                    Note(n.getString("t"), n.getLong("a"))
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun saveNotes(notes: Map<String, List<Note>>) {
        val o = JSONObject()
        notes.forEach { (path, list) ->
            if (list.isNotEmpty()) {
                o.put(path, JSONArray().apply {
                    list.forEach { put(JSONObject().put("t", it.text).put("a", it.at)) }
                })
            }
        }
        notesFile.writeText(o.toString())
    }

    // ---------- gallery index ----------

    private fun forgetInGallery(id: Long, oldPath: String) {
        if (id >= 0) {
            runCatching {
                ctx.contentResolver.delete(
                    ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), id),
                    null, null,
                )
            }
        }
        scan(oldPath)
    }

    private fun scan(path: String) {
        MediaScannerConnection.scanFile(ctx, arrayOf(path), null, null)
    }
}
