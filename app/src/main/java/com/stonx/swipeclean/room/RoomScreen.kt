package com.stonx.swipeclean.room

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import com.stonx.swipeclean.CategoryKey
import com.stonx.swipeclean.FeedState
import java.io.File
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.TextStyle

private val PageBg = Color(0xFF101012)
private val CardBg = Color(0xFF1C1C20)
private val FieldBg = Color(0xFF26262B)
private val Accent = Color(0xFFFE2C55)
private val Ok = Color(0xFF4CAF50)
private val Bad = Color(0xFFE57373)

/** A screen with a play mark in it. */
val RoomIcon = ImageVector.Builder("room", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        addPathNodes("M21,3H3C1.9,3 1,3.9 1,5v12c0,1.1 0.9,2 2,2h5v2h8v-2h5c1.1,0 2,-0.9 2,-2V5C23,3.9 22.1,3 21,3zM21,17H3V5h18V17zM10,7.5v7l6,-3.5z"),
        fill = SolidColor(Color.White),
    ).build()

/**
 * The cinema (formerly the STONX Watch Room server on Termux), built into Farz:
 * your name once, pick a video from "السينما" or "الفيديوهات", start, share the link, go in.
 */
@Composable
fun RoomScreen(state: FeedState) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("farz", Context.MODE_PRIVATE) }
    var name by remember { mutableStateOf(prefs.getString("cinema_name", "").orEmpty()) }
    var editingName by remember { mutableStateOf(name.isBlank()) }
    var movie by remember { mutableStateOf(prefs.getString("cinema_movie", null)?.takeIf { File(it).exists() }) }
    var picking by remember { mutableStateOf(false) }
    var inside by remember { mutableStateOf(false) }
    val link = Room.link

    val ownerUrl = Room.ownerUrl(name)
    if (inside && ownerUrl != null) {
        RoomWeb(ownerUrl) { inside = false }
        return
    }

    Box(Modifier.fillMaxSize().background(PageBg)) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            Row(Modifier.padding(start = 4.dp, top = 12.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("السينما", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 30.sp, modifier = Modifier.weight(1f))
                if (!editingName) {
                    Text(
                        name, color = Color.White, fontSize = 13.sp,
                        modifier = Modifier.clip(CircleShape).background(FieldBg).clickable { editingName = true }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }

            // ---- your name: required, asked once, editable any time ----
            if (editingName) {
                NameCard(name) { n ->
                    name = n
                    prefs.edit().putString("cinema_name", n).apply()
                    editingName = false
                }
                return@Column
            }

            if (!Room.running) {
                Text("الفيلم", color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
                MovieCard(movie, onPick = { picking = true })
                Pill(
                    "تشغيل السينما", if (movie != null) Accent else FieldBg, Modifier.fillMaxWidth().padding(top = 16.dp),
                ) {
                    val m = movie
                    if (m == null) picking = true else Room.start(ctx, m)
                }
                Capacity("السينما على تلفونك تتحمل ${Room.capacity(ctx)} أشخاص", "معاك أنت، حسب قوة تلفونك")
                Hint("تلفونك بيبقى السيرفر: الفيلم بيتعرض من مكانه على التلفون من غير رفع، وصحابك بيتفرجوا من الرابط.")
                return@Column
            }

            // ---- running ----
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(CardBg).padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(Ok))
                    Text("السينما شغالة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
                    // how many are in, out of how many it holds
                    val full = Room.people >= Room.maxPeople
                    Text(
                        "👥 ${Room.people} من ${Room.maxPeople}", color = if (full) Bad else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(CircleShape).background(FieldBg).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Text(
                    if (Room.people >= Room.maxPeople) "السينما مليانة" else "تتحمل ${Room.maxPeople} أشخاص، فاضل ${Room.maxPeople - Room.people}",
                    color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                )
                val pct = Room.moviePct
                val movieLine = when {
                    Room.movieError != null -> "⚠️ " + Room.movieError
                    pct == null || pct < 1.0 -> "تجهيز الفيلم" + (pct?.takeIf { it > 0 }?.let { " ${(it * 100).toInt()}%" } ?: "…")
                    else -> "الفيلم جاهز: " + Room.movieName
                }
                Text(
                    movieLine, color = if (Room.movieError != null) Bad else Color(0xFFE0E0E0), fontSize = 14.sp,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Text("رابط السينما", color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
                val share = Room.shareUrl
                when {
                    share != null -> {
                        Text(
                            share.removePrefix("https://"), color = Color.White, fontSize = 14.sp,
                            style = TextStyle(textDirection = TextDirection.Ltr),
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(FieldBg)
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill("نسخ", FieldBg, Modifier.weight(1f)) {
                                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("cinema", share))
                                Toast.makeText(ctx, "اتنسخ الرابط", Toast.LENGTH_SHORT).show()
                            }
                            Pill("مشاركة", FieldBg, Modifier.weight(1f)) {
                                ctx.startActivity(
                                    Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, share), null)
                                )
                            }
                        }
                    }
                    link is LinkState.Failed -> {
                        Text(link.message, color = Bad, fontSize = 14.sp)
                        Pill("رابط جديد", FieldBg, Modifier.fillMaxWidth().padding(top = 10.dp)) { Room.newLink(ctx) }
                    }
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Accent)
                        Text("جاري تجهيز الرابط…", color = Color(0xFFE0E0E0), fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
                    }
                }
            }

            val canEnter = ownerUrl != null && (Room.movieReady || Room.movieError != null)
            Pill("ادخل السينما", if (canEnter) Accent else FieldBg, Modifier.fillMaxWidth().padding(top = 14.dp)) {
                if (canEnter) inside = true
            }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (link is LinkState.Ready) Pill("رابط جديد", FieldBg, Modifier.weight(1f)) { Room.newLink(ctx) }
                Box(
                    Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(25.dp)).border(1.dp, Bad, RoundedCornerShape(25.dp))
                        .clickable { Room.stop(ctx) },
                    contentAlignment = Alignment.Center,
                ) { Text("إيقاف السينما", color = Bad, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
            }
            Hint("السينما بتفضل شغالة لو قفلت الشاشة أو خرجت من Stonx Reel. صحابك بيكتبوا أسماءهم ويدخلوا من الرابط.")
        }

        MoviePicker(state, picking, onDismiss = { picking = false }) { path ->
            movie = path
            prefs.edit().putString("cinema_movie", path).apply()
            picking = false
        }
    }
}

