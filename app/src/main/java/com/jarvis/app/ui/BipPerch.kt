package com.jarvis.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jarvis.app.bip.BipAvatarView
import com.jarvis.app.island.BuildTracker
import com.jarvis.app.island.CallWatcher
import com.jarvis.app.player.AudioEnergyBus
import kotlinx.coroutines.delay

/** Bip на верхней грани мини-плеера: кивает на бит, прячется при звонке, в каске во время сборки. */
@Composable
fun BipPerch(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    Vibe.init(context)
    if (!Vibe.bip) return
    var inCall by remember { mutableStateOf(false) }
    var building by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<BipAvatarView?>(null) }
    LaunchedEffect(owner, view) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            view?.setActive(true)
            var beating = false
            try {
                while (true) {
                    inCall = CallWatcher.state() != CallWatcher.State.IDLE
                    building = BuildTracker.building
                    val beat = AudioEnergyBus.beatPulse > 0.5f
                    if (beat && !beating) view?.hop()
                    beating = beat
                    delay(60)
                }
            } finally {
                view?.setActive(false)
            }
        }
    }
    if (inCall) return
    Box(modifier.size(44.dp)) {
        AndroidView(factory = { BipAvatarView(it).also { v -> view = v } }, modifier = Modifier.fillMaxSize())
        if (building) Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            drawArc(Color(0xFFFFC857), 180f, 180f, true, Offset(w * 0.22f, 0f), Size(w * 0.56f, w * 0.4f))
            drawRect(Color(0xFFFFC857), Offset(w * 0.14f, w * 0.19f), Size(w * 0.72f, w * 0.06f))
        }
    }
}
