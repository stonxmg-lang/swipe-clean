package com.stonx.swipeclean.room

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.math.roundToLong

/**
 * Fast MP4 cutter (from the watch room's mp4cut.mjs): no ffmpeg, no re-encoding.
 * Reads the movie's index (moov) once, then builds each part as a tiny new header + byte slices
 * of the original file.
 */
class Mp4Plan(
    val videoCodec: String,
    val durations: List<Double>,
    private val builder: (Int) -> ByteArray,
) {
    fun build(k: Int): ByteArray = builder(k)
}

object Mp4Cut {
    private class Box(val t: String, val o: Int, val body: Int, val end: Int)

    private class Track(
        val handler: String, val ts: Long, val lang: Int, val matrix: ByteArray, val width: Long, val height: Long,
        val mediaTime: Long, val codec: String, val n: Int, val size: IntArray, val dur: LongArray, val dts: DoubleArray,
        val cto: IntArray?, val sync: BooleanArray?, val off: LongArray, val hdlr: ByteArray, val stsd: ByteArray,
    )

    // ---------- reading ----------
    private fun ByteBuffer.u8(o: Int) = get(o).toInt() and 0xff
    private fun ByteBuffer.u16(o: Int) = getShort(o).toInt() and 0xffff
    private fun ByteBuffer.u32(o: Int) = getInt(o).toLong() and 0xffffffffL
    private fun ByteBuffer.u64(o: Int) = u32(o) * 4294967296L + u32(o + 4)
    private fun ByteBuffer.t4(o: Int) = String(CharArray(4) { (get(o + it).toInt() and 0xff).toChar() })
    private fun ByteBuffer.copy(o: Int, len: Int) = ByteArray(len).also { for (i in 0 until len) it[i] = get(o + i) }

    private fun kids(b: ByteBuffer, start: Int, end: Int): List<Box> {
        val out = ArrayList<Box>()
        var o = start
        while (o + 8 <= end) {
            var size = b.u32(o)
            var hdr = 8
            val t = b.t4(o + 4)
            if (size == 1L) { size = b.u64(o + 8); hdr = 16 } else if (size == 0L) size = (end - o).toLong()
            if (size < hdr || o + size > end) break
            out += Box(t, o, o + hdr, (o + size).toInt())
            o += size.toInt()
        }
        return out
    }

    private fun kid(b: ByteBuffer, parent: Box?, t: String) = parent?.let { p -> kids(b, p.body, p.end).firstOrNull { it.t == t } }
    private fun kidsOf(b: ByteBuffer, parent: Box, t: String) = kids(b, parent.body, parent.end).filter { it.t == t }

    /** Where the top-level moov box is, or null. */
    private fun scanTop(f: RandomAccessFile): Pair<Long, Long>? {
        val len = f.length()
        var o = 0L
        var moov: Pair<Long, Long>? = null
        val head = ByteArray(16)
        while (o + 8 <= len) {
            f.seek(o)
            val n = minOf(16L, len - o).toInt()
            f.readFully(head, 0, n)
            val b = ByteBuffer.wrap(head)
            var size = b.u32(0)
            val t = b.t4(4)
            if (size == 1L) size = b.u64(8) else if (size == 0L) size = len - o
            if (size < 8) return null
            if (t == "moov") moov = o to size
            o += size
        }
        return moov
    }

