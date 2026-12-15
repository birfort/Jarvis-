package com.jarvis.app.ui.profile

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import com.jarvis.app.island.TrackHistory
import com.jarvis.app.ui.LocalJarvisBuiltInPlayer
import com.jarvis.app.ui.dotify.loadLikedTracks
import com.jarvis.app.ui.dotify.rememberTrackArtwork
import com.jarvis.app.v101.JarvisTrack
import kotlinx.coroutines.flow.MutableStateFlow

private val EditCard = Color.White.copy(alpha = 0.06f)
private val EditDialogBg = Color(0xFF1B181F)
private val EditField = Color(0xFF241F29)
private val EditMuted = Color(0xFF9A93A3)
private val EditLine = Color.White.copy(alpha = 0.08f)

/** Акцент редактируемого профиля: нужен glass-панелям секций, чтобы рамки следовали выбранному цвету. */
private val LocalEditAccent = compositionLocalOf { Color(0xFFFF4FA3) }

/**
 * Полноэкранный редактор профиля. Рисуется на верхнем уровне корневого Box (поверх вкладок, мини-плеера и нижней панели),
 * поэтому сам перехватывает касания и системную кнопку «назад». Сверху закреплены топ-бар и компактный Live Preview,
 * ниже — LazyColumn со всеми настройками на всю оставшуюся высоту.
 */
@Composable
fun EditProfileScreen(
    onClose: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
    vm: EditProfileViewModel = viewModel(key = remember { "edit_profile_${System.nanoTime()}" })
) {
    val draft by vm.draft.collectAsState()
    val saving by vm.saving.collectAsState()
    val accent = draft.accent

    val picker = rememberImagePicker(vm)

    BackHandler(enabled = true) { onClose() }

    CompositionLocalProvider(LocalEditAccent provides accent) {
        Box(
            modifier
                .background(Brush.verticalGradient(listOf(Color(0xFF09080D), Color(0xFF120A19))))
                // перехват касаний: экраны под редактором не должны реагировать на тапы
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
        ) {
            ProfileBackdropImage(draft.backgroundUri, Modifier.matchParentSize())
            Box(
                Modifier
                    .matchParentSize()
                    .background(Brush.verticalGradient(0f to accent.copy(alpha = 0.16f), 0.45f to Color.Transparent))
            )
            Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
                EditTopBar(accent, saving, onClose) { vm.save { onSaved(); onClose() } }
                CompactLivePreview(draft, Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(10.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item(key = "avatar") { ImagesSection("Аватар", draft, listOf(ImageSlot.AVATAR), onPick = picker, onClear = vm::clearImage) }
                    item(key = "banner") { ImagesSection("Баннер и фон", draft, listOf(ImageSlot.BANNER, ImageSlot.BACKGROUND), onPick = picker, onClear = vm::clearImage) }
                    item(key = "fields") { FieldsSection(draft, vm) }
                    item(key = "cardStyle") { HeaderStyleSection(draft, onPick = vm::setHeaderStyle) }
                    item(key = "nickColor") { ColorSection(draft.accentArgb, onPick = vm::setAccent) }
                    item(key = "nickFont") { NickFontSection(draft, onPick = vm::setNickFont) }
                    item(key = "nickEffect") { NickEffectSection(draft, onPick = vm::setNickEffect) }
                    item(key = "frameEffect") { FrameEffectSection(draft, onPick = vm::setFrameEffect) }
                    item(key = "badge") { BadgeSection(draft, vm) }
                    item(key = "showcase") { ShowcaseSection(draft, onPin = vm::pinTrack, onUnpin = vm::unpinTrack) }
                    item(key = "links") { LinksSection(draft.links, accent, onAdd = vm::addLink, onRemove = vm::removeLink) }
                    item(key = "privacy") { PrivacySection(draft, vm) }
                    item(key = "bottom") { Spacer(Modifier.navigationBarsPadding().height(4.dp)) }
                }
            }
        }
    }
}

@Composable
private fun rememberImagePicker(vm: EditProfileViewModel): (ImageSlot) -> Unit {
    var pending by remember { mutableStateOf<ImageSlot?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val slot = pending
        pending = null
        if (uri != null && slot != null) vm.importImage(slot, uri)
    }
    return { slot ->
        pending = slot
        launcher.launch("image/*")
    }
}

