package com.jarvis.app.v8

import android.net.Uri
import android.util.Base64
import com.jarvis.app.JarvisApp
import com.jarvis.app.bip.BipHost
import com.jarvis.app.brain.V6Provider
import com.jarvis.app.data.UserScenarios
import com.jarvis.app.island.IslandPrefs
import com.jarvis.app.island.Macros
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * v8.0: полный экспорт и импорт конфигурации одним .json-файлом: ИИ-ядро (провайдер, модели, адреса),
 * геометрия и настройки Острова, настройки Бипа, макросы и сценарии, локальный профиль.
 * API-ключи по умолчанию НЕ выгружаются. Если задана фраза-пароль, ключи кладутся зашифрованными
 * (PBKDF2-HMAC-SHA256 + AES-256-GCM); без правильной фразы при импорте ключи просто пропускаются.
 */
object JarvisBackup {
    const val FORMAT = "jarvis-backup"
    const val VERSION = 1
    private const val ITER = 120_000

    class Result(val ok: Boolean, val message: String)

    private fun versionName(app: JarvisApp): String = try {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    fun build(app: JarvisApp, passphrase: String?): JSONObject {
        val root = JSONObject()
            .put("format", FORMAT).put("version", VERSION)
            .put("appVersion", versionName(app)).put("createdAt", System.currentTimeMillis())

        root.put("ai", rawToJson(app.prefs.rawStringsWithPrefix("v6_")))

        IslandPrefs.ensureLoaded(app)
        root.put("island", JSONObject(IslandPrefs.exportJson()))
        root.put("bip", rawToJson(app.prefs.rawStringsWithPrefix("bip_")))
        root.put("macros", Macros.exportJson(app))
        root.put("scenarios", UserScenarios.exportRaw(app.prefs))
        root.put("profile", Profiles.get().toJson())
        root.put("feedback", FeedbackProfile.enabled())

        if (!passphrase.isNullOrEmpty()) {
            val keys = JSONObject()
            for (p in V6Provider.entries) app.v6.key(p).takeIf { it.isNotBlank() }?.let { keys.put(p.id, it) }
            app.v6.hfToken().takeIf { it.isNotBlank() }?.let { keys.put("hf", it) }
            app.v6.sunoToken().takeIf { it.isNotBlank() }?.let { keys.put("suno", it) }
            if (keys.length() > 0) root.put("keys", encrypt(keys.toString(), passphrase))
        }
        return root
    }

    fun export(app: JarvisApp, uri: Uri, passphrase: String?): Result {
        return try {
            val json = build(app, passphrase)
            app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toString(2).toByteArray(Charsets.UTF_8)) }
                ?: return Result(false, "Не удалось открыть файл для записи.")
            val withKeys = json.has("keys")
            Result(true, "Копия сохранена." + if (withKeys) " Ключи зашифрованы вашей фразой." else " API-ключи в файл не попали.")
        } catch (e: Exception) {
            Result(false, "Не удалось сохранить: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    fun restore(app: JarvisApp, uri: Uri, passphrase: String?): Result {
        return try {
            val text = app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                ?: return Result(false, "Не удалось прочитать файл.")
            apply(app, JSONObject(text), passphrase)
        } catch (e: Exception) {
            Result(false, "Файл не подходит: " + (e.message ?: e.javaClass.simpleName))
        }
    }

    fun apply(app: JarvisApp, root: JSONObject, passphrase: String?): Result {
        if (root.optString("format") != FORMAT) return Result(false, "Это не бэкап Jarvis.")
        if (root.optInt("version", 0) > VERSION) return Result(false, "Бэкап сделан более новой версией приложения.")
        val notes = ArrayList<String>()

        root.optJSONObject("ai")?.let { o ->
            for (k in o.keys()) if (k.startsWith("v6_")) app.prefs.setRawString(k, o.optString(k))
        }
        root.optJSONObject("island")?.let { IslandPrefs.importJson(app, it.toString()) }
        root.optJSONObject("bip")?.let { o ->
            for (k in o.keys()) if (k.startsWith("bip_")) app.prefs.setRawString(k, o.optString(k))
        }
        root.optJSONObject("macros")?.let { Macros.importJson(app, it) }
        root.optString("scenarios").takeIf { it.isNotBlank() }?.let { UserScenarios.importRaw(app.prefs, it) }
        root.optJSONObject("profile")?.let {
            val p = UserProfile.fromJson(it)
            Profiles.replace(app, p)
        }
        if (root.has("feedback")) FeedbackProfile.setEnabled(root.optBoolean("feedback", true))

        val enc = root.optJSONObject("keys")
        if (enc != null) {
            if (passphrase.isNullOrEmpty()) {
                notes += "В файле есть зашифрованные ключи, фраза не введена — ключи пропущены."
            } else {
                try {
                    val keys = JSONObject(decrypt(enc, passphrase))
                    for (p in V6Provider.entries) if (keys.has(p.id)) app.v6.setKey(p, keys.optString(p.id))
                    if (keys.has("hf")) app.v6.setHfToken(keys.optString("hf"))
                    if (keys.has("suno")) app.v6.setSunoToken(keys.optString("suno"))
                    notes += "Ключи восстановлены."
                } catch (_: Exception) {
                    notes += "Неверная фраза: ключи не восстановлены, остальное применено."
                }
            }
        } else {
            notes += "API-ключи в этом файле не хранятся — введите их заново."
        }

        // применить сразу, без перезапуска
        try {
            BipHost.applySkin()
            com.jarvis.app.island.IslandHost.refresh()
            TimeScheduler.reschedule(app)
        } catch (_: Exception) {
        }
        return Result(true, ("Конфигурация восстановлена. " + notes.joinToString(" ")).trim())
    }

    // ------------------------------------------------------------------ шифрование ключей

    private fun rawToJson(m: Map<String, String>): JSONObject = JSONObject().also { o -> m.forEach { (k, v) -> o.put(k, v) } }

    private fun derive(pass: String, salt: ByteArray, iter: Int): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val bytes = f.generateSecret(PBEKeySpec(pass.toCharArray(), salt, iter, 256)).encoded
        return SecretKeySpec(bytes, "AES")
    }

    fun encrypt(plain: String, pass: String): JSONObject {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, derive(pass, salt, ITER), GCMParameterSpec(128, iv))
        val ct = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
        return JSONObject().put("alg", "PBKDF2-SHA256/AES-256-GCM").put("iter", ITER)
            .put("salt", b64(salt)).put("iv", b64(iv)).put("ct", b64(ct))
    }

    fun decrypt(o: JSONObject, pass: String): String {
        fun d(s: String) = Base64.decode(s, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, derive(pass, d(o.getString("salt")), o.optInt("iter", ITER)), GCMParameterSpec(128, d(o.getString("iv"))))
        return c.doFinal(d(o.getString("ct"))).toString(Charsets.UTF_8)
    }
}
