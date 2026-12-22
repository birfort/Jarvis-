package com.jarvis.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.jarvis.app.cloud.Cloud

private val Bad = Color(0xFFFF6B6B)

@Composable
fun PromoRedeemDialog(accent: Color, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var success by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var fails by remember { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }
    val pop = remember { Animatable(0f) }

    LaunchedEffect(fails) {
        if (fails == 0) return@LaunchedEffect
        for (x in listOf(18f, -16f, 12f, -8f, 4f, 0f)) shake.animateTo(x, tween(45))
    }
    LaunchedEffect(success) {
        if (success != null) pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }

    fun activate() {
        if (loading || code.isBlank()) return
        loading = true
        error = null
        Cloud.redeem(code) { ok, text ->
            loading = false
            if (ok) success = text else { error = text; fails++ }
        }
    }

    val edge = if (error != null) Bad else accent
    val shape = RoundedCornerShape(26.dp)
    Dialog(onDismissRequest = { if (!loading) onDismiss() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { translationX = shake.value * density }
                .background(Color(0xF20C1410), shape)
                .background(Brush.verticalGradient(listOf(edge.copy(alpha = 0.16f), Color.Transparent)), shape)
                .border(1.dp, edge.copy(alpha = 0.6f), shape)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val reward = success
            if (reward != null) {
                Box(
                    Modifier
                        .size(96.dp)
                        .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                        .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.55f), Color.Transparent)), CircleShape),
                    contentAlignment = Alignment.Center
                ) { Text("✓", color = accent, fontSize = 52.sp, fontWeight = FontWeight.Bold) }
                Text(reward, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                TextButton(onClick = onDismiss) { Text("Готово", color = accent) }
            } else {
                Text("Промокод", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filterNot { c -> c.isWhitespace() }.uppercase().take(40); error = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("ВВЕДИ КОД") },
                    singleLine = true,
                    enabled = !loading,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { activate() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = accent,
                        focusedLabelColor = accent,
                        cursorColor = accent,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                        errorBorderColor = Bad,
                        errorLabelColor = Bad,
                        errorCursorColor = Bad
                    )
                )
                error?.let { Text(it, color = Bad, fontSize = 13.sp, textAlign = TextAlign.Center) }
                Button(
                    onClick = { activate() },
                    enabled = code.isNotBlank() && !loading,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color(0xFF04140D), disabledContainerColor = accent.copy(alpha = 0.28f))
                ) {
                    if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    else Text("Активировать")
                }
                TextButton(onClick = onDismiss, enabled = !loading) { Text("Закрыть", color = Color.White.copy(alpha = 0.6f)) }
            }
        }
    }
}