    private fun parseTrak(b: ByteBuffer, trak: Box): Track? {
        val tkhd = kid(b, trak, "tkhd")
        val mdia = kid(b, trak, "mdia")
        val mdhd = kid(b, mdia, "mdhd")
        val hdlr = kid(b, mdia, "hdlr")
        val stbl = kid(b, kid(b, mdia, "minf"), "stbl")
        if (tkhd == null || mdhd == null || hdlr == null || stbl == null) return null
        val handler = b.t4(hdlr.body + 8)
        val mv = b.u8(mdhd.body) != 0
        val ts = b.u32(mdhd.body + if (mv) 20 else 12)
        val lang = b.u16(mdhd.body + if (mv) 32 else 20)
        val tb = tkhd.body + if (b.u8(tkhd.body) != 0) 12 else 0
        val matrix = b.copy(tb + 40, 36)
        val width = b.u32(tb + 76)
        val height = b.u32(tb + 80)

        var mediaTime = 0L
        kid(b, kid(b, trak, "edts"), "elst")?.let { elst ->
            val v = b.u8(elst.body) != 0
            val n = b.u32(elst.body + 4).toInt()
            var o = elst.body + 8
            for (i in 0 until n) {
                val mt = if (v) b.getInt(o + 8).toLong() * 4294967296L + b.u32(o + 12) else b.getInt(o + 4).toLong()
                if (mt != -1L) { mediaTime = mt; break }
                o += if (v) 20 else 12
            }
        }

        val stsd = kid(b, stbl, "stsd")
        val stsz = kid(b, stbl, "stsz")
        val stts = kid(b, stbl, "stts")
        val stsc = kid(b, stbl, "stsc")
        val stco = kid(b, stbl, "stco")
        val co64 = kid(b, stbl, "co64")
        if (stsd == null || stsz == null || stts == null || stsc == null || (stco == null && co64 == null)) return null
        val codec = b.t4(stsd.body + 12)

        val n = b.u32(stsz.body + 8).toInt()
        val fixed = b.u32(stsz.body + 4).toInt()
        if (n == 0) return null
        val size = IntArray(n) { if (fixed != 0) fixed else b.getInt(stsz.body + 12 + it * 4) }

        val dur = LongArray(n)
        val dts = DoubleArray(n)
        var s = 0
        var t = 0.0
        val sttsCount = b.u32(stts.body + 4).toInt()
        for (e in 0 until sttsCount) {
            val cnt = b.u32(stts.body + 8 + e * 8)
            val d = b.u32(stts.body + 12 + e * 8)
            var k = 0L
            while (k < cnt && s < n) { dur[s] = d; dts[s] = t; t += d; k++; s++ }
        }
        while (s < n) { dts[s] = t; s++ }

        val cto = kid(b, stbl, "ctts")?.let { ctts ->
            val arr = IntArray(n)
            var i = 0
            for (e in 0 until b.u32(ctts.body + 4).toInt()) {
                val cnt = b.u32(ctts.body + 8 + e * 8)
                val v = b.getInt(ctts.body + 12 + e * 8)
                var k = 0L
                while (k < cnt && i < n) { arr[i++] = v; k++ }
            }
            arr
        }

        val sync = kid(b, stbl, "stss")?.let { stss ->
            val arr = BooleanArray(n)
            for (e in 0 until b.u32(stss.body + 4).toInt()) {
                val i = b.u32(stss.body + 8 + e * 4).toInt() - 1
                if (i in 0 until n) arr[i] = true
            }
            arr
        }

        val chunks = if (co64 != null) LongArray(b.u32(co64.body + 4).toInt()) { b.u64(co64.body + 8 + it * 8) }
        else LongArray(b.u32(stco!!.body + 4).toInt()) { b.u32(stco.body + 8 + it * 4) }
        val off = LongArray(n)
        val sc = b.u32(stsc.body + 4).toInt()
        s = 0
        var e = 0
        while (e < sc && s < n) {
            val first = b.u32(stsc.body + 8 + e * 12).toInt()
            val spc = b.u32(stsc.body + 12 + e * 12)
            val next = if (e + 1 < sc) b.u32(stsc.body + 20 + e * 12).toInt() else chunks.size + 1
            var c = first
            while (c < next && s < n) {
                if (c - 1 !in chunks.indices) return null
                var p = chunks[c - 1]
                var k = 0L
                while (k < spc && s < n) { off[s] = p; p += size[s]; s++; k++ }
                c++
            }
            e++
        }
        if (s < n) return null

        return Track(
            handler, ts, lang, matrix, width, height, mediaTime, codec, n, size, dur, dts, cto, sync, off,
            b.copy(hdlr.o, hdlr.end - hdlr.o), b.copy(stsd.o, stsd.end - stsd.o),
        )
    }

    // ---------- writing ----------
    private fun u32s(vararg v: Long) = ByteBuffer.allocate(v.size * 4).apply { v.forEach { putInt(it.toInt()) } }.array()
    private fun u16s(vararg v: Int) = ByteBuffer.allocate(v.size * 2).apply { v.forEach { putShort(it.toShort()) } }.array()
    private fun box(t: String, vararg parts: ByteArray): ByteArray {
        val len = 8 + parts.sumOf { it.size }
        val out = ByteBuffer.allocate(len)
        out.putInt(len)
        t.forEach { out.put(it.code.toByte()) }
        parts.forEach { out.put(it) }
        return out.array()
    }
    private fun full(t: String, ver: Int, flags: Int, vararg parts: ByteArray) =
        box(t, u32s(((ver shl 24) or flags).toLong() and 0xffffffffL), *parts)
    private val IDENTITY = u32s(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000)
    private val FTYP = box("ftyp", "isom".toByteArray(), u32s(0x200), "isomiso2avc1mp41".toByteArray())

