package app.irisoptic.platform

import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PlatformSecureStoreTest {
    @Test
    fun providesScopedCrudAndListsNamesOnly() {
        val store: SecureStorePort = InMemorySecureStore()
        val secret = "private-access-token"

        assertNull(store.get("a|b", "c"))
        store.set("a|b", "c", secret)
        store.set("a", "b|c", "different")
        store.set("a|b", "empty", "")

        assertEquals(secret, store.get("a|b", "c"))
        assertEquals("different", store.get("a", "b|c"))
        assertEquals("", store.get("a|b", "empty"))
        assertEquals(listOf("c", "empty"), store.listKeys("a|b"))
        assertFalse(store.toString().contains(secret))

        store.set("a|b", "c", "replacement")
        assertEquals("replacement", store.get("a|b", "c"))
        store.delete("a|b", "c")
        assertNull(store.get("a|b", "c"))
        assertEquals(listOf("empty"), store.listKeys("a|b"))
        assertEquals(listOf("b|c"), store.listKeys("a"))
    }

    @Test
    fun encryptsValuesWithFreshNoncesAndBindsThemToTheirEntry() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val secret = "凭据：private-access-token"
        val entry = "scope:key"
        val envelope = SecureStoreCipher.seal(key, entry, secret)
        val secondEnvelope = SecureStoreCipher.seal(key, entry, secret)

        assertEquals(secret, SecureStoreCipher.open(key, entry, envelope))
        assertFalse(envelope.toString(Charsets.UTF_8).contains(secret))
        assertNotEquals(envelope.toList(), secondEnvelope.toList())
        assertThrows(AEADBadTagException::class.java) { SecureStoreCipher.open(key, "other:key", envelope) }
    }
}
