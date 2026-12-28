@file:OptIn(ExperimentalMaterial3Api::class)

package com.jarvis.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.cloud.AccessReq
import com.jarvis.app.cloud.Cloud
import com.jarvis.app.cloud.CloudState
import com.jarvis.app.cloud.InvItem
import com.jarvis.app.cloud.ItemDef
import com.jarvis.app.cloud.Profile
import com.jarvis.app.cloud.Schema
import com.jarvis.app.ui.dotify.GlassCard
import com.jarvis.app.ui.dotify.ItemArtwork
import com.jarvis.app.ui.dotify.ThemeController
import com.jarvis.app.ui.theme.J
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PAD = PaddingValues(bottom = 24.dp)

private fun mintText(d: ItemDef): String = if (d.limited) "Mint ${d.minted}/${d.maxSupply}" else ""

@Composable
fun FamePage(st: CloudState) {
    val j = J()
    val me = st.me ?: return
    val tracks = me.tracksListened
    val rewards = st.catalog.filter { it.fameTracks > 0 }.sortedBy { it.fameTracks }
    val next = rewards.firstOrNull { it.code == me.fameTarget && it.fameTracks > tracks } ?: rewards.firstOrNull { it.fameTracks > tracks }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PAD) {
        item {
            SectionCard {
                Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Head("ФЕЙМ")
                    Text("Треков прослушано: $tracks", color = j.text, fontSize = 18.sp)
                    if (next != null) {
                        LinearProgressIndicator(progress = { (tracks.toFloat() / next.fameTracks).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = j.accent)
                        Text("До секретной награды: ещё ${next.fameTracks - tracks} из ${next.fameTracks}", color = j.muted, fontSize = 13.sp)
                    } else if (rewards.isNotEmpty()) {
                        Text("Все награды Фейма открыты", color = j.ok, fontSize = 13.sp)
                    }
                }
            }
        }
        if (rewards.isEmpty()) item { Text("Награды Фейма пока не добавлены в каталог.", color = j.muted, fontSize = 13.sp) }
        items(rewards, key = { "fame" + it.code }, contentType = { "row" }) { r ->
            val done = tracks >= r.fameTracks
            val isTarget = me.fameTarget == r.code
            SectionCard {
                Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (done) r.title else "Секретная награда", color = j.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Pill(if (done) "открыто" else "${r.fameTracks} треков", if (done) j.ok else j.muted)
                    }
                    if (done && r.description.isNotBlank()) Text(r.description, color = j.muted, fontSize = 12.sp)
                    if (!done) LinearProgressIndicator(progress = { (tracks.toFloat() / r.fameTracks).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = j.accent2)
                    if (!done) {
                        if (isTarget) TextButton(onClick = { Cloud.setFameTarget(null) }) { Text("Это моя цель · сбросить") }
                        else TextButton(onClick = { Cloud.setFameTarget(r.code) }) { Text("Сделать целью") }
                    }
                }
            }
        }
    }
}

private val GRID_GAP = Arrangement.spacedBy(10.dp)

