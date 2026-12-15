package com.jarvis.app.cloud

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.util.UUID

/**
 * Отпечаток устройства.
 * 1) Основной: SHA-256(ANDROID_ID + железо). Переживает переустановку приложения с той же подписью
 *    и сбрасывается только заводским сбросом, поэтому работает против сброса триалов.
 * 2) Резерв, если ANDROID_ID пустой или битый: публичный ключ из Android Keystore.
 * 3) Совсем крайний случай: случайный UUID, сохранённый в шифрованном хранилище.
 * Ключи Keystore удаляются вместе с приложением, поэтому как основной источник они не подходят.
 */
object DeviceFingerprint {
    private const val ALIAS = "jarvis_device_key"
    private val BAD_IDS = setOf("", "9774d56d682e549c", "unknown", "0000000000000000")

    private fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun keystoreId(): String? = try {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        if (!ks.containsAlias(ALIAS)) {
            val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            gen.initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build()
            )
            gen.generateKeyPair()
        }
        val pub = ks.getCertificate(ALIAS)?.publicKey?.encoded
        if (pub == null) null else MessageDigest.getInstance("SHA-256").digest(pub).joinToString("") { "%02x".format(it) }
    } catch (_: Exception) {
        null
    }

    fun get(ctx: Context): String {
        val aid = try {
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID).orEmpty().trim().lowercase()
        } catch (_: Exception) {
            ""
        }
        val hw = listOf(Build.BOARD, Build.BRAND, Build.DEVICE, Build.HARDWARE, Build.MANUFACTURER, Build.MODEL, Build.PRODUCT)
            .joinToString("|")
        if (aid !in BAD_IDS) return sha256("jarvis|aid:$aid|$hw")
        val ks = keystoreId()
        if (ks != null) return sha256("jarvis|ks:$ks|$hw")
        var uuid = Supa.kv("fallback_uuid")
        if (uuid.isBlank()) {
            uuid = UUID.randomUUID().toString()
            Supa.setKv("fallback_uuid", uuid)
        }
        return sha256("jarvis|uuid:$uuid|$hw")
    }
}