/** Закреплённый топ-бар: «← Редактирование профиля» и кнопка «Готово» (сохраняет и закрывает). */
@Composable
private fun EditTopBar(accent: Color, saving: Boolean, onClose: () -> Unit, onDone: () -> Unit) {
    val fg = if (accent.luminance() > 0.5f) Color(0xFF121015) else Color.White
    Row(Modifier.fillMaxWidth().height(56.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
        }
        Text(
            "Редактирование профиля",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(accent.copy(alpha = if (saving) 0.55f else 1f))
                .clickable(enabled = !saving, onClick = onDone)
                .padding(horizontal = 18.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(if (saving) "Сохранение…" else "Готово", color = fg, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

// ───────────────────────────── превью ─────────────────────────────

/** Компактная карточка Live Preview фиксированной высоты: баннер, аватар с рамкой, ник со стилем, бейдж и @username. */
@Composable
private fun CompactLivePreview(state: ProfileState, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(22.dp)
    val accent = state.accent
    val banner by rememberRemoteBitmap(state.bannerUri, 900)
    Box(modifier.fillMaxWidth().height(118.dp).glassPanel(accent, shape)) {
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.55f), Color(0xFF2A1730), Color(0xFF121015))))
        )
        val b = banner
        if (b != null) {
            val img = remember(b) { b.asImageBitmap() }
            Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.12f), 1f to Color.Black.copy(alpha = 0.78f)))
        )
        Text(
            "● LIVE",
            color = accent,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
        )
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Avatar(state, 68.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NickText(
                        text = nickOrPlaceholder(state),
                        font = state.nickFont,
                        effect = state.nickEffect,
                        accent = accent,
                        size = 22.sp,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (state.badge.isNotBlank()) TagPill(state.badge, accent)
                }
                val idPart = if (state.publicId.isNotBlank()) "  ·  #${state.publicId}" else ""
                Text("@${state.username}$idPart", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (state.status.isNotBlank()) {
                    Text(state.status, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ───────────────────────────── изображения ─────────────────────────────

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title.uppercase(), color = EditMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, modifier = Modifier.padding(start = 4.dp))
        Column(Modifier.fillMaxWidth().glassPanel(LocalEditAccent.current, RoundedCornerShape(22.dp))) { content() }
    }
}

private fun imageUriOf(state: ProfileState, slot: ImageSlot): String? = when (slot) {
    ImageSlot.AVATAR -> state.avatarUri
    ImageSlot.BANNER -> state.bannerUri
    ImageSlot.BACKGROUND -> state.backgroundUri
}

private fun imageIconOf(slot: ImageSlot): ImageVector = when (slot) {
    ImageSlot.AVATAR -> Icons.Rounded.Person
    ImageSlot.BANNER -> Icons.Rounded.Image
    ImageSlot.BACKGROUND -> Icons.Rounded.Wallpaper
}

@Composable
private fun ImagesSection(title: String, state: ProfileState, slots: List<ImageSlot>, onPick: (ImageSlot) -> Unit, onClear: (ImageSlot) -> Unit) {
    SectionCard(title) {
        slots.forEachIndexed { i, slot ->
            ImageRow(slot.title, imageIconOf(slot), imageUriOf(state, slot) != null, state.accent, onClick = { onPick(slot) }, onClear = { onClear(slot) })
            if (i < slots.lastIndex) Box(Modifier.fillMaxWidth().padding(start = 60.dp).height(1.dp).background(EditLine))
        }
    }
}

@Composable
private fun ImageRow(title: String, icon: ImageVector, isSet: Boolean, accent: Color, onClick: () -> Unit, onClear: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 16.sp)
            Text(if (isSet) "Выбрано" else "Не выбрано", color = if (isSet) accent else EditMuted, fontSize = 12.sp)
        }
        if (isSet) {
            IconButton(onClick = onClear, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Убрать", tint = EditMuted, modifier = Modifier.size(18.dp))
            }
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = EditMuted, modifier = Modifier.size(22.dp))
    }
}

// ───────────────────────────── цвет ─────────────────────────────

