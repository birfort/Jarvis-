package com.jarvis.app.ui

import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.MutableState
import androidx.compose.foundation.gestures.scrollBy
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.jarvis.app.R
import com.jarvis.app.model.ChatMessage
import com.jarvis.app.model.SettingsPage
import com.jarvis.app.model.Tab
import com.jarvis.app.ui.dotify.GlassCard
import com.jarvis.app.ui.dotify.ThemeController
import com.jarvis.app.ui.theme.J
import com.jarvis.app.vm.JarvisViewModel
import com.jarvis.app.vm.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val CHAT_PAGE = 15

/**
 * Локальное TextFieldValue для поля, текст которого живёт в StateFlow: курсор и композиция IME
 * не сбрасываются из-за запоздавшего состояния. Внешние изменения (отправка, голос) подхватываются.
 */
@Composable
internal fun rememberSyncedField(external: String, latest: () -> String): MutableState<TextFieldValue> {
    val field = remember { mutableStateOf(TextFieldValue(external, TextRange(external.length))) }
    LaunchedEffect(external) {
        val now = latest()
        if (now != field.value.text) field.value = TextFieldValue(now, TextRange(now.length))
    }
    return field
}

@Composable
fun ChatBody(state: UiState, vm: JarvisViewModel, modifier: Modifier) {
    val j = J()
    val attachCtx = LocalContext.current
    val theme = LocalThemeController.current ?: remember { ThemeController(attachCtx.applicationContext) }
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent

    val list = rememberLazyListState()
    var confirmClear by remember { mutableStateOf(false) }
    var drawMode by remember { mutableStateOf(false) }
    val lastAssistant = state.chat.lastOrNull { it.role == "assistant" }?.id

    // окно сообщений: открываем с последними CHAT_PAGE, старые добавляются при скролле вверх
    var firstId by remember { mutableStateOf<Long?>(null) }
    val visible = remember(state.chat, firstId) {
        val from = state.chat.indexOfFirst { it.id == firstId }
        if (from >= 0) state.chat.subList(from, state.chat.size) else state.chat.takeLast(CHAT_PAGE)
    }
    LaunchedEffect(state.chat) {
        if (state.chat.isEmpty()) firstId = null
        else if (state.chat.none { it.id == firstId }) firstId = state.chat.takeLast(CHAT_PAGE).first().id
    }

    var positioned by remember { mutableStateOf(false) }
    val lastId = state.chat.lastOrNull()?.id
    LaunchedEffect(lastId, state.busy) {
        val n = visible.size + if (state.busy) 1 else 0
        if (n == 0) return@LaunchedEffect
        if (positioned) list.animateScrollToItem(n - 1)
        else {
            list.scrollToItem(n - 1, Int.MAX_VALUE / 2)
            positioned = true
        }
    }

    val allMessages by rememberUpdatedState(state.chat)
    LaunchedEffect(list) {
        snapshotFlow {
            val info = list.layoutInfo
            val top = info.visibleItemsInfo.firstOrNull()?.index ?: Int.MAX_VALUE
            if (positioned && top <= 2) info.totalItemsCount else -1
        }.distinctUntilChanged().collect { total ->
            if (total < 0) return@collect
            val i = allMessages.indexOfFirst { it.id == firstId }
            if (i > 0) firstId = allMessages[(i - CHAT_PAGE).coerceAtLeast(0)].id
        }
    }

    // клавиатура уменьшает список — сдвигаем контент, чтобы низ оставался на месте
    LaunchedEffect(list) {
        var previous = 0
        snapshotFlow { list.layoutInfo.viewportSize.height }.collect { height ->
            if (height in 1 until previous) list.scrollBy((previous - height).toFloat())
            previous = height
        }
    }

    var field by rememberSyncedField(state.input) { vm.state.value.input }

    rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        Thread {
            for (u in uris.take(6)) {
                val a = AttachHelper.loadAny(attachCtx, u)
                if (a != null) AttachHub.add(a)
            }
        }.start()
    }

    Box(modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        GlassCard(theme, Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.nav_chat),
                        color = accent,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = modeHint(state.brainMode),
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                        .clickable { confirmClear = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(stringResource(R.string.chat_clear), color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                }
            }
        }

        if (!state.hasKey) {
            Spacer(Modifier.size(6.dp))
            GlassCard(theme, Modifier.fillMaxWidth(), cornerRadius = 16.dp) {
                TextButton(onClick = {
                    vm.openPage(SettingsPage.BRAIN)
                    vm.selectTab(Tab.SETTINGS)
                }) { Text(stringResource(R.string.need_key), color = accent) }
            }
        }

        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(visible, key = { it.id }, contentType = { it.role }) { msg ->
                Bubble(msg, msg.id == lastAssistant, vm, accent)
            }
            if (state.busy) {
                item(key = "typing", contentType = "typing") {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(accent.copy(alpha = 0.14f))
                            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text(stringResource(R.string.chat_typing), color = accent, fontSize = 12.sp)
                    }
                }
            }
        }

        if (state.partial.isNotBlank()) {
            Text(state.partial, color = accent, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
        }
        AttachStrip()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .seasonDrift(cornerRadiusDp = 26.dp, driftHeightDp = 3.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Color(0xFF0B0E12).copy(alpha = 0.82f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(26.dp))
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AttachButton()
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(if (drawMode) accent.copy(alpha = 0.22f) else Color.Transparent)
                    .clickable { drawMode = !drawMode },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Brush,
                    contentDescription = stringResource(R.string.chat_draw),
                    tint = if (drawMode) accent else Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.size(20.dp)
                )
            }
            OutlinedTextField(
                value = field,
                onValueChange = {
                    field = it
                    vm.setInput(it.text)
                },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        if (drawMode) stringResource(R.string.chat_draw_hint) else stringResource(R.string.chat_hint),
                        color = Color.White.copy(alpha = 0.45f)
                    )
                },
                colors = fieldColors(),
                maxLines = 4
            )
            IconButton(onClick = vm::toggleMic) {
                Icon(
                    Icons.Filled.Mic,
                    contentDescription = stringResource(R.string.mic),
                    tint = if (state.listening) j.bad else accent
                )
            }
            if (state.busy) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(j.bad.copy(alpha = 0.25f))
                        .clickable(onClick = vm::stopChat),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.chat_stop), tint = j.bad, modifier = Modifier.size(20.dp))
                }
            } else {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accent)
                        .clickable {
                            val text0 = vm.state.value.input.trim()
                            val text = if (text0.isEmpty() && AttachHub.items.isNotEmpty()) "Опиши, что на этих фото" else text0
                            if (text.isNotEmpty()) {
                                val payload = if (drawMode && !text.startsWith("нарисуй", true)) "нарисуй $text" else text
                                vm.submitText(payload)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.Send, contentDescription = stringResource(R.string.send), tint = Color(0xFF04140D), modifier = Modifier.size(18.dp))
                }
            }
        }
    }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.chat_clear)) },
            text = { Text(stringResource(R.string.chat_clear_ask)) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; vm.clearChat() }) { Text(stringResource(R.string.chat_clear), color = accent) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.back)) } }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(msg: ChatMessage, canRetry: Boolean, vm: JarvisViewModel, accent: Color) {
    val j = J()
    val ctx = LocalContext.current
    val mine = msg.role == "user"
    val shape = if (mine) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp)
    }
    val bg = when (msg.role) {
        "user" -> accent.copy(alpha = 0.18f)
        "error" -> j.bad.copy(alpha = 0.18f)
        else -> Color(0xFF0F1216).copy(alpha = 0.78f)
    }
    val borderCol = when (msg.role) {
        "user" -> accent.copy(alpha = 0.45f)
        "error" -> j.bad.copy(alpha = 0.45f)
        else -> Color.White.copy(alpha = 0.12f)
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        Column(
            Modifier
                .widthIn(max = 340.dp)
                .clip(shape)
                .background(bg)
                .border(1.dp, borderCol, shape)
                .combinedClickable(
                    onClick = {},
                    onLongClick = {
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        cm.setPrimaryClip(ClipData.newPlainText("jarvis", msg.text))
                        vm.showBanner("Скопировано")
                    }
                )
                .padding(12.dp)
        ) {
            RichText(msg.text, msg.role == "error", accent)
            if (msg.imagePath.isNotBlank()) ChatImage(msg.imagePath)
            if (msg.mediaPath.isNotBlank() && File(msg.mediaPath).exists()) {
                when (msg.mediaKind) {
                    "audio" -> AudioCard(msg.mediaPath)
                    "video" -> VideoCard(msg.mediaPath)
                    "pdf" -> DocCard(msg.mediaPath)
                    "site" -> SiteCard(msg.mediaPath)
                }
            }
        }
        if (!mine) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                if (msg.text.isNotBlank()) {
                    TextButton(onClick = { vm.speakText(msg.text) }) { Text(stringResource(R.string.chat_speak), color = accent) }
                }
                if (canRetry) TextButton(onClick = vm::retryChat) { Text(stringResource(R.string.chat_retry), color = accent) }
                if (msg.imagePath.isNotBlank() && File(msg.imagePath).exists()) {
                    TextButton(onClick = { vm.showBanner(saveImageToGallery(ctx, msg.imagePath)) }) {
                        Text(stringResource(R.string.chat_save), color = accent)
                    }
                    TextButton(onClick = { shareImage(ctx, msg.imagePath) }) { Text(stringResource(R.string.chat_share), color = accent) }
                }
                if (msg.mediaPath.isNotBlank() && msg.mediaKind != "site" && File(msg.mediaPath).exists()) {
                    if (msg.mediaKind == "video") {
                        TextButton(onClick = { vm.showBanner(saveVideoToGallery(ctx, msg.mediaPath)) }) { Text(stringResource(R.string.chat_save), color = accent) }
                    }
                    TextButton(onClick = {
                        shareMedia(
                            ctx,
                            msg.mediaPath,
                            when (msg.mediaKind) {
                                "video" -> "video/mp4"
                                "pdf" -> "application/pdf"
                                else -> "audio/*"
                            }
                        )
                    }) {
                        Text(stringResource(R.string.chat_share), color = accent)
                    }
                }
            }
        }
    }
}

