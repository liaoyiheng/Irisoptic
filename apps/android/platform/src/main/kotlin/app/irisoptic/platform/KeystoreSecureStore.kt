package app.irisoptic.platform

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class KeystoreSecureStore(context: Context) : SecureStorePort {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun get(scope: String, key: String): String? {
        val entry = entryName(scope, key)
        val stored = preferences.getString(entry, null) ?: return null
        return SecureStoreCipher.open(encryptionKey(create = false), entry, Base64.decode(stored, Base64.NO_WRAP))
    }

    override fun set(scope: String, key: String, value: String) {
        val entry = entryName(scope, key)
        val envelope = SecureStoreCipher.seal(encryptionKey(create = true), entry, value)
        val stored = Base64.encodeToString(envelope, Base64.NO_WRAP)
        if (!preferences.edit().putString(entry, stored).commit()) throw IOException("Cannot save credential")
    }

    override fun delete(scope: String, key: String) {
        if (!preferences.edit().remove(entryName(scope, key)).commit()) throw IOException("Cannot delete credential")
    }

    override fun listKeys(scope: String): List<String> {
        val prefix = scopePrefix(scope)
        return preferences.all.keys.asSequence()
            .filter { it.startsWith(prefix) }
            .map { Base64.decode(it.removePrefix(prefix), Base64.NO_WRAP).toString(Charsets.UTF_8) }
            .sorted()
            .toList()
    }

    private fun entryName(scope: String, key: String): String = scopePrefix(scope) + encodeIdentifier(key)

    private fun scopePrefix(scope: String): String = "${encodeIdentifier(scope)}:"

    private fun encodeIdentifier(value: String): String =
        Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun encryptionKey(create: Boolean): SecretKey = synchronized(keyLock) {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing != null) return@synchronized existing as SecretKey
        check(create) { "Secure store encryption key is unavailable" }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        generator.generateKey()
    }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "irisoptic_secure_store_v1"
        const val PREFERENCES_NAME = "irisoptic_secure_store_v1"
        val keyLock = Any()
    }
}