@Composable
private fun ColorSection(current: Long, onPick: (Long?) -> Unit) {
    SectionCard("Цвет ника и профиля") {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ResetSwatch(selected = current == DEFAULT_ACCENT, onClick = { onPick(null) })
            ProfilePalette.forEach { c ->
                ColorSwatch(Color(c.toInt()), selected = c == current, onClick = { onPick(c) })
            }
        }
    }
}

@Composable
private fun ColorSwatch(color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(40.dp).border(2.dp, Color.White, CircleShape))
        Box(Modifier.size(if (selected) 31.dp else 36.dp).clip(CircleShape).background(color))
    }
}

@Composable
private fun ResetSwatch(selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(40.dp).border(2.dp, Color.White, CircleShape))
        Box(
            Modifier
                .size(if (selected) 31.dp else 36.dp)
                .clip(CircleShape)
                .background(EditField)
                .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                .drawBehind {
                    val inset = size.minDimension * 0.22f
                    drawLine(
                        color = Color(0xFFEF4444),
                        start = Offset(inset, size.height - inset),
                        end = Offset(size.width - inset, inset),
                        strokeWidth = 2.5.dp.toPx()
                    )
                }
        )
    }
}

// ───────────────────────────── поля ─────────────────────────────

@Composable
private fun FieldsSection(state: ProfileState, vm: EditProfileViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DarkField(state.name, vm::setName, Icons.Rounded.Person, "Никнейм", state.accent)
        DarkField(state.username, vm::setUsername, Icons.Rounded.AlternateEmail, "Юзернейм", state.accent, prefix = "@", capitalization = KeyboardCapitalization.None)
        DarkField(state.status, vm::setStatus, Icons.Rounded.ChatBubbleOutline, "Что нового?", state.accent, singleLine = true)
        DarkField(state.bio, vm::setBio, Icons.Rounded.Info, "О себе", state.accent, singleLine = false, minHeight = 96.dp)
    }
}

@Composable
private fun DarkField(
    value: String,
    onChange: (String) -> Unit,
    icon: ImageVector,
    placeholder: String,
    accent: Color,
    modifier: Modifier = Modifier,
    prefix: String = "",
    singleLine: Boolean = true,
    minHeight: androidx.compose.ui.unit.Dp = 54.dp,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences
) {
    val shape = RoundedCornerShape(18.dp)
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = singleLine,
        textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
        cursorBrush = SolidColor(accent),
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            imeAction = if (singleLine) ImeAction.Next else ImeAction.Default
        ),
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = minHeight)
                    .clip(shape)
                    .background(EditField)
                    .border(1.dp, EditLine, shape)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top
            ) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                if (prefix.isNotEmpty()) {
                    Text(prefix, color = EditMuted, fontSize = 16.sp)
                }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, color = Color.White.copy(alpha = 0.35f), fontSize = 16.sp)
                    inner()
                }
            }
        }
    )
}

// ───────────────────────────── ссылки ─────────────────────────────

@Composable
private fun LinksSection(links: List<ProfileLink>, accent: Color, onAdd: (String, String) -> Boolean, onRemove: (Int) -> Unit) {
    var dialog by remember { mutableStateOf<String?>(null) } // null — закрыт, иначе предустановленное название ("" — своя)
    SectionCard("Ссылки") {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (links.isEmpty()) {
                Text("Ссылок пока нет", color = EditMuted, fontSize = 14.sp)
            } else {
                links.forEachIndexed { i, link -> LinkChip(link, accent) { onRemove(i) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AddButton("+ Discord", accent) { dialog = "Discord" }
                AddButton("Своя ссылка", accent) { dialog = "" }
            }
        }
    }
    val preset = dialog
    if (preset != null) {
        LinkDialog(
            presetTitle = preset,
            accent = accent,
            onDismiss = { dialog = null },
            onConfirm = { t, u -> if (onAdd(t, u)) dialog = null }
        )
    }
}

@Composable
private fun LinkChip(link: ProfileLink, accent: Color, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(EditField).border(1.dp, EditLine, shape).padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Link, null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(link.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(link.url, color = EditMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Удалить ссылку", tint = EditMuted, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun AddButton(text: String, accent: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(text, color = accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun LinkDialog(
    presetTitle: String,
    accent: Color,
    onDismiss: () -> Unit,
    onConfirm: (title: String, url: String) -> Unit
) {
    var title by remember { mutableStateOf(presetTitle) }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = EditDialogBg,
        title = { Text(if (presetTitle.isBlank()) "Своя ссылка" else "Ссылка: $presetTitle", color = Color.White, fontSize = 18.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DarkField(title, { title = it.take(24) }, Icons.Rounded.PhotoLibrary, "Название", accent)
                DarkField(url, { url = it.take(200) }, Icons.Rounded.Link, "https://…", accent, capitalization = KeyboardCapitalization.None)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(title, url) }, enabled = url.isNotBlank()) {
                Text("Добавить", color = if (url.isNotBlank()) accent else EditMuted)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = EditMuted) } }
    )
}