@Composable
private fun RichText(text: String, error: Boolean, accent: Color) {
    val j = J()
    val tint = if (error) j.bad else Color.White.copy(alpha = 0.94f)
    val ctx = LocalContext.current
    val parts = text.split("```")
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        parts.forEachIndexed { index, part ->
            if (index % 2 == 1) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF07090C).copy(alpha = 0.85f))
                        .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    Text(part.trim(), color = accent, fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                    TextButton(onClick = {
                        ctx.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("code", part.trim()))
                    }) { Text(stringResource(R.string.copy_code), color = accent) }
                }
            } else if (part.isNotBlank()) {
                part.lines().forEach { line ->
                    val trimmed = line.trimStart()
                    val bullet = trimmed.startsWith("- ") || trimmed.startsWith("* ")
                    val body = if (bullet) "• " + trimmed.drop(2) else line
                    if (body.isNotBlank()) Text(boldOf(body), color = tint, fontSize = (15f * Fx.chatScale).sp)
                }
            }
        }
    }
}

private fun boldOf(line: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < line.length) {
        val start = line.indexOf("**", i)
        if (start < 0) {
            append(line.substring(i))
            break
        }
        append(line.substring(i, start))
        val end = line.indexOf("**", start + 2)
        if (end < 0) {
            append(line.substring(start))
            break
        }
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(line.substring(start + 2, end)) }
        i = end + 2
    }
}

