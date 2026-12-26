package com.hoonyplus.macble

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
 * 맥북 잠금해제 암호의 기기 내 암호화 저장소 (v0.3.0).
 *
 * - Android Keystore(`AndroidKeyStore`)에 만든 AES-256 키로 `AES/GCM/NoPadding` 암호화한 값만 저장한다.
 *   키는 Keystore 밖으로 나오지 않는다(앱이 키 원문을 읽을 수 없음 — 이 기기에서만 복호화 가능).
 * - SharedPreferences(MODE_PRIVATE)에는 `[ivLen 1바이트][IV][암호문+태그]` 를 Base64 로 인코딩한 값만 들어간다.
 *   **암호 원문은 저장소·앱 로그·화면·Slack·GitHub 어디에도 남기지 않는다.**
 * - `AndroidManifest.xml` 의 `android:allowBackup="false"` 로 이 저장소는 기기 백업에서 제외된다.
 * - 키가 무효화됐거나 복호화에 실패하면 null 을 돌려주고(예외를 밖으로 던지지 않음) 다시 저장하면 새 키로 덮어쓴다.
 */
class UnlockSecretStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 암호를 암호화해 저장한다. 성공하면 true. 평문은 저장하지 않는다. */
    fun savePassword(password: String): Boolean = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        val blob = ByteArray(1 + iv.size + ciphertext.size)
        blob[0] = iv.size.toByte()
        System.arraycopy(iv, 0, blob, 1, iv.size)
        System.arraycopy(ciphertext, 0, blob, 1 + iv.size, ciphertext.size)
        prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(blob, Base64.NO_WRAP))
            .apply()
        true
    } catch (_: Exception) {
        false
    }

    /** 저장된 암호를 복호화해 돌려준다. 저장값이 없거나 복호화에 실패하면 null. */
    fun loadPassword(): String? {
        val encoded = try {
            prefs.getString(KEY_CIPHERTEXT, null)
        } catch (_: Exception) {
            null
        }
        if (encoded.isNullOrEmpty()) return null
        return try {
            val blob = Base64.decode(encoded, Base64.NO_WRAP)
            if (blob.size < 1 + GCM_IV_BYTES + GCM_TAG_BYTES) return null
            val ivLen = blob[0].toInt() and 0xFF
            if (ivLen <= 0 || blob.size < 1 + ivLen + GCM_TAG_BYTES) return null
            val iv = blob.copyOfRange(1, 1 + ivLen)
            val ciphertext = blob.copyOfRange(1 + ivLen, blob.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8).ifEmpty { null }
        } catch (_: Exception) {
            null
        }
    }

    /** 저장된 암호가 있는지(복호화 가능한지)만 확인한다. 원문은 돌려주지 않는다. */
    fun hasPassword(): Boolean = loadPassword() != null

    /** 저장된 암호와 Keystore 키를 지운다. */
    fun clearPassword() {
        prefs.edit().remove(KEY_CIPHERTEXT).apply()
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "macble_unlock_secret_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = 16

        /** SharedPreferences 파일명 — 별도 파일로 분리(백업 제외는 application 의 allowBackup=false). */
        private const val PREFS_NAME = "macble_unlock_secure"
        private const val KEY_CIPHERTEXT = "unlock_password_enc"
    }
}
