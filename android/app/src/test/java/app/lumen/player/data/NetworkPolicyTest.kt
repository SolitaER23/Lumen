package app.lumen.player.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkPolicyTest {

    @Test
    fun privateRangesAreAllowedOverCleartext() {
        val hosts = listOf(
            "192.168.1.10", "10.0.0.5", "172.16.3.9", "172.31.255.1", "127.0.0.1",
            "169.254.2.3", "100.101.102.103", "localhost", "nas", "navidrome.local",
        )
        hosts.forEach {
            assertTrue("应判定为私网: " + it, NetworkPolicy.isPrivateHost(it))
            assertTrue(
                "私网 http 应放行: " + it,
                NetworkPolicy.evaluate("http://" + it + ":4533", allowPublicCleartext = false) ==
                    CleartextVerdict.OK,
            )
        }
    }

    @Test
    fun publicHostsNeedExplicitOptIn() {
        val hosts = listOf("music.example.com", "8.8.8.8", "172.32.0.1", "192.169.0.1", "1.1.1.1")
        hosts.forEach {
            assertFalse("不应判定为私网: " + it, NetworkPolicy.isPrivateHost(it))
            assertTrue(
                "公网 http 应要求确认: " + it,
                NetworkPolicy.evaluate("http://" + it, allowPublicCleartext = false) ==
                    CleartextVerdict.PUBLIC_CLEARTEXT,
            )
            assertTrue(
                "勾选后应放行: " + it,
                NetworkPolicy.evaluate("http://" + it, allowPublicCleartext = true) ==
                    CleartextVerdict.OK,
            )
        }
    }

    @Test
    fun httpsAndIpv6AreHandled() {
        assertTrue(
            NetworkPolicy.evaluate("https://music.example.com", false) == CleartextVerdict.OK,
        )
        assertTrue(NetworkPolicy.isPrivateHost("::1"))
        assertTrue(NetworkPolicy.isPrivateHost("fe80::1"))
        assertTrue(NetworkPolicy.isPrivateHost("fd12:3456::1"))
        assertFalse(NetworkPolicy.isPrivateHost("2001:4860:4860::8888"))
    }

    @Test
    fun ipv6AndPortsAreClassified() {
        // 私网 IPv6（带方括号与端口）放行
        assertTrue(NetworkPolicy.evaluate("http://[::1]:4533", false) == CleartextVerdict.OK)
        assertTrue(NetworkPolicy.evaluate("http://[fd12:3456::1]:4533", false) == CleartextVerdict.OK)
        assertTrue(NetworkPolicy.isPrivateHost("[fd12:3456::1]"))
        // 公网 IPv6 需要确认；https 一律放行
        assertTrue(
            NetworkPolicy.evaluate("http://[2001:4860:4860::8888]:4533", false) ==
                CleartextVerdict.PUBLIC_CLEARTEXT,
        )
        assertTrue(
            NetworkPolicy.evaluate("http://[2001:4860:4860::8888]:4533", true) == CleartextVerdict.OK,
        )
        assertTrue(
            NetworkPolicy.evaluate("https://[2001:4860:4860::8888]:4533", false) == CleartextVerdict.OK,
        )
        // 公网域名 / IPv4 带端口
        assertTrue(
            NetworkPolicy.evaluate("http://music.example.com:4533", false) == CleartextVerdict.PUBLIC_CLEARTEXT,
        )
        assertTrue(NetworkPolicy.evaluate("http://8.8.8.8:4533", false) == CleartextVerdict.PUBLIC_CLEARTEXT)
        assertTrue(NetworkPolicy.evaluate("https://music.example.com:4533", false) == CleartextVerdict.OK)
    }

    @Test
    fun normalizeAddsSchemeByHostKind() {
        // 公网主机默认 https
        assertEquals("https://music.example.com", NetworkPolicy.normalizeBase("music.example.com"))
        assertEquals("https://music.example.com:4533", NetworkPolicy.normalizeBase("music.example.com:4533"))
        assertEquals("https://example.com/path", NetworkPolicy.normalizeBase("example.com/path"))
        // 私网 / 单标签默认 http
        assertEquals("http://nas", NetworkPolicy.normalizeBase("nas"))
        assertEquals("http://nas:4533", NetworkPolicy.normalizeBase("nas:4533"))
        assertEquals("http://192.168.1.10:4533", NetworkPolicy.normalizeBase("192.168.1.10:4533"))
        // IPv6：带方括号与裸地址
        assertEquals("http://[fd12:3456::1]:4533", NetworkPolicy.normalizeBase("[fd12:3456::1]:4533"))
        assertEquals("http://[fd12:3456::1]", NetworkPolicy.normalizeBase("fd12:3456::1"))
        assertEquals("https://[2001:4860:4860::8888]", NetworkPolicy.normalizeBase("2001:4860:4860::8888"))
        // 已有 scheme 原样（只 trim）
        assertEquals("http://nas:4533", NetworkPolicy.normalizeBase("  http://nas:4533  "))
        assertEquals("https://music.example.com", NetworkPolicy.normalizeBase("https://music.example.com"))
        assertEquals("", NetworkPolicy.normalizeBase("   "))
    }

    @Test
    fun invalidAddressesAreRejected() {
        listOf("", "http://", "ftp://host", "192.168.1.10", "httpfoo://host").forEach {
            assertTrue(
                "应判定非法: " + it,
                NetworkPolicy.evaluate(it, allowPublicCleartext = true) == CleartextVerdict.INVALID,
            )
        }
    }
}
