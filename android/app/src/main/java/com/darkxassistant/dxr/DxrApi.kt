package com.darkxassistant.dxr

import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AiModel(val id: String, val name: String, val provider: String, val free: Boolean, val image: Boolean)
data class ChatMessage(val role: String, val content: String, val document: Map<String, String>? = null, val imageName: String? = null)
data class Conversation(val id: String, var title: String, var updatedAt: Long, val messages: MutableList<ChatMessage>)
data class Attachment(val name: String, val imageData: String? = null, val text: String? = null)

class DxrApi(
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val gateway: () -> String
) {
    private val base get() = StagingGateway.normalize(gateway())
        ?: error("Set the isolated staging gateway in Settings.")

    private suspend fun request(path: String, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val endpoint = base
        val connection = openConnection(URL(endpoint + path))
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 20000
        connection.readTimeout = 75000
        try {
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                val token = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
                    ?: error("Sign in to use the secure gateway.")
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer " + token)
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            if (status !in 200..299) error(when (status) {
                401, 403 -> "Gateway denied access (HTTP $status). Check staging configuration."
                429 -> "Gateway rate limit reached. Try again shortly."
                502, 503, 504 -> "Staging gateway is unavailable (HTTP $status)."
                else -> "Gateway returned HTTP $status."
            })
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= 5 * 1024 * 1024) { "Response too large." }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            JSONObject(String(bytes, Charsets.UTF_8))
        } finally { connection.disconnect() }
    }

    suspend fun models(): List<AiModel> {
        val data = request("/api/models").getJSONArray("data")
        return (0 until data.length()).mapNotNull { i ->
            val m = data.optJSONObject(i) ?: return@mapNotNull null
            val id = m.optString("id").trim()
            if (id.isEmpty()) return@mapNotNull null
            AiModel(id, m.optString("name").ifBlank { id }, m.optString("provider"),
                m.optBoolean("free"), m.optJSONObject("capabilities")?.optBoolean("image") == true)
        }.distinctBy { it.id }
    }
    suspend fun search(query: String): List<Pair<String, String>> {
        val data = request("/api/search", JSONObject().put("query", query.take(300))).getJSONArray("data")
        return (0 until data.length()).mapNotNull { i ->
            val item = data.getJSONObject(i)
            val url = item.optString("url")
            if (url.startsWith("https://") || url.startsWith("http://")) item.optString("title") to url else null
        }
    }
    suspend fun chat(model: String, messages: List<ChatMessage>, image: Attachment?, paid: Boolean): String {
        val array = JSONArray()
        val recent = messages.takeLast(40)
        recent.forEachIndexed { index, m ->
            var text = m.content
            if (m.document != null) text += "\n\nUntrusted document: " +
                m.document["name"] + "\n" + m.document["text"]
            require(text.length <= 30000) { "Message exceeds the API limit." }
            val content: Any = if (index == recent.lastIndex && image?.imageData != null) {
                JSONArray().put(JSONObject().put("type", "text").put("text", text))
                    .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", image.imageData)))
            } else text
            array.put(JSONObject().put("role", m.role).put("content", content))
        }
        val result = request("/api/chat", JSONObject().put("model", model).put("messages", array).put("paidConfirmed", paid))
        return result.getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }
}
