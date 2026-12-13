package app.irisoptic.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IrisDesignSystemTest {
    @Test fun cinemaAndPorcelainPalettesExposeCompatibleColors() {
        assertTrue(darkIrisTokens.isDark)
        assertFalse(lightIrisTokens.isDark)
        assertEquals(Color(0xFF09090B), darkIrisTokens.canvas)
        assertEquals(Color(0xFFF2F1EE), lightIrisTokens.canvas)
        assertEquals(Color(0xFF16161A), darkIrisTokens.elevated)
        assertEquals(Color.White, lightIrisTokens.elevated)
        assertEquals(Color(0xFF050507), darkIrisTokens.playerBg)
        assertEquals(darkIrisTokens.canvas, darkIrisTokens.surface)
        assertEquals(lightIrisTokens.focusBg, lightIrisTokens.focus)
        assertEquals(32.dp, IrisRadius.slab)
    }

    @Test fun realmAccentsAndStatusStayIndependentInBothPalettes() {
        val dark = listOf(0xFFF5C66D, 0xFFFF85B3, 0xFFFF7862, 0xFF4DE0C5)
        val light = listOf(0xFF9A6300, 0xFFB8235E, 0xFFC22D1C, 0xFF0B7A67)
        IrisRealm.entries.forEachIndexed { index, realm ->
            val darkAccent = darkIrisTokens.accentFor(realm)
            val lightAccent = lightIrisTokens.accentFor(realm)
            assertEquals(Color(dark[index]), darkAccent.fg)
            assertEquals(Color(light[index]), lightAccent.fg)
            assertEquals(darkAccent.solid.copy(alpha = if (index == 0) 0.22f else 0.24f), darkAccent.tint)
            assertEquals(lightAccent.solid.copy(alpha = 0.36f), lightAccent.rim)
        }
        assertEquals(Color(0xFF52E58E).copy(alpha = 0.16f), darkIrisTokens.successBg)
        assertEquals(Color(0xFFB91C1C).copy(alpha = 0.12f), lightIrisTokens.errorBg)
    }

    @Test fun reducedMotionCompressesEveryDurationAndRemovesOvershoot() {
        val normal = IrisMotionTokens(false)
        val reduced = IrisMotionTokens(true)
        assertEquals(listOf(80, 150, 240, 340, 540), normal.durations())
        assertEquals(listOf(0, 0, 50, 60, 80), reduced.durations())
        assertEquals(0, reduced.springOrFast<Float>().durationMillis)
        assertTrue((0..100).all { reduced.springOrFast<Float>().easing.transform(it / 100f) <= 1f })
    }

    @Test fun ipv4AddressesComeFirstAndEachFamilyKeepsItsOrder() {
        val ipv6 = listOf(InetAddress.getByName("2001:db8::2"), InetAddress.getByName("2001:db8::1"))
        val ipv4 = listOf(InetAddress.getByName("192.0.2.2"), InetAddress.getByName("192.0.2.1"))
        val addresses = listOf(ipv6[0], ipv4[0], ipv6[1], ipv4[1])

        assertEquals(ipv4 + ipv6, sortIpv4First(addresses))
    }

    @Test fun ipv6OnlyAddressesKeepTheirOrder() {
        val addresses = listOf(InetAddress.getByName("2001:db8::2"), InetAddress.getByName("2001:db8::1"))

        assertEquals(addresses, sortIpv4First(addresses))
    }

    @Test fun ipv4OnlyAddressesKeepTheirOrder() {
        val addresses = listOf(InetAddress.getByName("192.0.2.2"), InetAddress.getByName("192.0.2.1"))

        assertEquals(addresses, sortIpv4First(addresses))
    }

    private fun IrisMotionTokens.durations() = listOf(instantMs, fastMs, baseMs, liquidMs, ambientMs)
}
