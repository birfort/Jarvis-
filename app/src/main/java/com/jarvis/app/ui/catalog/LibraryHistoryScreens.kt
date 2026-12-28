package com.jarvis.app.ui.catalog

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.jarvis.app.music.MusicDb
import com.jarvis.app.music.imports.TextExport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.app.ui.al
import com.jarvis.app.ui.glass
import com.jarvis.app.ui.theme.J

// ───────────────────────── Библиотека ─────────────────────────

@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier,
    overlayBottomBars: Boolean = true,
    vm: LibraryViewModel = viewModel()
) = CatalogHost {
    val j = J()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val bottomPad = rememberListBottomPadding(overlayBottomBars)
    val list = tracks
    var playlists by remember { mutableStateOf<PlaylistStart?>(null) }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CText("Библиотека", size = 28.sp, weight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterPill("Плейлисты", false) { playlists = PlaylistStart.LIST }
                FilterPill("Импорт плейлиста", false) { playlists = PlaylistStart.IMPORT }
            }
            val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
            // всегда вся библиотека, а не результат поиска
            ExportActions("Мои лайки") {
                withContext(Dispatchers.IO) {
                    MusicDb.get(app).music().libraryNow().sortedByDescending { it.addedAt }
                        .map { it.toMusicTrack() }.map { it.artist to it.title }
                }
            }
            GlassSearchField(vm.filter, "Поиск в библиотеке", { vm.filter = it }, { vm.filter = "" }, {}, Modifier.fillMaxWidth())
            if (list != null && list.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CText(trackCountText(list.size), size = 14.sp, color = j.muted, modifier = Modifier.weight(1f))
                    ActionPill("Играть", Icons.Rounded.PlayArrow, filled = true) { vm.playAll(shuffle = false) }
                    ActionPill("Вперемешку", Icons.Rounded.Shuffle, filled = false) { vm.playAll(shuffle = true) }
                }
            }
        }
        TrackListBody(
            tracks = list,
            libraryIds = vm.libraryIds.collectAsStateWithLifecycle().value,
            actions = vm,
            bottomPad = bottomPad,
            emptyTitle = if (vm.filter.isBlank()) "Библиотека пуста" else "Ничего не нашлось",
            emptySubtitle = if (vm.filter.isBlank()) "Добавляй треки через ⋮ в поиске: они появятся здесь сразу." else "Попробуй другое название или артиста."
        )
    }

    playlists?.let { PlaylistsDialog(it) { playlists = null } }
}

// ───────────────────────── История ─────────────────────────

@Composable
fun HistoryScreen(
    modifier: Modifier = Modifier,
    overlayBottomBars: Boolean = true,
    vm: HistoryViewModel = viewModel()
) = CatalogHost {
    val j = J()
    val tracks by vm.tracks.collectAsStateWithLifecycle()
    val bottomPad = rememberListBottomPadding(overlayBottomBars)
    var confirmClear by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CText("История", size = 28.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (vm.mode == HistoryMode.RECENT && !tracks.isNullOrEmpty()) {
                    CText("Очистить", size = 15.sp, color = j.muted,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { confirmClear = true }.padding(8.dp))
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HistoryMode.values().forEach { m -> FilterPill(m.label, vm.mode == m) { vm.selectMode(m) } }
            }
        }
        TrackListBody(
            tracks = tracks,
            libraryIds = vm.libraryIds.collectAsStateWithLifecycle().value,
            actions = vm,
            bottomPad = bottomPad,
            emptyTitle = "Пока ничего не играло",
            emptySubtitle = "Треки появятся здесь, как только начнут воспроизводиться."
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = Color(0xFF0B0E10).copy(alpha = 0.98f),
            title = { CText("Очистить историю?", size = 20.sp, weight = FontWeight.Bold) },
            text = { CText("Треки из библиотеки останутся на месте.", size = 14.sp, color = j.muted, maxLines = 3) },
            confirmButton = {
                CText("Очистить", color = j.accent, size = 16.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { confirmClear = false; vm.clearAll() }.padding(12.dp))
            },
            dismissButton = {
                CText("Отмена", color = j.muted, size = 16.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { confirmClear = false }.padding(12.dp))
            }
        )
    }
}

// ───────────────────────── общее тело списка ─────────────────────────

/**
 * Один LazyColumn для библиотеки и истории: стабильные key (вставка/удаление анимируются и не сбрасывают прокрутку),
 * нижний contentPadding оставляет последние строки над мини-плеером.
 * [tracks] == null — первая загрузка из Room, показываем скелет вместо «пусто».
 */
@Composable
private fun TrackListBody(
    tracks: List<com.jarvis.app.music.MusicTrack>?,
    libraryIds: Set<String>,
    actions: TrackActions,
    bottomPad: androidx.compose.ui.unit.Dp,
    emptyTitle: String,
    emptySubtitle: String
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = bottomPad)) {
        when {
            tracks == null -> items(6, key = { "sk$it" }, contentType = { "skeleton" }) { SkeletonRow() }
            tracks.isEmpty() -> item(key = "empty") { EmptyState(emptyTitle, emptySubtitle) }
            else -> items(tracks, key = { it.id }, contentType = { "track_row" }) { t -> TrackRow(t, t.id in libraryIds, actions) }
        }
    }
}

@Composable
private fun SkeletonRow() {
    val c = Color.White.copy(alpha = 0.06f)
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(56.dp).clip(CoverShape12).background(c))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Spacer(Modifier.fillMaxWidth(0.6f).height(14.dp).clip(RoundedCornerShape(6.dp)).background(c))
            Spacer(Modifier.fillMaxWidth(0.35f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(c))
        }
    }
}

@Composable
private fun ActionPill(label: String, icon: ImageVector, filled: Boolean, onClick: () -> Unit) {
    val j = J()
    val shape = RoundedCornerShape(50)
    val base = Modifier.clip(shape)
    val mod = if (filled) base.background(j.accent) else base.glass(shape, dark = true, tint = j.accent.al(0.05f), strength = 0.4f)
    Row(
        mod.clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, null, tint = if (filled) j.onAccent else j.text, modifier = Modifier.size(18.dp))
        CText(label, size = 14.sp, color = if (filled) j.onAccent else j.text)
    }
}

private fun trackCountText(n: Int): String {
    val m10 = n % 10
    val m100 = n % 100
    val word = when {
        m100 in 11..14 -> "треков"
        m10 == 1 -> "трек"
        m10 in 2..4 -> "трека"
        else -> "треков"
    }
    return "$n $word"
}

/** «Поделиться списком» и «Сохранить .txt» (SAF). Треки читаются только по нажатию. */
@Composable
internal fun ExportActions(name: String, tracks: suspend () -> List<Pair<String, String>>) {
    val app = LocalContext.current.applicationContext
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    fun toast(text: String) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            val ok = runCatching {
                val body = TextExport.text(tracks())
                check(body.isNotEmpty())
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
            }.isSuccess
            toast(if (ok) "Список сохранён" else "Не удалось сохранить")
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilterPill("Поделиться списком", false) {
            scope.launch {
                val body = runCatching { TextExport.text(tracks()) }.getOrDefault("")
                if (body.isEmpty()) return@launch toast("Список пуст")
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
                runCatching { ctx.startActivity(Intent.createChooser(send, name)) }.onFailure { toast("Не удалось поделиться") }
            }
        }
        FilterPill("Сохранить .txt", false) {
            val file = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().take(60).ifEmpty { "playlist" }
            saver.launch("$file.txt")
        }
    }
}
