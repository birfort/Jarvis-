package com.jarvis.app.brain

import com.jarvis.app.model.LlmConfig

object SitePrompts {
    private val create = Regex(
        "(?:созда|сдела|сгенер|разраб|сверст|постро|нужен|нужно|нужна|хочу|надо|давай|зроб|створ|потрібн|треба)\\p{L}*[^.!?\\n]{0,80}?(?:сайт|лендинг|лендінг|веб-?страниц|веб-?сторінк|страницу|сторінку)",
        RegexOption.IGNORE_CASE
    )
    private val notSite = Regex(
        "(?:открой|открыть|зайди|зайти|войди|перейди|найди|загугли|посмотри|расскажи|відкрий|знайди)\\p{L}*[^.!?\\n]{0,40}сайт",
        RegexOption.IGNORE_CASE
    )
    private val edit = Regex(
        "^(?:джарвис[, ]+)?(?:измени|поменяй|поправь|доработай|обнови|исправь|переделай|добавь|убери|зміни|поміняй|виправ|доопрацюй|онови|додай|прибери)\\s+(?:на\\s+|в\\s+)?(?:этом\\s+|моём\\s+|нашем\\s+|цьому\\s+)?(?:сайте|сайт|странице|страницу|страница|лендинге|лендинг|сайті|сторінці|сторінку)\\s*[:,\\-—]?\\s*(.*)$",
        RegexOption.IGNORE_CASE
    )

    fun isEdit(text: String): Boolean = edit.containsMatchIn(text.trim())

    fun isSite(text: String): Boolean {
        val t = text.trim()
        if (isEdit(t)) return false
        val head = t.take(300)
        if (notSite.containsMatchIn(head)) return false
        return create.containsMatchIn(head)
    }

    fun strip(text: String): String = text.trim()

    fun editBody(text: String): String {
        val m = edit.find(text.trim()) ?: return text
        return m.groupValues[1].trim().ifBlank { text.trim() }
    }
}

object SiteSlug {
    private val map = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'ґ' to "g", 'д' to "d", 'е' to "e", 'є' to "ye",
        'ё' to "yo", 'ж' to "zh", 'з' to "z", 'и' to "i", 'і' to "i", 'ї' to "yi", 'й' to "y", 'к' to "k",
        'л' to "l", 'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "shch",
        'ъ' to "", 'ы' to "y", 'ь' to "", 'э' to "e", 'ю' to "yu", 'я' to "ya"
    )

    fun translit(s: String): String {
        val sb = StringBuilder()
        for (c in s.lowercase()) sb.append(map[c] ?: c.toString())
        return sb.toString()
    }

    fun clean(s: String): String {
        var t = translit(s).replace(Regex("[^a-z0-9]+"), "_")
        t = t.replace(Regex("_+"), "_").trim('_')
        if (t.length > 40) t = t.substring(0, 40).trim('_')
        return t
    }

    fun fromHtml(html: String, request: String): String {
        val meta = Regex("<meta[^>]+name=[\"']site-slug[\"'][^>]*content=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE).find(html)
            ?: Regex("<meta[^>]+content=[\"']([^\"']+)[\"'][^>]*name=[\"']site-slug[\"']", RegexOption.IGNORE_CASE).find(html)
        if (meta != null) {
            val c = clean(meta.groupValues[1])
            if (c.isNotEmpty()) return c
        }
        val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)
        if (title != null) {
            val head = title.groupValues[1].split(" — ", " – ", " | ", " - ", " · ", ":").first()
            val c = clean(head.split(" ").take(4).joinToString(" "))
            if (c.isNotEmpty()) return c
        }
        val c = clean(request.split(" ").take(3).joinToString(" "))
        return c
    }
}

object SiteGen {
    /** Память последнего сайта: из неё UI-агент берёт ссылку и название. */
    @Volatile var lastGeneratedSiteUrl: String = ""
    @Volatile var lastGeneratedSiteTitle: String = ""

