package com.stonx.swipeclean

import android.content.ContentUris
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class MediaItem(
    val id: Long,          // MediaStore id, or -1 when unknown (restored from trash)
    val path: String,
    val isVideo: Boolean,
    val date: Long,        // millis
)

/** A category the user made. Files stay where they are; membership lives in categories.json. */
data class Category(val id: String, val name: String)

/** Everything about categories that is saved: the user's categories, who is in which, favorites. */
data class CategoryData(
    val custom: List<Category>,
    val assign: Map<String, String>, // file path -> category id (one category per file)
    val favorites: Set<String>,      // file paths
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
/** Trashed / vaulted files carry unindexed extensions so Android never shows them in galleries. */
private const val TRASH_EXT = ".farztrash"
private const val VAULT_EXT = ".farzvault"
private const val PBKDF2_ITERS = 100_000

/** Entry stored inside the private vault (same shape as a trash entry). */
typealias VaultEntry = TrashEntry

class MediaRepo(private val ctx: Context) {

    private val trashDir = File(Environment.getExternalStorageDirectory(), ".FarzTrash")
    private val vaultDir = File(Environment.getExternalStorageDirectory(), ".FarzVault")

    // Kept next to the hidden folders on shared storage, so they survive reinstalling the app.
    private val trashIndex = File(trashDir, "index.json")
    private val notesFile = File(trashDir, "notes.json")
    private val categoriesFile = File(trashDir, "categories.json")
    private val vaultIndex = File(vaultDir, "index.json")
    private val vaultLock = File(vaultDir, "lock.json")

    init {
        trashDir.mkdirs()
        File(trashDir, ".nomedia").let { if (!it.exists()) it.createNewFile() }
        vaultDir.mkdirs()
        File(vaultDir, ".nomedia").let { if (!it.exists()) it.createNewFile() }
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
                if (path.contains("/.FarzTrash/") || path.contains("/.FarzVault/")) continue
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

    // ---------- trash & private vault ----------

    fun loadTrash(): List<TrashEntry> = loadEntries(trashIndex)

    fun saveTrash(list: List<TrashEntry>) = saveEntries(trashIndex, list)

    fun loadVault(): List<VaultEntry> = loadEntries(vaultIndex)

    fun saveVault(list: List<VaultEntry>) = saveEntries(vaultIndex, list)

    private fun loadEntries(file: File): List<TrashEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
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

    private fun saveEntries(file: File, list: List<TrashEntry>) {
        file.parentFile?.mkdirs()
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject().put("t", it.trashPath).put("o", it.originalPath)
                    .put("v", it.isVideo).put("d", it.date).put("s", it.size)
            )
        }
        file.writeText(arr.toString())
    }

    /**
     * Moves the file into the trash / vault so the gallery no longer sees it.
     *
     * A plain rename is not enough: Android's media index follows the rename and keeps showing
     * the file from inside the hidden folder. So the destination gets a fresh copy with a non-media
     * extension (never indexed), and the original is deleted, which removes it from the index.
     */
    fun moveToTrash(item: MediaItem, onBytes: (Long) -> Unit = {}): TrashEntry? =
        moveIntoHidden(item, trashDir, TRASH_EXT, onBytes)

    fun moveToVault(item: MediaItem, onBytes: (Long) -> Unit = {}): VaultEntry? =
        moveIntoHidden(item, vaultDir, VAULT_EXT, onBytes)

    private fun moveIntoHidden(
        item: MediaItem,
        dir: File,
        ext: String,
        onBytes: (Long) -> Unit = {},
    ): TrashEntry? {
        dir.mkdirs()
        val src = File(item.path)
        if (!src.exists()) return null
        val dest = File(dir, "${System.currentTimeMillis()}_${src.name}$ext")
        val size = src.length()
        val copied = runCatching { copyWithProgress(src, dest, onBytes) }.isSuccess && dest.length() == size
        if (!copied) {
            dest.delete()
            return null
        }
        if (!deleteOriginal(item.id, src)) {
            dest.delete()
            return null
        }
        return TrashEntry(dest.path, item.path, item.isVideo, item.date, size)
    }

    private fun copyWithProgress(src: File, dest: File, onBytes: (Long) -> Unit) {
        src.inputStream().use { input ->
            dest.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var lastEmit = android.os.SystemClock.uptimeMillis()
                var pending = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    pending += n
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastEmit >= 16L) {
                        onBytes(pending)
                        pending = 0L
                        lastEmit = now
                    }
                }
                if (pending > 0L) onBytes(pending)
            }
        }
    }

    /** Deletes the file and its gallery entry. */
    private fun deleteOriginal(id: Long, file: File): Boolean {
        if (id >= 0) {
            runCatching {
                ctx.contentResolver.delete(
                    ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), id), null, null,
                )
            }
        }
        if (file.exists()) file.delete()
        forgetPath(file.path)
        return !file.exists()
    }

    /** Gallery rows still pointing at [path] (by path, in case the id changed). */
    private fun forgetPath(path: String) {
        runCatching {
            ctx.contentResolver.delete(
                MediaStore.Files.getContentUri("external"),
                "${MediaStore.Files.FileColumns.DATA}=?", arrayOf(path),
            )
        }
    }

    /**
     * Older versions renamed files into the trash, and the gallery kept showing them there.
     * Re-copy each such file to an unindexed name, then drop the indexed one.
     * Returns the entries with their new paths.
     */
    fun fixIndexedTrash(list: List<TrashEntry>): List<TrashEntry> =
        fixIndexedHidden(list, trashDir, "%/.FarzTrash/%", TRASH_EXT)

    fun fixIndexedVault(list: List<VaultEntry>): List<VaultEntry> =
        fixIndexedHidden(list, vaultDir, "%/.FarzVault/%", VAULT_EXT)

    private fun fixIndexedHidden(list: List<TrashEntry>, dir: File, pattern: String, ext: String): List<TrashEntry> {
        val indexed = HashSet<String>()
        runCatching {
            ctx.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                arrayOf(MediaStore.Files.FileColumns.DATA),
                "${MediaStore.Files.FileColumns.DATA} LIKE ? AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (?,?)",
                arrayOf(
                    pattern,
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.toString(),
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.toString(),
                ),
                null,
            )?.use { c -> while (c.moveToNext()) c.getString(0)?.let(indexed::add) }
        }
        return list.map { e ->
            if (e.trashPath.endsWith(ext) && e.trashPath !in indexed) return@map e
            val old = File(e.trashPath)
            val fresh = File(dir, old.name.removeSuffix(ext) + ".fix" + ext)
            val ok = runCatching { old.copyTo(fresh, overwrite = true) }.isSuccess && fresh.length() == old.length()
            if (!ok) {
                fresh.delete()
                return@map e
            }
            forgetPath(old.path) // deletes the indexed copy and its row
            if (old.exists()) old.delete()
            e.copy(trashPath = fresh.path)
        }
    }

    // ---------- vault lock ----------

    private fun readVaultLock(): JSONObject = runCatching {
        if (vaultLock.exists()) JSONObject(vaultLock.readText()) else JSONObject()
    }.getOrDefault(JSONObject())

    fun hasVaultPassword(): Boolean = readVaultLock().let {
        it.optString("s").isNotEmpty() && it.optString("h").isNotEmpty()
    }

    fun setVaultPassword(password: String) {
        vaultDir.mkdirs()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hashPassword(password, salt)
        val obj = readVaultLock()
            .put("s", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("h", Base64.encodeToString(hash, Base64.NO_WRAP))
        vaultLock.writeText(obj.toString())
    }

    fun verifyVaultPassword(password: String): Boolean = runCatching {
        val o = readVaultLock()
        val s = o.optString("s")
        val h = o.optString("h")
        if (s.isEmpty() || h.isEmpty()) return false
        val salt = Base64.decode(s, Base64.NO_WRAP)
        val expected = Base64.decode(h, Base64.NO_WRAP)
        val actual = hashPassword(password, salt)
        MessageDigest.isEqual(expected, actual)
    }.getOrDefault(false)

    fun isVaultShownInMove(): Boolean = readVaultLock().optBoolean("showInMove", true)

    fun setVaultShownInMove(show: Boolean) {
        vaultDir.mkdirs()
        vaultLock.writeText(readVaultLock().put("showInMove", show).toString())
    }

    private fun hashPassword(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    /** Puts the file back where it came from. Returns the path it was restored to, or null. */
    fun restore(e: TrashEntry, onBytes: (Long) -> Unit = {}): String? {
        val src = File(e.trashPath)
        if (!src.exists()) return null
        var target = File(e.originalPath)
        target.parentFile?.mkdirs()
        if (target.exists()) {
            target = File(target.parentFile, "${target.nameWithoutExtension}_restored.${target.extension}")
        }
        val size = src.length()
        val ok = runCatching {
            copyWithProgress(src, target, onBytes)
            if (target.length() != size) {
                target.delete()
                return@runCatching false
            }
            src.delete()
            true
        }.getOrDefault(false)
        if (!ok) return null
        scan(target.path) // a new file in a normal folder: the gallery picks it up
        return target.path
    }

    /**
     * Permanently deletes the files from the device, and every gallery entry that still points
     * at them (in the trash or at their old place). Returns the entries that could not be deleted.
     */
    fun deleteForever(
        list: List<TrashEntry>,
        onStep: (TrashEntry, Boolean) -> Unit = { _, _ -> },
    ): List<TrashEntry> = list.filterNot { e ->
        val f = File(e.trashPath)
        forgetPath(f.path)            // gallery row of the file in the trash (also deletes the file)
        if (f.exists()) f.delete()
        // A stale row at the old place would keep a ghost in the gallery; never touch a real file there.
        if (!File(e.originalPath).exists()) forgetPath(e.originalPath)
        scan(e.originalPath)
        val ok = !f.exists()
        onStep(e, ok)
        ok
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

    // ---------- categories ----------

    fun loadCategories(): CategoryData {
        val empty = CategoryData(emptyList(), emptyMap(), emptySet())
        if (!categoriesFile.exists()) return empty
        return runCatching {
            val o = JSONObject(categoriesFile.readText())
            val c = o.optJSONArray("custom") ?: JSONArray()
            val a = o.optJSONObject("assign") ?: JSONObject()
            val f = o.optJSONArray("fav") ?: JSONArray()
            CategoryData(
                custom = (0 until c.length()).map { c.getJSONObject(it).let { j -> Category(j.getString("id"), j.getString("n")) } },
                assign = a.keys().asSequence().associateWith { a.getString(it) },
                favorites = (0 until f.length()).map { f.getString(it) }.toSet(),
            )
        }.getOrDefault(empty)
    }

    fun saveCategories(d: CategoryData) {
        val o = JSONObject()
            .put("custom", JSONArray().apply { d.custom.forEach { put(JSONObject().put("id", it.id).put("n", it.name)) } })
            .put("assign", JSONObject().apply { d.assign.forEach { (k, v) -> put(k, v) } })
            .put("fav", JSONArray().apply { d.favorites.forEach { put(it) } })
        categoriesFile.writeText(o.toString())
    }

    // ---------- gallery index ----------

    private fun scan(path: String) {
        MediaScannerConnection.scanFile(ctx, arrayOf(path), null, null)
    }
}
