package com.darkxassistant.dxr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StagingGatewayTest {
    @Test fun acceptsOnlyTheNamedHttpsStagingWorker() {
        assertEquals("https://dxr-gateway-staging.team.workers.dev",
            StagingGateway.normalize(" https://dxr-gateway-staging.team.workers.dev/ "))
        for (url in listOf(
            "", "http://dxr-gateway-staging.team.workers.dev",
            "https://dxr-api.darkxassistant.workers.dev",
            "https://dxr-gateway-staging.team.workers.dev.evil.example",
            "https://dxr-gateway-staging.team.workers.dev@evil.example",
            "https://dxr-gateway-staging.team.workers.dev:443",
            "https://dxr-gateway-staging.team.workers.dev/api",
            "https://dxr-gateway-staging.team.workers.dev/?token=x"
        )) assertNull(url, StagingGateway.normalize(url))
    }
}
