package com.jarvis.app.ui.profile

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jarvis.app.cloud.Cloud
import com.jarvis.app.v101.JarvisV101
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class ImageSlot(val title: String) {
    AVATAR("Аватар"),
    BANNER("Баннер"),
    BACKGROUND("Фон профиля")
}

/** Палитра цветов профиля (после кружка «Сброс»). */
val ProfilePalette: List<Long> = listOf(
    0xFFEF4444L, // красный
    0xFFFF8A3DL, // оранжевый
    0xFFFFD23FL, // жёлтый
    0xFFA3E635L, // лаймовый
    0xFF3DDC84L, // зелёный
    0xFF2EE6D0L, // бирюзовый
    0xFF3B82F6L, // синий
    0xFF8B5CF6L, // фиолетовый
    0xFFD946EFL, // маджента
    0xFFF472B6L  // розовый
)

const val DEFAULT_ACCENT: Long = 0xFFFF4FA3L
const val MAX_LINKS = 8

/**
 * Состояние редактирования профиля. Черновик живёт во ViewModel, превью читает его же,
 * [save] пишет в ProfileStore (репозиторий), [discard] удаляет импортированные, но не сохранённые файлы.
 */
class EditProfileViewModel(app: Application) : AndroidViewModel(app) {

    private val initial: ProfileState = ProfileStore.load(app, Cloud.state.value.me)
    private val _draft = MutableStateFlow(initial)
    val draft: StateFlow<ProfileState> = _draft.asStateFlow()

    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving.asStateFlow()

    /** Файлы, скопированные в этой сессии редактирования. */
    private val imported = mutableSetOf<String>()
    private var committed = false

    fun setName(v: String) = _draft.update { it.copy(name = v.take(32)) }

    fun setUsername(v: String) = _draft.update {
        it.copy(username = v.filter { c -> c.isLetterOrDigit() && c.code < 128 || c == '_' }.take(32))
    }

    fun setStatus(v: String) = _draft.update { it.copy(status = v.take(80)) }

    fun setBio(v: String) = _draft.update { it.copy(bio = v.take(300)) }

    /** null — сброс к цвету по умолчанию. */
    fun setAccent(argb: Long?) = _draft.update { it.copy(accentArgb = argb ?: DEFAULT_ACCENT) }

    fun setHeaderStyle(v: HeaderStyle) = _draft.update { it.copy(headerStyle = v) }

    fun setNickFont(v: NickFont) = _draft.update { it.copy(nickFont = v) }

    fun setNickEffect(v: NickEffect) = _draft.update { it.copy(nickEffect = v) }

    fun setFrameEffect(v: FrameEffect) = _draft.update { it.copy(frameEffect = v) }

    /** Бейдж-титул рядом с ником («11:11»). Пусто — бейдж скрыт. */
    fun setBadge(v: String) = _draft.update { it.copy(badge = v.take(12)) }

    fun setPublic(v: Boolean) = _draft.update { it.copy(isPublic = v) }

    fun setShowNowPlaying(v: Boolean) = _draft.update { it.copy(showNowPlaying = v) }

    fun setAllowOrbits(v: Boolean) = _draft.update { it.copy(allowOrbitRequests = v) }

    /** Закрепляет трек в слоте витрины; тот же трек в другом слоте освобождается, чтобы не было дублей. */
    fun pinTrack(slot: Int, title: String, artist: String) = _draft.update { st ->
        if (slot !in 0 until SHOWCASE_SLOTS || title.isBlank()) return@update st
        val same = { s: ShowcaseSlot -> s.title.trim().equals(title.trim(), true) && s.artist.trim().equals(artist.trim(), true) }
        st.copy(showcase = st.showcase.map { s ->
            when {
                s.index == slot -> ShowcaseSlot(slot, title.trim(), artist.trim())
                same(s) -> ShowcaseSlot(s.index)
                else -> s
            }
        })
    }

    fun unpinTrack(slot: Int) = _draft.update { st ->
        st.copy(showcase = st.showcase.map { if (it.index == slot) ShowcaseSlot(slot) else it })
    }

    fun addLink(title: String, url: String): Boolean {
        val u = url.trim()
        if (u.isBlank() || _draft.value.links.size >= MAX_LINKS) return false
        val t = title.trim().ifBlank { u.removePrefix("https://").removePrefix("http://").substringBefore("/") }
        _draft.update { it.copy(links = it.links + ProfileLink(t.take(24), u)) }
        return true
    }

    fun removeLink(index: Int) = _draft.update { st ->
        st.copy(links = st.links.filterIndexed { i, _ -> i != index })
    }

    fun clearImage(slot: ImageSlot) = applyImage(slot, null)

    /** Копирует выбранную картинку во внутреннее хранилище (content:// из GetContent временный) и обновляет превью. */
    fun importImage(slot: ImageSlot, uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) {
                try {
                    val dir = File(app.filesDir, "profile").apply { mkdirs() }
                    val out = File(dir, "${slot.name.lowercase()}_${System.currentTimeMillis()}.img")
                    val input = app.contentResolver.openInputStream(uri) ?: return@withContext null
                    input.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                    out.absolutePath
                } catch (_: Exception) {
                    null
                }
            }
            if (path != null) {
                imported += path
                applyImage(slot, path)
            }
        }
    }

    private fun applyImage(slot: ImageSlot, path: String?) = _draft.update {
        when (slot) {
            ImageSlot.AVATAR -> it.copy(avatarUri = path)
            ImageSlot.BANNER -> it.copy(
                bannerUri = path,
                headerStyle = if (path != null && it.headerStyle == HeaderStyle.AVATAR) HeaderStyle.ON_BANNER else it.headerStyle
            )
            ImageSlot.BACKGROUND -> it.copy(backgroundUri = path)
        }
    }

    /** Сохраняет черновик; [onDone] вызывается в главном потоке после записи. */
    fun save(onDone: () -> Unit) {
        if (_saving.value) return
        _saving.value = true
        val app = getApplication<Application>()
        val d = _draft.value.let { s ->
            s.copy(
                name = s.name.trim().ifBlank { initial.name },
                username = s.username.ifBlank { initial.username }
            )
        }
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ProfileStore.save(app, d)
                val keep = setOf(d.avatarUri, d.bannerUri, d.backgroundUri)
                // старые файлы, заменённые или убранные в этой сессии, и неиспользованные импорты
                listOf(initial.avatarUri, initial.bannerUri, initial.backgroundUri)
                    .filterNotNull().filter { it !in keep }.forEach { runCatching { File(it).delete() } }
                imported.filter { it !in keep }.forEach { runCatching { File(it).delete() } }
            }
            committed = true
            _saving.value = false
            // приватность и профиль уходят в облако фоном: без сети экран не должен зависать на «Сохранение…»
            if (JarvisV101.cloud.currentUser.value != null) {
                viewModelScope.launch {
                    runCatching {
                        JarvisV101.cloud.updateProfile(d.name, d.bio, d.isPublic, d.allowOrbitRequests, d.showNowPlaying)
                    }
                }
            }
            onDone()
        }
    }

    override fun onCleared() {
        if (!committed) {
            val keep = setOf(initial.avatarUri, initial.bannerUri, initial.backgroundUri)
            imported.filter { it !in keep }.forEach { runCatching { File(it).delete() } }
        }
    }
}
