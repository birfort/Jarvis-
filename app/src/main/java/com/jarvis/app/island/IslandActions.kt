package com.jarvis.app.island

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class ActionResult {
    object Ok : ActionResult()
    class Error(val message: String) : ActionResult()
    val ok: Boolean get() = this === Ok
}

/** Единая отправка PendingIntent. OK означает «система приняла», а не «приложение выполнило». */
fun safeSendPendingIntent(context: Context?, pendingIntent: PendingIntent?, fillInIntent: Intent? = null, label: String): ActionResult {
    if (pendingIntent == null) return ActionResult.Error("$label: нет intent")
    return try {
        val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else null
        pendingIntent.send(context, 0, fillInIntent, null, null, null, options)
        ActionResult.Ok
    } catch (e: PendingIntent.CanceledException) {
        ActionResult.Error("$label: действие отменено")
    } catch (e: SecurityException) {
        ActionResult.Error("$label: запрещено системой (${e.message})")
    } catch (e: Exception) {
        ActionResult.Error("$label: ${e.message ?: e.javaClass.simpleName}")
    }
}

object IslandActionLog {
    private const val PREFS = "island_action_log"
    private const val KEY = "items"

    @Synchronized
    fun add(ctx: Context, kind: String, pkg: String, source: String, result: ActionResult) {
        val time = SimpleDateFormat("dd.MM HH:mm:ss", Locale.US).format(Date())
        val res = (result as? ActionResult.Error)?.message?.replace('\n', ' ') ?: "OK"
        val line = "$time · $kind · $pkg · $source · $res"
        val list = (listOf(line) + read(ctx)).take(15)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, list.joinToString("\n")).apply()
    }

    fun read(ctx: Context): List<String> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty().lines().filter { it.isNotBlank() }

    fun toast(ctx: Context, text: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(ctx.applicationContext, text, Toast.LENGTH_SHORT).show() }
    }
}