@Composable
private fun MiniButton(text: String, accent: Color, enabled: Boolean = true, filled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(if (filled) accent.copy(alpha = if (enabled) 1f else 0.22f) else Color.White.copy(alpha = 0.08f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (filled) (if (enabled) Color(0xFF04140D) else Color.White.copy(alpha = 0.55f)) else Color.White.copy(alpha = 0.85f),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ChipGrid2(options: List<String>, selected: String, accent: Color, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.chunked(2).forEach { rowItems ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { o ->
                    val sel = o == selected
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.07f))
                            .clickable { onPick(o) }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(o, color = if (sel) accent else Color.White.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun StorePage(st: CloudState, theme: ThemeController, category: String) {
    val j = J()
    val me = st.me ?: return
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    val shop = st.catalog.filter { it.price > 0 && (category.isBlank() || it.category.equals(category, ignoreCase = true)) }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        horizontalArrangement = GRID_GAP,
        verticalArrangement = GRID_GAP,
        contentPadding = PAD
    ) {
        if (shop.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("Каталог пуст.", color = j.muted, fontSize = 13.sp) }
        items(shop, key = { "shop" + it.code }, contentType = { "row" }) { d ->
            val ownedCount = st.inventory.count { it.itemCode == d.code }
            val soldOut = d.limited && d.minted >= d.maxSupply
            val blockedByRule = d.storeLimit > 0 && ownedCount >= d.storeLimit
            val poor = me.crystals < d.price
            val secret = d.fameTracks > me.tracksListened && ownedCount == 0
            GlassCard(theme, Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (secret) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) { Text("🔒", fontSize = 40.sp) }
                    } else {
                        ItemArtwork(itemKey = d.title, category = d.category, rarity = d.rarity, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                    }
                    Text(if (secret) "Секретный предмет" else d.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("💎 ${d.price}", color = accent, fontSize = 14.sp, maxLines = 1)
                    if (d.limited) Text(mintText(d), color = if (soldOut) j.bad else Color.White.copy(alpha = 0.55f), fontSize = 12.sp, maxLines = 1)
                    val extra = listOfNotNull(
                        if (d.storeLimit == 1L) "1 в руки" else if (d.storeLimit > 1L) "до ${d.storeLimit} шт." else null,
                        if (d.durationDays > 0) "${d.durationDays} дн." else null
                    ).joinToString(" · ")
                    if (extra.isNotBlank()) Text(extra, color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    MiniButton(
                        text = when {
                            soldOut -> "Раскуплено"
                            blockedByRule -> "Лимит"
                            poor -> "Не хватает 💎"
                            else -> "Купить"
                        },
                        accent = accent,
                        enabled = !soldOut && !blockedByRule && !poor
                    ) { Cloud.buy(d) }
                }
            }
        }
    }
}

@Composable
fun InventoryPage(st: CloudState, theme: ThemeController) {
    val j = J()
    val me = st.me ?: return
    val now = rememberNow()
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        horizontalArrangement = GRID_GAP,
        verticalArrangement = GRID_GAP,
        contentPadding = PAD
    ) {
        if (st.inventory.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("Инвентарь пуст. Загляни в магазин.", color = j.muted, fontSize = 13.sp) }
        items(st.inventory, key = { "inv" + it.id }, contentType = { "row" }) { inv -> InvCard(inv, st, me, now, theme) }
    }
}

@Composable
private fun InvCard(inv: InvItem, st: CloudState, me: Profile, now: Long, theme: ThemeController) {
    val j = J()
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    val d = st.itemFor(inv.itemCode)
    var selling by remember(inv.id) { mutableStateOf(false) }
    var price by remember(inv.id) { mutableStateOf("") }
    val equipped = when (d?.slot) {
        "skin" -> me.activeSkin == inv.itemCode
        "frame" -> me.activeFrame == inv.itemCode
        "title" -> me.activeTitleItem == inv.id
        "emblem" -> me.activeEmblemItem == inv.id
        else -> false
    }
    val expired = inv.expiresAt > 0 && inv.expiresAt <= now
    val canSell = d?.tradable == true && !inv.locked && !equipped && !expired
    val slot = d?.slot.orEmpty()
    val equipValue = if (slot == "title" || slot == "emblem") inv.id else inv.itemCode
    val label = st.invLabel(inv)
    GlassCard(theme, Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            ItemArtwork(itemKey = label, category = d?.category.orEmpty(), rarity = d?.rarity.orEmpty(), modifier = Modifier.fillMaxWidth().aspectRatio(1f))
            Text(label, color = if (expired) j.muted else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (inv.mintNumber > 0) {
                Text(
                    if (d != null && d.maxSupply > 0) "Mint #${inv.mintNumber}/${d.maxSupply}" else "Mint #${inv.mintNumber}",
                    color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, maxLines = 1
                )
            }
            val state = listOfNotNull(
                if (equipped) "надето" else null,
                if (inv.locked) "на рынке" else null,
                if (d != null && !d.tradable) "не продаётся" else null
            ).joinToString(" · ")
            if (state.isNotBlank()) Text(state, color = if (equipped) j.ok else Color.White.copy(alpha = 0.5f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (inv.expiresAt > 0) {
                Text(if (expired) "Срок истёк" else "ещё " + fmtLeft(inv.expiresAt - now), color = if (expired) j.bad else Color.White.copy(alpha = 0.5f), fontSize = 11.sp, maxLines = 1)
            }
            if (slot.isNotBlank() && !expired && !equipped) MiniButton("Надеть", accent) { Cloud.equip(slot, equipValue) }
            if (canSell) MiniButton(if (selling) "Отмена" else "На рынок", accent, filled = false) { selling = !selling }
            if (selling) {
                Field(price, { price = it.filter { c -> c.isDigit() }.take(9) }, "Цена, ◈", Modifier.fillMaxWidth(), number = true)
                MiniButton("Выставить", accent, enabled = (price.toLongOrNull() ?: 0L) > 0) {
                    Cloud.listOnMarket(inv, price.toLongOrNull() ?: 0L)
                    selling = false
                }
                Text("Комиссию считает сервер", color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
fun MarketPage(st: CloudState, theme: ThemeController) {
    val j = J()
    val me = st.me ?: return
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        horizontalArrangement = GRID_GAP,
        verticalArrangement = GRID_GAP,
        contentPadding = PAD
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Комиссию рынка считает сервер при каждой сделке.", color = j.muted, fontSize = 12.sp)
        }
        if (st.listings.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("Активных лотов нет.", color = j.muted, fontSize = 13.sp) }
        items(st.listings, key = { "lot" + it.id }, contentType = { "row" }) { l ->
            val d = st.itemFor(l.itemCode)
            val mine = l.sellerId == me.userId
            val seller = if (mine) "ты" else st.peers[l.sellerId]?.label() ?: l.sellerId.take(8)
            val title = d?.title ?: l.itemCode.ifBlank { "Предмет" }
            GlassCard(theme, Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    ItemArtwork(itemKey = title, category = d?.category.orEmpty(), rarity = d?.rarity.orEmpty(), modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                    Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("💎 ${l.price}", color = accent, fontSize = 14.sp, maxLines = 1)
                    if (l.mintNumber > 0) {
                        Text(
                            if (d != null && d.maxSupply > 0) "Mint #${l.mintNumber}/${d.maxSupply}" else "Mint #${l.mintNumber}",
                            color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, maxLines = 1
                        )
                    }
                    Text("Продавец: $seller", color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (mine) MiniButton("Снять", accent, filled = false) { Cloud.cancelListing(l) }
                    else MiniButton(if (me.crystals >= l.price) "Купить" else "Не хватает 💎", accent, enabled = me.crystals >= l.price) { Cloud.buyListing(l) }
                }
            }
        }
    }
}

@Composable
fun PromoPage(st: CloudState, theme: ThemeController) {
    val j = J()
    val preset by theme.currentPreset.collectAsState()
    val accent = preset.accent
    var showPromo by remember { mutableStateOf(false) }
    if (showPromo) PromoRedeemDialog(accent) { showPromo = false }
    var kind by remember { mutableStateOf("TRIAL_CORE") }
    var note by remember { mutableStateOf("") }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PAD) {
        item {
            GlassCard(theme, Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Промокод", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                    MiniButton("Ввести промокод", accent) { showPromo = true }
                }
            }
        }
        item {
            GlassCard(theme, Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Заявка", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                    ChipGrid2(Schema.REQUEST_TYPES, kind, accent) { kind = it }
                    Field(note, { note = it.take(500) }, if (kind == "CUSTOM_TITLE") "Желаемый титул" else "Комментарий", Modifier.fillMaxWidth())
                    MiniButton("Подать заявку", accent, enabled = kind != "CUSTOM_TITLE" || note.isNotBlank()) { Cloud.submitRequest(kind, note); note = "" }
                }
            }
        }
        if (st.myRequests.isNotEmpty()) item { Text("Мои заявки", color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp) }
        items(st.myRequests, key = { "req" + it.id }, contentType = { "row" }) { r ->
            GlassCard(theme, Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(r.kind, color = Color.White, fontSize = 14.sp)
                        if (r.payload.isNotBlank()) Text(r.payload, color = j.muted, fontSize = 12.sp)
                        if (r.grantedMinutes > 0) Text("Выдано: ${r.grantedMinutes} мин", color = j.ok, fontSize = 12.sp)
                    }
                    Pill(r.status, when (r.status) { Schema.ST_APPROVED -> j.ok; Schema.ST_REJECTED -> j.bad; else -> j.warn })
                }
            }
        }
    }
}

@Composable
fun AdminPage(st: CloudState) {
    if (st.me?.isRoot != true) return
    var section by remember { mutableStateOf("Пользователи") }
    Column(Modifier.background(Color.Black).padding(4.dp)) {
        Chips(listOf("Пользователи", "Заявки", "Промокоды", "Казна", "Погода"), section) { section = it }
        Spacer(Modifier.height(8.dp))
        when (section) {
            "Пользователи" -> AdminUsers(st)
            "Заявки" -> AdminRequests(st)
            "Промокоды" -> AdminPromo(st.busy)
            "Погода" -> SeasonAdminOverrideCard()
            else -> AdminTreasury(st)
        }
    }
}

@Composable
private fun AdminUsers(st: CloudState) {
    val j = J()
    var q by remember { mutableStateOf("") }
    var target by remember { mutableStateOf<Profile?>(null) }
    var newId by remember { mutableStateOf("") }
    var role by remember { mutableStateOf("PARTNER") }
    var tier by remember { mutableStateOf("CORE") }
    var minutes by remember { mutableStateOf("1440") }
    LaunchedEffect(Unit) { Cloud.adminLoadUsers("") }
    val live = target?.let { t -> st.users.firstOrNull { it.userId == t.userId } ?: t }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PAD) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(q, { q = it.take(30) }, "Поиск: ID или ник", Modifier.weight(1f))
                JButton(onClick = { Cloud.adminLoadUsers(q) }, colors = neonButton()) { Text("Найти") }
            }
        }
        if (live != null) {
            item {
                SectionCard {
                    Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Head("ВЫБРАН: ${live.publicId} ${live.nickname}")
                        Text("${live.role} · ${live.tier} · ◈ ${live.crystals}", color = j.muted, fontSize = 12.sp)
                        Text("Элитный ID и роль", color = j.text, fontSize = 13.sp)
                        Field(newId, { newId = it.take(7) }, "#000001 … #000099", Modifier.fillMaxWidth())
                        Chips(Schema.ASSIGN_ROLES, role) { role = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            JButton(onClick = { Cloud.adminAssign(live, newId, role) }, enabled = newId.isNotBlank(), colors = neonButton()) { Text("Назначить") }
                            JOutlinedButton(onClick = { Cloud.adminDemote(live) }) { Text("Сбросить в пул") }
                        }
                        Text("Подписка", color = j.text, fontSize = 13.sp)
                        Chips(listOf("CORE", "APEX"), tier) { tier = it }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Field(minutes, { minutes = it.filter { c -> c.isDigit() }.take(9) }, "Минут", Modifier.weight(1f), number = true)
                            JButton(onClick = { Cloud.adminGrant(live, tier, minutes.toLongOrNull() ?: 0L) }, enabled = (minutes.toLongOrNull() ?: 0L) > 0, colors = neonButton()) { Text("Выдать") }
                        }
                        TextButton(onClick = { target = null }) { Text("Снять выбор") }
                    }
                }
            }
        }
        item { Text("Пользователей: ${st.users.size}", color = j.muted, fontSize = 12.sp) }
        items(st.users, key = { "u" + it.userId }, contentType = { "row" }) { u ->
            SectionCard {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(u.label(), color = j.text, fontSize = 14.sp)
                        Text("${u.role} · ${u.tier} · ◈ ${u.crystals}", color = j.muted, fontSize = 12.sp)
                    }
                    TextButton(onClick = { target = u }) { Text("Выбрать") }
                }
            }
        }
    }
}

