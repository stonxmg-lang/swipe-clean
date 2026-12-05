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
    // Kept next to the trash on shared storage, so they survive reinstalling the app.
    private val trashIndex = File(trashDir, "index.json")
    private val keptFile = File(trashDir, "kept.txt")

    init {
        trashDir.mkdirs()
        File(trashDir, ".nomedia").let { if (!it.exists()) it.createNewFile() }
        // Move data from the old private location (version 1.0 to 1.2).
        listOf("trash.json" to trashIndex, "kept.txt" to keptFile).forEach { (old, new) ->
            val f = File(ctx.filesDir, old)
            if (f.exists() && !new.exists()) f.copyTo(new)
            f.delete()
        }
    }

    // ---------- gallery ----------

    /** Every image and video on the device, oldest first. */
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
                val date = if (taken > 0) taken else c.getLong(iAdded) * 1000
                out += MediaItem(
                    id = c.getLong(iId),
                    path = path,
                    isVideo = c.getInt(iType) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                    date = date,
                )
            }
        }
        out.sortBy { it.date }
        return out
    }

    // ---------- kept list (so finished items don't come back next time) ----------

    fun loadKept(): Set<String> =
        if (keptFile.exists()) keptFile.readLines().filter { it.isNotBlank() }.toSet() else emptySet()

    fun appendKept(path: String) = keptFile.appendText(path + "\n")

    fun saveKept(paths: Set<String>) = keptFile.writeText(paths.joinToString("\n", postfix = "\n"))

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
