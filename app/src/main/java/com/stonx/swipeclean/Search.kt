package com.stonx.swipeclean

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val searchTimeFmt = SimpleDateFormat("d MMM yyyy", Locale("ar"))
private val Hit = Color(0xFFFE2C55)

private data class Found(val path: String, val note: Note, val score: Int, val marks: Set<Int>)

/** Where a commented file is now. */
private sealed interface Place {
    data class InFeed(val index: Int) : Place
    data class InTrash(val entry: TrashEntry) : Place
    data object Gone : Place
}

private fun FeedState.placeOf(path: String): Place {
    val i = items.indexOfFirst { it.path == path }
    if (i >= 0) return Place.InFeed(i)
    trash.firstOrNull { it.originalPath == path }?.let { return Place.InTrash(it) }
    return Place.Gone
}

/** Same letter whatever its form: أ/إ/آ → ا, ة → ه, ى → ي, no tashkeel or tatweel, lower case. */
private fun fold(c: Char): Char? = when (c) {
    'أ', 'إ', 'آ', 'ٱ' -> 'ا'
    'ة' -> 'ه'
    'ى' -> 'ي'
    'ؤ' -> 'و'
    'ئ' -> 'ي'
    'ـ' -> null
    in 'ً'..'ٟ', 'ٰ' -> null
    else -> c.lowercaseChar()
}

/**
 * Smart match: the query's letters must appear in the comment in the same order.
 * A whole-word or exact-phrase hit ranks first, then tighter and earlier matches.
 * Returns the score (lower is better) and the matched character positions, or null.
 */
internal fun match(text: String, query: String): Pair<Int, Set<Int>>? {
    val q = query.mapNotNull(::fold).filter { !it.isWhitespace() }
    if (q.isEmpty()) return 0 to emptySet()
    // Folded text with a map back to original positions.
    val idx = ArrayList<Int>()
    val t = StringBuilder()
    text.forEachIndexed { i, c -> fold(c)?.let { t.append(it); idx.add(i) } }

    // 1) exact phrase (ignoring spaces in the query) — best.
    val phrase = query.mapNotNull(::fold).joinToString("").trim()
    val at = t.indexOf(phrase)
    if (phrase.isNotEmpty() && at >= 0) {
        val startsWord = at == 0 || t[at - 1].isWhitespace()
        return (if (startsWord) 0 else 100) + at to (at until at + phrase.length).map { idx[it] }.toSet()
    }

    // 2) letters in order: take the tightest window.
    var best: Pair<Int, List<Int>>? = null
    for (start in t.indices) {
        if (t[start] != q[0]) continue
        val pos = ArrayList<Int>(q.size).apply { add(start) }
        var k = 1
        var i = start + 1
        while (k < q.size && i < t.length) {
            if (t[i] == q[k]) { pos.add(i); k++ }
            i++
        }
        if (k < q.size) break // no later start can succeed either
        val span = pos.last() - pos.first()
        if (best == null || span < best.first) best = span to pos
    }
    val (span, pos) = best ?: return null
    return 1000 + span * 10 + pos.first() to pos.map { idx[it] }.toSet()
}

private fun highlighted(text: String, marks: Set<Int>): AnnotatedString = buildAnnotatedString {
    text.forEachIndexed { i, c ->
        if (i in marks) {
            pushStyle(SpanStyle(color = Hit, fontWeight = FontWeight.Bold))
            append(c)
            pop()
        } else {
            append(c)
        }
    }
}

/**
 * Full-screen search over all comments, with the input in the header.
 * Tapping a result jumps the feed to that photo or video.
 */
