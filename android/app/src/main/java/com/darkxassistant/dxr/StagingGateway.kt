package com.darkxassistant.dxr

import java.net.URI

/** Only the isolated Worker name used by this project may receive Firebase tokens. */
object StagingGateway {
    private val hostPattern = Regex("""dxr-gateway-staging\.[a-z0-9-]+\.workers\.dev""")

    fun normalize(raw: String): String? = try {
        val uri = URI(raw.trim())
        val host = uri.host?.lowercase()
        if (uri.scheme?.lowercase() != "https" || host == null || !hostPattern.matches(host) ||
            uri.rawUserInfo != null || uri.port != -1 || uri.rawQuery != null ||
            uri.rawFragment != null || uri.rawPath !in listOf("", "/")) null
        else "https://$host"
    } catch (_: Exception) { null }
}
