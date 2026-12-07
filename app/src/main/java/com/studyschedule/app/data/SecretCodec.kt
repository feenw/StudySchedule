package com.studyschedule.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 敏感配置的本地加密（AES-256-GCM，密钥存 Android Keystore）。
 *
 * 目的：让 `shared_prefs/settings.xml` 里不再出现 API Key、机器人 Secret、学习通 Cookie 的明文。
 * 拷贝这个文件到别处、或从备份/取证镜像里取出，只能拿到密文——解密密钥在 Keystore 里，
 * 绑定本机与本应用 UID，不会随文件走。
 *
 * 边界：这不是万灵药。设备被 root 且攻击者能在本应用 UID 下执行代码时，仍可通过 Keystore 解密。
 * 它挡的是"文件级泄漏"，挡不住"设备被完全接管"。
 *
 * 兼容：旧版本存的是明文（没有 [PREFIX] 前缀），[decode] 原样返回，下一次写入时自动升级为密文。
 */
object SecretCodec {

    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "studyschedule_secret_v1"
    private const val PREFIX = "enc:v1:"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    fun isEncrypted(stored: String): Boolean = stored.startsWith(PREFIX)

    private val key: SecretKey? by lazy {
        runCatching {
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            val existing = (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
            existing ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
                init(
                    KeyGenParameterSpec.Builder(
                        ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
            }.generateKey()
        }.getOrNull()
    }

    /** 加密；Keystore 不可用时退化为明文存储，保证功能不中断 */
    fun encode(plain: String): String {
        if (plain.isEmpty()) return ""
        if (isEncrypted(plain)) return plain
        val secretKey = key ?: return plain
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            PREFIX + Base64.encodeToString(iv + body, Base64.NO_WRAP)
        }.getOrDefault(plain)
    }

    /** 解密；无前缀视为历史明文，原样返回 */
    fun decode(stored: String): String {
        if (stored.isEmpty() || !isEncrypted(stored)) return stored
        val secretKey = key ?: return ""
        return runCatching {
            val raw = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            if (raw.size <= IV_BYTES) return@runCatching ""
            val iv = raw.copyOfRange(0, IV_BYTES)
            val body = raw.copyOfRange(IV_BYTES, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(body), Charsets.UTF_8)
        }.getOrDefault("")
    }
}
