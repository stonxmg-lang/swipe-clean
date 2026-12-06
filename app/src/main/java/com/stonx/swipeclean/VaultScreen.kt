package com.stonx.swipeclean

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.text.format.Formatter
import android.view.TextureView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private val VaultBg = Color(0xFF101012)
private val VaultCard = Color(0xFF1C1C20)
private val VaultField = Color(0xFF26262B)
private val VaultAccent = Color(0xFFFE2C55)
private const val MIN_VAULT_PASSWORD = 8

/**
 * Private vault screen:
 * - Blocks screenshots and screen recording strictly via FLAG_SECURE + recents thumbnail block.
 * - Auto-locks whenever the app goes to background (ON_STOP).
 * - First run requires choosing a custom password (>= 8 chars, digits/letters).
 * - Subsequent opens try device biometrics / screen lock automatically, falling back to the password.
 */
@Composable
fun VaultScreen(state: FeedState, onBack: () -> Unit) {
    SecureWindowEffect()

    var hasPassword by remember { mutableStateOf(state.hasVaultPassword()) }
    var unlocked by remember { mutableStateOf(false) }

    // Re-lock immediately if the user leaves the app or locks the screen.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        unlocked = false
    }

    if (!hasPassword) {
        VaultSetupScreen(
            onBack = onBack,
            onCreated = { pw ->
                state.setVaultPassword(pw)
                hasPassword = true
                unlocked = true
            },
        )
        return
    }

    if (!unlocked) {
        VaultAuthScreen(
            onBack = onBack,
            verifyPassword = { state.verifyVaultPassword(it) },
            onUnlocked = { unlocked = true },
        )
        return
    }

    VaultContent(state, onBack = onBack)
}

/**
 * Prevents screenshots, screen recording (including third-party / paid recorders via MediaProjection),
 * and recent-apps preview thumbnails while inside any part of the private vault.
 */
@Composable
private fun SecureWindowEffect() {
    val activity = LocalContext.current as? Activity ?: return
    DisposableEffect(activity) {
        val win = activity.window
        val hadSecure = (win.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        win.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(false)
        }
        onDispose {
            if (!hadSecure) win.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.setRecentsScreenshotEnabled(true)
            }
        }
    }
}

private enum class DeviceAuthKind { Biometric, DeviceLock, None }

private fun detectDeviceAuth(ctx: Context): DeviceAuthKind {
    val bm = ctx.getSystemService(BiometricManager::class.java)
    val bio = bm?.canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK,
    )
    if (bio == BiometricManager.BIOMETRIC_SUCCESS) return DeviceAuthKind.Biometric
    val km = ctx.getSystemService(KeyguardManager::class.java)
    if (km?.isDeviceSecure == true) return DeviceAuthKind.DeviceLock
    return DeviceAuthKind.None
}

private fun launchSystemAuth(
    ctx: Context,
    kind: DeviceAuthKind,
    cancel: CancellationSignal,
    onSuccess: () -> Unit,
    onFallbackPassword: () -> Unit,
) {
    val executor = ContextCompat.getMainExecutor(ctx)
    val builder = BiometricPrompt.Builder(ctx)
        .setTitle("فتح الخزانة الخاصة")
        .setSubtitle(
            if (kind == DeviceAuthKind.Biometric) "استخدم البصمة أو افتح بكلمة المرور"
            else "أكّد قفل الشاشة للدخول",
        )
    if (kind == DeviceAuthKind.Biometric) {
        builder.setAllowedAuthenticators(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK,
        )
        builder.setNegativeButton("كلمة المرور", executor) { _, _ -> onFallbackPassword() }
    } else {
        builder.setAllowedAuthenticators(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        )
    }

    runCatching {
        builder.build().authenticate(
            cancel,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    // Failed attempts lockout, user cancel, or negative button -> show custom password input.
                    onFallbackPassword()
                }
            },
        )
    }.onFailure { onFallbackPassword() }
}

