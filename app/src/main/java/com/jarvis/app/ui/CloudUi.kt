@file:OptIn(ExperimentalMaterial3Api::class)

package com.jarvis.app.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush as ComposeBrush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jarvis.app.cloud.Cloud
import com.jarvis.app.cloud.CloudBridge
import com.jarvis.app.cloud.CloudState
import com.jarvis.app.cloud.GithubUpdater
import com.jarvis.app.cloud.Schema
import com.jarvis.app.cloud.Tier
import com.jarvis.app.cloud.currentTier
import com.jarvis.app.island.Entitlements
import com.jarvis.app.ui.auth.JarvisAuthScreen
import com.jarvis.app.ui.dotify.BadgeSpec
import com.jarvis.app.ui.dotify.DotifyCustomizationHost
import com.jarvis.app.ui.dotify.FameBottomSheet
import com.jarvis.app.ui.dotify.FameCipherEngine
import com.jarvis.app.ui.dotify.FameProgressPill
import com.jarvis.app.ui.dotify.GlassCard
import com.jarvis.app.ui.dotify.LibraryHistorySheet
import com.jarvis.app.ui.dotify.ListeningRoomUi
import com.jarvis.app.ui.dotify.OrbitFriendUi
import com.jarvis.app.ui.dotify.SystemMediaBridge
import com.jarvis.app.ui.dotify.OrbitSocialScreen
import com.jarvis.app.ui.dotify.RewardSlot
import com.jarvis.app.ui.dotify.TasteScreen
import com.jarvis.app.ui.dotify.ThemeController
import com.jarvis.app.ui.dotify.UserBadgeNameRow
import com.jarvis.app.ui.dotify.rarityColor
import com.jarvis.app.ui.dotify.rememberFontFamily
import com.jarvis.app.ui.profile.ProfileHost
import com.jarvis.app.ui.theme.J
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.jarvis.app.v101.InventoryCardsGridWithPreview
import com.jarvis.app.v101.JarvisV101

@Composable
fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

fun fmtLeft(ms: Long): String {
    if (ms <= 0) return "истёк"
    val s = ms / 1000
    val d = s / 86400
    val h = (s % 86400) / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (d > 0) "${d}д %02d:%02d:%02d".format(h, m, sec) else "%02d:%02d:%02d".format(h, m, sec)
}

@Composable
fun Pill(text: String, color: Color) {
    Box(Modifier.background(color.copy(alpha = 0.18f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp)) {
        Text(text, color = color, fontSize = 11.sp)
    }
}

@Composable
fun Head(text: String) {
    Text(text, color = J().accent, fontSize = 13.sp, letterSpacing = 2.sp)
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, number: Boolean = false) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = true,
        colors = fieldColors(),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (number) KeyboardType.Number else KeyboardType.Text
        )
    )
}

@Composable
fun Chips(options: List<String>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onPick(o) }, label = { Text(o) }) }
    }
}

private val MARKET_TABS = listOf("Магазин", "Рынок", "Инвентарь", "Промо")
private val CATEGORY_FILTERS = listOf("Все" to "", "Скины" to "SKIN", "Рамки" to "FRAME", "Титулы" to "TITLE", "Эмблемы" to "EMBLEM", "Кейсы" to "CASE")