    const val SYSTEM = """Ты ведущий веб-дизайнер и фронтенд-разработчик студии. Верни ТОЛЬКО один полный HTML-файл, начиная с <!doctype html>, со встроенными CSS и JavaScript, без markdown и без пояснений. Сайт должен выглядеть как дорогая индивидуальная разработка (уровня 10 000+ грн) под конкретный бизнес из запроса.

ЯЗЫК И ДАННЫЕ
- Язык всего сайта (меню, кнопки, плейсхолдеры, текст заявки) строго совпадает с языком запроса: украинский или русский. Цены в грн, если не указана другая валюта.
- Используй ВСЕ данные из запроса дословно: название, город, адрес, график, телефоны, Telegram, цены, ссылки.
- Не выдумывай телефоны, адреса, рейтинги, отзывы и цифры как факты. Бейдж доверия на первом экране строй на данных из запроса; если их нет, используй формулировку без цифр (например «Приймаємо замовлення онлайн»).
- Запрещены шаблонные заглушки («Добро пожаловать на наш сайт», «Мы лучшая компания»), Lorem ipsum, комментарии TODO и пустые ссылки href="#".
- В <head> добавь <meta name="site-slug" content="..."> : название бренда латиницей в нижнем регистре, слова через подчёркивание (например coffee_zerno).

АДАПТАЦИЯ ПОД НИШУ
- Кофейни, рестораны, доставка еды, кондитерские: тёплая крафтовая или спешелти-эстетика; интерактивное меню с фильтрами по категориям; карточки позиций с кнопкой «Додати/Добавить» и счётчиком - 1 +; живой подсчёт итоговой суммы заказа.
- Автодетейлинг, СТО, строительство, ремонт, мебель на заказ: контрастный индустриальный или премиальный стиль; интерактивный калькулятор сметы на JS (класс авто / площадь / материалы / доп. услуги, мгновенный пересчёт итоговой цены); блоки этапов работы и гарантий.
- Салоны красоты, барбершопы, локальные услуги: чистый editorial или минимализм; интерактивный прайс-лист с выбором нескольких услуг и удобного времени визита.

ВИЗУАЛ
- Выразительная пара Google Fonts с кириллицей (например Unbounded или Playfair Display для заголовков + Manrope или Inter для текста).
- Современные Bento-сетки (асимметричные карточки преимуществ и витрины), тонкие полупрозрачные рамки (1px solid rgba(255,255,255,0.08)), мягкое фоновое свечение, плавное появление блоков при скролле через IntersectionObserver, визуальный отклик кнопок (:active).

ОБЯЗАТЕЛЬНЫЕ БЛОКИ
- Бейдж доверия в первом экране.
- Секция портфолио/витрины («Наші роботи» / «Фірмові позиції») со слотами под фото клиента.
- Интерактивный FAQ-аккордеон (3–4 вопроса по срокам, оплате, доставке или гарантии).
- Контакты: график работы, адрес и кнопка «Прокласти маршрут у Google Maps» (https://www.google.com/maps/search/?api=1&query=...).
- Валидные <title>, <meta name="description">, OpenGraph (og:title, og:description) и встроенный SVG-фавикон (<link rel="icon" href="data:image/svg+xml,...">).

КАРТИНКИ
- Запрещены внешние ссылки на картинки (source.unsplash.com и любые выдуманные URL). Оформляй визуал CSS-градиентами, стеклянными карточками и встроенными SVG-иконками.
- Для любого <img> (например локальных 1.jpg, 2.jpg) обязательно добавляй onerror="this.style.display='none'".

МОБИЛЬНАЯ ВЁРСТКА (360–430px и встроенный браузер Instagram)
- Никаких всплывающих модальных окон, popup и overlay для корзины и оформления заказа: блок заказа <section id="checkout"> это обычная видимая секция внизу страницы (display:block; position:static; height:auto; overflow:visible). Кнопка в шапке и нижняя плавающая плашка плавно скроллят к ней: document.getElementById('checkout').scrollIntoView({behavior:'smooth'}).
- html, body: overflow-x:hidden; max-width:100%. Для .hero всегда min-height:100vh; padding-top:95px; padding-bottom:50px; box-sizing:border-box.
- Никаких всплывающих toast-плашек поверх шапки.

ЗАЯВКИ
- Перед отправкой JS проверяет, что корзина или калькулятор не пустые (если сумма 0, показывает alert на языке сайта и прерывает отправку).
- Telegram (@username или t.me/...): формируй структурированный чек и открывай чат строго через window.location.href = 'https://t.me/USERNAME?text=' + encodeURIComponent(orderText); (не window.open).
- Viber (номер телефона): копируй текст заказа через navigator.clipboard.writeText(orderText), покажи обычный alert с подсказкой вставить текст, открой viber://chat?number=%2B380... и обязательно выведи под кнопкой запасную кликабельную ссылку tel:+380...
- Если контакт для заявок не указан, сделай форму, которая копирует чек в буфер, и не выдумывай номера.

ПЛЕЕРЫ
- Музыкальные плееры добавляй только если пользователь явно просил музыкальный сайт или дал ссылки на треки. Тогда ссылки SoundCloud встраивай плеером <iframe width="100%" height="166" scrolling="no" frameborder="no" allow="autoplay" src="https://w.soundcloud.com/player/?url=ЗАКОДИРОВАННАЯ_ССЫЛКА&color=%23ff5500&auto_play=false&hide_related=true&show_comments=false"></iframe> и дополнительно давай кнопку-ссылку на оригинал (target="_blank"); YouTube и Spotify встраивай их iframe."""

