package io.github.djmcc34.porthole

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac

/** The PIN is never saved: only what a key that can't leave the phone makes of it. */
object Pin {
    fun seal(pin: String): String {
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keys.getKey("pin", null) ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
            .apply { init(KeyGenParameterSpec.Builder("pin", KeyProperties.PURPOSE_SIGN).build()) }
            .generateKey()
        return Mac.getInstance("HmacSHA256").apply { init(key) }.doFinal(pin.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