@Composable
fun CloudScreen(
    modifier: Modifier,
    section: String,
    theme: ThemeController,
    onOpenPlayer: () -> Unit = {},
    bridge: SystemMediaBridge? = null
) {
    val st by Cloud.state.collectAsState()
    val v101CloudManager = remember { JarvisV101.cloud }
    val v101Profile by v101CloudManager.currentUser.collectAsState()
    val v101Inventory by v101CloudManager.inventory.collectAsState()
    val v101Scope = rememberCoroutineScope()
    var profileMode by rememberSaveable { mutableIntStateOf(0) } // 0 = Профиль, 1 = Темы · ОТА
    var showLibrary by remember { mutableStateOf(false) }
    val j = J()
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    val glassAlphaState by theme.glassAlpha.collectAsState()
    val borderAlphaState by theme.borderAlpha.collectAsState()
    val isRoot = st.me?.isRoot == true
    val inProfile = section == "profile"
    var marketTab by rememberSaveable { mutableStateOf("Магазин") }
    var category by rememberSaveable { mutableStateOf("Все") }
    var sub by rememberSaveable { mutableStateOf<String?>(null) }
    val subPage = if (inProfile && !(sub == "admin" && !isRoot)) sub else null
    BackHandler(enabled = subPage != null) { sub = null }
    val errKeys = if (!inProfile) {
        when (marketTab) {
            "Магазин" -> listOf("catalog")
            "Рынок" -> listOf("market", "catalog")
            "Инвентарь" -> listOf("inventory", "catalog")
            else -> listOf("requests")
        }
    } else if (subPage == "orbits") listOf("orbits") else emptyList()

    Column(modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val (txt, col) = when (st.phase) {
                "ready" -> (if (st.rt == "live") "● онлайн · realtime" else "● онлайн") to j.ok
                "offline" -> "● нет сети" to j.warn
                "error" -> "● ошибка" to j.bad
                else -> "● подключаюсь…" to j.muted
            }
            Text(txt, color = col, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
            TextButton(
                onClick = { if (st.phase == "ready") Cloud.refreshAll() else Cloud.retry() },
                enabled = !st.busy
            ) { Text("⟳ Обновить", fontSize = 12.sp, color = accent) }
        }
        if (st.busy || st.phase == "boot") LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 2.dp), color = accent)
        if (st.phase == "error" || st.phase == "offline") {
            GlassCard(theme, Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(st.error, color = j.text, fontSize = 13.sp)
                    TextButton(onClick = { Cloud.retry() }) { Text("Повторить", color = accent) }
                }
            }
        }
        if (st.deviceNote.isNotBlank()) {
            Text("Устройство: ${st.deviceNote}", color = j.warn, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
        }
        if (!inProfile) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MARKET_TABS.forEach { t ->
                    val sel = t == marketTab
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) j.accent.copy(alpha = 0.18f) else Color(0xFF111519).copy(alpha = 0.82f))
                                    .border(1.dp, if (sel) j.accent.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.08f), RoundedCornerShape(50))
                            .clickable { marketTab = t }
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(t, color = if (sel) Color(0xFF04140D) else Color.White.copy(alpha = 0.75f), fontSize = 14.sp, maxLines = 1)
                    }
                }
            }
            if (marketTab == "Магазин") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(accent.copy(alpha = 0.16f)).padding(horizontal = 14.dp, vertical = 9.dp)) {
                        Text("💎 ${st.me?.crystals ?: 0}", color = accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    CATEGORY_FILTERS.forEach { (label, _) ->
                        val sel = label == category
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (sel) Color(0xFFEFFBF5) else Color.White.copy(alpha = 0.07f))
                                .clickable { category = label }
                                .padding(horizontal = 14.dp, vertical = 9.dp)
                        ) {
                            Text(label, color = if (sel) j.accent else Color.White.copy(alpha = 0.75f), fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        if (st.toast.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            GlassCard(theme, Modifier.fillMaxWidth().clickable { Cloud.clearToast() }) {
                Text(st.toast, color = j.text, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
            }
        }
        errKeys.mapNotNull { k -> st.loadErrors[k]?.let { k to it } }.forEach { (k, m) ->
            Text("Не загрузилось ($k): $m", color = j.bad, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.weight(1f)) {
            if (!inProfile) {
                when (marketTab) {
                    "Магазин" -> StorePage(st, theme, CATEGORY_FILTERS.first { it.first == category }.second)
                    "Рынок" -> MarketPage(st, theme)
                    "Инвентарь" -> InventoryCardsGridWithPreview(
                        userNickname = v101Profile?.nickname ?: st.me?.nickname.orEmpty(),
                        items = v101Inventory,
                        onEquipClick = { inv -> v101Scope.launch { v101CloudManager.equipInventoryItem(inv.id) } },
                        onSellClick = { inv, price -> v101Scope.launch { v101CloudManager.listItemOnMarket(inv.id, price) } }
                    )
                    else -> PromoPage(st, theme)
                }
            } else when (subPage) {
                null -> Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(0 to "Профиль", 1 to "Темы · ОТА").forEach { (mode, label) ->
                            val sel = profileMode == mode
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (sel) Color(0xFFEFFBF5) else Color.White.copy(alpha = 0.07f))
                                    .clickable { profileMode = mode }
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                            ) {
                                Text(label, color = if (sel) Color(0xFF04140D) else Color.White.copy(alpha = 0.75f), fontSize = 13.sp, maxLines = 1)
                            }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        when (profileMode) {
                            0 -> ProfileHost(
                                modifier = Modifier.fillMaxSize(),
                                onNavigate = { id ->
                                    when (id) {
                                        "taste", "equip", "orbits" -> { sub = id; true }
                                        "library" -> { showLibrary = true; true }
                                        else -> false
                                    }
                                }
                            )
                            else -> ThemesOtaHome(st, theme) { sub = it }
                        }
                    }
                }
                "equip" -> SubPage("Экипировка", { sub = null }) { EquipPage(st, theme) }
                "orbits" -> OrbitsPage(st, theme) { sub = null }
                "taste" -> TasteScreen(
                    accentColor = accent,
                    glassBg = preset.glassBg.copy(alpha = glassAlphaState),
                    borderColor = preset.glassBorder.copy(alpha = borderAlphaState),
                    onBack = { sub = null }
                )
                "ota" -> SubPage("Обновления (OTA)", { sub = null }) { LazyColumn { item { UpdaterCard() } } }
                "admin" -> SubPage("Админ-панель ${Schema.ROOT_ID}", { sub = null }) { AdminPage(st) }
            }
        }
    }

    if (showLibrary) {
        LibraryHistorySheet(
            accent = accent,
            family = rememberFontFamily(theme),
            bridge = bridge,
            onDismiss = { showLibrary = false }
        )
    }
}

