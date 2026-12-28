package com.jarvis.app.ui.catalog

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.app.music.MusicDb
import com.jarvis.app.music.MusicTrack
import com.jarvis.app.music.PlaylistEntity
import com.jarvis.app.music.PlaylistSummary
import com.jarvis.app.music.imports.*
import com.jarvis.app.ui.glass
import com.jarvis.app.ui.theme.J
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class PlaylistStart { LIST, IMPORT }

internal enum class Step { LIST, DETAIL, INPUT, PROGRESS, PREVIEW }

/** Строка превью: исходная запись и подобранный трек (null — не найден). */
data class ImportRow(val entry: ImportEntry, val match: MusicTrack?, val skipped: Boolean = false, val busy: Boolean = false, val relaxed: Boolean = false)

class PlaylistImportViewModel(app: Application) : CatalogBaseViewModel(app) {
    private val dao = MusicDb.get(app).playlists()
    private val matcher = TrackMatcher(repo)

    val playlists = dao.summaries().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    internal var step by mutableStateOf(Step.LIST)
    var input by mutableStateOf("")
    var asText by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var note by mutableStateOf<String?>(null)
        private set
    var name by mutableStateOf("")
    var cover by mutableStateOf<String?>(null)
        private set
    var progress by mutableStateOf(0 to 0)
        private set
    var rows by mutableStateOf<List<ImportRow>>(emptyList())
        private set
    var duplicate by mutableStateOf<PlaylistEntity?>(null)
    var opened by mutableStateOf<PlaylistSummary?>(null)
        private set
    var openedTracks by mutableStateOf<List<MusicTrack>>(emptyList())
        private set

    private var sourceUrl: String? = null
    private var job: Job? = null
    private var retryJob: Job? = null
    var retrying by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    private var saving = false

    override fun queueContext(track: MusicTrack) = openedTracks

    fun open(p: PlaylistSummary) {
        opened = p
        openedTracks = emptyList()
        step = Step.DETAIL
        viewModelScope.launch {
            openedTracks = withContext(Dispatchers.IO) { dao.tracks(p.id).map { it.toMusicTrack() } }
            rememberArt(openedTracks)
        }
    }

    fun deleteOpened() {
        val p = opened ?: return
        step = Step.LIST
        viewModelScope.launch(Dispatchers.IO) { dao.delete(p.id) }
    }

    fun readFile(uri: Uri) {
        viewModelScope.launch {
            try {
                input = withContext(Dispatchers.IO) {
                    val bytes = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { s ->
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (true) {
                            val n = s.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            require(out.size() <= 1_000_000)
                        }
                        out.toByteArray()
                    }
                    TextImport.decode(bytes)
                }
                asText = true
                error = null
            } catch (e: Exception) {
                error = "Не удалось прочитать файл (до 1 МБ, .txt или .csv)."
            }
        }
    }

    /** Ссылка из «Поделиться». false — идёт другой импорт или есть несохранённое превью. */
    fun startFromLink(url: String): Boolean {
        if (job?.isActive == true || step == Step.PREVIEW) return false
        asText = false
        input = url
        start()
        return true
    }

    fun start() {
        if (job?.isActive == true || input.isBlank()) return
        retryJob?.cancel()
        retrying = null
        error = null
        progress = 0 to 0
        step = Step.PROGRESS
        job = viewModelScope.launch {
            try {
                val list = if (asText) {
                    ImportedPlaylist("Мой плейлист", null, withContext(Dispatchers.Default) { TextImport.parse(input) })
                } else PlaylistImport.load(input)
                if (list.entries.isEmpty()) throw ImportException("Список пуст.")
                sourceUrl = if (asText) null else PlaylistImport.extractUrl(input)?.toString()
                name = list.name.ifBlank { "Импортированный плейлист" }
                cover = list.coverUrl
                note = list.note
                val found = ArrayList<ImportRow>(list.entries.size)
                progress = 0 to list.entries.size
                for (e in list.entries) {
                    var match = e.ready
                    if (match == null) {
                        match = safely { matcher.match(e) }
                        delay(300)
                    }
                    found.add(ImportRow(e, match))
                    progress = found.size to list.entries.size
                }
                rows = found
                step = Step.PREVIEW
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = (e as? ImportException)?.message ?: "Не удалось выполнить импорт."
                step = Step.INPUT
            }
        }
    }

