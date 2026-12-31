package com.darkxassistant.dxr

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class DebugGatewayTest {
    @Test fun defaultModelRequestUsesStagingWithoutAnAuthToken() = runBlocking {
        val expected = "https://dxr-gateway-staging.darkxassistant.workers.dev"
        assertEquals(expected, BuildConfig.DXR_SECURE_API_BASE)
        var captured: HttpURLConnection? = null
        val api = DxrApi(openConnection = { url ->
            object : HttpURLConnection(url) {
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
                override fun getResponseCode() = 401
            }.also { captured = it }
        }) { BuildConfig.DXR_SECURE_API_BASE }
        try {
            api.models()
            fail("Expected the simulated gateway rejection")
        } catch (_: IllegalStateException) {
            // The fake response avoids external network access and Android JSON stubs.
        }
        val request = requireNotNull(captured)
        assertEquals(URL("$expected/api/models"), request.url)
        assertEquals("GET", request.requestMethod)
        assertNull(request.getRequestProperty("Authorization"))
        assertFalse(request.instanceFollowRedirects)
    }
}