@Composable
private fun ChatImage(path: String) {
    val bmp by produceState<Bitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            val f = File(path)
            if (!f.exists()) null else {
                // уменьшаем при декодировании: полноразмерные картинки роняют кадры
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.absolutePath, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1080) sample *= 2
                BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }
    }
    val image = bmp
    if (image == null) {
        Text(stringResource(R.string.image_missing), color = J().warn, fontSize = 12.sp)
    } else {
        Image(
            bitmap = image.asImageBitmap(),
            contentDescription = stringResource(R.string.chat_image),
            modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(RoundedCornerShape(12.dp)).padding(top = 6.dp),
            contentScale = ContentScale.Fit
        )
    }
}

private fun modeHint(mode: String) = when (mode) {
    "chat" -> "Режим «Только чат»: команды телефона отсюда не выполняются."
    "commands" -> "Режим «Только команды»: свободный разговор уйдёт в план действий."
    else -> "Режим «Авто»: вопрос — ответ, команда телефону — действие."
}

fun saveImageToGallery(ctx: Context, path: String): String {
    val src = File(path)
    if (!src.exists()) return "Файл картинки уже удалён."
    val ext = src.extension.ifBlank { "png" }
    val name = "jarvis_${System.currentTimeMillis()}.$ext"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name)
        put(MediaStore.Images.Media.MIME_TYPE, if (ext == "jpg" || ext == "jpeg") "image/jpeg" else "image/png")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Jarvis")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val resolver = ctx.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: return "Галерея не приняла файл."
    resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
        ?: return "Не смог записать в галерею."
    if (Build.VERSION.SDK_INT >= 29) {
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
    return "Сохранено в Pictures/Jarvis."
}

fun shareImage(ctx: Context, path: String) {
    val file = File(path)
    if (!file.exists()) return
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/*")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, "Поделиться").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
