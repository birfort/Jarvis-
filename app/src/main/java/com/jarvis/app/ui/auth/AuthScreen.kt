package com.jarvis.app.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.app.cloud.JarvisCloudManager
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.launch

/**
 * AuthGate: оборачивает корневой UI приложения.
 * - Initializing -> тёмный сплэш без мигания экрана входа.
 * - NotAuthenticated -> AuthScreen (вход и регистрация по Email).
 * - Authenticated -> основной контент Jarvis (content(userId)).
 */
@Composable
fun JarvisAuthGate(
    cloudManager: JarvisCloudManager,
    authenticatedContent: @Composable (userId: String) -> Unit
) {
    val sessionStatus by cloudManager.sessionStatus.collectAsState()

    when (val status = sessionStatus) {
        is SessionStatus.Initializing -> {
            JarvisSplashView()
        }

        is SessionStatus.Authenticated -> {
            val uid = status.session.user?.id ?: cloudManager.currentUserId().orEmpty()
            authenticatedContent(uid)
        }

        is SessionStatus.NotAuthenticated,
        is SessionStatus.RefreshFailure -> {
            JarvisAuthScreen(
                onLogin = { email, password ->
                    cloudManager.signInWithEmail(email, password)
                },
                onRegister = { email, password, username ->
                    cloudManager.signUpWithEmail(email, password, username)
                }
            )
        }
    }
}

@Composable
private fun JarvisSplashView() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF07070B)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(
                color = Color(0xFFA855F7),
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(34.dp)
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "JARVIS // SYNCING SESSION",
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 1.4.sp
            )
        }
    }
}