@Composable
private fun SubPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Назад", color = Color.White.copy(alpha = 0.8f)) }
            Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Box(Modifier.weight(1f)) { content() }
    }
}

/**
 * Вкладка «Темы · ОТА»: только оформление, обновления и системные разделы.
 * Блок профиля (карточка, прогресс, аккаунт) живёт в едином ProfileScreen на вкладке «Профиль».
 */
@Composable
private fun ThemesOtaHome(st: CloudState, theme: ThemeController, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var showTheme by remember { mutableStateOf(false) }
    // Тариф для экрана кастомизации: облачный и локальный Entitlements — берём старший.
    val localTier by Entitlements.tierFlow.collectAsState()
    val me = st.me
    val cloudTier = remember(me) { me?.currentTier(System.currentTimeMillis()) ?: Tier.FREE }
    val shownTier = if (localTier.atLeast(cloudTier)) localTier else cloudTier

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 110.dp)) {
        item { Text("Оформление и система", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp, modifier = Modifier.padding(start = 4.dp)) }
        item {
            GlassCard(theme, Modifier.fillMaxWidth()) {
                ProfileRow(Icons.Filled.Palette, "Кастомизация и Темы", "шрифты · плеер · стекло · живой фон") { showTheme = true }
                RowDivider()
                ProfileRow(Icons.Filled.SystemUpdate, "Обновления (OTA)", "версия " + GithubUpdater.currentVersion(ctx)) { onOpen("ota") }
                if (me?.isRoot == true) {
                    RowDivider()
                    ProfileRow(Icons.Filled.AdminPanelSettings, "Админ-панель (${Schema.ROOT_ID})", null) { onOpen("admin") }
                }
            }
        }
    }

    if (showTheme) DotifyCustomizationHost(controller = theme, tier = shownTier, onDismiss = { showTheme = false })
}

