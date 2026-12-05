package com.stonx.swipeclean

import android.content.Context
import java.io.File

/** Runs the native programs packed in the APK (ffmpeg, ffprobe, cloudflared) as separate processes. */
object Native {
    fun binary(ctx: Context, name: String): File? =
        File(ctx.applicationInfo.nativeLibraryDir, "lib$name.so").takeIf { it.exists() }

    /** A ready-to-start process for lib<name>.so, with the libraries the downloader engine unpacked. */
    fun process(ctx: Context, name: String, args: List<String>): ProcessBuilder {
        val bin = binary(ctx, name) ?: throw IllegalStateException("الملف التنفيذي $name غير موجود")
        val packages = File(ctx.noBackupFilesDir, "youtubedl-android/packages")
        val pb = ProcessBuilder(listOf(bin.absolutePath) + args)
        pb.environment().apply {
            this["LD_LIBRARY_PATH"] = listOf("python", "ffmpeg").joinToString(":") { File(packages, it).absolutePath + "/usr/lib" }
            this["PATH"] = (System.getenv("PATH") ?: "") + ":" + bin.parent
            this["TMPDIR"] = ctx.cacheDir.absolutePath
            this["HOME"] = ctx.filesDir.absolutePath
        }
        return pb
    }
}
