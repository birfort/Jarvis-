package com.jarvis.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.model.FeedItem
import com.jarvis.app.ui.theme.J
import com.jarvis.app.ui.theme.LocalSurface
import com.jarvis.app.ui.theme.surfaceId
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun UndoBar(text: String, seconds: Int, onCancel: () -> Unit) {
    val j = J()
    Row(
        Modifier.fillMaxWidth().background(j.warn).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("$text  ·  $seconds с", color = j.bg, modifier = Modifier.weight(1f), fontSize = 13.sp)
        TextButton(onClick = onCancel) {
            Text("ОТМЕНИТЬ", color = j.bg, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun Banner(text: String, onClose: () -> Unit, onClick: (() -> Unit)? = null) {
    val j = J()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(j.card2)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = j.text, modifier = Modifier.weight(1f), fontSize = 13.sp)
        IconButton(onClick = onClose) {
            Icon(Icons.Filled.Close, contentDescription = "Скрыть", tint = j.muted)
        }
    }
}

@Composable
fun InfoCard(text: String) {
    val j = J()
    Card(colors = CardDefaults.cardColors(containerColor = j.card), shape = RoundedCornerShape(16.dp)) {
        Text(text, color = j.text, modifier = Modifier.padding(12.dp), fontSize = 14.sp)
    }
}

@Composable
fun SectionCard(content: @Composable () -> Unit) {
    GlassCard(content)
}

@Composable
fun RowLabel(icon: ImageVector, title: String, value: String) {
    val j = J()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = j.accent)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(title, color = j.text)
            Text(value, color = j.accent2, fontSize = 13.sp)
        }
    }
}

@Composable
fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val j = J()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = j.text)
            if (subtitle.isNotBlank()) Text(subtitle, color = j.muted, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun FeedCard(item: FeedItem) {
    val j = J()
    val (mark, color) = when (item.status) {
        "ok" -> "✅" to j.ok
        "warn" -> "⚠️" to j.warn
        "fail" -> "❌" to j.bad
        else -> "" to j.muted
    }
    val align = if (item.role == "user") Alignment.CenterEnd else Alignment.CenterStart
    val bg = when (item.role) {
        "user" -> j.card2
        "error" -> j.bad.copy(alpha = 0.12f)
        "analysis", "info" -> j.bg.copy(alpha = 0f)
        else -> j.card
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = align) {
        Column(
            Modifier
                .fillMaxWidth(if (item.role == "user") 0.92f else 1f)
                .clip(RoundedCornerShape(16.dp))
                .background(bg)
                .border(1.dp, if (item.role == "user") j.accent.copy(alpha = 0.35f) else j.line, RoundedCornerShape(16.dp))
                .padding(12.dp)
        ) {
            val title = when (item.role) {
                "user" -> "Вы"
                "analysis" -> "Анализ"
                "info" -> "Итог"
                "error" -> "Ошибка"
                else -> "Команда"
            }
            Text("$title  ${formatTime(item.time)}", color = j.muted, fontSize = 11.sp)
            Spacer(Modifier.padding(top = 2.dp))
            Text(
                text = if (mark.isBlank()) item.text else "$mark ${item.text}",
                color = if (item.role == "analysis" || item.role == "info") j.muted else if (item.status != "none") color else j.text,
                fontSize = 14.sp
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = J().accent,
    unfocusedBorderColor = J().line,
    focusedContainerColor = if (J().dark) Color(0xFF14191F).copy(alpha = 0.88f) else Color.Transparent,
    unfocusedContainerColor = if (J().dark) Color(0xFF111519).copy(alpha = 0.82f) else Color.Transparent,
    focusedTextColor = J().text,
    unfocusedTextColor = J().text,
    cursorColor = J().accent,
    focusedLabelColor = J().accent,
    unfocusedLabelColor = J().muted,
    focusedPlaceholderColor = J().muted,
    unfocusedPlaceholderColor = J().muted
)

@Composable
fun neonButton() = ButtonDefaults.buttonColors(
    containerColor = when (LocalSurface.current) {
        "neon" -> J().accent.copy(alpha = 0.14f)
        "glass" -> J().accent.copy(alpha = 0.80f)
        else -> J().accent
    },
    contentColor = if (LocalSurface.current == "neon") J().accent else J().onAccent
)

fun formatTime(time: Long): String {
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(time))
}

fun onOff(value: Boolean?): String = when (value) {
    true -> "включён"
    false -> "выключен"
    null -> "неизвестно"
}
