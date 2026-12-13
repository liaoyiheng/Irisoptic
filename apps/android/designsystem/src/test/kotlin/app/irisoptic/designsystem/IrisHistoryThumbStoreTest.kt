package app.irisoptic.designsystem

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IrisHistoryThumbStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun lengthPrefixedKeysKeepDelimiterCollisionsSeparate() {
        val store = IrisHistoryThumbStore(temp.newFolder())
        val first = byteArrayOf(1)
        val second = byteArrayOf(2)
        val firstRef = store.write(first, "a|b", "c")
        val secondRef = store.write(second, "a", "b|c")

        assertNotEquals(firstRef, secondRef)
        assertArrayEquals(first, store.read(firstRef))
        assertArrayEquals(second, store.read(secondRef))
        assertTrue(store.delete(firstRef))
        assertNull(store.read(firstRef))
    }

    @Test
    fun rejectsExternalPathsAndHashesOpaqueKeyParts() {
        val store = IrisHistoryThumbStore(temp.newFolder())
        val outside = temp.newFile().apply { writeText("outside") }
        listOf("../${outside.name}", "..\\${outside.name}", outside.absolutePath).forEach { path ->
            assertThrows(IllegalArgumentException::class.java) { store.read(path) }
            assertThrows(IllegalArgumentException::class.java) { store.delete(path) }
        }
        val image = byteArrayOf(4)
        val reference = store.write(image, "../../outside", "C:\\secret")
        assertArrayEquals(image, store.read(reference))
        assertTrue(outside.exists())
    }
}