    private suspend fun <T> safely(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    fun cancel() {
        job?.cancel()
        step = Step.INPUT
    }

    private fun edit(i: Int, f: (ImportRow) -> ImportRow) {
        rows = rows.mapIndexed { n, r -> if (n == i) f(r) else r }
    }

    fun retryMissing() {
        if (retryJob?.isActive == true) return
        val targets = rows.filter { it.match == null && !it.skipped }.map { it.entry }
        retryJob = viewModelScope.launch {
            var found = 0
            targets.forEachIndexed { n, e ->
                retrying = n + 1 to targets.size
                val m = safely { matcher.match(e, relaxed = true) }
                if (m != null) {
                    rows = rows.map { if (it.entry === e && it.match == null) it.copy(match = m, relaxed = true) else it }
                    found++
                }
                delay(300)
            }
            retrying = null
            toast("Дополнительно найдено: $found из ${targets.size}")
        }
    }

    suspend fun alternatives(row: ImportRow): List<MusicTrack> =
        safely { matcher.alternatives(row.entry, row.match?.id) }.orEmpty()

    fun skip(i: Int) = edit(i) { it.copy(skipped = !it.skipped) }

    fun retry(i: Int) {
        val e = rows.getOrNull(i)?.entry ?: return
        edit(i) { it.copy(busy = true) }
        viewModelScope.launch {
            val m = safely { matcher.match(e) }
            if (rows.getOrNull(i)?.entry === e) edit(i) { it.copy(match = m, busy = false, skipped = false) }
            if (m == null) toast("Не найдено, выберите вручную")
        }
    }

    suspend fun search(q: String): List<MusicTrack> = safely { matcher.candidates(q) }.orEmpty()

    fun pick(i: Int, t: MusicTrack) = edit(i) { it.copy(match = t, skipped = false, relaxed = false) }

    /** [replaceId] / [force] — ответ пользователя на предупреждение о дубле. */
    fun save(replaceId: Long? = null, force: Boolean = false) {
        if (saving) return
        val tracks = rows.filterNot { it.skipped }.mapNotNull { it.match }.distinctBy { it.id }
        if (tracks.isEmpty()) return toast("Нет треков для импорта")
        val title = name.trim().ifEmpty { "Плейлист" }
        saving = true
        viewModelScope.launch {
            try {
                val same = if (force) null else withContext(Dispatchers.IO) {
                    dao.all().firstOrNull { it.name.equals(title, true) || (sourceUrl != null && it.sourceUrl == sourceUrl) }
                }
                if (same != null) {
                    duplicate = same
                    return@launch
                }
                duplicate = null
                withContext(Dispatchers.IO) {
                    dao.save(
                        PlaylistEntity(name = title, coverUrl = cover ?: tracks.first().coverUrl, sourceUrl = sourceUrl, createdAt = System.currentTimeMillis()),
                        tracks, replaceId
                    )
                }
                toast("«$title» сохранён: ${tracks.size}")
                rows = emptyList()
                input = ""
                step = Step.LIST
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast("Не удалось сохранить")
            } finally {
                saving = false
            }
        }
    }
}

@Composable
fun PlaylistsDialog(start: PlaylistStart, vm: PlaylistImportViewModel = viewModel(), onClose: () -> Unit) {
    LaunchedEffect(Unit) {
        // незаконченный импорт или превью не сбрасываем
        if (vm.step != Step.PROGRESS && vm.step != Step.PREVIEW) vm.step = if (start == PlaylistStart.IMPORT) Step.INPUT else Step.LIST
    }
    fun back() {
        when (vm.step) {
            Step.LIST -> onClose()
            Step.PROGRESS -> vm.cancel()
            Step.PREVIEW -> vm.step = Step.INPUT
            else -> vm.step = Step.LIST
        }
    }
    Dialog(onDismissRequest = { back() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CatalogHost {
            Column(
                Modifier.fillMaxSize().background(Color(0xFF0B0E10)).systemBarsPadding().imePadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilterPill("Назад", false) { back() }
                    CText(
                        when (vm.step) {
                            Step.LIST -> "Плейлисты"
                            Step.DETAIL -> vm.opened?.name.orEmpty()
                            Step.PREVIEW -> "Проверка"
                            else -> "Импорт"
                        }, size = 22.sp, weight = FontWeight.Bold
                    )
                }
                when (vm.step) {
                    Step.LIST -> Playlists(vm)
                    Step.DETAIL -> Detail(vm)
                    Step.INPUT -> InputStep(vm)
                    Step.PROGRESS -> Progress(vm)
                    Step.PREVIEW -> Preview(vm)
                }
            }
        }
    }
}

@Composable
private fun Modifier.card() = fillMaxWidth().glass(RoundedCornerShape(16.dp), dark = true, strength = 0.5f)

@Composable
private fun Field(value: String, label: String, lines: Int, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val j = J()
    OutlinedTextField(
        value, onChange, modifier.fillMaxWidth(), label = { CText(label, color = j.muted) },
        singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 10,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = j.text, unfocusedTextColor = j.text, cursorColor = j.accent,
            focusedBorderColor = j.accent, unfocusedBorderColor = Color.White.copy(alpha = 0.12f)
        )
    )
}