@Composable
fun BoxScope.CommentSearch(
    state: FeedState,
    visible: Boolean,
    within: CategoryKey? = null,          // only comments on files of this category
    onOpen: ((String) -> Unit)? = null,   // open a file; default: jump in the feed
    onClose: () -> Unit,
) {
    if (visible) BackHandler(onBack = onClose)
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.matchParentSize()) {
        var query by remember { mutableStateOf("") }
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }

        val allowed = remember(within) { within?.let { k -> state.itemsOf(k).map { it.path }.toSet() } }
        val all = state.notes.filterKeys { allowed == null || it in allowed }
            .flatMap { (path, list) -> list.map { path to it } }
        val results = all.mapNotNull { (path, note) ->
            match(note.text, query)?.let { (score, marks) -> Found(path, note, score, marks) }
        }.sortedWith(
            if (query.isBlank()) compareByDescending { it.note.at }
            else compareBy<Found> { it.score }.thenByDescending { it.note.at }
        )

        Column(Modifier.fillMaxSize().background(Color(0xFF101012)).safeDrawingPadding().imePadding()) {
            // ---- header with the input ----
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White)
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                    cursorBrush = SolidColor(Hit),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    decorationBox = { inner ->
                        Row(
                            Modifier.fillMaxWidth().background(Color(0xFF2A2A2E), RoundedCornerShape(22.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Search, null, tint = Color.Gray, modifier = Modifier.size(20.dp))
                            Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                if (query.isEmpty()) Text(within?.let { "ابحث في تعليقات ${it.title}…" } ?: "ابحث في التعليقات…", color = Color.Gray, fontSize = 16.sp)
                                inner()
                            }
                            if (query.isNotEmpty()) {
                                Icon(
                                    Icons.Filled.Close, "مسح", tint = Color.Gray,
                                    modifier = Modifier.size(20.dp).clickable { query = "" },
                                )
                            }
                        }
                    },
                )
            }

            Text(
                when {
                    all.isEmpty() -> ""
                    query.isBlank() -> "كل التعليقات (${all.size})"
                    else -> "${results.size} نتيجة"
                },
                color = Color.Gray, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            when {
                all.isEmpty() -> Empty("ما فيه تعليقات لسه", "اكتب تعليق على أي صورة، وتقدر تدوّر عليه من هنا")
                results.isEmpty() -> Empty("ما لقيت شي", "جرّب حروف أقل أو كلمة ثانية")
                else -> LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(results, key = { it.path + it.note.at }) { r ->
                        val place = state.placeOf(r.path)
                        ResultRow(r, place) {
                            when (place) {
                                is Place.InFeed -> {
                                    onClose()
                                    if (onOpen != null) onOpen(r.path) else state.scrollTo = place.index
                                }
                                is Place.InTrash -> scope.launch {
                                    // Bring it back from the trash, right where the feed is.
                                    state.restoreFromTrash(place.entry)
                                    Toast.makeText(ctx, "رجّعته من السلة", Toast.LENGTH_SHORT).show()
                                    onClose()
                                }
                                Place.Gone -> Toast.makeText(
                                    ctx, "الملف هذا انحذف نهائيًا، بس تعليقه محفوظ", Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Empty(title: String, hint: String) {
    Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Filled.Search, null, tint = Color(0x44FFFFFF), modifier = Modifier.size(52.dp))
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        Text(hint, color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 32.dp, vertical = 4.dp))
    }
}

@Composable
private fun ResultRow(r: Found, place: Place, onClick: () -> Unit) {
    val thumb = when (place) {
        is Place.InFeed -> File(r.path)
        is Place.InTrash -> File(place.entry.trashPath)
        Place.Gone -> null
    }
    val video = (place as? Place.InTrash)?.entry?.isVideo ?: isVideoPath(r.path)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF2A2A2E))) {
            if (thumb != null) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(thumb)
                        .apply { if (video) decoderFactory(VideoFrameDecoder.Factory()) }
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    Icons.Filled.Delete, null, tint = Color(0x66FFFFFF),
                    modifier = Modifier.align(Alignment.Center).size(26.dp),
                )
            }
            if (thumb != null && video) {
                Icon(
                    Icons.Filled.PlayArrow, null, tint = Color.White,
                    modifier = Modifier.align(Alignment.Center).size(22.dp),
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                highlighted(r.note.text, r.marks),
                color = Color.White, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                searchTimeFmt.format(Date(r.note.at)) + " · 📁 " + (File(r.path).parentFile?.name ?: ""),
                color = Color.Gray, fontSize = 12.sp, maxLines = 1,
            )
            when (place) {
                is Place.InTrash -> Text("في السلة · اضغط لاسترجاعه", color = Color(0xFFFFB74D), fontSize = 12.sp)
                Place.Gone -> Text("انحذف نهائيًا", color = Color(0xFFE57373), fontSize = 12.sp)
                else -> Unit
            }
        }
    }
}

private fun isVideoPath(path: String): Boolean =
    path.substringAfterLast('.', "").lowercase() in setOf("mp4", "mkv", "webm", "3gp", "mov", "avi", "m4v")