@Composable
private fun VaultSetupScreen(onBack: () -> Unit, onCreated: (String) -> Unit) {
    var pass by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        when {
            pass.length < MIN_VAULT_PASSWORD -> error = "كلمة المرور لازم تكون $MIN_VAULT_PASSWORD خانات على الأقل"
            pass != confirm -> error = "كلمتا المرور مش متطابقتين"
            else -> onCreated(pass)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(VaultBg)
            .safeDrawingPadding()
            .imePadding()
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White) }
            Text("إعداد الخزانة الخاصة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(VaultAccent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Lock, null, tint = VaultAccent, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text("أنشئ كلمة مرور للخزانة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
            Spacer(Modifier.height(8.dp))
            Text(
                "كلمة المرور لا تقل عن 8 خانات (أرقام أو حروف)، وهتُطلب لما البصمة ما تكونش متفعلة أو تفشل.",
                color = Color.Gray,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            VaultPasswordField(
                value = pass,
                onValueChange = { pass = it; error = null },
                label = "كلمة المرور (${pass.length}/$MIN_VAULT_PASSWORD+)",
                visible = showPass,
                onToggleVisible = { showPass = !showPass },
                imeAction = ImeAction.Next,
                onDone = {},
            )
            Spacer(Modifier.height(12.dp))
            VaultPasswordField(
                value = confirm,
                onValueChange = { confirm = it; error = null },
                label = "تأكيد كلمة المرور",
                visible = showPass,
                onToggleVisible = { showPass = !showPass },
                imeAction = ImeAction.Done,
                onDone = { submit() },
            )
            error?.let {
                Text(it, color = Color(0xFFFF6B78), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { submit() },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = VaultAccent),
            ) {
                Text("حفظ وفتح الخزانة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
        }
    }
}

@Composable
private fun VaultAuthScreen(
    onBack: () -> Unit,
    verifyPassword: (String) -> Boolean,
    onUnlocked: () -> Unit,
) {
    val ctx = LocalContext.current
    val authKind = remember { detectDeviceAuth(ctx) }
    var showPasswordForm by remember { mutableStateOf(authKind == DeviceAuthKind.None) }
    var bioTrigger by remember { mutableStateOf(0) }
    var pass by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    if (authKind != DeviceAuthKind.None && !showPasswordForm) {
        DisposableEffect(bioTrigger) {
            val cancel = CancellationSignal()
            launchSystemAuth(
                ctx = ctx,
                kind = authKind,
                cancel = cancel,
                onSuccess = onUnlocked,
                onFallbackPassword = { showPasswordForm = true },
            )
            onDispose { cancel.cancel() }
        }
    }

    fun tryUnlock() {
        if (verifyPassword(pass)) {
            onUnlocked()
        } else {
            error = "كلمة المرور غير صحيحة"
            pass = ""
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(VaultBg)
            .safeDrawingPadding()
            .imePadding()
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White) }
            Text("الخزانة الخاصة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(VaultField),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Lock, null, tint = VaultAccent, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(
                if (showPasswordForm) "أدخل كلمة مرور الخزانة" else "في انتظار البصمة…",
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 21.sp,
            )
            Spacer(Modifier.height(8.dp))
            if (showPasswordForm) {
                Text(
                    "اكتب كلمة المرور الخاصة بالخزانة لفتح ملفاتك المخفية.",
                    color = Color.Gray, fontSize = 13.sp, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                VaultPasswordField(
                    value = pass,
                    onValueChange = { pass = it; error = null },
                    label = "كلمة المرور",
                    visible = showPass,
                    onToggleVisible = { showPass = !showPass },
                    imeAction = ImeAction.Done,
                    onDone = { tryUnlock() },
                )
                error?.let {
                    Text(it, color = Color(0xFFFF6B78), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = { tryUnlock() },
                    enabled = pass.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = VaultAccent),
                ) {
                    Text("فتح الخزانة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                if (authKind != DeviceAuthKind.None) {
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = {
                        error = null
                        showPasswordForm = false
                        bioTrigger++
                    }) {
                        Text(
                            if (authKind == DeviceAuthKind.Biometric) "المحاولة بالبصمة" else "فتح بقفل الشاشة",
                            color = Color(0xFFD0D4DD),
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(16.dp))
                TextButton(onClick = { showPasswordForm = true }) {
                    Text("إدخال كلمة المرور", color = VaultAccent)
                }
            }
        }
    }
}

@Composable
private fun VaultPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    imeAction: ImeAction,
    onDone: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        trailingIcon = {
            TextButton(onClick = onToggleVisible) {
                Text(if (visible) "إخفاء" else "إظهار", color = Color.Gray, fontSize = 12.sp)
            }
        },
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedContainerColor = VaultCard,
            unfocusedContainerColor = VaultCard,
            focusedBorderColor = VaultAccent,
            unfocusedBorderColor = VaultField,
            focusedLabelColor = VaultAccent,
            unfocusedLabelColor = Color.Gray,
            cursorColor = VaultAccent,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VaultContent(state: FeedState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var viewerIndex by remember { mutableStateOf<Int?>(null) }
    var pickingToAdd by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var confirmDelete by remember { mutableStateOf<List<VaultEntry>?>(null) }
    var busy by remember { mutableStateOf(false) }

    val selecting = selected.isNotEmpty()

    if (settingsOpen) {
        BackHandler { settingsOpen = false }
        VaultSettingsScreen(state, onBack = { settingsOpen = false })
        return
    }

    viewerIndex?.let { start ->
        if (state.vault.isNotEmpty()) {
            BackHandler { viewerIndex = null }
            VaultViewer(
                entries = state.vault,
                startIndex = start.coerceIn(0, state.vault.lastIndex),
                onClose = { viewerIndex = null },
                onRestore = { entry ->
                    scope.launch {
                        val ok = state.restoreFromVault(entry)
                        Toast.makeText(
                            ctx,
                            if (ok) "تم إخراج الملف للمعرض" else "تعذّر إخراج الملف",
                            Toast.LENGTH_SHORT,
                        ).show()
                        if (state.vault.isEmpty()) viewerIndex = null
                    }
                },
                onDelete = { entry -> confirmDelete = listOf(entry) },
            )
            confirmDelete?.let { targets ->
                VaultDeleteDialog(
                    count = targets.size,
                    onDismiss = { confirmDelete = null },
                    onConfirm = {
                        confirmDelete = null
                        scope.launch {
                            val n = state.deleteFromVaultForever(targets)
                            selected.clear()
                            Toast.makeText(ctx, "انحذف $n ملف نهائيًا", Toast.LENGTH_SHORT).show()
                            if (state.vault.isEmpty()) viewerIndex = null
                        }
                    },
                )
            }
            return
        } else {
            viewerIndex = null
        }
    }

    if (pickingToAdd) {
        BackHandler { if (!busy) pickingToAdd = false }
        VaultPickerScreen(
            all = state.all,
            busy = busy,
            onBack = { if (!busy) pickingToAdd = false },
            onAdd = { chosen ->
                busy = true
                scope.launch {
                    val count = state.moveBatchToVault(chosen)
                    busy = false
                    pickingToAdd = false
                    Toast.makeText(
                        ctx,
                        if (count > 0) "اتنقل $count ملف للخزانة الخاصة" else "تعذّر نقل الملفات",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
        )
        return
    }

    if (selecting) {
        BackHandler { selected.clear() }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(VaultBg)
            .safeDrawingPadding()
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (selecting) selected.clear() else onBack() }) {
                Icon(
                    if (selecting) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                    "رجوع",
                    tint = Color.White,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    if (selecting) "محدد: ${selected.size}" else "الخزانة الخاصة (${state.vault.size})",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                )
                Text(
                    Formatter.formatShortFileSize(ctx, state.vaultSize) + " · مخفية عن المعرض",
                    color = Color.Gray,
                    fontSize = 12.sp,
                )
            }
            if (!selecting) {
                IconButton(
                    onClick = { pickingToAdd = true },
                    modifier = Modifier.size(42.dp).clip(CircleShape).background(VaultField),
                ) {
                    Icon(Icons.Filled.Add, "إضافة ملفات للخزانة", tint = Color.White)
                }
                Spacer(Modifier.width(8.dp))
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.size(42.dp).clip(CircleShape).background(VaultField),
                    ) {
                        Icon(Icons.Filled.MoreVert, "خيارات الخزانة", tint = Color.White)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("الإعدادات") },
                            leadingIcon = { Icon(Icons.Filled.Settings, null) },
                            onClick = { menuOpen = false; settingsOpen = true },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (state.vault.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Filled.Lock, null, tint = Color(0x44FFFFFF), modifier = Modifier.size(56.dp))
                Spacer(Modifier.height(14.dp))
                Text("الخزانة الخاصة فاضية", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    "انقل أي صورة أو فيديو من زر النقل في السكرول، أو أضف ملفات من هنا. الملفات هنا بتختفي عن المعرض بالكامل.",
                    color = Color.Gray,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { pickingToAdd = true },
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = VaultAccent),
                ) {
                    Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("إضافة صور أو فيديوهات", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(state.vault.indices.toList(), key = { idx -> state.vault[idx].trashPath }) { idx ->
                    val e = state.vault[idx]
                    val isSel = e.trashPath in selected
                    Box(
                        Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(VaultCard)
                            .then(if (isSel) Modifier.border(2.dp, VaultAccent, RoundedCornerShape(8.dp)) else Modifier)
                            .combinedClickable(
                                onClick = {
                                    if (selecting) {
                                        if (isSel) selected.remove(e.trashPath) else selected.add(e.trashPath)
                                    } else {
                                        viewerIndex = idx
                                    }
                                },
                                onLongClick = {
                                    if (!isSel) selected.add(e.trashPath)
                                },
                            ),
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(ctx)
                                .data(File(e.trashPath))
                                .apply { if (e.isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                                .build(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (e.isVideo) {
                            Icon(
                                Icons.Filled.PlayArrow, null, tint = Color.White,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(20.dp)
                                    .background(Color(0x88000000), CircleShape),
                            )
                        }
                        if (selecting) {
                            Box(
                                Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (isSel) VaultAccent else Color(0x88000000))
                                    .border(1.5.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSel) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }

            if (selecting) {
                val chosenEntries = state.vault.filter { it.trashPath in selected }
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val n = state.restoreBatchFromVault(chosenEntries)
                                selected.clear()
                                Toast.makeText(ctx, "خرج $n ملف للمعرض", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("إخراج للمعرض", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { confirmDelete = chosenEntries },
                        modifier = Modifier.weight(1f).height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935)),
                    ) {
                        Text("حذف نهائي", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    confirmDelete?.let { targets ->
        VaultDeleteDialog(
            count = targets.size,
            onDismiss = { confirmDelete = null },
            onConfirm = {
                confirmDelete = null
                scope.launch {
                    val n = state.deleteFromVaultForever(targets)
                    selected.clear()
                    Toast.makeText(ctx, "انحذف $n ملف نهائيًا", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}

@Composable
private fun VaultSettingsScreen(state: FeedState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var changingPassword by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(VaultBg)
            .safeDrawingPadding()
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White)
            }
            Text("إعدادات الخزانة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(VaultCard)
                    .clickable { state.setVaultShownInMove(!state.showVaultInMove) }
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        "إظهار الخزانة الخاصة عند النقل",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "لما تقفلها، الخزانة مش هتظهر ضمن الفئات عند الضغط على نقل، وتقدر تضيف لها من جوه الخزانة بس.",
                        color = Color.Gray,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = state.showVaultInMove,
                    onCheckedChange = { state.setVaultShownInMove(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = VaultAccent,
                    ),
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(VaultCard)
                    .clickable { changingPassword = true }
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Lock, null, tint = VaultAccent, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text("تغيير كلمة المرور", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("تحديث كلمة المرور الخاصة بالخزانة (8 خانات على الأقل)", color = Color.Gray, fontSize = 12.sp)
                }
            }
        }
    }

    if (changingPassword) {
        ChangeVaultPasswordDialog(
            verifyCurrent = { state.verifyVaultPassword(it) },
            onDismiss = { changingPassword = false },
            onSave = { newPass ->
                state.setVaultPassword(newPass)
                changingPassword = false
                Toast.makeText(ctx, "تم تغيير كلمة المرور", Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@Composable
private fun ChangeVaultPasswordDialog(
    verifyCurrent: (String) -> Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        when {
            !verifyCurrent(current) -> error = "كلمة المرور الحالية غير صحيحة"
            next.length < MIN_VAULT_PASSWORD -> error = "كلمة المرور الجديدة لازم تكون $MIN_VAULT_PASSWORD خانات على الأقل"
            next != confirm -> error = "كلمتا المرور مش متطابقتين"
            else -> onSave(next)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = VaultCard,
        title = { Text("تغيير كلمة المرور", color = Color.White, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultPasswordField(
                    value = current,
                    onValueChange = { current = it; error = null },
                    label = "كلمة المرور الحالية",
                    visible = showPass,
                    onToggleVisible = { showPass = !showPass },
                    imeAction = ImeAction.Next,
                    onDone = {},
                )
                VaultPasswordField(
                    value = next,
                    onValueChange = { next = it; error = null },
                    label = "الجديدة (${next.length}/$MIN_VAULT_PASSWORD+)",
                    visible = showPass,
                    onToggleVisible = { showPass = !showPass },
                    imeAction = ImeAction.Next,
                    onDone = {},
                )
                VaultPasswordField(
                    value = confirm,
                    onValueChange = { confirm = it; error = null },
                    label = "تأكيد الجديدة",
                    visible = showPass,
                    onToggleVisible = { showPass = !showPass },
                    imeAction = ImeAction.Done,
                    onDone = { submit() },
                )
                error?.let { Text(it, color = Color(0xFFFF6B78), fontSize = 12.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) {
                Text("حفظ", color = VaultAccent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء", color = Color.Gray) }
        },
    )
}

@Composable
private fun VaultDeleteDialog(count: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (count == 1) "حذف الملف نهائيًا؟" else "حذف $count ملف نهائيًا؟") },
        text = { Text("هينحذف من الخزانة والجهاز نهائيًا ومش هتقدر ترجّعه.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("حذف نهائي", color = Color(0xFFE53935)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun VaultViewer(
    entries: List<VaultEntry>,
    startIndex: Int,
    onClose: () -> Unit,
    onRestore: (VaultEntry) -> Unit,
    onDelete: (VaultEntry) -> Unit,
) {
    val pager = rememberPagerState(initialPage = startIndex) { entries.size }
    val current = entries.getOrNull(pager.currentPage)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            val entry = entries[page]
            val active = pager.currentPage == page
            if (entry.isVideo && active) {
                VaultVideo(entry.trashPath)
            } else {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(File(entry.trashPath))
                        .apply { if (entry.isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Top bar
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .safeDrawingPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose, modifier = Modifier.background(Color(0x66000000), CircleShape)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White)
            }
            Spacer(Modifier.weight(1f))
            current?.let { e ->
                IconButton(
                    onClick = { onDelete(e) },
                    modifier = Modifier.background(Color(0x66000000), CircleShape),
                ) {
                    Icon(Icons.Filled.Delete, "حذف نهائي", tint = Color(0xFFFF6B78))
                }
            }
        }

        // Bottom restore action
        current?.let { e ->
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .safeDrawingPadding()
                    .padding(bottom = 16.dp),
            ) {
                Button(
                    onClick = { onRestore(e) },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xCC26262B)),
                ) {
                    Text("إخراج للمعرض", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Plays a vaulted video inside a TextureView so FLAG_SECURE covers every frame. */
@Composable
private fun VaultVideo(path: String) {
    val ctx = LocalContext.current
    var paused by remember(path) { mutableStateOf(false) }
    var ratio by remember(path) { mutableFloatStateOf(0f) }
    var pos by remember(path) { mutableLongStateOf(0L) }
    var dur by remember(path) { mutableLongStateOf(0L) }

    val player = remember(path) {
        val lc = DefaultLoadControl.Builder().setBufferDurationsMs(1_000, 5_000, 150, 300).build()
        ExoPlayer.Builder(ctx).setLoadControl(lc).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(File(path))))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
            prepare()
        }
    }
    LaunchedEffect(player, paused) { player.playWhenReady = !paused }
    LaunchedEffect(player) {
        while (true) {
            pos = player.currentPosition
            dur = player.duration.coerceAtLeast(0L)
            delay(200)
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onVideoSizeChanged(s: VideoSize) {
                if (s.width > 0 && s.height > 0) ratio = s.width * s.pixelWidthHeightRatio / s.height
            }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(path) { detectTapGestures(onTap = { paused = !paused }) },
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { c -> TextureView(c).also { player.setVideoTextureView(it) } },
            modifier = if (ratio > 0f) Modifier.aspectRatio(ratio) else Modifier.fillMaxSize(),
        )
        if (paused) {
            Icon(
                Icons.Filled.PlayArrow, "تشغيل", tint = Color.White,
                modifier = Modifier.size(72.dp).background(Color(0x66000000), CircleShape).padding(12.dp),
            )
        }
        if (dur > 0L) {
            Slider(
                value = (pos.toFloat() / dur).coerceIn(0f, 1f),
                onValueChange = { f -> player.seekTo((f * dur).toLong()) },
                colors = SliderDefaults.colors(thumbColor = VaultAccent, activeTrackColor = VaultAccent),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(horizontal = 20.dp, vertical = 68.dp),
            )
        }
    }
}

private enum class PickerTab(val title: String) { All("الكل"), Photos("صور"), Videos("فيديوهات") }

@Composable
private fun VaultPickerScreen(
    all: List<MediaItem>,
    busy: Boolean,
    onBack: () -> Unit,
    onAdd: (List<MediaItem>) -> Unit,
) {
    var tab by remember { mutableStateOf(PickerTab.All) }
    val selected = remember { mutableStateListOf<String>() }
    val list = remember(all.size, tab) {
        when (tab) {
            PickerTab.All -> all.toList()
            PickerTab.Photos -> all.filter { !it.isVideo }
            PickerTab.Videos -> all.filter { it.isVideo }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(VaultBg)
            .safeDrawingPadding()
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, enabled = !busy) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White)
            }
            Text("اختر ملفات للخزانة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 19.sp, modifier = Modifier.weight(1f))
            if (selected.isNotEmpty() && !busy) {
                TextButton(onClick = { selected.clear() }) { Text("إلغاء", color = Color.Gray) }
            }
        }
        Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PickerTab.entries.forEach { t ->
                val active = tab == t
                Text(
                    t.title,
                    color = if (active) Color.White else Color.Gray,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (active) VaultAccent else VaultField)
                        .clickable { tab = t }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(list, key = { it.path }) { item ->
                val isSel = item.path in selected
                Box(
                    Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(VaultCard)
                        .then(if (isSel) Modifier.border(2.dp, VaultAccent, RoundedCornerShape(8.dp)) else Modifier)
                        .clickable(enabled = !busy) {
                            if (isSel) selected.remove(item.path) else selected.add(item.path)
                        },
                ) {
                    AsyncImage(
                        model = File(item.path),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (item.isVideo) {
                        Icon(
                            Icons.Filled.PlayArrow, null, tint = Color.White,
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(18.dp).background(Color(0x88000000), CircleShape),
                        )
                    }
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(if (isSel) VaultAccent else Color(0x88000000))
                            .border(1.5.dp, Color.White, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSel) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }

        Button(
            onClick = { onAdd(all.filter { it.path in selected }) },
            enabled = selected.isNotEmpty() && !busy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = VaultAccent),
        ) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
            } else {
                Text(
                    if (selected.isEmpty()) "اختر صور أو فيديوهات" else "نقل للخزانة (${selected.size})",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
            }
        }
    }
}
