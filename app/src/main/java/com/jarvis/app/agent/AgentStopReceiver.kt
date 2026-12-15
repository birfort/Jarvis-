package com.jarvis.app.agent

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jarvis.app.JarvisApp

class AgentStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? JarvisApp ?: return
        app.stopFromOutside()
    }
}
