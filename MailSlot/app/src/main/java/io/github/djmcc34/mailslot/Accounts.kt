package io.github.djmcc34.mailslot

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val VERSION = 1

/** The accounts and their passwords. Passwords are encrypted with a key that never leaves the phone's Keystore. */
class Accounts(context: Context) {
    private val prefs = context.getSharedPreferences("accounts", Context.MODE_PRIVATE)
    val all = ArrayList<Account>()
    var current: Account? = null
        set(value) {
            field = value
            prefs.edit().putInt("current", value?.id ?: 0).apply()
        }

    init {
        for (line in prefs.getString("accounts", "")!!.split('\n').filter { it.isNotEmpty() }) {
            val (id, service, address) = line.split('\t')
            val known = Service.entries.firstOrNull { it.name == service } ?: continue
            all.add(Account(id.toInt(), known, unescape(address)))
        }
        val id = prefs.getInt("current", 0)
        current = all.firstOrNull { it.id == id } ?: all.firstOrNull()
    }

    fun password(a: Account): String? = prefs.getString("password${a.id}", null)?.let(::decrypt)

    /** Adds an account, or gives an existing one a new password. */
    fun save(service: Service, address: String, password: String): Account {
        val account = all.firstOrNull { it.service == service && it.address.equals(address, ignoreCase = true) }
            ?: Account((all.maxOfOrNull { it.id } ?: 0) + 1, service, address).also { all.add(it) }
        saveList().putString("password${account.id}", encrypt(password)).commit()
        current = account
        return account
    }

    fun remove(a: Account) {
        all.remove(a)
        saveList().remove("password${a.id}").commit()
        if (current == a) current = all.firstOrNull()
    }

    private fun saveList() = prefs.edit().putInt("version", VERSION)
        .putString("accounts", all.joinToString("\n") { "${it.id}\t${it.service}\t${escape(it.address)}" })

    /** What was typed on the sign-in screen, so it survives a failed try or closing the app. */
    fun saveTyped(service: Service, address: String, password: String) =
        prefs.edit().putString("typed$service", if (address.isEmpty() && password.isEmpty()) null else encrypt("$address\n$password")).apply()

    fun typed(service: Service): List<String> =
        prefs.getString("typed$service", null)?.let(::decrypt)?.split('\n', limit = 2) ?: listOf("", "")

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("mail", null) as SecretKey?)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder("mail", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    private fun encrypt(s: String): String = Cipher.getInstance("AES/GCM/NoPadding").run {
        init(Cipher.ENCRYPT_MODE, key())
        Base64.encodeToString(iv + doFinal(s.toByteArray()), Base64.NO_WRAP)
    }

    /** Null when the phone has lost the key; then the password has to be typed again. */
    private fun decrypt(s: String): String? = try {
        val bytes = Base64.decode(s, Base64.NO_WRAP)
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            String(doFinal(bytes, 12, bytes.size - 12))
        }
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