@Composable
private fun Capacity(title: String, sub: String) {
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(20.dp)).background(CardBg).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("👥", fontSize = 22.sp)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(sub, color = Color.Gray, fontSize = 12.sp)
        }
    }
}

@Composable
private fun NameCard(current: String, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    var error by remember { mutableStateOf(false) }
    fun save() { val n = text.trim(); if (n.isEmpty()) error = true else onSave(n.take(24)) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(CardBg).padding(20.dp)) {
        Text("اسمك في السينما", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text("صحابك هيشوفوه في الشات. بتكتبه مرة واحدة، وتقدر تغيّره في أي وقت.", color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 14.dp))
        BasicTextField(
            value = text,
            onValueChange = { text = it.take(24); error = false },
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
            cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            decorationBox = { inner ->
                Box(
                    Modifier.fillMaxWidth().background(FieldBg, RoundedCornerShape(26.dp))
                        .border(1.dp, if (error) Bad else Color.Transparent, RoundedCornerShape(26.dp))
                        .padding(horizontal = 20.dp, vertical = 15.dp),
                ) {
                    if (text.isEmpty()) Text("اسمك", color = Color.Gray, fontSize = 16.sp)
                    inner()
                }
            },
        )
        if (error) Text("لازم تكتب اسمك", color = Bad, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp, top = 6.dp))
        Pill("حفظ", Accent, Modifier.fillMaxWidth().padding(top = 14.dp)) { save() }
    }
}

