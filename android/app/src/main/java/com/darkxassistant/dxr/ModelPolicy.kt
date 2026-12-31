package com.darkxassistant.dxr

object ModelPolicy {
    fun requiresConfirmation(id: String, free: Boolean?): Boolean =
        id != "openrouter/free" && free != true

    fun preferredFree(models: List<AiModel>, current: String): String =
        models.find { it.id == current && it.free }?.id
            ?: models.find { it.id == "openrouter/free" && it.free }?.id
            ?: models.find { it.free }?.id ?: ""
}