    /** Run-length pairs (count, value) of arr[a until b]. */
    private fun rle(get: (Int) -> Long, a: Int, b: Int): List<LongArray> {
        val out = ArrayList<LongArray>()
        for (i in a until b) {
            val v = get(i)
            val l = out.lastOrNull()
            if (l != null && l[1] == v) l[0]++ else out += longArrayOf(1, v)
        }
        return out
    }

    private fun trakBox(T: Track, a: Int, b: Int, id: Int, mvTs: Long, chunkOff: Long, mediaTime: Long): Pair<ByteArray, Long> {
        val n = b - a
        val mediaDur = (T.dts[b - 1] + T.dur[b - 1] - T.dts[a]).toLong()
        val movDur = (mediaDur.toDouble() * mvTs / T.ts).roundToLong()
        val tk = ByteBuffer.allocate(84)
        tk.putInt(0, 3); tk.putInt(12, id); tk.putInt(20, movDur.toInt())
        tk.putShort(36, if (T.handler == "soun") 0x0100 else 0)
        for (i in 0 until 36) tk.put(40 + i, T.matrix[i])
        tk.putInt(76, T.width.toInt()); tk.putInt(80, T.height.toInt())
        val parts = ArrayList<ByteArray>()
        parts += box("tkhd", tk.array())
        if (mediaTime > 0) {
            parts += box("edts", full("elst", 0, 0, u32s(1, movDur), u32s(mediaTime and 0xffffffffL), u32s(0x10000)))
        }

        val stbl = ArrayList<ByteArray>()
        stbl += T.stsd
        val stts = rle({ T.dur[it] }, a, b)
        stbl += full("stts", 0, 0, u32s(stts.size.toLong(), *stts.flatMap { it.toList() }.toLongArray()))
        T.cto?.let { cto ->
            val c = rle({ cto[it].toLong() }, a, b)
            val neg = c.any { it[1] < 0 }
            val body = ByteBuffer.allocate(4 + c.size * 8)
            body.putInt(c.size)
            c.forEach { body.putInt(it[0].toInt()); body.putInt(it[1].toInt()) }
            stbl += full("ctts", if (neg) 1 else 0, 0, body.array())
        }
        T.sync?.let { sync ->
            val idx = (a until b).filter { sync[it] }.map { (it - a + 1).toLong() }
            stbl += full("stss", 0, 0, u32s(idx.size.toLong(), *idx.toLongArray()))
        }
        stbl += full("stsc", 0, 0, u32s(1, 1, n.toLong(), 1))
        val sz = ByteBuffer.allocate(8 + n * 4)
        sz.putInt(0); sz.putInt(n)
        for (i in 0 until n) sz.putInt(T.size[a + i])
        stbl += full("stsz", 0, 0, sz.array())
        stbl += full("stco", 0, 0, u32s(1, chunkOff))

        val mhd = if (T.handler == "soun") full("smhd", 0, 0, ByteArray(4)) else full("vmhd", 0, 1, ByteArray(8))
        val dinf = box("dinf", full("dref", 0, 0, u32s(1), full("url ", 0, 1)))
        val mdia = box(
            "mdia",
            full("mdhd", 0, 0, u32s(0, 0, T.ts, mediaDur), u16s(T.lang, 0)),
            T.hdlr,
            box("minf", mhd, dinf, box("stbl", *stbl.toTypedArray())),
        )
        parts += mdia
        return box("trak", *parts.toTypedArray()) to movDur
    }

    /** Contiguous byte runs of samples [a, b). */
    private fun runs(T: Track, a: Int, b: Int): Pair<List<LongArray>, Long> {
        val out = ArrayList<LongArray>()
        var bytes = 0L
        var s = T.off[a]
        var e = s + T.size[a]
        for (i in a + 1 until b) {
            val o = T.off[i]
            if (o == e) e += T.size[i] else { out += longArrayOf(s, e); bytes += e - s; s = o; e = o + T.size[i] }
        }
        out += longArrayOf(s, e); bytes += e - s
        return out to bytes
    }

