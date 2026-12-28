package com.jarvis.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.app.data.AppForeground
import com.jarvis.app.data.WindowBrightness
import com.jarvis.app.ui.JarvisRoot
// v10.1.0: явные импорты с алиасами, чтобы не пересекаться с com.jarvis.app.cloud.* и ui.auth.*
import com.jarvis.app.v101.JarvisAuthGate as V101AuthGate
import com.jarvis.app.v101.JarvisCloudManager as V101CloudManager
import com.jarvis.app.v101.JarvisV101
import com.jarvis.app.vm.JarvisViewModel
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    private val listenRequests = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowBrightness.apply = { fraction ->
            val lp = window.attributes
            lp.screenBrightness = fraction.coerceIn(0.01f, 1f)
            window.attributes = lp
        }
        if (intent?.getBooleanExtra(EXTRA_LISTEN, false) == true) {
            listenRequests.value = 1
        }
        if (intent?.getBooleanExtra(EXTRA_ENABLE_BG, false) == true) {
            listenRequests.value = listenRequests.value + 1000
        }
        // только первый запуск: при пересоздании ссылка не обрабатывается повторно
        if (savedInstanceState == null) consumeShared(intent) else intent?.removeExtra(EXTRA_SHARED)
        setContent {
            val vm: JarvisViewModel = viewModel()
            val request by listenRequests.collectAsState()
            LaunchedEffect(request) {
                if (request % 1000 > 0) vm.requestListenFromTile()
                if (request >= 1000) vm.startBackgroundFromUser()
            }
            JarvisCloudEntry(vm)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeShared(intent)
        if (intent.getBooleanExtra(EXTRA_LISTEN, false)) {
            listenRequests.value = listenRequests.value + 1
        }
        if (intent.getBooleanExtra(EXTRA_ENABLE_BG, false)) {
            listenRequests.value = listenRequests.value + 1000
        }
    }

    private fun consumeShared(intent: Intent?) {
        val text = intent?.getStringExtra(EXTRA_SHARED) ?: return
        intent.removeExtra(EXTRA_SHARED)
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            com.jarvis.app.share.SharedInput.accept(text)
        }
    }

    override fun onStart() {
        super.onStart()
        AppForeground.isForeground = true
        com.jarvis.app.listen.room.ListeningRoomManager.onForeground()
        // после обновления APK система не всегда сама переподключает слушатель уведомлений
        com.jarvis.app.island.BirfortMediaListenerService.ensureBound(this)
        if ((application as? JarvisApp)?.secure?.onboardingDone() == true) {
            com.jarvis.app.island.OverlayIslandService.start(this)
        }
    }

    override fun onStop() {
        AppForeground.isForeground = false
        super.onStop()
    }

    override fun onDestroy() {
        WindowBrightness.apply = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SHARED = "shared_text"
        const val EXTRA_LISTEN = "start_listen"
        const val EXTRA_ENABLE_BG = "enable_bg"
    }
}

/**
 * Единая точка входа v10.1.0: сессия Supabase (сохраняется между запусками) -> JarvisAuthGate
 * (вход / регистрация по Email) -> vm.onCloudUserReady(userId) -> JarvisRoot.
 */
@Composable
private fun JarvisCloudEntry(vm: JarvisViewModel) {
    val cloud: V101CloudManager = remember { JarvisV101.cloud }
    val status by JarvisV101.sessionStatus.collectAsState()
    var bootstrappedUid by remember { mutableStateOf<String?>(null) }

    // Идемпотентно: и восстановленная сессия, и onAuthenticated приводят к одному запуску на userId
    val bootstrap: (String) -> Unit = { uid ->
        if (bootstrappedUid != uid) {
            if (bootstrappedUid != null) cloud.clearLocalState() // смена аккаунта без выхода
            bootstrappedUid = uid
            vm.onCloudUserReady(uid)
        }
    }

    val current = status
    val uid: String? = when (current) {
        is SessionStatus.Authenticated -> current.session.user?.id ?: cloud.currentUserId()
        // нет сети при refresh: сессия на диске жива, не выкидываем пользователя на экран входа
        is SessionStatus.RefreshFailure -> cloud.currentUserId()
        else -> null
    }

    when {
        uid != null -> {
            LaunchedEffect(uid) { bootstrap(uid) }
            JarvisRoot(vm)
        }
        current is SessionStatus.Initializing -> CloudSessionSplash()
        else -> {
            LaunchedEffect(Unit) {
                bootstrappedUid = null
                cloud.clearLocalState()
                com.jarvis.app.cloud.CloudBridge.reset()
            }
            V101AuthGate(
                cloudManager = cloud,
                onAuthenticated = { cloud.currentUserId()?.let(bootstrap) }
            )
        }
    }
}

@Composable
private fun CloudSessionSplash() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0C1410)),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(color = Color(0xFF2EE585), strokeWidth = 2.5.dp)
    }
}