// ───────────────────────────── карточки выбора (вид шапки / шрифт / эффект) ─────────────────────────────

/** Карточка варианта: выбранная подсвечивается рамкой в акцентном цвете профиля. */
@Composable
private fun OptionCard(
    label: String,
    selected: Boolean,
    accent: Color,
    width: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    preview: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .width(width)
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.10f) else EditField)
            .border(if (selected) 2.dp else 1.dp, if (selected) accent else EditLine, shape)
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.fillMaxWidth().height(64.dp), contentAlignment = Alignment.Center) { preview() }
        Text(
            label,
            color = if (selected) accent else Color.White.copy(alpha = 0.85f),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OptionRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) { content() }
}

@Composable
private fun HeaderStyleSection(state: ProfileState, onPick: (HeaderStyle) -> Unit) {
    SectionCard("Стиль карточки") {
        OptionRow {
            HeaderStyle.entries.forEach { style ->
                OptionCard(style.label, state.headerStyle == style, state.accent, 112.dp, { onPick(style) }) {
                    HeaderMini(style, state.accent)
                }
            }
        }
    }
}

/** Схематичное мини-превью компоновки шапки. */
@Composable
private fun HeaderMini(style: HeaderStyle, accent: Color) {
    val shape = RoundedCornerShape(10.dp)
    val line = Color.White.copy(alpha = 0.55f)
    val dim = Color.White.copy(alpha = 0.25f)
    val avatarBrush = Brush.linearGradient(listOf(accent, accent.copy(alpha = 0.45f)))
    Box(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(shape)
            .background(
                if (style == HeaderStyle.ON_BANNER) Brush.linearGradient(listOf(accent.copy(alpha = 0.8f), Color(0xFF2A1730)))
                else Brush.linearGradient(listOf(Color(0xFF2B2631), Color(0xFF2B2631)))
            )
    ) {
        when (style) {
            HeaderStyle.AVATAR -> Row(
                Modifier.fillMaxSize().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(Modifier.size(26.dp).clip(CircleShape).background(avatarBrush))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.width(34.dp).height(5.dp).clip(CircleShape).background(line))
                    Box(Modifier.width(22.dp).height(4.dp).clip(CircleShape).background(dim))
                }
            }
            HeaderStyle.LARGE -> Row(
                Modifier.fillMaxSize().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(avatarBrush))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.width(30.dp).height(8.dp).clip(CircleShape).background(line))
                    Box(Modifier.width(20.dp).height(4.dp).clip(CircleShape).background(dim))
                }
            }
            HeaderStyle.ON_BANNER -> Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.width(32.dp).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.9f)))
                    Box(Modifier.width(20.dp).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.5f)))
                }
            }
            HeaderStyle.CENTERED -> Column(
                Modifier.fillMaxSize().padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
            ) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(avatarBrush))
                Box(Modifier.width(34.dp).height(5.dp).clip(CircleShape).background(line))
                Box(Modifier.width(24.dp).height(4.dp).clip(CircleShape).background(dim))
            }
        }
    }
}

private fun nickOrPlaceholder(state: ProfileState) = state.name.ifBlank { "Никнейм" }

