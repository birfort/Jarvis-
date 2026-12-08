package com.jarvis.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvis.app.data.AppForeground
import com.jarvis.app.data.WindowBrightness
import com.jarvis.app.ui.JarvisRoot
import com.jarvis.app.vm.JarvisViewModel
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
        setContent {
            val vm: JarvisViewModel = viewModel()
            val request by listenRequests.collectAsState()
            LaunchedEffect(request) {
                if (request % 1000 > 0) vm.requestListenFromTile()
                if (request >= 1000) vm.startBackgroundFromUser()
            }
            JarvisRoot(vm)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_LISTEN, false)) {
            listenRequests.value = listenRequests.value + 1
        }
        if (intent.getBooleanExtra(EXTRA_ENABLE_BG, false)) {
            listenRequests.value = listenRequests.value + 1000
        }
    }

    override fun onStart() {
        super.onStart()
        AppForeground.isForeground = true
        com.jarvis.app.island.OverlayIslandService.start(this)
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
        const val EXTRA_LISTEN = "start_listen"
        const val EXTRA_ENABLE_BG = "enable_bg"
    }
}