@Composable
private fun ColumnScope.Playlists(vm: PlaylistImportViewModel) {
    val list by vm.playlists.collectAsStateWithLifecycle()
    FilterPill("Импортировать", true) { vm.step = Step.INPUT }
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (list.isEmpty()) item { EmptyState("Плейлистов пока нет", "Импортируйте по ссылке, списком или из файла.") }
        items(list, key = { it.id }) { p ->
            Row(Modifier.card().clickable { vm.open(p) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CoverBox(p.coverUrl, "", p.name, 56.dp, CoverShape12, trackFallback = false)
                Column(Modifier.padding(start = 12.dp)) {
                    CText(p.name, size = 16.sp)
                    CText("Треков: ${p.count}", size = 13.sp, color = J().muted)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.Detail(vm: PlaylistImportViewModel) {
    val ids by vm.libraryIds.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilterPill("Играть", true) { vm.openedTracks.firstOrNull()?.let(vm::play) }
        FilterPill("Удалить", false) { confirm = true }
    }
    ExportActions(vm.opened?.name.orEmpty()) { vm.openedTracks.map { it.artist to it.title } }
    LazyColumn(Modifier.weight(1f)) {
        items(vm.openedTracks, key = { it.id }) { TrackRow(it, it.id in ids, vm) }
    }
    if (confirm) Ask("Удалить плейлист?", "Удалить", { confirm = false; vm.deleteOpened() }, "Отмена", { confirm = false }) { confirm = false }
}

@Composable
private fun ColumnScope.InputStep(vm: PlaylistImportViewModel) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::readFile) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilterPill("Ссылка", !vm.asText) { if (vm.asText) { vm.asText = false; vm.input = "" } }
        FilterPill("Списком", vm.asText) { if (!vm.asText) { vm.asText = true; vm.input = "" } }
        FilterPill("Файл", false) { picker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel")) }
    }
    if (vm.asText) Field(vm.input, "Исполнитель - Название, по строке", 8, { vm.input = it }, Modifier.weight(1f, false))
    else Field(vm.input, "Ссылка на плейлист или альбом", 1, { vm.input = it })
    vm.error?.let { CText(it, color = J().bad, maxLines = 6) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilterPill("Найти треки", true) { vm.start() }
        if (vm.error != null && !vm.asText) FilterPill("Вставить списком", false) { vm.asText = true; vm.input = ""; vm.error = null }
    }
}

@Composable
private fun Progress(vm: PlaylistImportViewModel) {
    val (done, total) = vm.progress
    CText(if (total == 0) "Читаю плейлист…" else "Обработано $done из $total…", size = 16.sp)
    if (total == 0) LinearProgressIndicator(Modifier.fillMaxWidth(), color = J().accent)
    else LinearProgressIndicator(progress = { done.toFloat() / total }, modifier = Modifier.fillMaxWidth(), color = J().accent)
    FilterPill("Отмена", false) { vm.cancel() }
}

@Composable
private fun ColumnScope.Preview(vm: PlaylistImportViewModel) {
    val j = J()
    var picking by remember { mutableStateOf<Int?>(null) }
    var versionsFor by remember { mutableStateOf<Int?>(null) }
    val rows = vm.rows
    val missing = rows.withIndex().filter { it.value.match == null }
    val found = rows.withIndex().filter { it.value.match != null }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        vm.cover?.let { CoverBox(it, "", vm.name, 64.dp, CoverShape12, trackFallback = false) }
        Field(vm.name, "Название", 1, { vm.name = it })
    }
    CText("Нашлось ${found.size} из ${rows.size} треков", size = 16.sp, weight = FontWeight.SemiBold)
    vm.note?.let { CText(it, size = 13.sp, color = j.warn, maxLines = 3) }
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (missing.isNotEmpty()) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CText("Не найдены: ${missing.size}", color = j.warn, modifier = Modifier.weight(1f))
                val progress = vm.retrying
                if (progress != null) CText("Ищу ${progress.first} из ${progress.second}…", size = 13.sp, color = j.muted)
                else Small("Повторить ненайденные") { vm.retryMissing() }
            }
        }
        items(missing, key = { it.index }) { (i, r) ->
            Column(Modifier.card().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CText("${r.entry.artist} — ${r.entry.title}", color = if (r.skipped) j.muted else j.text, maxLines = 2)
                if (r.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = j.accent)
                else Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Small("Повторить") { vm.retry(i) }
                    Small("Выбрать") { picking = i }
                    Small(if (r.skipped) "Пропущен" else "Пропустить") { vm.skip(i) }
                }
            }
        }
        if (found.isNotEmpty()) item { CText("Найдены (нажмите, чтобы заменить)", color = j.muted) }
        itemsIndexed(found, key = { _, v -> v.index }) { _, (i, r) ->
            val t = r.match ?: return@itemsIndexed
            Row(Modifier.card().clickable { picking = i }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CoverBox(t.coverUrl, t.artist, t.title, 48.dp, CoverShape12)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    CText(t.title, color = if (r.skipped) j.muted else j.text)
                    CText("${t.artist} · ${t.durationText}", size = 13.sp, color = j.muted)
                    if (r.relaxed) CText("Неточное совпадение — проверь", size = 12.sp, color = j.warn)
                    Small("Другая версия") { versionsFor = i }
                }
                Small(if (r.skipped) "Вернуть" else "Убрать") { vm.skip(i) }
            }
        }
    }
    FilterPill("Импортировать", true) { vm.save() }

    picking?.let { i -> rows.getOrNull(i)?.let { row -> Picker(vm, row, { vm.pick(i, it); picking = null }) { picking = null } } }
    versionsFor?.let { i ->
        rows.getOrNull(i)?.let { row -> Versions(vm, row, { vm.pick(i, it); versionsFor = null }) { versionsFor = null } }
    }
    vm.duplicate?.let { d ->
        Ask("Плейлист «${d.name}» уже есть", "Заменить", { vm.save(replaceId = d.id, force = true) },
            "Сохранить копию", { vm.save(force = true) }) { vm.duplicate = null }
    }
}