@Composable
fun JarvisAuthScreen(
    onLogin: suspend (email: String, password: String) -> Result<String>,
    onRegister: suspend (email: String, password: String, username: String) -> Result<String>,
    onDismiss: (() -> Unit)? = null,
    onSuccess: ((userId: String) -> Unit)? = null
) {
    var isRegisterMode by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val scope = rememberCoroutineScope()

    val pulseTransition = rememberInfiniteTransition(label = "auth_ambient")
    val glowPulse by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "auth_glow"
    )

    val obsidianBg = Color(0xFF07070B)
    val birfortViolet = Color(0xFFA855F7)
    val dotifyPink = Color(0xFFEC4899)
    val cardShape = RoundedCornerShape(28.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(obsidianBg)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(birfortViolet.copy(alpha = 0.28f * glowPulse), Color.Transparent),
                        center = Offset(size.width * 0.2f, size.height * 0.18f),
                        radius = size.maxDimension * 0.7f
                    ),
                    radius = size.maxDimension * 0.7f,
                    center = Offset(size.width * 0.2f, size.height * 0.18f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(dotifyPink.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.82f),
                        radius = size.maxDimension * 0.65f
                    ),
                    radius = size.maxDimension * 0.65f,
                    center = Offset(size.width * 0.85f, size.height * 0.82f)
                )
            }
            .imePadding()
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(Color(0xFF101018).copy(alpha = 0.92f))
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.16f),
                            birfortViolet.copy(alpha = 0.42f),
                            dotifyPink.copy(alpha = 0.20f)
                        )
                    ),
                    shape = cardShape
                )
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Верхняя строка: HUD-бейдж + кнопка закрытия (если открыто в модальном окне)
            Box(modifier = Modifier.fillMaxWidth()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(0.5.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(birfortViolet)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "JARVIS // CLOUD ACCESS",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 1.2.sp
                    )
                }
                if (onDismiss != null) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Закрыть",
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = if (isRegisterMode) "Создать профиль" else "Вход в систему",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = if (isRegisterMode) {
                    "Синхронизация профиля, орбит и статистики вкуса"
                } else {
                    "Войди по Email, чтобы подгрузить профиль и прогресс"
                },
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 13.sp
            )

            Spacer(modifier = Modifier.height(20.dp))

            // Переключатель Вход / Регистрация
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .padding(4.dp)
            ) {
                AuthModeTab(
                    title = "Вход",
                    selected = !isRegisterMode,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        isRegisterMode = false
                        errorMessage = null
                    }
                )
                AuthModeTab(
                    title = "Регистрация",
                    selected = isRegisterMode,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        isRegisterMode = true
                        errorMessage = null
                    }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            AnimatedVisibility(
                visible = isRegisterMode,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(150))
            ) {
                Column {
                    JarvisGlassTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = "Никнейм",
                        placeholder = "birfort",
                        keyboardType = KeyboardType.Text
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            JarvisGlassTextField(
                value = email,
                onValueChange = { email = it },
                label = "Email",
                placeholder = "you@gmail.com",
                keyboardType = KeyboardType.Email
            )

            Spacer(modifier = Modifier.height(12.dp))

            JarvisGlassTextField(
                value = password,
                onValueChange = { password = it },
                label = "Пароль",
                placeholder = "Минимум 6 символов",
                keyboardType = KeyboardType.Password,
                isPassword = true,
                passwordVisible = passwordVisible,
                onTogglePassword = { passwordVisible = !passwordVisible }
            )

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = errorMessage.orEmpty(),
                    color = Color(0xFFFB7185),
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    if (isLoading) return@Button
                    errorMessage = null
                    isLoading = true
                    scope.launch {
                        val result = if (isRegisterMode) {
                            onRegister(email, password, username)
                        } else {
                            onLogin(email, password)
                        }
                        isLoading = false
                        result.onSuccess { uid ->
                            onSuccess?.invoke(uid)
                        }.onFailure { err ->
                            errorMessage = mapAuthErrorToRussian(err.message)
                        }
                    }
                },
                enabled = !isLoading,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = birfortViolet,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        text = if (isRegisterMode) "Создать аккаунт" else "Войти",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthModeTab(
    title: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(
                if (selected) Color(0xFFA855F7).copy(alpha = 0.28f) else Color.Transparent
            )
            .border(
                width = if (selected) 1.dp else 0.dp,
                color = if (selected) Color(0xFFA855F7).copy(alpha = 0.6f) else Color.Transparent,
                shape = RoundedCornerShape(11.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.55f),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

@Composable
private fun JarvisGlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboardType: KeyboardType,
    isPassword: Boolean = false,
    passwordVisible: Boolean = false,
    onTogglePassword: (() -> Unit)? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        label = { Text(label, fontSize = 12.sp) },
        placeholder = { Text(placeholder, color = Color.White.copy(alpha = 0.30f), fontSize = 13.sp) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (isPassword && !passwordVisible) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        trailingIcon = if (isPassword && onTogglePassword != null) {
            {
                Text(
                    text = if (passwordVisible) "СКРЫТЬ" else "ПОКАЗАТЬ",
                    color = Color(0xFFA855F7),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clickable(onClick = onTogglePassword)
                        .padding(end = 10.dp)
                )
            }
        } else null,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            focusedBorderColor = Color(0xFFA855F7),
            unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
            focusedLabelColor = Color(0xFFA855F7),
            unfocusedLabelColor = Color.White.copy(alpha = 0.55f),
            cursorColor = Color(0xFFA855F7),
            focusedContainerColor = Color.White.copy(alpha = 0.04f),
            unfocusedContainerColor = Color.White.copy(alpha = 0.03f)
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

/**
 * Аккуратная кнопка выхода для экрана профиля / настроек.
 */
@Composable
fun AccountSignOutButton(
    email: String?,
    onSignOutClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFFFB7185).copy(alpha = 0.10f))
            .border(1.dp, Color(0xFFFB7185).copy(alpha = 0.32f), RoundedCornerShape(16.dp))
            .clickable(onClick = onSignOutClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column {
            Text(
                text = "Выйти из аккаунта",
                color = Color(0xFFFB7185),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            if (!email.isNullOrBlank()) {
                Text(
                    text = email,
                    color = Color.White.copy(alpha = 0.50f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
        Text(
            text = "EXIT //",
            color = Color(0xFFFB7185),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

private fun mapAuthErrorToRussian(raw: String?): String {
    val msg = raw.orEmpty()
    return when {
        msg.contains("Invalid login credentials", ignoreCase = true) ->
            "Неверный Email или пароль"
        msg.contains("User already registered", ignoreCase = true) ->
            "Этот Email уже зарегистрирован — переключись на «Вход»"
        msg.contains("Email not confirmed", ignoreCase = true) ->
            "Почта не подтверждена (выключи Confirm email в Supabase Auth)"
        msg.contains("Password should be at least", ignoreCase = true) ->
            "Пароль должен содержать минимум 6 символов"
        msg.contains("Unable to validate email", ignoreCase = true) ->
            "Некорректный формат Email"
        msg.isBlank() -> "Ошибка подключения к серверу"
        else -> msg
    }
}
