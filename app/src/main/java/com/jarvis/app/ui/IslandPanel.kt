package com.jarvis.app.ui

import android.Manifest
import androidx.compose.foundation.layout.height
import androidx.compose.ui.text.font.FontWeight
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.jarvis.app.JarvisApp
import com.jarvis.app.agent.JarvisA11yService
import com.jarvis.app.island.BirfortMediaListenerService
import com.jarvis.app.island.IslandApi
import com.jarvis.app.island.IslandHost
import com.jarvis.app.island.IslandPrefs
import com.jarvis.app.island.OverlayIslandService
import com.jarvis.app.model.AliasEntry
import com.jarvis.app.ui.theme.J
import com.jarvis.app.vm.JarvisViewModel

private fun a11yEnabled(ctx: Context): Boolean {
    if (JarvisA11yService.instance != null) return true
    val raw = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
    return raw.contains(ctx.packageName + "/")
}

private fun runtimePerms(): Array<String> {
    val list = arrayListOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.ANSWER_PHONE_CALLS,
        Manifest.permission.RECORD_AUDIO
    )
    list += Manifest.permission.ACCESS_FINE_LOCATION
    list += Manifest.permission.READ_PHONE_STATE
    if (Build.VERSION.SDK_INT >= 31) list += Manifest.permission.BLUETOOTH_CONNECT
    if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
    return list.toTypedArray()
}

private fun granted(ctx: Context, perm: String): Boolean =
    ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

private fun openSafe(ctx: Context, intent: Intent, fallback: Intent? = null) {
    try {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        try {
            if (fallback != null) ctx.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
}

@Composable
private fun StatusDot(ok: Boolean) {
    val j = J()
    Box(Modifier.size(10.dp).clip(CircleShape).background(if (ok) j.ok else j.bad))
}

@Composable
private fun PermRow(title: String, ok: Boolean, button: String, onClick: () -> Unit) {
    val j = J()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StatusDot(ok)
        Text(title, color = j.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
        JOutlinedButton(onClick = onClick) { Text(if (ok) "Настроить" else button) }
    }
}

/** Главный экран: стеклянная карточка разрешений острова и быстрый редактор псевдонимов. */
@Composable
fun IslandPanel(aliases: List<AliasEntry>, vm: JarvisViewModel, showSettingsButton: Boolean = true) {
    val ctx = LocalContext.current
    val j = J()
    var tick by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(IslandPrefs.enabled(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        tick++
        enabled = IslandPrefs.enabled(ctx)
    }

    val overlay = remember(tick) { Settings.canDrawOverlays(ctx) }
    val listener = remember(tick) { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) }
    val a11y = remember(tick) { a11yEnabled(ctx) }
    val perms = remember(tick) { runtimePerms().all { ctx.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } }
    var hadLocation by rememberSaveable { mutableStateOf(false) }
    var hadPhone by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        tick++
        // только новые разрешения геолокации/телефона требуют реакции службы, без её перезапуска
        val gained = (!hadLocation && granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)) ||
            (!hadPhone && granted(ctx, Manifest.permission.READ_PHONE_STATE))
        if (gained && IslandPrefs.enabled(ctx)) OverlayIslandService.refreshForegroundType(ctx)
    }

    Box(Modifier.seasonDrift(cornerRadiusDp = 18.dp, driftHeightDp = 7.dp)) {
        GlassCard {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Динамический остров", color = j.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                val ready = listOf(overlay, listener, a11y, perms)
                Text("${ready.count { it }}/4", color = j.text, fontSize = 12.sp)
                ready.forEach { StatusDot(it) }
                Text(if (open) "▲" else "▼", color = j.muted, fontSize = 12.sp)
            }
            if (open) {
                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (showSettingsButton) {
                        JButton(onClick = {
                            vm.selectTab(com.jarvis.app.model.Tab.SETTINGS)
                            vm.openPage(com.jarvis.app.model.SettingsPage.ISLAND)
                        }, colors = neonButton()) { Text("⚙ Настроить остров") }
                    }
                    Divider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Остров включён", color = j.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Switch(checked = enabled, onCheckedChange = {
                            enabled = it
                            IslandPrefs.setEnabled(ctx, it)
                            if (it) OverlayIslandService.start(ctx) else {
                                OverlayIslandService.stop(ctx)
                                IslandHost.shutdown()
                            }
                        })
                    }
                    Divider()
                    PermRow("Остров поверх всех окон", overlay, "Разрешить") {
                        openSafe(ctx, Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        JButton(onClick = { (ctx.applicationContext as? JarvisApp)?.let { IslandApi.test(it) } }, colors = neonButton()) {
                            Text("Тест острова")
                        }
                    }
                    PermRow("Музыка, тексты, звонки и таймеры", listener, "Включить") {
                        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                            Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                            ComponentName(ctx, BirfortMediaListenerService::class.java).flattenToString()
                        )
                        openSafe(
                            ctx,
                            if (Build.VERSION.SDK_INT >= 30) detail else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        )
                    }
                    PermRow("Зрение и управление экраном", a11y, "Включить") {
                        openSafe(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    Text(
                        "Для APK: Настройки → Приложения → birfort → ⋮ → Разрешить ограниченные настройки",
                        color = j.muted, fontSize = 12.sp
                    )
                    PermRow("Контакты, звонки, Bluetooth, микрофон, геолокация", perms, "Разрешить") {
                        hadLocation = granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                        hadPhone = granted(ctx, Manifest.permission.READ_PHONE_STATE)
                        launcher.launch(runtimePerms())
                    }
                    Divider()
                    QuickAliasEditor(aliases, vm)
                }
            }
        }
    }
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(J().text.copy(alpha = 0.12f)))
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun QuickAliasEditor(aliases: List<AliasEntry>, vm: JarvisViewModel) {
    val j = J()
    var alias by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    Text("Псевдонимы контактов", color = j.accent, fontSize = 13.sp)
    Text("«Позвони папе», «напиши маме привет». Укажите номер или @username.", color = j.muted, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("папа", "мама", "брат", "сестра", "друг").forEach {
            androidx.compose.material3.FilterChip(selected = alias == it, onClick = { alias = it }, label = { Text(it) })
        }
    }
    OutlinedTextField(alias, { alias = it }, Modifier.fillMaxWidth(), label = { Text("Как говорю (папа, Вася…)") }, colors = fieldColors(), singleLine = true)
    OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth(), label = { Text("Номер или @username") }, colors = fieldColors(), singleLine = true)
    JButton(onClick = {
        if (alias.isNotBlank() && value.isNotBlank()) {
            vm.addAlias("contact", alias, value)
            alias = ""
            value = ""
        }
    }, colors = neonButton()) { Text("Добавить") }
    aliases.filter { it.kind == "contact" }.forEach { item ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(item.alias + " → " + item.value, color = j.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
            TextButton(
                onClick = { vm.removeAlias(item) },
                modifier = Modifier.size(36.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
            ) { Text("✕") }
        }
    }
}
