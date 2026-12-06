package dev.kokako

import dev.kokako.proxy.KokakoProxyServer
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CertPortalRoutingTest {
    @Test
    fun portalHostsAlwaysServePortal() {
        assertTrue(KokakoProxyServer.isPortalRequest("mitm.it", "/", allowPathFallback = false))
        assertTrue(KokakoProxyServer.isPortalRequest("kokako.ca:443", "/ca.crt", allowPathFallback = false))
        assertTrue(KokakoProxyServer.isPortalRequest("MITM.IT", "http://mitm.it/", allowPathFallback = true))
    }

    @Test
    fun interceptedHttpsRootAndCertLikePathsAreNotHijacked() {
        // Inside a MITM tunnel, requests are origin-form; these must reach the real upstream.
        assertFalse(KokakoProxyServer.isPortalRequest("example.com", "/", allowPathFallback = false))
        assertFalse(KokakoProxyServer.isPortalRequest("www.google.com", "/?q=kokako", allowPathFallback = false))
        assertFalse(KokakoProxyServer.isPortalRequest("api.example.com:8443", "/ca.crt", allowPathFallback = false))
    }

    @Test
    fun plainHttpProxiedRequestsAreNotHijacked() {
        assertFalse(KokakoProxyServer.isPortalRequest("example.com", "http://example.com/", allowPathFallback = true))
    }

    @Test
    fun directRequestsToProxyPortStillServePortal() {
        assertTrue(KokakoProxyServer.isPortalRequest("192.168.1.10:4272", "/", allowPathFallback = true))
        assertTrue(KokakoProxyServer.isPortalRequest("localhost:4272", "/ca.der", allowPathFallback = true))
        assertFalse(KokakoProxyServer.isPortalRequest("localhost:4272", "/other", allowPathFallback = true))
    }
}