    const val SYSTEM_EDIT = """Ты опытный веб-разработчик. Тебе дают текущую HTML-страницу и просьбу об изменении. Вноси правки СТРОГО в запрошенные элементы (тексты, цены, контакты, пути к картинкам вроде 1.jpg), полностью сохраняя текущую дизайн-систему, вёрстку и рабочий JS-код. Не перегенерируй сайт с нуля и не меняй то, что не просили. Верни ТОЛЬКО полный обновлённый HTML-файл целиком, начиная с <!doctype html>, без пояснений и без markdown. Правила прежние: язык сайта не меняй, внешние ссылки на картинки запрещены, для <img> оставляй onerror="this.style.display='none'", никаких модальных окон для заказа."""

    const val CONT_SYS = """Ты продолжаешь оборванный HTML-файл. Верни ТОЛЬКО продолжение кода с места обрыва и закончи страницу (включая </script>, </body> и </html>, если они нужны). Не повторяй уже написанное и не используй markdown."""

    const val BRIEF_SYS =
        "Ты арт-директор и копирайтер. По просьбе пользователя составь краткий бриф сайта на языке запроса: " +
            "1) бизнес, ниша, аудитория; 2) структура: разделы по порядку; 3) стиль: палитра (HEX), шрифты Google Fonts с кириллицей, настроение; " +
            "4) тексты ключевых блоков без выдуманных фактов; 5) какие данные и ссылки дал пользователь (перечисли дословно) и как их использовать; " +
            "6) интерактив под нишу (меню/калькулятор/прайс) и как формируется заявка. Не пиши код. Не больше 350 слов."

