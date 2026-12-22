package app.irisoptic.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import coil.decode.DataSource
import coil.decode.SvgDecoder
import coil.transition.CrossfadeTransition
import coil.transition.Transition
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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

    @Test fun imageRefererRoutesKnownLiveAndBangumiDomains() {
        assertEquals("https://live.bilibili.com/", resolveImageReferer("i0.hdslb.com"))
        assertEquals("https://live.bilibili.com/", resolveImageReferer("i1.hdslb.com"))
        assertEquals("https://live.bilibili.com/", resolveImageReferer("live.bilibili.com"))
        assertEquals("https://live.bilibili.com/", resolveImageReferer("cdn.bilibili.net"))
        assertEquals("https://live.bilibili.com/", resolveImageReferer("cdn.biliimg.com"))
        assertEquals("https://www.huya.com/", resolveImageReferer("huyaimg.msstatic.com"))
        assertEquals("https://www.huya.com/", resolveImageReferer("live-cover.msstatic.com"))
        assertEquals("https://www.huya.com/", resolveImageReferer("huya.com"))
        assertEquals("https://www.douyu.com/", resolveImageReferer("rpic.douyucdn.cn"))
        assertEquals("https://www.douyu.com/", resolveImageReferer("apic.douyucdn.cn"))
        assertEquals("https://www.douyu.com/", resolveImageReferer("www.douyu.com"))
        assertEquals("https://bgm.tv/", resolveImageReferer("lain.bgm.tv"))
        assertEquals("https://bgm.tv/", resolveImageReferer("api.bgm.tv"))
        assertEquals("https://bgm.tv/", resolveImageReferer("chii.in"))
        assertEquals(null, resolveImageReferer("image.tmdb.org"))
        assertEquals(null, resolveImageReferer(""))
    }

    @Test fun irisUpgradeTmdbImageUrlSupportsPortraitSizesAndRemainsBackwardCompatible() {
        assertEquals(
            "https://image.tmdb.org/t/p/original/cast_avatar.jpg",
            irisUpgradeTmdbImageUrl("https://image.tmdb.org/t/p/w185/cast_avatar.jpg"),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/original/person_photo.jpg",
            irisUpgradeTmdbImageUrl("https://image.tmdb.org/t/p/h632/person_photo.jpg"),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/original/logo.svg",
            irisUpgradeTmdbImageUrl("https://image.tmdb.org/t/p/w500/logo.svg"),
        )
        assertEquals(
            "https://example.com/static/cover.jpg",
            irisUpgradeTmdbImageUrl("https://example.com/static/cover.jpg"),
        )
        assertEquals("", irisUpgradeTmdbImageUrl(""))
        assertEquals(null, irisUpgradeTmdbImageUrl(null))
    }

    @Test fun imageLoaderComponentRegistryRegistersSvgDecoderFactory() {
        val registry = buildIrisImageComponentRegistry()
        assertTrue(registry.decoderFactories.any { it is SvgDecoder.Factory })
        assertTrue(DefaultImageAccept.contains("image/svg+xml"))
    }

    @Test fun imageClientBoundsConcurrencyAndTimeouts() {
        val client = buildIrisImageClient()
        assertEquals(96, client.dispatcher.maxRequests)
        assertEquals(16, client.dispatcher.maxRequestsPerHost)
        assertEquals(7_000, client.connectTimeoutMillis)
        assertEquals(12_000, client.readTimeoutMillis)
        assertEquals(12_000, client.writeTimeoutMillis)
        assertEquals(18_000, client.callTimeoutMillis)
        assertTrue(client.dns is ImageDns)
    }

    @Test fun dnsCachesSortedResultsForExactlyTwoMinutes() {
        var now = 42L
        var calls = 0
        val v4 = InetAddress.getByName("192.0.2.1")
        val v6 = InetAddress.getByName("2001:db8::2")
        val resolver = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                calls++
                return listOf(v6, v4)
            }
        }
        val dns = ImageDns(resolver, nowMillis = { now })
        assertEquals(listOf(v4, v6), dns.lookup("cdn.test"))
        now += 119_999L
        assertEquals(listOf(v4, v6), dns.lookup("CDN.TEST"))
        assertEquals(1, calls)
        now++
        dns.lookup("cdn.test")
        assertEquals(2, calls)
    }

    @Test fun failedOrTimedOutDnsFallsBackWithoutCaching() {
        var attempts = 0
        val fallbackResult = listOf(InetAddress.getByName("192.0.2.1"))
        val primary = listOf(InetAddress.getByName("192.0.2.2"))
        val dns = ImageDns(
            resolver = object : Dns {
                override fun lookup(hostname: String) = when (++attempts) {
                    1 -> throw UnknownHostException()
                    2 -> throw SocketTimeoutException()
                    3 -> emptyList()
                    else -> primary
                }
            },
            fallback = object : Dns {
                override fun lookup(hostname: String) = fallbackResult
            },
        )
        repeat(3) { assertEquals(fallbackResult, dns.lookup("cdn.test")) }
        repeat(2) { assertEquals(primary, dns.lookup("cdn.test")) }
        assertEquals(4, attempts)
    }

    @Test fun onlyNetworkSuccessUsesACrossfade() {
        val factory = NetworkOnlyCrossfadeTransitionFactory()
        assertEquals(CrossfadeTransition.Factory(160), factory.factoryFor(DataSource.NETWORK))
        assertSame(Transition.Factory.NONE, factory.factoryFor(DataSource.DISK))
        assertSame(Transition.Factory.NONE, factory.factoryFor(DataSource.MEMORY_CACHE))
        assertSame(Transition.Factory.NONE, factory.factoryFor(null))
    }

    private fun IrisMotionTokens.durations() = listOf(instantMs, fastMs, baseMs, liquidMs, ambientMs)
}
