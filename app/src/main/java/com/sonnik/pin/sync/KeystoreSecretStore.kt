package com.sonnik.pin.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.sonnik.pin.data.SecretStore
import com.sonnik.pin.engine.tr
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Секреты телефона — под ключом хранилища ключей Android: ключ система генерирует и не отдаёт наружу, на диске лежит только
 * шифротекст (AES-256-GCM, случайный вектор при каждой записи). Читать его может только это приложение на этом телефоне —
 * резервная копия приложения секреты не увозит.
 *
 * Если ключ недоступен (хранилище ключей не отвечает — так бывает в тестовой среде без него), хранилище честно отвечает «пусто»
 * и ничего не сохраняет: лучше просить пароль заново, чем положить его открытым текстом.
 */
class KeystoreSecretStore(context: Context) : SecretStore {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    override fun get(name: String): String? {
        val stored = prefs.getString(name, null) ?: return null
        val sealed = runCatching { Base64.getDecoder().decode(stored) }.getOrNull() ?: return damaged(name)
        val key = key() ?: return damaged(name)
        val plain = runCatching {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, IV_BYTES))
            cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
        }.getOrNull() ?: return damaged(name)
        return String(plain, Charsets.UTF_8)
    }

    override fun put(name: String, value: String?) {
        if (value == null) {
            prefs.edit().remove(name).apply()
            return
        }
        val key = key() ?: throw IllegalStateException(tr("хранилище ключей недоступно"))
        val sealed = runCatching {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        }.getOrElse { throw IllegalStateException(tr("не удалось закрыть секрет"), it) }
        prefs.edit().putString(name, Base64.getEncoder().encodeToString(sealed)).apply()
    }

    /** Записанное больше не открыть (ключ сменился или данные повреждены) — убрать его и ответить «пусто». */
    private fun damaged(name: String): String? {
        prefs.edit().remove(name).apply()
        return null
    }

    /** Ключ хранилища — создаётся при первом обращении; null — хранилище ключей недоступно. */
    private fun key(): SecretKey? = runCatching {
        val keyStore = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }.getOrNull()

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "pin.secrets"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