@Composable
private fun Small(label: String, onClick: () -> Unit) {
    CText(
        label, size = 13.sp, color = J().accent,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp)
    )
}

@Composable
private fun Picker(vm: PlaylistImportViewModel, row: ImportRow, onPick: (MusicTrack) -> Unit, onClose: () -> Unit) {
    var query by remember { mutableStateOf("${row.entry.artist} ${row.entry.title}".trim()) }
    var results by remember { mutableStateOf<List<MusicTrack>?>(null) }
    LaunchedEffect(query) {
        results = null
        delay(500)
        results = vm.search(query)
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Color(0xFF0B0E10),
        title = { Field(query, "Поиск", 1, { query = it }) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                val list = results
                if (list.isNullOrEmpty()) item { CText(if (list == null) "Ищу…" else "Ничего не нашлось", color = J().muted) }
                else items(list, key = { it.id }) { t ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(t) }.padding(vertical = 10.dp)) {
                        CText(t.title)
                        CText("${t.artist} · ${t.durationText} · ${t.source.label}", size = 12.sp, color = J().muted)
                    }
                }
            }
        },
        confirmButton = { Small("Закрыть", onClose) }
    )
}

@Composable
private fun Ask(title: String, yes: String, onYes: () -> Unit, no: String, onNo: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0B0E10),
        title = { CText(title, size = 18.sp, maxLines = 3) },
        confirmButton = { Small(yes, onYes) },
        dismissButton = { Small(no, onNo) }
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun Versions(vm: PlaylistImportViewModel, row: ImportRow, onPick: (MusicTrack) -> Unit, onClose: () -> Unit) {
    val list by produceState<List<MusicTrack>?>(initialValue = null, row.entry, row.match?.id) { value = vm.alternatives(row) }
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onClose, containerColor = Color(0xF5111316), contentColor = Color.White) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            CText("Другая версия", size = 18.sp, weight = FontWeight.Bold)
            CText("${row.entry.artist} — ${row.entry.title}", size = 13.sp, color = J().muted)
            val found = list
            if (found.isNullOrEmpty()) CText(if (found == null) "Ищу…" else "Других версий не нашлось", color = J().muted)
            else found.forEach { t ->
                Column(Modifier.fillMaxWidth().clickable { onPick(t) }.padding(vertical = 9.dp)) {
                    CText(t.title)
                    CText("${t.artist} · ${t.durationText} · ${t.source.label}", size = 12.sp, color = J().muted)
                }
            }
        }
    }
}