@Composable
private fun MovieCard(path: String?, onPick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(CardBg).clickable(onClick = onPick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 96.dp, height = 64.dp).clip(RoundedCornerShape(14.dp)).background(FieldBg), contentAlignment = Alignment.Center) {
            if (path != null) AsyncImage(File(path), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(RoomIcon, null, tint = Color.Gray, modifier = Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                path?.let { File(it).nameWithoutExtension } ?: "اختار الفيلم", color = Color.White, fontSize = 15.sp,
                fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(if (path != null) "اضغط للتغيير" else "من السينما أو الفيديوهات", color = Color.Gray, fontSize = 12.sp)
        }
    }
}

/** Like the comments panel: two category previews (السينما, الفيديوهات), then that category's videos. */
@Composable
private fun BoxScope.MoviePicker(state: FeedState, visible: Boolean, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf<CategoryKey?>(null) }
    if (visible) BackHandler { if (open != null) open = null else onDismiss() }
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.matchParentSize()) {
        Box(Modifier.fillMaxSize().background(Color(0x88000000)).clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss))
    }
    AnimatedVisibility(
        visible, enter = slideInVertically { it }, exit = slideOutVertically { it },
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 600.dp)
                .background(Color(0xFF161618), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .clickable(remember { MutableInteractionSource() }, null) {}
                .navigationBarsPadding().padding(bottom = 12.dp),
        ) {
            Box(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                Text(
                    open?.title ?: "اختار الفيلم", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.Center),
                )
                if (open != null) Text(
                    "رجوع", color = Color.Gray, fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp).clickable { open = null },
                )
            }
            val key = open
            if (key == null) {
                Row(Modifier.padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (k in listOf(CategoryKey.Cinema, CategoryKey.Videos)) {
                        val list = state.itemsOf(k)
                        Column(Modifier.weight(1f).clickable { open = k }) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(22.dp)).background(FieldBg),
                                contentAlignment = Alignment.Center,
                            ) {
                                val first = list.firstOrNull()
                                if (first != null) AsyncImage(File(first.path), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                else Icon(RoomIcon, null, tint = Color.Gray, modifier = Modifier.size(36.dp))
                            }
                            Text(k.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
                            Text("${list.size}", color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            } else {
                val list = state.itemsOf(key)
                if (list.isEmpty()) {
                    Text(
                        if (key == CategoryKey.Cinema) "السينما فاضية. انقل فيديوهات لها من زر النقل في السكرول." else "ما فيه فيديوهات",
                        color = Color.Gray, fontSize = 14.sp, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp),
                    )
                } else LazyVerticalGrid(
                    GridCells.Fixed(3),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(list, key = { it.path }) { item ->
                        AsyncImage(
                            File(item.path), null, contentScale = ContentScale.Crop,
                            modifier = Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(FieldBg)
                                .clickable { open = null; onPick(item.path) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp))
}

@Composable
private fun Pill(label: String, bg: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(50.dp).clip(RoundedCornerShape(25.dp)).background(bg).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
}

/** The room page inside Farz: file picking for the upload and full-screen video both work. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun RoomWeb(url: String, onClose: () -> Unit) {
    val activity = LocalContext.current as? android.app.Activity
    var web by remember { mutableStateOf<WebView?>(null) }
    var fullView by remember { mutableStateOf<View?>(null) }
    var fullCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var pending by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        pending?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        pending = null
    }

    BackHandler {
        when {
            fullView != null -> fullCallback?.onCustomViewHidden()
            web?.canGoBack() == true -> web?.goBack()
            else -> onClose()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            web?.destroy()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            factory = { c ->
                WebView(c).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webViewClient = WebViewClient()
                    webChromeClient = object : WebChromeClient() {
                        override fun onShowFileChooser(view: WebView?, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                            pending?.onReceiveValue(null)
                            pending = cb
                            return runCatching { pick.launch(params.createIntent()); true }.getOrElse { pending = null; false }
                        }
                        // Inside Farz the page can't turn the screen itself, so full screen = landscape here.
                        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                            fullView = view; fullCallback = callback
                            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                        }
                        override fun onHideCustomView() {
                            fullView = null; fullCallback = null
                            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                        }
                    }
                    loadUrl(url)
                    web = this
                }
            },
        )
        fullView?.let { v ->
            AndroidView(modifier = Modifier.fillMaxSize().background(Color.Black), factory = { v })
        }
    }
}
