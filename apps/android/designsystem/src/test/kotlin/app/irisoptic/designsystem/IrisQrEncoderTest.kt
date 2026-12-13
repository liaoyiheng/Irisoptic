package app.irisoptic.designsystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IrisQrEncoderTest {
    @Test
    fun encodesBilibiliLoginUrl() {
        val url = "https://passport.bilibili.com/h5-app/passport/login/scan?oauthKey=example"
        val matrix = requireNotNull(IrisQrEncoder.encode(url))

        assertEquals(33, matrix.size)
        assertTrue(matrix.all { it.size == 33 })
        assertTrue(matrix.any { row -> row.any { it } })
        assertTrue(matrix.any { row -> row.any { !it } })
    }

    @Test
    fun rejectsEmptyText() {
        assertNull(IrisQrEncoder.encode(""))
    }

    @Test
    fun selectsSmallestVersionAtEveryCapacityBoundary() {
        val limits = listOf(17, 32, 53, 78, 106, 134, 154, 192, 230, 271,
            321, 367, 425, 458, 520, 586, 644, 718, 792, 858)
        var previousLimit = 0
        limits.forEachIndexed { index, limit ->
            val size = 21 + index * 4
            for (length in listOf(previousLimit + 1, limit)) {
                val matrix = requireNotNull(IrisQrEncoder.encode("a".repeat(length)))
                assertEquals("$length bytes", size, matrix.size)
                assertTrue(matrix.all { it.size == size })
            }
            previousLimit = limit
        }
    }

    @Test
    fun encodesLongPayloads() {
        for ((length, size) in listOf(150 to 45, 350 to 65, 700 to 89)) {
            val matrix = requireNotNull(IrisQrEncoder.encode("a".repeat(length)))
            assertEquals(size, matrix.size)
            assertTrue(matrix.all { it.size == size })
        }
    }

    @Test
    fun enforcesCapacityInUtf8Bytes() {
        val text = "码".repeat(286)
        assertNotNull(IrisQrEncoder.encode(text))
        assertNull(IrisQrEncoder.encode(text + "a"))
    }
}
