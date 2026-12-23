package io.github.hwebuse.shurufa.sync

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 端到端同步加密（纯 Kotlin + 标准 JCA，零第三方加密库，便于 JVM 单元测试）：
 * - PBKDF2WithHmacSHA256（随机 16 字节盐 + 100,000 次迭代）派生 256 位密钥
 * - AES-256-GCM（随机 12 字节 IV + 128 位认证标签）
 */
object SyncCrypto {

    private const val PBKDF2_ALG = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 100_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val CIPHER_TRANS = "AES/GCM/NoPadding"

    private val random = SecureRandom()

    fun wrapIfPassphraseSet(plainJson: String, passphrase: String?): String {
        val pwd = passphrase?.trim().orEmpty()
        if (pwd.isEmpty()) return plainJson
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val key = deriveKey(pwd, salt, ITERATIONS)
        val cipher = Cipher.getInstance(CIPHER_TRANS)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))

        val b64 = Base64.getEncoder()
        return JSONObject()
            .put("encrypted", true)
            .put("alg", "PBKDF2-HMAC-SHA256+AES-256-GCM")
            .put("iter", ITERATIONS)
            .put("salt", b64.encodeToString(salt))
            .put("iv", b64.encodeToString(iv))
            .put("ciphertext", b64.encodeToString(ciphertext))
            .toString()
    }

    fun unwrapIfEncrypted(payload: String, passphrase: String?): String {
        val trimmed = payload.trim()
        if (!trimmed.startsWith("{")) return payload
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return payload
        if (!obj.optBoolean("encrypted", false)) return payload

        val pwd = passphrase?.trim().orEmpty()
        if (pwd.isEmpty()) {
            throw IllegalStateException("远端数据已启用端到端加密，请先在设置中填写同步口令")
        }
        val iter = obj.optInt("iter", ITERATIONS).coerceAtLeast(10_000)
        val b64 = Base64.getDecoder()
        val salt = b64.decode(obj.getString("salt"))
        val iv = b64.decode(obj.getString("iv"))
        val ciphertext = b64.decode(obj.getString("ciphertext"))

        val key = deriveKey(pwd, salt, iter)
        val cipher = Cipher.getInstance(CIPHER_TRANS)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val plain = cipher.doFinal(ciphertext)
        return String(plain, Charsets.UTF_8)
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALG)
        val keyBytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(keyBytes, "AES")
    }
}