    /** Null when the file can't take the fast path (then ffmpeg converts it first). */
    fun prepare(file: File, targetBytes: Long, firstBytes: Long): Mp4Plan? {
        val moovBytes = RandomAccessFile(file, "r").use { f ->
            val (o, size) = scanTop(f) ?: return null
            if (size > 300L * 1024 * 1024) return null
            ByteArray(size.toInt()).also { f.seek(o); f.readFully(it) }
        }
        val b = ByteBuffer.wrap(moovBytes)
        val moov = kids(b, 0, moovBytes.size).firstOrNull() ?: return null
        if (moov.t != "moov" || kid(b, moov, "mvex") != null) return null // fragmented
        val mvhd = kid(b, moov, "mvhd")
        val mvTs = if (mvhd != null) b.u32(mvhd.body + if (b.u8(mvhd.body) != 0) 20 else 12) else 1000L
        var V: Track? = null
        var A: Track? = null
        for (tr in kidsOf(b, moov, "trak")) {
            val T = parseTrak(b, tr) ?: continue
            if (T.handler == "vide" && V == null) V = T
            else if (T.handler == "soun" && A == null) A = T
        }
        val v = V ?: return null
        if (A != null && A.codec != "mp4a" && A.codec != ".mp3") return null // AC3/DTS… → ffmpeg

        // keyframe groups → greedy plan by size
        val keys = ArrayList<Int>()
        for (i in 0 until v.n) if (v.sync == null || v.sync[i]) keys += i
        if (keys.isEmpty() || keys[0] != 0) keys.add(0, 0)
        val vBytes = v.size.sumOf { it.toLong() }
        val aBytes = A?.size?.sumOf { it.toLong() } ?: 0L
        val scale = (vBytes + aBytes).toDouble() / maxOf(1L, vBytes)
        val cuts = arrayListOf(0)
        var acc = 0.0
        for (g in keys.indices) {
            val end = if (g + 1 < keys.size) keys[g + 1] else v.n
            var bytes = 0.0
            for (i in keys[g] until end) bytes += v.size[i]
            bytes *= scale
            val limit = if (cuts.size == 1 && firstBytes > 0) firstBytes else targetBytes
            if (acc > 0 && acc + bytes > limit) { cuts += keys[g]; acc = 0.0 }
            acc += bytes
        }
        val vr = cuts.mapIndexed { k, s -> intArrayOf(s, if (k + 1 < cuts.size) cuts[k + 1] else v.n) }
        fun ptsV(i: Int) = (v.dts[i] + (v.cto?.get(i) ?: 0) - v.mediaTime) / v.ts
        // audio: each sample goes to the part whose video start it falls after (no overlap → gapless)
        val ar = ArrayList<IntArray>()
        if (A != null) {
            var j = 0
            for (k in vr.indices) {
                val until = if (k + 1 < vr.size) ptsV(vr[k + 1][0]) else Double.POSITIVE_INFINITY
                val s = j
                while (j < A.n && (A.dts[j] - A.mediaTime) / A.ts < until) j++
                ar += intArrayOf(s, j)
            }
        }
        val durations = vr.map { (v.dts[it[1] - 1] + v.dur[it[1] - 1] - v.dts[it[0]]) / v.ts }
        val audio = A

        fun build(k: Int): ByteArray {
            val (va, vb) = vr[k].let { it[0] to it[1] }
            val hasA = audio != null && ar[k][1] > ar[k][0]
            val (vRuns, vLen) = runs(v, va, vb)
            val (aRuns, aLen) = if (hasA) runs(audio!!, ar[k][0], ar[k][1]) else emptyList<LongArray>() to 0L
            fun make(vOff: Long, aOff: Long): ByteArray {
                val (tv, movDur) = trakBox(v, va, vb, 1, mvTs, vOff, v.mediaTime)
                val ta = if (hasA) trakBox(audio!!, ar[k][0], ar[k][1], 2, mvTs, aOff, if (k == 0) audio.mediaTime else 0).first else null
                val mvhdB = full(
                    "mvhd", 0, 0, u32s(0, 0, mvTs, movDur, 0x10000), u16s(0x0100), ByteArray(10), IDENTITY, ByteArray(24), u32s(3),
                )
                return if (ta != null) box("moov", mvhdB, tv, ta) else box("moov", mvhdB, tv)
            }
            val len = make(0, 0).size
            val dataStart = (FTYP.size + len + 8).toLong()
            val moovB = make(dataStart, dataStart + vLen)
            val total = dataStart + vLen + aLen
            val out = ByteArray(total.toInt())
            var o = 0
            System.arraycopy(FTYP, 0, out, o, FTYP.size); o += FTYP.size
            System.arraycopy(moovB, 0, out, o, moovB.size); o += moovB.size
            ByteBuffer.wrap(out, o, 8).putInt((8 + vLen + aLen).toInt()).put("mdat".toByteArray()); o += 8
            RandomAccessFile(file, "r").use { f ->
                for (r in vRuns + aRuns) {
                    val n = (r[1] - r[0]).toInt()
                    f.seek(r[0]); f.readFully(out, o, n); o += n
                }
            }
            return out
        }
        return Mp4Plan(v.codec, durations, ::build)
    }
}
