package com.jarvis.app.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

data class SeenNode(
    val id: Int,
    val text: String,
    val viewId: String,
    val clickable: Boolean,
    val editable: Boolean,
    val password: Boolean,
    val scrollable: Boolean,
    val bounds: Rect,
    /** Имя класса вью (Button, EditText…), нужно сжатому дереву экрана агента. */
    val cls: String = ""
)

/** Видимый узел экрана для UI-агента острова. index совпадает с номером узла в [JarvisA11yService.observe]. */
data class UiNode(
    val index: Int,
    val text: String,
    val viewId: String,
    val clickable: Boolean,
    val editable: Boolean,
    val password: Boolean,
    val scrollable: Boolean,
    val bounds: Rect
)

data class ScreenShot(
    val packageName: String,
    val title: String,
    val nodes: List<SeenNode>,
    val treeText: String
)

class JarvisA11yService : AccessibilityService() {
    override fun onServiceConnected() {
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        generation.incrementAndGet()
        try {
            com.jarvis.app.bip.BipScreenObserver.onEvent(event)
        } catch (_: Exception) {
        }
        // автоперевод субтитров видео
        if (event != null) {
            try {
                val vpkg = event.packageName?.toString().orEmpty()
                if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && vpkg.isNotEmpty() &&
                    vpkg != "com.android.systemui" && vpkg != packageName) {
                    com.jarvis.app.island.VideoSubTranslator.leave(vpkg)
                }
                if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                    com.jarvis.app.island.VideoSubTranslator.wants(vpkg)) {
                    com.jarvis.app.island.VideoSubTranslator.onScreen(vpkg, rootInActiveWindow, resources.displayMetrics.heightPixels)
                }
            } catch (_: Exception) {
            }
        }
        // для острова: экранная клавиатура и переднее приложение (полноэкранное видео и игры)
        if (event != null && (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED)) {
            try {
                val ime = windows?.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD } == true
                com.jarvis.app.island.IslandHost.setIme(ime)
                val imeTop = if (ime) {
                    val r = android.graphics.Rect()
                    windows?.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.getBoundsInScreen(r)
                    r.top
                } else 0
                com.jarvis.app.bip.BipHost.onIme(ime, imeTop)
                val pkg = event.packageName?.toString().orEmpty()
                if (!ime && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg.isNotEmpty() &&
                    pkg != "com.android.systemui" && pkg != packageName) {
                    com.jarvis.app.island.IslandHost.onForegroundApp(pkg)
                }
            } catch (_: Exception) {
            }
        }
        // запасной канал для острова: индикатор записи экрана в статус-баре
        if (event != null && event.packageName == "com.android.systemui") {
            val label = (event.text?.joinToString(" ").orEmpty() + " " + event.contentDescription?.toString().orEmpty()).trim()
            if (label.isNotEmpty()) {
                try {
                    com.jarvis.app.island.SystemIslandTracker.a11yHint(label)
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onInterrupt() = Unit

    fun observe(): ScreenShot {
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        val title = windowTitle()
        val nodes = ArrayList<SeenNode>()
        if (root != null) {
            walk(root, nodes, 0)
            root.recycle()
        }
        val tree = buildString {
            append("package=").append(pkg).append('\n')
            append("title=").append(title).append('\n')
            nodes.forEach { n ->
                append('#').append(n.id)
                append(if (n.clickable) " click" else "")
                append(if (n.editable) " edit" else "")
                append(if (n.password) " password" else "")
                append(if (n.scrollable) " scroll" else "")
                if (n.viewId.isNotBlank()) append(" id=").append(n.viewId.substringAfterLast('/'))
                if (n.text.isNotBlank()) append(" «").append(n.text.take(80)).append('»')
                append('\n')
            }
        }
        return ScreenShot(pkg, title, nodes, tree.take(6000))
    }

    /** Список видимых узлов текущего экрана. */
    fun dumpScreenNodes(): List<UiNode> = observe().nodes.map {
        UiNode(it.id, it.text, it.viewId, it.clickable, it.editable, it.password, it.scrollable, it.bounds)
    }

    fun clickNode(index: Int): Boolean = tapId(index)

    /** Ввод через ACTION_SET_TEXT, пауза 300 мс и сверка текста узла. Пароли не трогает. */
    suspend fun inputTextAndVerify(index: Int, text: String): Boolean {
        if (!typeText(index, text)) return false
        kotlinx.coroutines.delay(300)
        val node = observe().nodes.firstOrNull { it.id == index } ?: return false
        return norm(node.text).contains(norm(text).take(60))
    }

    fun scrollScreen(forward: Boolean): Boolean = scroll(forward)

    fun pressBack(): Boolean = back()

    fun tapId(id: Int): Boolean {
        val seen = observe().nodes.firstOrNull { it.id == id } ?: return false
        return tapSeen(seen)
    }

    fun tapSeen(seen: SeenNode): Boolean = withNode({ matches(it, seen) }) {
        it.performAction(AccessibilityNodeInfo.ACTION_CLICK) || gestureClick(it)
    }

    fun tapText(options: List<String>): Boolean {
        val wants = options.map { norm(it) }
        return withNode({ node ->
            val t = norm(node.text?.toString().orEmpty() + " " + node.contentDescription?.toString().orEmpty())
            wants.any { w -> t.contains(w) } && (node.isClickable || node.isEnabled)
        }) { it.performAction(AccessibilityNodeInfo.ACTION_CLICK) || gestureClick(it) }
    }

    fun tapPoint(x: Float, y: Float): Boolean = gesturePoint(x, y)

    fun longPressPoint(x: Float, y: Float): Boolean = gesturePoint(x, y, 600)

    fun typeText(id: Int?, text: String): Boolean {
        val nodes = observe().nodes.filter { it.editable && !it.password }
        val seen = (if (id != null) nodes.firstOrNull { it.id == id } else nodes.maxByOrNull { it.bounds.bottom })
            ?: return false
        if (Safety.looksLikeSecret(seen.text, seen.password)) return false
        return withNode({ matches(it, seen) && it.isEditable && !it.isPassword }) { setText(it, text) }
    }

    fun typeSecret(text: String): Boolean {
        val onPassword = withNode({ it.isPassword && it.isEditable }) { setText(it, text) }
        if (onPassword) return true
        return withNode({ it.isFocused && it.isEditable }) { setText(it, text) }
    }

    private fun matches(node: AccessibilityNodeInfo, seen: SeenNode): Boolean {
        if (seen.viewId.isNotBlank() && node.viewIdResourceName == seen.viewId) return true
        val r = Rect()
        node.getBoundsInScreen(r)
        return r == seen.bounds
    }

    fun scroll(forward: Boolean): Boolean {
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val hit = withNode({ it.isScrollable }) { it.performAction(action) }
        if (hit) return true
        val h = resources.displayMetrics.heightPixels.toFloat()
        val w = resources.displayMetrics.widthPixels / 2f
        return if (forward) swipe(w, h * 0.75f, w, h * 0.3f) else swipe(w, h * 0.3f, w, h * 0.75f)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        return dispatchPath(path, 280)
    }

    fun back(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun recents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun containsText(fragment: String): Boolean {
        val needle = norm(fragment).take(40)
        if (needle.isBlank()) return false
        return observe().nodes.any { norm(it.text).contains(needle) }
    }

    fun probableTitle(): String {
        val nodes = observe().nodes.filter { it.text.isNotBlank() && !it.editable && !it.password && it.text.length in 2..42 }
        val top = nodes.filter { it.bounds.top < resources.displayMetrics.heightPixels * 0.22f }
        return (top.firstOrNull() ?: nodes.firstOrNull())?.text.orEmpty()
    }

    fun clickablesContaining(name: String): List<SeenNode> {
        val n = norm(name)
        return observe().nodes.filter { it.clickable && norm(it.text).contains(n) }
    }

    suspend fun captureJpeg(): Result<ByteArray> {
        if (Build.VERSION.SDK_INT < 30) return Result.failure(IllegalStateException("Скриншот службы доступности есть только с Android 11."))
        return suspendCancellableCoroutine { cont ->
            takeScreenshot(Display.DEFAULT_DISPLAY, shotExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        val hw = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                        screenshot.hardwareBuffer.close()
                        if (hw == null) {
                            if (cont.isActive) cont.resume(Result.failure(IllegalStateException("Пустой кадр.")))
                            return
                        }
                        val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
                        hw.recycle()
                        val maxW = 720
                        val scale = if (soft.width > maxW) maxW.toFloat() / soft.width else 1f
                        val scaled = if (scale < 1f) {
                            Bitmap.createScaledBitmap(soft, (soft.width * scale).toInt(), (soft.height * scale).toInt(), true)
                        } else soft
                        if (scaled !== soft) soft.recycle()
                        val bos = ByteArrayOutputStream()
                        scaled.compress(Bitmap.CompressFormat.JPEG, 45, bos)
                        scaled.recycle()
                        if (cont.isActive) cont.resume(Result.success(bos.toByteArray()))
                    } catch (e: Exception) {
                        if (cont.isActive) cont.resume(Result.failure(e))
                    }
                }

                override fun onFailure(errorCode: Int) {
                    val msg = if (Build.VERSION.SDK_INT >= 30 && errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) {
                        "Экран защищён (FLAG_SECURE), снимок не делаю."
                    } else {
                        "Снимок экрана не удался, код $errorCode."
                    }
                    if (cont.isActive) cont.resume(Result.failure(IllegalStateException(msg)))
                }
            })
        }
    }

    private fun setText(node: AccessibilityNodeInfo, text: String): Boolean {
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val cm = getSystemService(android.content.ClipboardManager::class.java) ?: return false
        val old = cm.primaryClip
        cm.setPrimaryClip(android.content.ClipData.newPlainText("jarvis", text))
        val pasted = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        if (old != null) {
            try {
                cm.setPrimaryClip(old)
            } catch (_: Exception) {
            }
        }
        return pasted
    }

    private fun gestureClick(node: AccessibilityNodeInfo): Boolean {
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.width() <= 0 || r.height() <= 0) return false
        return gesturePoint(r.exactCenterX(), r.exactCenterY())
    }

    private fun gesturePoint(x: Float, y: Float, duration: Long = 60): Boolean {
        val path = Path().apply { moveTo(x, y) }
        return dispatchPath(path, duration)
    }

    private fun dispatchPath(path: Path, duration: Long): Boolean {
        val stroke = GestureDescription.StrokeDescription(path, 0, duration.coerceAtLeast(40))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun withNode(pred: (AccessibilityNodeInfo) -> Boolean, block: (AccessibilityNodeInfo) -> Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val found = find(root, pred, 0)
        if (found == null) {
            root.recycle()
            return false
        }
        val ok = try {
            block(found)
        } catch (_: Exception) {
            false
        }
        found.recycle()
        return ok
    }

    private fun find(node: AccessibilityNodeInfo, pred: (AccessibilityNodeInfo) -> Boolean, depth: Int): AccessibilityNodeInfo? {
        if (depth > 20) return null
        if (pred(node)) return AccessibilityNodeInfo.obtain(node)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val hit = find(child, pred, depth + 1)
            child.recycle()
            if (hit != null) return hit
        }
        return null
    }

    private fun walk(node: AccessibilityNodeInfo, out: MutableList<SeenNode>, depth: Int) {
        if (out.size >= 150 || depth > 18) return
        val vis = node.isVisibleToUser
        val text = listOfNotNull(node.text?.toString(), node.contentDescription?.toString(), node.hintTextSafe())
            .joinToString(" ")
            .replace('\n', ' ')
            .trim()
        val interesting = node.isClickable || node.isEditable || node.isPassword || node.isScrollable || text.isNotBlank()
        if (vis && interesting) {
            val b = Rect()
            node.getBoundsInScreen(b)
            out += SeenNode(
                id = out.size + 1,
                text = text.take(100),
                viewId = node.viewIdResourceName.orEmpty(),
                clickable = node.isClickable,
                editable = node.isEditable,
                password = node.isPassword,
                scrollable = node.isScrollable,
                bounds = b,
                cls = node.className?.toString().orEmpty()
            )
        }
        for (i in 0 until node.childCount) {
            if (out.size >= 150) break
            val child = node.getChild(i) ?: continue
            walk(child, out, depth + 1)
            child.recycle()
        }
    }

    private fun windowTitle(): String {
        val wins = windows ?: return ""
        return wins.firstOrNull { it.title != null }?.title?.toString().orEmpty()
    }

    private fun norm(s: String) = s.lowercase().replace('ё', 'е').trim()

    private fun AccessibilityNodeInfo.hintTextSafe(): String {
        return if (Build.VERSION.SDK_INT >= 26) hintText?.toString().orEmpty() else ""
    }

    companion object {
        @Volatile var instance: JarvisA11yService? = null
        val generation = AtomicInteger(0)
        private val shotExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    }
}