@Composable
private fun AdminRequests(st: CloudState) {
    val j = J()
    var trial by remember { mutableStateOf("1440") }
    LaunchedEffect(Unit) { Cloud.adminLoadRequests() }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PAD) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(trial, { trial = it.filter { c -> c.isDigit() }.take(9) }, "Минут триала при одобрении", Modifier.weight(1f), number = true)
                TextButton(onClick = { Cloud.adminLoadRequests() }) { Text("Обновить") }
            }
        }
        if (st.requests.isEmpty()) item { Text("Заявок нет.", color = j.muted, fontSize = 13.sp) }
        items(st.requests, key = { "ar" + it.id }, contentType = { "row" }) { r -> RequestCard(r, st, trial.toLongOrNull() ?: 1440L) }
    }
}

@Composable
private fun RequestCard(r: AccessReq, st: CloudState, trialMinutes: Long) {
    val j = J()
    SectionCard {
        Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(r.kind, color = j.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Pill(r.status, when (r.status) { Schema.ST_APPROVED -> j.ok; Schema.ST_REJECTED -> j.bad; else -> j.warn })
            }
            Text(st.peers[r.userId]?.label() ?: r.userId.take(8), color = j.muted, fontSize = 12.sp)
            if (r.payload.isNotBlank()) Text(r.payload, color = j.text, fontSize = 13.sp)
            if (r.grantedMinutes > 0) Text("Выдано: ${r.grantedMinutes} мин", color = j.ok, fontSize = 12.sp)
            if (r.pending) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JButton(onClick = { Cloud.adminResolve(r, true, trialMinutes) }, colors = neonButton()) { Text("Одобрить") }
                    JOutlinedButton(onClick = { Cloud.adminResolve(r, false, trialMinutes) }) { Text("Отклонить") }
                }
                if (r.kind == "VIP_SLOT") Text("После одобрения назначь элитный ID во вкладке «Пользователи»", color = j.muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun AdminPromo(busy: Boolean) {
    val j = J()
    var code by remember { mutableStateOf("") }
    var reward by remember { mutableStateOf("Кристаллы") }
    var amount by remember { mutableStateOf("100") }
    var uses by remember { mutableStateOf("1") }
    var hours by remember { mutableStateOf("72") }
    val sub = reward != "Кристаллы"
    val a = amount.toLongOrNull() ?: 0L
    val u = uses.toLongOrNull() ?: 0L
    val h = hours.toLongOrNull() ?: 0L
    val problem = when {
        code.trim().length < 3 -> "Код: минимум 3 символа"
        a <= 0 || u <= 0 || h <= 0 -> "Количество, активации и срок должны быть больше нуля"
        else -> ""
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PAD) {
        item {
            SectionCard {
                Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Head("НОВЫЙ ПРОМОКОД")
                    Field(code, { code = it.uppercase().filter { c -> !c.isWhitespace() }.take(40) }, "Код", Modifier.fillMaxWidth())
                    TextButton(onClick = { code = randomPromoCode() }) { Text("Сгенерировать случайный") }
                    Text("Тип награды", color = j.muted, fontSize = 12.sp)
                    Chips(listOf("CORE", "APEX", "Кристаллы"), reward) { reward = it }
                    Field(amount, { amount = it.filter { c -> c.isDigit() }.take(9) }, if (sub) "Минут подписки" else "Кристаллов ◈", Modifier.fillMaxWidth(), number = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Field(uses, { uses = it.filter { c -> c.isDigit() }.take(7) }, "Макс. активаций", Modifier.weight(1f), number = true)
                        Field(hours, { hours = it.filter { c -> c.isDigit() }.take(7) }, "Живёт, часов", Modifier.weight(1f), number = true)
                    }
                    if (problem.isNotEmpty()) Text(problem, color = j.muted, fontSize = 12.sp)
                    JButton(
                        onClick = {
                            Cloud.adminCreatePromo(
                                code, if (sub) "SUBSCRIPTION" else "CRYSTALS", if (sub) reward else null, a, u, h
                            )
                        },
                        enabled = problem.isEmpty() && !busy,
                        colors = neonButton()
                    ) { Text(if (busy) "Подожди…" else "Создать") }
                }
            }
        }
    }
}

/** Без похожих символов (0/O, 1/I/L), чтобы код было легко перепечатать. */
private fun randomPromoCode(): String {
    val abc = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    val rnd = java.security.SecureRandom()
    return String(CharArray(10) { abc[rnd.nextInt(abc.length)] })
}

@Composable
private fun AdminTreasury(st: CloudState) {
    val j = J()
    LaunchedEffect(Unit) { Cloud.adminLoadTreasury() }
    val total = st.treasury.sumOf { it.crystals }
    val totalUah = st.treasury.sumOf { it.uah }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PAD) {
        item {
            SectionCard {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Head("КАЗНА")
                        Text(if (st.treasuryLoaded) "◈ $total · %.2f ₴".format(totalUah) else "◈ —", color = j.warn, fontSize = 22.sp)
                        Text(if (st.treasuryLoaded) "по ${st.treasury.size} последним записям" else "данные не получены", color = j.muted, fontSize = 12.sp)
                    }
                    TextButton(onClick = { Cloud.adminLoadTreasury() }) { Text("Обновить") }
                }
            }
        }
        st.loadErrors["treasury"]?.let { err ->
            item { Text(err, color = j.bad, fontSize = 12.sp) }
        }
        if (!st.treasuryLoaded && st.loadErrors["treasury"] == null) {
            item { Text("Загружаю казну…", color = j.muted, fontSize = 13.sp) }
        }
        if (st.treasuryLoaded && st.treasury.isEmpty() && st.loadErrors["treasury"] == null) {
            item { Text("Записей в казне нет.", color = j.muted, fontSize = 13.sp) }
        }
        items(st.treasury, key = { "tr" + it.id + it.createdAt }, contentType = { "row" }) { t ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(t.source.ifBlank { "операция" }, color = j.text, fontSize = 13.sp)
                    if (t.createdAt > 0) Text(SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(t.createdAt)), color = j.muted, fontSize = 11.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text((if (t.crystals > 0) "+" else "") + t.crystals + " ◈", color = if (t.crystals >= 0) j.ok else j.bad, fontSize = 14.sp)
                    if (t.uah != 0.0) Text("%.2f ₴".format(t.uah), color = j.muted, fontSize = 11.sp)
                }
            }
        }
    }
}
