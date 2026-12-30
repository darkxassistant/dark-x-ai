package com.darkxassistant.dxr

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

class ChatStore(private val uid: String) {
    private val collection = FirebaseFirestore.getInstance().collection("users").document(uid).collection("chats")

    suspend fun list(): List<Conversation> = collection.orderBy("updatedAt", com.google.firebase.firestore.Query.Direction.DESCENDING)
        .limit(100).get().await().documents.mapNotNull { doc ->
            val title = doc.getString("title") ?: return@mapNotNull null
            val messages = (doc.get("messages") as? List<*>)?.mapNotNull { raw ->
                val m = raw as? Map<*, *> ?: return@mapNotNull null
                val role = m["role"] as? String ?: return@mapNotNull null
                val content = m["content"] as? String ?: return@mapNotNull null
                if (role !in listOf("user", "assistant")) return@mapNotNull null
                val document = (m["document"] as? Map<*, *>)?.let {
                    val name = it["name"] as? String
                    val text = it["text"] as? String
                    if (name != null && text != null) mapOf("name" to name, "text" to text) else null
                }
                ChatMessage(role, content, document, m["imageName"] as? String)
            }?.toMutableList() ?: return@mapNotNull null
            Conversation(doc.id, title, doc.getLong("updatedAt") ?: 0, messages)
        }

    suspend fun save(chat: Conversation) {
        val messages = chat.messages.takeLast(100).map { m ->
            buildMap<String, Any> {
                put("role", m.role); put("content", m.content.take(30000))
                m.document?.let { put("document", it) }
                m.imageName?.let { put("imageName", it.take(200)) }
            }
        }
        val data = mapOf("title" to chat.title.take(120), "updatedAt" to chat.updatedAt, "messages" to messages)
        require(JSONObject(data).toString().toByteArray().size <= 750000) { "Conversation exceeds cloud storage limit." }
        collection.document(chat.id).set(data).await()
    }
    suspend fun delete(id: String) { collection.document(id).delete().await() }
}