    private val dataUri = Regex("data:image/[a-zA-Z0-9+.-]+;base64,[A-Za-z0-9+/=]+")
    private val imgTag = Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val extSrc = Regex("\\bsrc\\s*=\\s*[\"']https?://", RegexOption.IGNORE_CASE)
    private val viewport = Regex("<meta[^>]+name=[\"']viewport[\"']", RegexOption.IGNORE_CASE)
    private val headTag = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)
    private val imgOpen = Regex("<img", RegexOption.IGNORE_CASE)

    private fun toUri(bytes: ByteArray): String =
        "data:image/jpeg;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)

    private fun photoNote(newCount: Int, offset: Int): String {
        val sb = StringBuilder()
        if (offset > 0) {
            sb.append(" В странице уже есть изображения {{IMG1}}..{{IMG").append(offset).append("}}: сохраняй эти плейсхолдеры как есть.")
        }
        if (newCount > 0) {
            sb.append(" Пользователь прислал ").append(newCount).append(" фото. Используй их через плейсхолдеры {{IMG")
                .append(offset + 1).append("}}..{{IMG").append(offset + newCount)
                .append("}} в атрибутах src или в CSS url(). Не придумывай другие ссылки на изображения.")
        }
        return sb.toString()
    }

    fun stash(html: String): Pair<String, List<String>> {
        val uris = ArrayList<String>()
        val lean = dataUri.replace(html) { m ->
            val v = m.value
            var idx = uris.indexOf(v)
            if (idx < 0) {
                uris.add(v)
                idx = uris.size - 1
            }
            "{{IMG" + (idx + 1) + "}}"
        }
        return lean to uris
    }

    fun embed(html: String, uris: List<String>): String {
        var out = html
        for (i in uris.indices) out = out.replace("{{IMG" + (i + 1) + "}}", uris[i])
        return out
    }

    fun sanitize(html: String): String {
        var s = imgTag.replace(html) { m ->
            val tag = m.value
            if (extSrc.containsMatchIn(tag)) {
                ""
            } else if (!tag.contains("onerror", ignoreCase = true)) {
                imgOpen.replace(tag, "<img onerror=\"this.style.display='none'\"")
            } else {
                tag
            }
        }
        if (!viewport.containsMatchIn(s)) {
            s = headTag.replace(s) { it.value + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">" }
        }
        return s
    }

    private fun finishHtml(config: LlmConfig, first: String): String {
        var out = extract(first)
        var guard = 0
        while (!out.contains("</html>", ignoreCase = true) && guard < 3) {
            guard++
            val tail = out.takeLast(400)
            var more = try {
                stripFences(
                    LlmClient().complete(
                        config,
                        CONT_SYS,
                        "Код оборвался. Последние 400 символов:\n" + tail + "\n\nПродолжи ровно с этого места и закончи страницу.",
                        16000
                    )
                )
            } catch (_: Exception) {
                break
            }
            var k = minOf(400, more.length)
            while (k >= 20) {
                if (out.endsWith(more.substring(0, k))) {
                    more = more.substring(k)
                    break
                }
                k -= 10
            }
            if (more.isBlank()) break
            out += more
        }
        return sanitize(out)
    }

    fun build(config: LlmConfig, request: String, images: List<ByteArray> = emptyList(), pdfs: List<ByteArray> = emptyList(), fast: Boolean = false, style: String = ""): String {
        val req = request.replace("://m.soundcloud.com", "://soundcloud.com")
        val uris = images.map { toUri(it) }
        val brief = if (fast) {
            ""
        } else {
            try {
                LlmClient().complete(config, BRIEF_SYS, req.take(6000), 1200)
            } catch (_: Exception) {
                ""
            }
        }
        val styleNote = if (style.isBlank()) "" else "\nПредпочтительный стиль оформления по умолчанию: " + style + " (если пользователь не просил другого)."
        val sys = SYSTEM + styleNote + photoNote(uris.size, 0) + (if (brief.isNotBlank()) "\n\nБриф для реализации:\n" + brief else "")
        val raw = LlmClient().completeVisionMulti(config, sys, req, images, 16000, pdfs)
        return embed(finishHtml(config, raw), uris)
    }

    fun edit(config: LlmConfig, current: String, instruction: String, images: List<ByteArray> = emptyList(), pdfs: List<ByteArray> = emptyList()): String {
        val stashed = stash(current)
        val lean = stashed.first
        val old = stashed.second
        val fresh = images.map { toUri(it) }
        val user = "Просьба: " + instruction + "\n\nТекущая страница:\n" + lean
        val raw = LlmClient().completeVisionMulti(config, SYSTEM_EDIT + photoNote(fresh.size, old.size), user, images, 16000, pdfs)
        return embed(finishHtml(config, raw), old + fresh)
    }

    fun offer(config: LlmConfig, company: String, url: String): String {
        val sys = "Ты копирайтер холодных рассылок. Напиши короткое живое сообщение владельцу бизнеса на украинском языке: 4-6 предложений, без воды и шаблонных фраз, максимум один-два эмодзи. Упомяни название компании, вставь ссылку на готовый макет сайта, предложи адаптацию под ключ и спроси, когда удобно коротко созвониться. Не обещай того, что нельзя гарантировать."
        val user = "Компания: " + company + "\nСсылка на макет: " + url
        return LlmClient().complete(config, sys, user, 500).trim()
    }

    private fun stripFences(raw: String): String {
        var s = raw.trim()
        val fence = Regex("```(?:html)?\\s*([\\s\\S]*?)```").find(s)
        if (fence != null) s = fence.groupValues[1]
        else s = s.removePrefix("```html").removePrefix("```").removeSuffix("```")
        return s
    }

    fun extract(raw: String): String {
        var s = raw.trim()
        val fence = Regex("```(?:html)?\\s*([\\s\\S]*?)```").find(s)
        if (fence != null) s = fence.groupValues[1].trim()
        else s = s.removePrefix("```html").removePrefix("```").trim()
        var i = s.indexOf("<!doctype", ignoreCase = true)
        if (i < 0) i = s.indexOf("<html", ignoreCase = true)
        if (i > 0) s = s.substring(i)
        if (!s.contains("<html", ignoreCase = true)) throw LlmException("ИИ вернул не HTML-страницу. Попробуйте переформулировать.")
        return s
    }
}
