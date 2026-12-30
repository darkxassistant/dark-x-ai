package com.darkxassistant.dxr

object ModelPolicy {
    fun requiresConfirmation(id: String, free: Boolean?): Boolean =
        id != "openrouter/free" && free != true
}
