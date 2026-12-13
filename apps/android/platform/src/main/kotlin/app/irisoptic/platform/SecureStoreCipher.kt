package app.irisoptic.platform

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object SecureStoreCipher {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BYTES = 16

    fun seal(key: SecretKey, entry: String, value: String): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(entry.toByteArray(Charsets.UTF_8))
        return cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
    }

    fun open(key: SecretKey, entry: String, envelope: ByteArray): String {
        require(envelope.size >= IV_BYTES + TAG_BYTES) { "Invalid secure store envelope" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BYTES * 8, envelope, 0, IV_BYTES))
        cipher.updateAAD(entry.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(envelope, IV_BYTES, envelope.size - IV_BYTES).toString(Charsets.UTF_8)
    }
}
