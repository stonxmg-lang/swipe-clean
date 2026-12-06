package com.stonx.swipeclean

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder

class App : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        Downloads.initEngine(this) // unpacks the downloader in the background
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components { add(VideoFrameDecoder.Factory()) }
            .crossfade(true)
            .build()
}

class MainActivity : ComponentActivity() {
    /** A link shared to Farz, or a tap on a download notification: opens the download page. */
    private val incoming = mutableStateOf<Incoming?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
        Downloads.restore(this) // downloads left unfinished last time carry on
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Root(incoming)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND -> incoming.value = Incoming(intent.getStringExtra(Intent.EXTRA_TEXT))
            ACTION_OPEN_DOWNLOADS -> incoming.value = Incoming(null)
            ACTION_OPEN_ROOM -> incoming.value = Incoming(null, room = true)
        }
    }

    companion object {
        const val ACTION_OPEN_DOWNLOADS = "com.stonx.swipeclean.OPEN_DOWNLOADS"
        const val ACTION_OPEN_ROOM = "com.stonx.swipeclean.OPEN_ROOM"
    }
}

/** Something that should open the download page; [text] may hold links to fill in. */
class Incoming(val text: String?, val room: Boolean = false)

private sealed interface Screen {
    data object Feed : Screen
    data object Trash : Screen
    data object Categories : Screen
    data object Vault : Screen
    data class Grid(val key: CategoryKey) : Screen
    data object Download : Screen
    data object Room : Screen
}

@Composable
private fun Root(incoming: androidx.compose.runtime.MutableState<Incoming?>) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Environment.isExternalStorageManager()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = Environment.isExternalStorageManager()
    }
    UpdateCheck()

    if (!granted) {
        PermissionScreen {
            ctx.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${ctx.packageName}"),
                )
            )
        }
        return
    }

    val state = remember { FeedState(MediaRepo(ctx.applicationContext)) }
    LaunchedEffect(Unit) { state.load() }
    // Hoisted so the feed keeps its place while the trash screen is open.
    val pager = rememberPagerState { state.items.size }
    var screen by remember { mutableStateOf<Screen>(Screen.Feed) }
    val back = { screen = if (screen is Screen.Grid || screen is Screen.Vault) Screen.Categories else Screen.Feed }
    var shared by remember { mutableStateOf<String?>(null) }

    // A shared link or a download notification: go to the download page.
    LaunchedEffect(incoming.value) {
        incoming.value?.let {
            shared = it.text
            screen = if (it.room) Screen.Room else Screen.Download
            incoming.value = null
        }
    }
    // Finished downloads show up in the feed (and the "التنزيلات" category) right away.
    DisposableEffect(state) {
        Downloads.onSaved = { path, isVideo -> state.addFile(path, isVideo) }
        onDispose { Downloads.onSaved = null }
    }
    fun openFile(path: String) {
        val ext = path.substringAfterLast('.').lowercase()
        if (ext in setOf("mp3", "m4a", "opus", "ogg", "wav", "aac", "flac")) {
            openExternally(ctx, path) // audio is not part of the feed
        } else {
            state.openCategory(CategoryKey.All, path)
            screen = Screen.Feed
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (val sc = screen) {
            Screen.Feed -> FeedScreen(
                state, pager,
                openTrash = { screen = Screen.Trash },
                openCategories = { screen = Screen.Categories },
                openDownload = { shared = null; screen = Screen.Download },
                openRoom = { screen = Screen.Room },
                // Back from a category's feed: to that category's grid (the feed goes back to "All").
                backFromCategory = {
                    val key = state.filter
                    state.showAll()
                    screen = Screen.Grid(key)
                },
            )
            Screen.Trash -> {
                BackHandler(onBack = back)
                TrashScreen(state, onBack = back)
            }
            Screen.Categories -> {
                BackHandler(onBack = back)
                CategoriesScreen(
                    state,
                    open = { screen = Screen.Grid(it) },
                    openFile = { path ->
                        state.openCategory(CategoryKey.All, path)
                        screen = Screen.Feed
                    },
                    openVault = { screen = Screen.Vault },
                )
            }
            Screen.Vault -> {
                BackHandler(onBack = back)
                VaultScreen(state, onBack = back)
            }
            Screen.Download -> {
                BackHandler(onBack = back)
                DownloadScreen(shared, onOpenFile = ::openFile)
            }
            Screen.Room -> {
                BackHandler(onBack = back)
                com.stonx.swipeclean.room.RoomScreen(state)
            }
            is Screen.Grid -> {
                BackHandler(onBack = back)
                CategoryGridScreen(state, sc.key) { path ->
                    state.openCategory(sc.key, path)
                    screen = Screen.Feed
                }
            }
        }
        BatchProgressOverlay(state.batchProgress)
    }
}

@Composable
private fun BatchProgressOverlay(progress: FeedState.BatchProgress?) {
    val p = progress ?: return
    val ctx = LocalContext.current
    val smoothFraction by animateFloatAsState(
        targetValue = p.fraction,
        animationSpec = tween(durationMillis = 140),
        label = "batchProgress",
    )
    val pct = (smoothFraction * 100).toInt()
    BackHandler {}
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable(remember { MutableInteractionSource() }, null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF1A1A1E))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(p.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            LinearProgressIndicator(
                progress = { smoothFraction },
                color = Color(0xFFFE2C55),
                trackColor = Color(0xFF2D2D33),
                modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${p.doneFiles} / ${p.totalFiles} ملف", color = Color(0xFFB5B7C0), fontSize = 13.sp)
                Text(
                    if (p.totalBytes > 0L) {
                        "${Formatter.formatShortFileSize(ctx, p.doneBytes)} / ${Formatter.formatShortFileSize(ctx, p.totalBytes)} · $pct%"
                    } else {
                        "$pct%"
                    },
                    color = Color(0xFFB5B7C0),
                    fontSize = 13.sp,
                )
            }
        }
    }
}

/** Opens a file (audio) in another app. */
private fun openExternally(ctx: android.content.Context, path: String) {
    val file = java.io.File(path)
    val uri = androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "audio/*"
    runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }.onFailure { android.widget.Toast.makeText(ctx, "ما فيه تطبيق يشغّل الملف هذا", android.widget.Toast.LENGTH_SHORT).show() }
}

@Composable
private fun PermissionScreen(onGrant: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Stonx Reel", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(16.dp))
        Text(
            "عشان أقدر أعرض صورك وفيديوهاتك وأنقل اللي ما تبيه للسلة، " +
                "فعّل صلاحية «الوصول إلى كل الملفات» للتطبيق.",
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onGrant) { Text("منح الصلاحية") }
    }
}
