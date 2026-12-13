package com.mistbell.tavern.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 哪些地址算本机或局域网。
 *
 * Android 16 起连这类地址要「本地网络访问」权限：
 * 用户常把模型服务放在本机或局域网，判错了就永远连不上。
 */
class LocalEndpointTest {
    @Test
    fun privateAddressesAreLocal() {
        assertTrue(LocalEndpoint.isLocal("http://192.168.1.5:11434/v1"))
        assertTrue(LocalEndpoint.isLocal("http://10.0.2.2:8765/v1"))
        assertTrue(LocalEndpoint.isLocal("http://172.20.0.3/v1"))
        assertTrue(LocalEndpoint.isLocal("http://127.0.0.1:8765/v1"))
        assertTrue(LocalEndpoint.isLocal("http://localhost:8765/v1"))
        assertTrue(LocalEndpoint.isLocal("http://box.local:11434/v1"))
    }

    @Test
    fun publicAddressesAreNotLocal() {
        assertFalse(LocalEndpoint.isLocal("https://api.deepseek.com/v1"))
        assertFalse(LocalEndpoint.isLocal("http://8.8.8.8/v1"))
        assertFalse(LocalEndpoint.isLocal("http://172.32.0.1/v1"))
        assertFalse(LocalEndpoint.isLocal(""))
    }

    @Test
    fun anAddressWithoutASchemeIsStillRead() {
        assertTrue(LocalEndpoint.isLocal("192.168.0.2:11434/v1"))
    }
}
