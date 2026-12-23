package io.github.hwebuse.shurufa.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 基于原生 Android Keystore (AES-256-GCM) 的本地密钥安全存储。
 * 不依赖已弃用的 androidx.security:security-crypto，100% 透明可控。
 * 仅用于存储敏感凭据（apihz id/key、阶段 5 GitHub PAT 与同步口令），绝不参与 settings.json 同步。
 */
class SecurePrefsStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun putSecret(key: String, plainText: String) {
        if (plainText.isEmpty()) {
            prefs.edit().remove(key).apply()
            return
        }
        val secretKey = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val packed = "${Base64.encodeToString(iv, Base64.NO_WRAP)}:${Base64.encodeToString(cipherBytes, Base64.NO_WRAP)}"
        prefs.edit().putString(key, packed).apply()
    }

    fun getSecret(key: String): String? {
        val packed = prefs.getString(key, null) ?: return null
        val sep = packed.indexOf(':')
        if (sep <= 0 || sep >= packed.lastIndex) return null
        return runCatching {
            val iv = Base64.decode(packed.substring(0, sep), Base64.NO_WRAP)
            val cipherBytes = Base64.decode(packed.substring(sep + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrNull()
    }

    fun removeSecret(key: String) {
        prefs.edit().remove(key).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "shurufa_aes_master_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "shurufa_secure_prefs"

        const val SECRET_APIHZ_ID = "apihz_id"
        const val SECRET_APIHZ_KEY = "apihz_key"
        const val SECRET_GITHUB_PAT = "github_pat"
        const val SECRET_SYNC_PASSPHRASE = "sync_passphrase"
    }
}
