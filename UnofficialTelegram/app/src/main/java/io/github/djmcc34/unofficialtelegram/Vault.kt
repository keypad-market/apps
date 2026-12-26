package io.github.djmcc34.unofficialtelegram

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The password of TDLib's database, locked with a key that never leaves Android's Keystore. */
object Vault {
    private const val NAME = "database"
    private const val CIPHER = "AES/GCM/NoPadding"

    private fun saved(context: Context) = context.getSharedPreferences("vault", Context.MODE_PRIVATE)

    /** Null if there is none yet, or if it can't be unlocked any more: then the database can't be read either. */
    fun open(context: Context): ByteArray? {
        val locked = Base64.decode(saved(context).getString(NAME, null) ?: return null, Base64.NO_WRAP)
        return try {
            val key = keystore().getKey(NAME, null) as? SecretKey ?: return null
            Cipher.getInstance(CIPHER).run {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, locked, 0, 12))
                doFinal(locked, 12, locked.size - 12)
            }
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    fun make(context: Context): ByteArray {
        val key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
        val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val locked = Cipher.getInstance(CIPHER).run {
            init(Cipher.ENCRYPT_MODE, key)
            iv + doFinal(secret)
        }
        // On disk before the database is made with it.
        saved(context).edit().putString(NAME, Base64.encodeToString(locked, Base64.NO_WRAP)).commit()
        return secret
    }

    fun forget(context: Context) {
        saved(context).edit().clear().commit()
        keystore().deleteEntry(NAME)
    }

    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
}
