package com.jarvis.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class BirfortWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        for (id in ids) {
            val views = RemoteViews(context.packageName, R.layout.widget_birfort)
            val listen = Intent(context, MainActivity::class.java)
            listen.putExtra(MainActivity.EXTRA_LISTEN, true)
            listen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val bg = Intent(context, MainActivity::class.java)
            bg.putExtra(MainActivity.EXTRA_ENABLE_BG, true)
            bg.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            val open = Intent(context, MainActivity::class.java)
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            views.setOnClickPendingIntent(R.id.widget_mic, PendingIntent.getActivity(context, 11, listen, flags))
            views.setOnClickPendingIntent(R.id.widget_bg_toggle, PendingIntent.getActivity(context, 12, bg, flags))
            views.setOnClickPendingIntent(R.id.widget_title, PendingIntent.getActivity(context, 13, open, flags))
            manager.updateAppWidget(id, views)
        }
    }
}