@Composable
private fun NickFontSection(state: ProfileState, onPick: (NickFont) -> Unit) {
    SectionCard("Шрифт ника") {
        OptionRow {
            NickFont.entries.forEach { font ->
                OptionCard(font.label, state.nickFont == font, state.accent, 124.dp, { onPick(font) }) {
                    NickText(
                        text = nickOrPlaceholder(state),
                        font = font,
                        effect = NickEffect.NONE,
                        accent = state.accent,
                        size = 19.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun NickEffectSection(state: ProfileState, onPick: (NickEffect) -> Unit) {
    SectionCard("Эффект ника") {
        OptionRow {
            NickEffect.entries.forEach { effect ->
                OptionCard(effect.label, state.nickEffect == effect, state.accent, 124.dp, { onPick(effect) }) {
                    NickText(
                        text = nickOrPlaceholder(state),
                        font = state.nickFont,
                        effect = effect,
                        accent = state.accent,
                        size = 19.sp
                    )
                }
            }
        }
    }
}

// ───────────────────────────── эффекты рамки ─────────────────────────────

@Composable
private fun FrameEffectSection(state: ProfileState, onPick: (FrameEffect) -> Unit) {
    SectionCard("Эффекты рамки") {
        OptionRow {
            FrameEffect.entries.forEach { fx ->
                OptionCard(fx.label, state.frameEffect == fx, state.accent, 104.dp, { onPick(fx) }) {
                    Avatar(state.copy(frameEffect = fx), 46.dp)
                }
            }
        }
    }
}

// ───────────────────────────── бейдж ─────────────────────────────

private val BadgePresets = listOf("11:11", "ROOT", "APEX", "NEW")

@Composable
private fun BadgeSection(state: ProfileState, vm: EditProfileViewModel) {
    SectionCard("Бейдж-титул") {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DarkField(state.badge, vm::setBadge, Icons.Rounded.Info, "Текст бейджа, например 11:11", state.accent, capitalization = KeyboardCapitalization.None)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BadgePresets.forEach { preset -> AddButton(preset, state.accent) { vm.setBadge(preset) } }
                AddButton("Скрыть", state.accent) { vm.setBadge("") }
            }
        }
    }
}

// ───────────────────────────── приватность ─────────────────────────────

@Composable
private fun PrivacySection(state: ProfileState, vm: EditProfileViewModel) {
    SectionCard("Приватность") {
        PrivacyRow("Публичный профиль", "Виден другим пользователям", state.isPublic, state.accent, vm::setPublic)
        Box(Modifier.fillMaxWidth().padding(start = 14.dp).height(1.dp).background(EditLine))
        PrivacyRow("Показывать текущий трек друзьям", "Друзья видят, что ты слушаешь", state.showNowPlaying, state.accent, vm::setShowNowPlaying)
        Box(Modifier.fillMaxWidth().padding(start = 14.dp).height(1.dp).background(EditLine))
        PrivacyRow("Принимать заявки в Орбиты", "Другие могут отправлять запросы", state.allowOrbitRequests, state.accent, vm::setAllowOrbits)
    }
}

@Composable
private fun PrivacyRow(title: String, subtitle: String, checked: Boolean, accent: Color, onChange: (Boolean) -> Unit) {
    val onAccent = if (accent.luminance() > 0.5f) Color(0xFF121015) else Color.White
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 16.sp)
            Text(subtitle, color = EditMuted, fontSize = 12.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = onAccent,
                checkedTrackColor = accent,
                uncheckedThumbColor = Color.White.copy(alpha = 0.8f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.12f),
                uncheckedBorderColor = Color.White.copy(alpha = 0.25f)
            )
        )
    }
}

// ───────────────────────────── витрина ─────────────────────────────

@Composable
private fun ShowcaseSection(state: ProfileState, onPin: (Int, String, String) -> Unit, onUnpin: (Int) -> Unit) {
    var sheetSlot by remember { mutableIntStateOf(-1) }
    val free = state.showcase.count { it.isEmpty }
    SectionCard("Витрина") {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                state.showcase.take(SHOWCASE_SLOTS).forEach { slot ->
                    Box(Modifier.weight(1f)) {
                        if (slot.isEmpty) {
                            EmptyShowcaseSlot(state.accent) { sheetSlot = slot.index }
                        } else {
                            ShowcaseCover(slot, state.accent, Modifier.fillMaxWidth().clickable { sheetSlot = slot.index })
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(5.dp)
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.6f))
                                    .clickable { onUnpin(slot.index) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Убрать из витрины", tint = Color.White, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
            Text(
                if (free > 0) "Свободно: $free" else "Все слоты заняты — нажми на трек, чтобы заменить",
                color = EditMuted,
                fontSize = 13.sp
            )
        }
    }
    if (sheetSlot >= 0) {
        val slot = state.showcase.getOrNull(sheetSlot)
        ShowcasePickerSheet(
            accent = state.accent,
            current = slot?.takeUnless { it.isEmpty },
            pinned = state.showcase.filterNot { it.isEmpty },
            onPick = { t, a -> onPin(sheetSlot, t, a) },
            onRemove = { onUnpin(sheetSlot) },
            onDismiss = { sheetSlot = -1 }
        )
    }
}

@Composable
private fun EmptyShowcaseSlot(accent: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(shape)
            .background(EditField)
            .border(1.dp, accent.copy(alpha = 0.4f), shape)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, contentDescription = "Добавить трек", tint = accent, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text("Добавить", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

private class PickTrack(val title: String, val artist: String)

private val NoQueue = MutableStateFlow<List<JarvisTrack>>(emptyList())

/** Шторка выбора трека для слота: плейлист (очередь плеера), библиотека (лайки) и история прослушиваний. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShowcasePickerSheet(
    accent: Color,
    current: ShowcaseSlot?,
    pinned: List<ShowcaseSlot>,
    onPick: (title: String, artist: String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val player = LocalJarvisBuiltInPlayer.current
    val queue by (player?.queue ?: NoQueue).collectAsState()

    fun dedupe(l: List<PickTrack>): List<PickTrack> =
        l.filter { it.title.isNotBlank() }.distinctBy { it.artist.trim().lowercase() + "|" + it.title.trim().lowercase() }

    val queueList = remember(queue) { dedupe(queue.map { PickTrack(it.title, it.artist) }) }
    val likedList = remember { dedupe(loadLikedTracks(ctx).map { PickTrack(it.title, it.artist) }) }
    val historyList = remember { dedupe(TrackHistory.all(ctx).map { PickTrack(it.title, it.artist) }) }

    val tabs = listOf(
        "Плейлист" to queueList,
        "Библиотека" to likedList,
        "История" to historyList
    )
    var tab by remember { mutableIntStateOf(tabs.indexOfFirst { it.second.isNotEmpty() }.coerceAtLeast(0)) }
    val list = tabs[tab].second
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = Color(0xFF10141C),
        contentColor = Color.White
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Text("Закрепить трек в витрине", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))

            if (current != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFEF4444).copy(alpha = 0.14f))
                        .clickable {
                            onRemove()
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Delete, null, tint = Color(0xFFEF4444), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Убрать из витрины", color = Color(0xFFEF4444), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (current.artist.isBlank()) current.title else "${current.artist} — ${current.title}",
                            color = EditMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.08f)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                tabs.forEachIndexed { idx, (label, items) ->
                    val sel = tab == idx
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) accent else Color.Transparent)
                            .clickable { tab = idx }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "$label (${items.size})",
                            color = if (sel) (if (accent.luminance() > 0.5f) Color(0xFF121015) else Color.White) else Color.White.copy(alpha = 0.78f),
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            if (list.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                    Text("Здесь пока нет треков", color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp)
                }
            } else {
                LazyColumn(Modifier.fillMaxWidth().height(420.dp)) {
                    itemsIndexed(list, key = { i, t -> "${t.artist}|${t.title}#$i" }) { _, item ->
                        val isPinned = pinned.any {
                            it.title.trim().equals(item.title.trim(), true) && it.artist.trim().equals(item.artist.trim(), true)
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onPick(item.title, item.artist)
                                    onDismiss()
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                val cover = rememberTrackArtwork(item.artist, item.title)
                                if (cover != null) {
                                    Image(cover.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Icon(Icons.Rounded.MusicNote, null, tint = accent, modifier = Modifier.size(20.dp))
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (item.artist.isNotBlank()) {
                                    Text(item.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (isPinned) Icon(Icons.Rounded.Check, contentDescription = "Уже в витрине", tint = accent, modifier = Modifier.size(22.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
