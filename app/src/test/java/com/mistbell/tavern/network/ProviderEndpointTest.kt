package com.mistbell.tavern.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 保存提供商之前就要能被 OkHttp 当成地址。非法值留到发送才会把请求构建打崩。 */
class ProviderEndpointTest {
    @Test
    fun acceptsHttpAndHttps() {
        assertTrue(ProviderEndpoint.accepts("https://api.example.com/v1"))
        assertTrue(ProviderEndpoint.accepts(" http://127.0.0.1:11434/v1 "))
    }

    @Test
    fun rejectsBlankAndNonHttp() {
        assertFalse(ProviderEndpoint.accepts(""))
        assertFalse(ProviderEndpoint.accepts("   "))
        assertFalse(ProviderEndpoint.accepts("not a url"))
        assertFalse(ProviderEndpoint.accepts("http://"))
        assertFalse(ProviderEndpoint.accepts("ftp://example.com/v1"))
    }
}
