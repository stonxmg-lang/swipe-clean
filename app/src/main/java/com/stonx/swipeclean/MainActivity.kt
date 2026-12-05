package com.stonx.swipeclean

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder

class App : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components { add(VideoFrameDecoder.Factory()) }
            .crossfade(true)
            .build()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Root()
                }
            }
        }
    }
}

private sealed interface Screen {
    data object Feed : Screen
    data object Trash : Screen
    data object Categories : Screen
    data class Grid(val key: CategoryKey) : Screen
}

@Composable
private fun Root() {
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
    val back = { screen = if (screen is Screen.Grid) Screen.Categories else Screen.Feed }

    when (val sc = screen) {
        Screen.Feed -> FeedScreen(
            state, pager,
            openTrash = { screen = Screen.Trash },
            openCategories = { screen = Screen.Categories },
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
            CategoriesScreen(state, open = { screen = Screen.Grid(it) }, openFile = { path ->
                state.openCategory(CategoryKey.All, path)
                screen = Screen.Feed
            })
        }
        is Screen.Grid -> {
            BackHandler(onBack = back)
            CategoryGridScreen(state, sc.key) { path ->
                state.openCategory(sc.key, path)
                screen = Screen.Feed
            }
        }
    }
}

@Composable
private fun PermissionScreen(onGrant: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("فرز", style = MaterialTheme.typography.displaySmall)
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
