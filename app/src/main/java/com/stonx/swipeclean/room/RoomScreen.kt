package com.stonx.swipeclean.room

import android.annotation.SuppressLint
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
 * The watch room (formerly the STONX Watch Room server on Termux), built into Farz:
 * one tap starts the server and a public link; the room itself opens right here.
 */
@Composable
fun RoomScreen() {
    val ctx = LocalContext.current
    var inside by remember { mutableStateOf(false) }
    val link = Room.link

    if (inside && link is LinkState.Ready) {
        RoomWeb(link.url) { inside = false }
        return
    }

    Column(
        Modifier.fillMaxSize().background(PageBg).safeDrawingPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Text(
            "غرفة المشاهدة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 30.sp,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 14.dp),
        )

        if (!Room.running) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(CardBg).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(72.dp).clip(CircleShape).background(Accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(RoomIcon, null, tint = Accent, modifier = Modifier.size(36.dp))
                }
                Text(
                    "اتفرج مع صحابك في نفس الوقت", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Text(
                    "تلفونك بيبقى السيرفر: شغّل الغرفة، ابعت الرابط لصحابك، ارفع الفيلم مرة واحدة والكل يتفرج مع بعض ويتكلم في الشات.",
                    color = Color.Gray, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp),
                )
                Pill("تشغيل الغرفة", Accent, Modifier.fillMaxWidth().padding(top = 22.dp)) { Room.start(ctx) }
            }
            Hint("الفيلم بيتخزن على تلفونك بس، وبيتمسح لوحده أول ما توقف الغرفة.")
            return@Column
        }

        // ---- running ----
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(CardBg).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(Ok))
                Text("الغرفة شغالة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp))
            }
            Text("رابط الغرفة", color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
            when (link) {
                is LinkState.Ready -> {
                    Text(
                        link.url.removePrefix("https://"), color = Color.White, fontSize = 15.sp,
                        style = TextStyle(textDirection = TextDirection.Ltr),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(FieldBg)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Pill("نسخ", FieldBg, Modifier.weight(1f)) {
                            ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("room", link.url))
                            Toast.makeText(ctx, "اتنسخ الرابط", Toast.LENGTH_SHORT).show()
                        }
                        Pill("مشاركة", FieldBg, Modifier.weight(1f)) {
                            ctx.startActivity(
                                Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link.url), null)
                            )
                        }
                    }
                }
                is LinkState.Failed -> {
                    Text(link.message, color = Bad, fontSize = 14.sp)
                    Pill("رابط جديد", FieldBg, Modifier.fillMaxWidth().padding(top = 10.dp)) { Room.newLink(ctx) }
                }
                else -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Accent)
                    Text("جاري تجهيز الرابط…", color = Color(0xFFE0E0E0), fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
                }
            }
        }

        Pill(
            "ادخل الغرفة", if (link is LinkState.Ready) Accent else FieldBg,
            Modifier.fillMaxWidth().padding(top = 14.dp),
        ) { if (link is LinkState.Ready) inside = true }

        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (link is LinkState.Ready) Pill("رابط جديد", FieldBg, Modifier.weight(1f)) { Room.newLink(ctx) }
            Box(
                Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(25.dp)).border(1.dp, Bad, RoundedCornerShape(25.dp))
                    .clickable { Room.stop(ctx) },
                contentAlignment = Alignment.Center,
            ) { Text("إيقاف الغرفة", color = Bad, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        }
        Hint("الغرفة بتفضل شغالة لو قفلت الشاشة أو خرجت من فرز. سرعة الرفع عندك = عدد المتفرجين × جودة الفيلم، فالواي فاي أحسن.")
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
    DisposableEffect(Unit) { onDispose { web?.destroy() } }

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
                        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                            fullView = view; fullCallback = callback
                        }
                        override fun onHideCustomView() { fullView = null; fullCallback = null }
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
