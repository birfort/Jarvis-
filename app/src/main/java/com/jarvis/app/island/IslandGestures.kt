package com.jarvis.app.island

import android.content.Context
import com.jarvis.app.JarvisApp

/** Действия, которые можно повесить на двойной тап и долгое нажатие. */
object IslandGestures {
    fun run(ctx: Context, action: String) {
        val app = ctx.applicationContext as? JarvisApp ?: return
        try {
            when (action) {
                "rec" -> if (HookRecorder.recording) HookRecorder.stop(app) else HookRecorder.start(app)
                "track" -> TrackId.identify(app)
                "voice" -> app.center.armNow()
                "open" -> IslandApi.openMain(app)
                "xray" -> XRay.run(app)
                "lookup" -> ClipProbeActivity.start(app, force = true)
                "qr" -> ClipProbeActivity.start(app, force = true, mode = "qr")
                "quick" -> QuickPanel.show(app)
                "pin" -> QuickPanel.note(app)
                "whisper" -> WhisperBar.show(app)
                "dimmer" -> Dimmer.toggle(app)
            }
        } catch (_: Exception) {
        }
    }
}
