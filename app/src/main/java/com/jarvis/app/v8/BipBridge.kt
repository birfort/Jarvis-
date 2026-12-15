package com.jarvis.app.v8

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.jarvis.app.JarvisApp
import com.jarvis.app.bip.BipAvatarView
import com.jarvis.app.bip.BipBrain
import com.jarvis.app.bip.BipEmotion
import com.jarvis.app.bip.BipHost
import com.jarvis.app.bip.BipSkinManager
import com.jarvis.app.bip.BipWhisperBubble
import com.jarvis.app.island.IslandAi
import com.jarvis.app.island.IslandApi

/**
 * v8.0: связка «Остров ↔ Бип». Кнопка «Бип» в раскрытом сообщении передаёт переписку в BipBrain:
 * проверка на манипуляции и подвохи, затем три готовых ответа в капсуле «Шёпот».
 */
object BipBridge {
    private val main = Handler(Looper.getMainLooper())

    fun analyze(ctx: Context, who: String, pkg: String, lines: List<String>) {
        val app = ctx.applicationContext as? JarvisApp ?: return
        if (lines.isEmpty()) return
        if (!BipHost.started) {
            IslandApi.note("Бип выключен", "Включите Бипа в настройках — он покажет ответы в «Шёпоте».", 3500L)
            return
        }
        if (!IslandAi.hasKey(app)) {
            IslandApi.note("Нужен ИИ", "Добавьте ключ в Настройки → ИИ-Ядро.", 3500L)
            return
        }
        IslandApi.note("Бип смотрит", "Проверяю переписку с $who…", 2500L)
        IslandAi.launch {
            val advice = try {
                BipBrain.suggestReplies(app, lines, pkg)
            } catch (e: Exception) {
                IslandAi.ui { IslandApi.note("Бип", e.message ?: "Не получилось проверить.", 3500L) }
                return@launch
            }
            if (advice == null) {
                IslandAi.ui { IslandApi.note("Бип", "Модель не вернула ответов. Попробуйте ещё раз.", 3000L) }
                return@launch
            }
            main.post {
                if (BipHost.inIsland) BipHost.releaseFromIsland()
                if (BipHost.isPocket()) BipHost.exitPocket()
                BipWhisperBubble.setAdvice(advice)
                if (advice.kind != "none") {
                    BipHost.setRim(BipAvatarView.Rim.ALERT)
                    BipHost.react(BipEmotion.SUS, 5000)
                    BipSkinManager.add(app, BipSkinManager.Gain.CAUGHT)
                } else {
                    BipHost.react(BipEmotion.HAPPY, 2500)
                }
                BipHost.hop()
                BipWhisperBubble.show()
            }
        }
    }
}
