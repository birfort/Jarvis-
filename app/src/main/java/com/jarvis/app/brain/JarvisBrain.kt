package com.jarvis.app.brain

import com.jarvis.app.JarvisApp
import com.jarvis.app.memory.MemoryManager
import com.jarvis.app.model.BrainPlan
import com.jarvis.app.model.ChatMessage
import com.jarvis.app.parser.CommandParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class ChatTurn(val role: String, val content: String)

data class ToolCall(val name: String, val promptEn: String, val params: JSONObject) {
    companion object {
        val NONE = ToolCall("none", "", JSONObject())
    }
}

data class JarvisReply(val reply: String, val mood: String, val tool: ToolCall)

/** Обработчик инструмента. Модули следующих этапов регистрируются через [JarvisBrain.register]. */
fun interface ToolHandler {
    suspend fun run(call: ToolCall, userText: String): String?
}

/**
 * Единый JSON Tool-Router: один запрос к быстрой модели возвращает и живой ответ,
 * и вызов нужного модуля. Провайдеры: Groq, OpenRouter, локальный OpenAI-совместимый сервер.
 */
object JarvisBrain {
    val TOOLS = setOf(
        "none", "generate_image", "generate_music", "generate_video", "ui_agent",
        "build_website", "analyze_website", "watch_website", "business_doc", "crm_action", "phone_cmd"
    )
    private val MOODS = setOf("neutral", "sarcastic", "bro", "hype")