/** Предмет инвентаря (титул/эмблема) → бейдж для UserBadgeNameRow. null, если предмет не из моего инвентаря. */
private fun cloudBadge(st: CloudState, invId: String, category: String): BadgeSpec? {
    if (invId.isBlank()) return null
    val inv = st.inventory.firstOrNull { it.id == invId } ?: return null
    val def = st.itemFor(inv.itemCode)
    val label = st.invLabel(inv)
    return BadgeSpec(label = label, rarity = def?.rarity.orEmpty(), category = category, artKey = def?.title ?: label)
}

@Composable
private fun RowDivider() {
    Box(Modifier.fillMaxWidth().padding(start = 56.dp).height(1.dp).background(Color.White.copy(alpha = 0.06f)))
}

@Composable
private fun ProfileRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 16.sp, maxLines = 1)
            if (subtitle != null) Text(subtitle, color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, maxLines = 1)
        }
        Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Color.White.copy(alpha = 0.5f))
    }
}

@Composable
private fun EquipPage(st: CloudState, theme: ThemeController) {
    val me = st.me
    LazyColumn(contentPadding = PaddingValues(bottom = 110.dp)) {
        if (me != null) {
            item {
                GlassCard(theme, Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        EquipRow("skin", "Скин", me.activeSkin, st)
                        EquipRow("frame", "Рамка", me.activeFrame, st)
                        EquipRow("title", "Титул", me.activeTitleItem, st)
                        EquipRow("emblem", "Эмблема", me.activeEmblemItem, st)
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
        item { FameEquipCard(theme) }
    }
}

/** Награды Фейма, надетые локально: титул/эмблема/рамка отображаются в шапке профиля. */
@Composable
private fun FameEquipCard(theme: ThemeController) {
    val ctx = LocalContext.current
    val j = J()
    var tick by remember { mutableIntStateOf(0) }
    val list = remember(tick) { FameCipherEngine.loadAchievements(ctx).filter { it.claimed } }
    GlassCard(theme, Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Награды Фейма", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (list.isEmpty()) {
                Text("Пока нет полученных наград", color = j.muted, fontSize = 12.sp)
            }
            list.forEach { a ->
                val on = FameCipherEngine.isEquipped(ctx, a.id)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(a.rewardLabel, color = j.text, fontSize = 14.sp)
                        Text(a.slot.label, color = j.muted, fontSize = 12.sp)
                    }
                    if (on) {
                        TextButton(onClick = { FameCipherEngine.unequipLocal(ctx, a.slot); tick++ }) { Text("Снять") }
                    } else {
                        TextButton(onClick = { FameCipherEngine.equipLocal(ctx, a.id); tick++ }) { Text("Надеть") }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdaterCard() {
    val ctx = LocalContext.current
    val j = J()
    val st by GithubUpdater.state.collectAsState()
    var saved by remember { mutableStateOf(GithubUpdater.repo(ctx)) }
    var repo by remember { mutableStateOf(saved) }
    var repoMsg by remember { mutableStateOf("") }
    val busy = st.phase == "checking" || st.phase == "downloading"
    SectionCard {
        Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Head("ПРИЛОЖЕНИЕ")
            Text("Версия " + GithubUpdater.currentVersion(ctx), color = j.text, fontSize = 15.sp)
            Field(repo, { repo = it.take(80); repoMsg = "" }, "Репозиторий обновлений (владелец/имя)", Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                JOutlinedButton(
                    onClick = {
                        if (GithubUpdater.setRepo(ctx, repo)) {
                            saved = GithubUpdater.repo(ctx)
                            repo = saved
                            repoMsg = "Репозиторий сохранён: $saved"
                        } else {
                            repoMsg = "Нужен формат владелец/имя, например birfort/Jarvis"
                        }
                    },
                    enabled = !busy && repo.trim() != saved
                ) { Text("Сохранить") }
                JButton(onClick = { GithubUpdater.check(ctx, manual = true) }, enabled = !busy, colors = neonButton()) {
                    Text(if (st.phase == "checking") "Проверяю…" else "Проверить обновления")
                }
            }
            if (repoMsg.isNotBlank()) Text(repoMsg, color = j.muted, fontSize = 12.sp)
            if (st.phase == "available" && st.info != null) {
                Text("Доступна v${st.info?.version.orEmpty()}. Окно обновления открыто поверх экрана.", color = j.ok, fontSize = 13.sp)
            } else if (st.message.isNotBlank()) {
                Text(st.message, color = if (st.phase == "error") j.bad else j.muted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun EquipRow(slot: String, title: String, activeValue: String, st: CloudState) {
    val j = J()
    var open by remember { mutableStateOf(false) }
    val now = rememberNow()
    val byInventory = slot == "title" || slot == "emblem"
    val activeName = when {
        activeValue.isBlank() -> "—"
        byInventory -> st.inventory.firstOrNull { it.id == activeValue }?.let { st.invLabel(it) } ?: activeValue.take(8)
        else -> st.itemFor(activeValue)?.title ?: activeValue
    }
    val options: List<Pair<String, String>> = st.inventory
        .filter { it.expiresAt <= 0 || it.expiresAt > now }
        .mapNotNull { inv ->
            val d = st.itemFor(inv.itemCode)
            if (d == null || d.slot != slot) null
            else if (byInventory) inv.id to st.invLabel(inv)
            else d.code to d.title
        }
        .distinctBy { it.first }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(title, color = j.muted, fontSize = 12.sp)
                Text(activeName, color = j.text, fontSize = 14.sp)
            }
            TextButton(onClick = { open = !open }) { Text(if (open) "Скрыть" else "Сменить") }
        }
        if (open) {
            if (options.isEmpty()) Text("Подходящих предметов в инвентаре нет", color = j.muted, fontSize = 12.sp)
            options.forEach { (value, label) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text(label, color = j.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (value == activeValue) Pill("надето", j.ok)
                    else TextButton(onClick = { Cloud.equip(slot, value); open = false }) { Text("Надеть") }
                }
            }
            if (byInventory && activeValue.isNotBlank()) TextButton(onClick = { Cloud.equip(slot, null); open = false }) { Text("Снять") }
        }
    }
}

@Composable
private fun OrbitsPage(st: CloudState, theme: ThemeController, onBack: () -> Unit) {
    val j = J()
    val preset by theme.currentPreset.collectAsState()
    val glassAlpha by theme.glassAlpha.collectAsState()
    val borderAlpha by theme.borderAlpha.collectAsState()
    val accent = preset.accent
    val glassBg = preset.glassBg.copy(alpha = glassAlpha)
    val borderColor = preset.glassBorder.copy(alpha = borderAlpha)

    val meId = st.me?.userId.orEmpty()
    val myCode = st.me?.publicId ?: "#000000"
    val mySkinTitle = st.itemFor(st.me?.activeSkin.orEmpty())?.title ?: st.me?.activeSkin.orEmpty()
    val octx = LocalContext.current
    val myTitleBadge = FameCipherEngine.equippedAchievement(octx, RewardSlot.TITLE)?.badge()
        ?: cloudBadge(st, st.me?.activeTitleItem.orEmpty(), "TITLE")
    val myEmblemBadge = FameCipherEngine.equippedAchievement(octx, RewardSlot.EMBLEM)?.badge()
        ?: cloudBadge(st, st.me?.activeEmblemItem.orEmpty(), "EMBLEM")

    val incoming = st.orbits.filter { it.pending && it.userA != meId }
    val accepted = st.orbits.filter { it.accepted }
    var choice by remember { mutableStateOf("FRIEND") }

    val customRooms = remember { mutableStateListOf<ListeningRoomUi>() }
    val activeTrackRooms = accepted.filter { it.trackTitle.isNotBlank() }.map { o ->
        val peer = st.peers[o.peer(meId)]
        ListeningRoomUi(
            roomId = "orbit_${o.id}",
            title = "Волна ${peer?.nickname?.ifBlank { peer.publicId } ?: o.peer(meId).take(6)}",
            hostName = peer?.label() ?: o.peer(meId).take(8),
            hostTrack = "${o.trackArtist.ifBlank { "—" }} — ${o.trackTitle}",
            membersCount = 1,
            maxMembers = 2,
            isPrivate = false
        )
    }

    val friends = accepted.map { o ->
        val peerId = o.peer(meId)
        val peer = st.peers[peerId]
        OrbitFriendUi(
            userId = peerId,
            codeId = peer?.publicId ?: "#${peerId.take(6)}",
            nickname = peer?.nickname?.ifBlank { peer.publicId } ?: peerId.take(8),
            isOnline = o.lastPulseMs > 0L || o.trackTitle.isNotBlank(),
            currentTrack = o.trackTitle.ifBlank { null },
            currentArtist = o.trackArtist.ifBlank { null },
            equippedSkin = peer?.let { st.itemFor(it.activeSkin)?.title ?: it.activeSkin }.orEmpty(),
            equippedFrame = peer?.let { st.itemFor(it.activeFrame)?.title ?: it.activeFrame }.orEmpty(),
            equippedTitle = o.kind,
            // инвентарь друга недоступен клиенту — бейдж появится, только если предмет есть в моём инвентаре
            titleBadge = peer?.let { cloudBadge(st, it.activeTitleItem, "TITLE") },
            emblemBadge = peer?.let { cloudBadge(st, it.activeEmblemItem, "EMBLEM") }
        )
    }

    Column(Modifier.fillMaxSize()) {
        if (st.searchMsg.isNotBlank()) {
            Text(st.searchMsg, color = j.warn, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        }
        st.search?.let { p ->
            val kind = Cloud.orbitKindFor(p, choice)
            GlassCard(theme, Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(p.label(), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Pill(kind, accent)
                    }
                    if (p.publicId != "#000001" && p.publicId != "#000002") {
                        Chips(listOf("FRIEND", "SQUAD"), choice) { choice = it }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        JButton(onClick = { Cloud.sendOrbitRequest(p, choice) }, colors = neonButton()) { Text("Добавить в орбиту") }
                        TextButton(onClick = { Cloud.clearSearch() }) { Text("Закрыть", color = Color.White.copy(alpha = 0.7f)) }
                    }
                }
            }
        }
        incoming.forEach { o ->
            GlassCard(theme, Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(st.peers[o.peer(meId)]?.label() ?: o.peer(meId).take(8), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("Заявка в орбиту · ${o.kind}", color = accent, fontSize = 12.sp)
                    }
                    JButton(onClick = { Cloud.acceptOrbit(o) }, colors = neonButton()) { Text("Принять") }
                    TextButton(onClick = { Cloud.removeOrbit(o) }) { Text("✕", color = Color.White.copy(alpha = 0.6f)) }
                }
            }
        }
        OrbitSocialScreen(
            myCodeId = myCode,
            myEquippedSkin = mySkinTitle,
            friends = friends,
            rooms = customRooms + activeTrackRooms,
            shareTrackEnabled = st.shareTrack,
            onToggleShareTrack = { Cloud.setShareTrack(it) },
            onSearchAndAddFriend = { query -> Cloud.searchUser(query) },
            onSendWhisper = { friendId, text ->
                accepted.firstOrNull { it.peer(meId) == friendId }?.let { orbit ->
                    Cloud.whisper(orbit, text, 5)
                }
            },
            onCreateRoom = { title ->
                customRooms.add(
                    0,
                    ListeningRoomUi(
                        roomId = "room_${System.currentTimeMillis()}",
                        title = title,
                        hostName = st.me?.label() ?: myCode,
                        hostTrack = "Эфир запущен",
                        membersCount = 1,
                        maxMembers = 2,
                        isPrivate = false,
                        hostTitleBadge = myTitleBadge,
                        hostEmblemBadge = myEmblemBadge
                    )
                )
                accepted.firstOrNull()?.let { Cloud.pulse(it) }
            },
            onJoinRoom = { roomId ->
                val orbitId = roomId.removePrefix("orbit_")
                accepted.firstOrNull { it.id == orbitId }?.let { Cloud.syncTrack(it) }
            },
            accentColor = accent,
            glassBg = glassBg,
            borderColor = borderColor,
            onBack = onBack
        )
    }
}
