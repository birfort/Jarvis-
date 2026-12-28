package com.jarvis.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.jarvis.app.JarvisApp
import com.jarvis.app.brain.Mood
import com.jarvis.app.model.OrbMode
import com.jarvis.app.runtime.LiveDialogController
import com.jarvis.app.runtime.LiveDialogState
import com.jarvis.app.ui.theme.J

private val Obsidian = Color(0xFF05070C)
private val ObsidianSoft = Color(0xFF0B1019)
private val Glass = Color.White.copy(alpha = 0.06f)
private val GlassEdge = Color.White.copy(alpha = 0.12f)
private val Ink = Color(0xFFEAF2FA)
private val InkDim = Color(0xFF8D9AAB)
private val Ember = Color(0xFFFF5A36)

private val LiveMoods = listOf(Mood.BRO, Mood.SARCASTIC, Mood.NIGHT, Mood.DEBATE, Mood.ROAST)

@Composable
fun LiveScreen(animate: Boolean, rich: Boolean, onClose: () -> Unit, onSetup: () -> Unit) {
    val app = LocalContext.current.applicationContext as JarvisApp
    val live = app.live
    val state by live.dialogState.collectAsState()
    val mood by live.mood.collectAsState()
    val muted by live.muted.collectAsState()
    val session by live.listenSession.collectAsState()
    val profanity by live.profanity.collectAsState()
    var engine by remember { mutableStateOf(app.tts.lastEngine) }
    var cloudError by remember { mutableStateOf(app.tts.lastCloudError) }
    var showError by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            engine = app.tts.lastEngine
            cloudError = app.tts.lastCloudError
            delay(600)
        }
    }
    val j = J()
    val hot = mood == Mood.DEBATE || mood == Mood.ROAST
    val tint = if (hot) Ember else j.accent

    VoiceHost(
        session = session,
        onPartial = { s, t -> live.onPartial(s, t) },
        onResult = { s, t -> live.onResult(s, t) },
        onError = { s, m -> live.onError(s, m) },
        onListening = { _, _ -> },
        onRms = { s, v -> live.onRms(s, v) },
        releaseOnStop = true
    )

    BackHandler(onBack = onClose)

    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> live.onBackground()
                Lifecycle.Event.ON_START -> live.onForeground()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Obsidian, ObsidianSoft, Obsidian)))
            // касания не должны проваливаться на главный экран под нами
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusCapsule(state, tint)
            val degraded = engine == "system" && cloudError.isNotBlank()
            val badge = when (engine) {
                "eleven" -> "11Labs"
                "gemini" -> "Gemini"
                "edge" -> "Edge"
                else -> "System"
            }
            val shape = RoundedCornerShape(50)
            Text(
                badge,
                color = if (degraded) j.warn else InkDim,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(shape)
                    .background(Glass)
                    .border(1.dp, if (degraded) j.warn.copy(alpha = 0.7f) else GlassEdge, shape)
                    .clickable(enabled = cloudError.isNotBlank()) { showError = !showError }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }
        if (showError && cloudError.isNotBlank()) {
            Text(cloudError.take(160), color = j.warn, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val chip = RoundedCornerShape(50)
            Text(
                "Без фильтра",
                color = if (profanity) Ink else InkDim,
                fontSize = 13.sp,
                maxLines = 1,
                modifier = Modifier
                    .clip(chip)
                    .background(if (profanity) Ember.copy(alpha = 0.22f) else Glass)
                    .border(1.dp, if (profanity) Ember.copy(alpha = 0.7f) else GlassEdge, chip)
                    .clickable(role = Role.Switch) { live.toggleProfanity() }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
            LiveMoods.forEach { m ->
                val selected = mood == m
                val color = if (m == Mood.DEBATE || m == Mood.ROAST) Ember else j.accent
                val shape = RoundedCornerShape(50)
                Text(
                    m.title,
                    color = if (selected) Ink else InkDim,
                    fontSize = 13.sp,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(shape)
                        .background(if (selected) color.copy(alpha = 0.22f) else Glass)
                        .border(1.dp, if (selected) color.copy(alpha = 0.7f) else GlassEdge, shape)
                        .clickable(role = Role.Tab) { live.setMood(m) }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }

        if (!app.v6.active()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                SetupCard(j.accent, onSetup)
            }
        } else {
            Spacer(Modifier.height(20.dp))
            Ring(live, state, mood, animate, rich)
            Spacer(Modifier.height(12.dp))
            Subtitles(live, state, tint, Modifier.weight(1f).fillMaxWidth())
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            RoundControl(
                icon = if (muted) Icons.Filled.MicOff else Icons.Filled.Mic,
                label = if (muted) "Включить" else "Выкл. микрофон",
                color = if (muted) j.bad else Ink,
                onClick = live::toggleMute
            )
            val answering = state == LiveDialogState.SPEAKING || state == LiveDialogState.THINKING
            val listening = state == LiveDialogState.LISTENING
            RoundControl(
                icon = if (answering) Icons.Filled.Stop else if (listening) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                label = if (answering) "Перебить" else if (listening) "Пауза" else "Продолжить",
                color = tint,
                onClick = {
                    if (answering) live.interrupt() else if (listening) live.pause() else live.resume()
                }
            )
            RoundControl(icon = Icons.Filled.Close, label = "Выйти", color = Ink, onClick = onClose)
        }
    }
}

@Composable
private fun StatusCapsule(state: LiveDialogState, tint: Color) {
    val label = when (state) {
        LiveDialogState.IDLE -> "Не настроено"
        LiveDialogState.LISTENING -> "Слушаю"
        LiveDialogState.THINKING -> "Думаю"
        LiveDialogState.SPEAKING -> "Говорю"
        LiveDialogState.MUTED -> "Микрофон выкл"
        LiveDialogState.PAUSED -> "Пауза"
        LiveDialogState.ERROR -> "Ошибка"
    }
    val dot = when (state) {
        LiveDialogState.LISTENING, LiveDialogState.THINKING, LiveDialogState.SPEAKING -> tint
        LiveDialogState.ERROR, LiveDialogState.MUTED -> J().bad
        else -> InkDim
    }
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.clip(shape).background(Glass).border(1.dp, GlassEdge, shape).padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Text(label, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/** Уровень звука читается здесь, чтобы не перерисовывать весь экран. */
@Composable
private fun Ring(
    live: LiveDialogController,
    state: LiveDialogState,
    mood: Mood,
    animate: Boolean,
    rich: Boolean
) {
    val level by live.rmsLevel.collectAsState()
    val mode = when (state) {
        LiveDialogState.LISTENING -> OrbMode.LISTEN
        LiveDialogState.THINKING -> OrbMode.THINK
        LiveDialogState.SPEAKING -> OrbMode.SPEAK
        LiveDialogState.ERROR -> OrbMode.ERROR
        else -> OrbMode.IDLE
    }
    LiveRingOrb(
        mode = mode,
        level = level,
        animate = animate,
        rich = rich,
        moodId = mood.id,
        onClick = live::onRingTap,
        modifier = Modifier.size(260.dp)
    )
}

@Composable
private fun Subtitles(live: LiveDialogController, state: LiveDialogState, tint: Color, modifier: Modifier) {
    val partial by live.userPartial.collectAsState()
    val said by live.userFinal.collectAsState()
    val answer by live.assistantText.collectAsState()
    val error by live.errorMessage.collectAsState()
    val scroll = rememberScrollState()
    LaunchedEffect(answer, partial, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Column(
        modifier.verticalScroll(scroll),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val user = partial.ifBlank { said }
        if (user.isNotBlank()) Text(user, color = InkDim, fontSize = 14.sp, textAlign = TextAlign.Center)
        if (partial.isBlank() && answer.isNotBlank()) {
            Text(answer, color = Ink, fontSize = 19.sp, lineHeight = 27.sp, textAlign = TextAlign.Center)
        }
        when {
            state == LiveDialogState.PAUSED ->
                Text("Нажми на кольцо, чтобы продолжить", color = tint, fontSize = 14.sp, textAlign = TextAlign.Center)
            state == LiveDialogState.ERROR ->
                Text((error ?: "Что-то пошло не так.") + "\nНажми на кольцо, чтобы повторить.", color = J().bad, fontSize = 14.sp, textAlign = TextAlign.Center)
            state == LiveDialogState.LISTENING && user.isBlank() ->
                Text("Говори — я слушаю", color = InkDim, fontSize = 14.sp)
        }
    }
}

@Composable
private fun SetupCard(accent: Color, onSetup: () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(Glass).border(1.dp, GlassEdge, shape).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Для живого диалога нужна модель", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text("Добавь ключ Groq или OpenRouter либо адрес локального сервера.", color = InkDim, fontSize = 14.sp, textAlign = TextAlign.Center)
        Text(
            "Настроить ИИ-Ядро v6.0",
            color = Obsidian,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(accent)
                .clickable(role = Role.Button, onClick = onSetup)
                .padding(horizontal = 20.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun RoundControl(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .size(68.dp)
                .clip(CircleShape)
                .background(Glass)
                .border(1.dp, GlassEdge, CircleShape)
                .clickable(role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(28.dp))
        }
        Text(label, color = InkDim, fontSize = 12.sp, maxLines = 1)
    }
}