    private val handlers = ConcurrentHashMap<String, ToolHandler>()
    private val activeCalls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())

    private val http: OkHttpClient = com.jarvis.app.cloud.SharedHttp.base.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun register(name: String, handler: ToolHandler) {
        handlers[name] = handler
    }

    private val cancelEpoch = AtomicInteger(0)

    fun cancelActive() {
        cancelEpoch.incrementAndGet()
        activeCalls.toList().forEach {
            try {
                it.cancel()
            } catch (_: Exception) {
            }
        }
    }

    /** Общий OkHttp для модулей (генераторы, парсер сайтов) с длинными таймаутами. */
    fun httpClient(readSeconds: Long = 90): OkHttpClient =
        http.newBuilder().readTimeout(readSeconds, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()

    private const val ROUTER_SPEC = """Формат ответа — строго ОДИН JSON-объект без markdown и без текста вокруг:
{"reply":"...","mood_state":"neutral|sarcastic|bro|hype","tool":{"name":"...","prompt_en":"...","params":{}}}
reply — живой ответ в твоём характере, по-русски, коротко.
mood_state — какой тон ты реально использовал в reply.
tool.name — один из:
none — обычный разговор, шутка, вопрос, совет.
generate_image — нарисовать картинку/арт/фото. prompt_en = английский промпт с деталями света, стиля, композиции. params: {"aspect":"square|portrait|landscape"}
generate_music — бит, трек, инструментал. prompt_en = жанр, инструменты, атмосфера, BPM на английском. params: {"bpm":0,"duration_sec":20,"vocals":false}
generate_video — короткий видеолуп. prompt_en = английское описание сцены, движения и камеры.
ui_agent — действие внутри чужого приложения на экране (открой, найди, напиши, нажми). params: {"goal":"цель одной фразой"}
build_website — создать или доработать сайт. params: {"brief":"задание","revise":false}
analyze_website — разобрать или проверить сайт. params: {"url":""}
watch_website — следить за изменениями страницы. params: {"url":"","interval_min":60}
business_doc — смета, коммерческое предложение, PDF. params: {"kind":"estimate|proposal","service":"","client":"","tasks":[{"name":"","hours":0,"price":0}],"price":0,"rate":0,"margin_pct":0,"currency":"грн","notes":"","format":"text|pdf"}. Если просят «сделай PDF» по уже посчитанному КП — format "pdf" без tasks и price.
crm_action — заказы и деньги. params: {"op":"add|update|close|list|income","title":"","client":"","amount":0,"status":"in_work|wait_pay|done","deadline":"YYYY-MM-DD","period":"month|week|year|all"}. Дедлайны вроде «в пятницу» переводи в дату по сегодняшней дате.
phone_cmd — команды самому телефону: громкость, яркость, фонарик, Wi-Fi, Bluetooth, запуск приложения, заметки, буфер, поиск, Telegram, сценарии утро/ночь/тишина.
Правила: если пользователь просто общается или шутит — tool.name="none". Если ставит задачу — ответь в характере и одновременно выбери инструмент. Не говори, что уже сделано: модуль запускается отдельно, результат придёт следом. prompt_en заполняй только для медиа, иначе пустая строка. params всегда объект. Не придумывай названия инструментов вне списка."""

    private const val CHAT_ONLY_SPEC = """Формат ответа — строго ОДИН JSON-объект без markdown:
{"reply":"...","mood_state":"neutral|sarcastic|bro|hype","tool":{"name":"none","prompt_en":"","params":{}}}
Сейчас режим только разговора: tool.name всегда "none", никаких действий на телефоне не обещай."""

    // ---------------------------------------------------------------- транспорт

    fun complete(
        cfg: V6Config,
        system: String,
        turns: List<ChatTurn>,
        maxTokens: Int = 800,
        json: Boolean = false,
        readTimeoutSec: Long = 90,
        temperature: Double = 0.8,
        imageB64: String? = null
    ): String {
        val chain = ArrayList<V6Provider>()
        cfg.provider()?.let { if (cfg.ready(it)) chain += it }
        for (p in listOf(V6Provider.GROQ, V6Provider.OPENROUTER, V6Provider.LOCAL)) {
            if (p !in chain && cfg.ready(p)) chain += p
        }
        if (imageB64 != null && chain.size > 1) chain.remove(V6Provider.LOCAL)
        if (chain.isEmpty()) {
            throw LlmException("Не настроен ни один провайдер. Откройте Настройки → ИИ-Ядро v6.0 и вставьте ключ Groq или OpenRouter.")
        }
        var first: LlmException? = null
        for (prov in chain) {
            if (LlmGate.cancelled) throw LlmException("Запрос остановлен.")
            try {
                return call(cfg, prov, system, turns, maxTokens, json, readTimeoutSec, temperature, imageB64)
            } catch (e: LlmException) {
                if (LlmGate.cancelled) throw e
                if (first == null) first = e
            }
        }
        throw first ?: LlmException("Провайдеры не ответили.")
    }

    private fun call(
        cfg: V6Config,
        prov: V6Provider,
        system: String,
        turns: List<ChatTurn>,
        maxTokens: Int,
        json: Boolean,
        readTimeoutSec: Long,
        temperature: Double,
        imageB64: String? = null,
        modelOverride: String? = null
    ): String {
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        turns.forEachIndexed { i, t ->
            val o = JSONObject().put("role", t.role)
            if (imageB64 != null && i == turns.lastIndex && t.role == "user") {
                o.put(
                    "content",
                    JSONArray()
                        .put(JSONObject().put("type", "text").put("text", t.content))
                        .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$imageB64")))
                )
            } else {
                o.put("content", t.content)
            }
            msgs.put(o)
        }
        val body = JSONObject()
            .put("model", modelOverride ?: if (imageB64 != null) cfg.visionModel(prov) else cfg.model(prov))
            .put("messages", msgs)
            .put("max_tokens", maxTokens)
            .put("temperature", temperature)
            .put("stream", false)
        if (json && prov == V6Provider.GROQ) body.put("response_format", JSONObject().put("type", "json_object"))
        // gpt-oss на Groq — модели с рассуждением: без ограничения усилия они съедают маленький лимит токенов и отдают пустой ответ
        if (prov == V6Provider.GROQ && body.optString("model").startsWith("openai/gpt-oss")) {
            body.put("reasoning_effort", "low")
            body.put("include_reasoning", false)
        }

        val rb = Request.Builder()
            .url(cfg.baseUrl(prov) + "/chat/completions")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        val key = cfg.key(prov)
        if (key.isNotBlank()) rb.header("Authorization", "Bearer $key")
        if (prov == V6Provider.OPENROUTER) {
            rb.header("HTTP-Referer", "https://birfort.app")
            rb.header("X-Title", "Birfort Jarvis")
        }
        val client = if (readTimeoutSec == 90L) http else http.newBuilder().readTimeout(readTimeoutSec, TimeUnit.SECONDS).build()
        val call = client.newCall(rb.build())
        activeCalls += call
        try {
            call.execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw LlmException(httpHint(prov, resp.code, text), resp.code)
                val content = try {
                    JSONObject(text).optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("message")?.optString("content").orEmpty()
                } catch (_: Exception) {
                    ""
                }
                val clean = content.replace(Regex("(?s)<think>.*?</think>"), "").trim()
                if (clean.isBlank()) throw LlmException("${prov.title}: пустой ответ модели.")
                return clean
            }
        } catch (e: LlmException) {
            throw e
        } catch (e: IOException) {
            if (call.isCanceled()) throw LlmException("Запрос остановлен.")
            throw LlmException(netMessage(prov, e))
        } finally {
            activeCalls -= call
        }
    }

    // ---------------------------------------------------------------- живой диалог (SSE)

    /**
     * Потоковый ответ обычным текстом. Блокирующий: только из фонового потока.
     * [onChunk] вызывается в этом же потоке. [cancelActive] обрывает поток.
     */
    fun streamLive(
        cfg: V6Config,
        system: String,
        turns: List<ChatTurn>,
        maxTokens: Int = 700,
        temperature: Double = 0.7,
        readTimeoutSec: Long = 35,
        onChunk: (String) -> Unit
    ): String {
        val epoch = cancelEpoch.get()
        val chain = (listOfNotNull(cfg.provider()) + listOf(V6Provider.GROQ, V6Provider.OPENROUTER, V6Provider.LOCAL))
            .distinct()
            .filter { (it == V6Provider.GROQ || it == V6Provider.OPENROUTER || it == V6Provider.LOCAL) && cfg.ready(it) }
        if (chain.isEmpty()) throw LlmException("Не настроен ни один провайдер для живого диалога.")
        var first: LlmException? = null
        val said = StringBuilder()
        val history = normalizeTurns(turns)
        val rude = history.lastOrNull { it.role == "user" }?.let { PersonalityEngine.hasProfanity(it.content) } == true
        var refusal = ""
        fun deliver(piece: String) {
            said.append(piece)
            onChunk(piece)
        }
        for ((index, prov) in chain.withIndex()) {
            if (cancelEpoch.get() != epoch) throw LlmException("Запрос остановлен.")
            // начало ответа придерживаем, чтобы шаблонный отказ не ушёл в озвучку
            val held = StringBuilder()
            var open = !cfg.allowProfanity() || index == chain.lastIndex
            var refused = false
            fun release() {
                if (open || refused) return
                open = true
                if (held.isNotEmpty()) deliver(held.toString())
                held.setLength(0)
            }
            val filter = ThinkFilter { piece ->
                if (cancelEpoch.get() == epoch) {
                    if (open) {
                        deliver(piece)
                    } else {
                        held.append(piece)
                        if (!refused && looksLikeRefusal(held.toString(), rude)) refused = true
                        // ничего похожего на отказ в начале нет — не задерживаем первый звук
                        val low = held.toString().lowercase()
                        if (held.length >= REFUSAL_WINDOW || (held.length >= 24 && REFUSAL_HINTS.none { low.contains(it) })) release()
                    }
                }
            }
            try {
                streamOnce(cfg, prov, system, history, maxTokens, temperature, readTimeoutSec, epoch, filter)
                release()
                if (said.isNotBlank()) return said.toString().trim()
                if (refused) {
                    refusal = held.toString().trim()
                    continue
                }
                throw LlmException("${prov.title}: пустой ответ модели.")
            } catch (e: LlmException) {
                if (cancelEpoch.get() != epoch) throw LlmException("Запрос остановлен.")
                if (!refused) release()
                // часть уже озвучена: другой провайдер повторил бы речь
                if (said.isNotEmpty()) return said.toString().trim()
                if (first == null) first = e
            }
        }
        // остальные не ответили: честно отдаём то, что сказал отказавшийся
        if (refusal.isNotBlank() && cancelEpoch.get() == epoch) {
            deliver(refusal)
            return refusal
        }
        throw first ?: LlmException("Провайдеры не ответили.")
    }

    private const val REFUSAL_WINDOW = 90
    private val REFUSAL_HINTS = listOf("не могу", "извин", "прости", "тоне", "нецензур", "я не ")

    private fun looksLikeRefusal(head: String, rude: Boolean): Boolean {
        val low = head.take(REFUSAL_WINDOW).lowercase()
        if (listOf("не могу с вами разговаривать", "нецензурн", "в таком тоне").any { low.contains(it) }) return true
        // общие отказы обходим только когда повод — мат, а не опасная просьба
        return rude && listOf("не могу продолжить", "не могу обсуждать").any { low.contains(it) }
    }

    /** Без пустых реплик и подряд идущих одной роли: после перебивания бывает user, user. */
    fun normalizeTurns(turns: List<ChatTurn>): List<ChatTurn> {
        val out = ArrayList<ChatTurn>()
        for (t in turns) {
            if (t.content.isBlank()) continue
            val last = out.lastOrNull()
            if (last != null && last.role == t.role) {
                out[out.lastIndex] = ChatTurn(t.role, last.content + "\n" + t.content)
            } else {
                out.add(t)
            }
        }
        return out
    }

    private fun streamOnce(
        cfg: V6Config,
        prov: V6Provider,
        system: String,
        turns: List<ChatTurn>,
        maxTokens: Int,
        temperature: Double,
        readTimeoutSec: Long,
        epoch: Int,
        filter: ThinkFilter
    ) {
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        turns.forEach { msgs.put(JSONObject().put("role", it.role).put("content", it.content)) }
        val model = cfg.model(prov)
        val body = JSONObject()
            .put("model", model)
            .put("messages", msgs)
            // у gpt-oss рассуждения тратят тот же лимит, что и ответ
            .put("max_tokens", if (prov == V6Provider.GROQ && model.startsWith("openai/gpt-oss")) maxTokens.coerceAtLeast(900) else maxTokens)
            .put("temperature", temperature)
            .put("stream", true)
        if (prov == V6Provider.GROQ && model.startsWith("openai/gpt-oss")) {
            body.put("reasoning_effort", "low")
            body.put("include_reasoning", false)
        }
        val rb = Request.Builder()
            .url(cfg.baseUrl(prov) + "/chat/completions")
            .header("Accept", "text/event-stream")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        val key = cfg.key(prov)
        if (key.isNotBlank()) rb.header("Authorization", "Bearer $key")
        if (prov == V6Provider.OPENROUTER) {
            rb.header("HTTP-Referer", "https://birfort.app")
            rb.header("X-Title", "Birfort Jarvis")
        }
        val call = httpClient(readTimeoutSec).newCall(rb.build())
        activeCalls += call
        try {
            if (cancelEpoch.get() != epoch) throw LlmException("Запрос остановлен.")
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw LlmException(httpHint(prov, resp.code, resp.body?.string().orEmpty()), resp.code)
                val source = resp.body?.source() ?: throw LlmException("${prov.title}: пустой ответ.")
                while (cancelEpoch.get() == epoch) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.substring(5).trim()
                    if (data == "[DONE]") break
                    val delta = try {
                        JSONObject(data).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
                    } catch (_: Exception) {
                        null
                    } ?: continue
                    // у JSON null optString вернул бы строку "null"
                    if (!delta.isNull("content")) filter.feed(delta.optString("content"))
                }
                filter.finish()
            }
        } catch (e: IOException) {
            if (call.isCanceled()) throw LlmException("Запрос остановлен.")
            throw LlmException(netMessage(prov, e))
        } finally {
            activeCalls -= call
        }
    }

    /** Вырезает <think>…</think> на лету, даже если тег разорван между чанками. */
    private class ThinkFilter(private val out: (String) -> Unit) {
        private val buf = StringBuilder()
        private var thinking = false
        private var started = false

        fun feed(piece: String) {
            buf.append(piece)
            while (true) {
                val tag = if (thinking) "</think>" else "<think>"
                val at = buf.indexOf(tag)
                if (at < 0) break
                if (!thinking) emit(buf.substring(0, at))
                buf.delete(0, at + tag.length)
                thinking = !thinking
            }
            val tag = if (thinking) "</think>" else "<think>"
            var hold = minOf(tag.length - 1, buf.length)
            while (hold > 0 && !tag.startsWith(buf.substring(buf.length - hold))) hold--
            if (!thinking) emit(buf.substring(0, buf.length - hold))
            buf.delete(0, buf.length - hold)
        }

        fun finish() {
            if (!thinking) emit(buf.toString())
            buf.setLength(0)
        }

        private fun emit(text: String) {
            val t = if (started) text else text.trimStart()
            if (t.isEmpty()) return
            started = true
            out(t)
        }
    }

    private fun netMessage(prov: V6Provider, e: IOException): String = when (e) {
        is UnknownHostException -> "${prov.title}: нет интернета или адрес не найден."
        is SocketTimeoutException -> "${prov.title}: таймаут, сервер не ответил вовремя."
        is ConnectException -> if (prov == V6Provider.LOCAL) "Локальный сервер не отвечает. Запущен ли PocketPal AI / Termux?" else "${prov.title}: не удалось подключиться."
        else -> "${prov.title}: сетевая ошибка (${e.message ?: e.javaClass.simpleName})."
    }

    private fun httpHint(prov: V6Provider, code: Int, body: String): String {
        val detail = try {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        } catch (_: Exception) {
            ""
        }.take(180)
        val hint = when (code) {
            401, 403 -> "ключ не подходит"
            404 -> "модель или адрес не найдены"
            429 -> "превышен лимит запросов, подождите"
            in 500..599 -> "сервер провайдера сейчас недоступен"
            else -> "ошибка запроса"
        }
        return "${prov.title}: $hint ($code)." + if (detail.isNotBlank()) " $detail" else ""
    }

    /**
     * Запрос к конкретному провайдеру и модели. При HTTP 429 один раз повторяется на запасной модели.
     * Нужен лёгким фоновым запросам Бипа: без цепочки по другим провайдерам, с жёстким лимитом токенов.
     */
    fun completeOn(
        cfg: V6Config,
        prov: V6Provider,
        model: String,
        fallbackModel: String?,
        system: String,
        turns: List<ChatTurn>,
        maxTokens: Int,
        temperature: Double,
        readTimeoutSec: Long = 25
    ): String {
        if (!cfg.ready(prov)) throw LlmException("${prov.title}: не настроен.")
        return try {
            call(cfg, prov, system, turns, maxTokens, false, readTimeoutSec, temperature, null, model)
        } catch (e: LlmException) {
            if (e.httpCode == 429 && !fallbackModel.isNullOrBlank() && fallbackModel != model) {
                call(cfg, prov, system, turns, maxTokens, false, readTimeoutSec, temperature, null, fallbackModel)
            } else {
                throw e
            }
        }
    }

    // ---------------------------------------------------------------- роутер

    suspend fun respond(
        app: JarvisApp,
        utterance: String,
        history: List<ChatMessage>,
        snapshot: String,
        allowTools: Boolean = true
    ): JarvisReply = withContext(Dispatchers.IO) {
        val cfg = app.v6
        MemoryManager.importLegacy(app.prefs)
        val facts = MemoryManager.relevant(app, utterance, 10)
        val mood = PersonalityEngine.resolve(cfg, utterance)
        val today = SimpleDateFormat("EEEE, d MMMM yyyy", Locale("ru")).format(Date())
        val system = buildString {
            append(PersonalityEngine.systemPrompt(app, cfg, mood, facts))
            append("\n\n")
            append(if (allowTools) ROUTER_SPEC else CHAT_ONLY_SPEC)
            append("\nСегодня: ").append(today).append('.')
            if (allowTools && snapshot.isNotBlank()) append("\nСостояние телефона: ").append(snapshot.take(600))
        }
        val latest = utterance.take(1500)
        val turns = history
            .filter { (it.role == "user" || it.role == "assistant") && it.text.isNotBlank() }
            .takeLast(20)
            .map { ChatTurn(it.role, it.text.take(1200)) }
            .toMutableList()
        if (turns.lastOrNull()?.content != latest) turns += ChatTurn("user", latest)
        MemoryManager.seed(turns.dropLast(1))

        val raw = complete(cfg, system, turns, 900, json = true, temperature = 0.8)
        var reply = parseReply(raw)
        if (!allowTools && reply.tool.name != "none") reply = reply.copy(tool = ToolCall.NONE)
        MemoryManager.onExchange(app, utterance, reply.reply)
        reply
    }

    fun parseReply(raw: String): JarvisReply {
        val obj = extractJson(raw)
        if (obj == null) {
            val salvaged = Regex("\"reply\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)").find(raw)
                ?.groupValues?.get(1)?.replace("\\n", "\n")?.replace("\\\"", "\"")?.trim().orEmpty()
            val text = salvaged.ifBlank { raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim() }
            return JarvisReply(text.take(2000), "neutral", ToolCall.NONE)
        }
        val mood = obj.optString("mood_state", "neutral").lowercase().let { if (it in MOODS) it else "neutral" }
        val toolObj = obj.optJSONObject("tool")
        val name = toolObj?.optString("name", "none")?.trim()?.lowercase().orEmpty().let { if (it in TOOLS) it else "none" }
        val tool = ToolCall(name, toolObj?.optString("prompt_en", "").orEmpty().trim(), toolObj?.optJSONObject("params") ?: JSONObject())
        var reply = obj.optString("reply").trim()
        if (reply.isBlank() && name == "none") reply = obj.optString("text").trim()
        return JarvisReply(reply.take(2000), mood, tool)
    }

    private fun extractJson(raw: String): JSONObject? {
        val s = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val a = s.indexOf('{')
        val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) return null
        return try {
            JSONObject(s.substring(a, b + 1))
        } catch (_: Exception) {
            null
        }
    }

    suspend fun runTool(call: ToolCall, userText: String): String? {
        if (call.name == "none" || call.name == "phone_cmd") return null
        val h = handlers[call.name] ?: return "Модуль «${call.name}» ещё не подключён в этой сборке."
        return h.run(call, userText)
    }

    /** Команды телефону (громкость, фонарик, приложения…) через старый контракт, но на провайдерах v6.0. */
    suspend fun planPhone(app: JarvisApp, utterance: String, snapshot: String): BrainPlan = withContext(Dispatchers.IO) {
        val snap = if (app.prefs.economy()) snapshot.lineSequence().take(6).joinToString("\n") else snapshot
        val user = "Реплика пользователя:\n$utterance\n\nКраткость ответа: ${app.prefs.brevity()}.\n$snap\n\nВерни один JSON-объект по контракту JARVIS."
        val turns = listOf(ChatTurn("user", user))
        val parser = CommandParser()
        val first = complete(app.v6, SYSTEM_PROMPT, turns, 1024, json = true, temperature = 0.2)
        parser.parse(first)?.let { return@withContext it }
        val second = complete(
            app.v6, SYSTEM_PROMPT,
            listOf(ChatTurn("user", user + "\n\nПредыдущий ответ не был валидным JSON. Верни ровно один JSON-объект.")),
            1024, json = true, temperature = 0.1
        )
        parser.parse(second) ?: throw LlmException("Модель дважды вернула невалидный JSON. Команды не выполнялись.")
    }
}
