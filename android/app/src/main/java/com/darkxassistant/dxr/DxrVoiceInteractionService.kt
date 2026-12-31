package com.darkxassistant.dxr

import android.service.voice.VoiceInteractionService

class DxrVoiceInteractionService : VoiceInteractionService() {
    override fun onLaunchVoiceAssistFromKeyguard() {
        showSession(android.os.Bundle(), SHOW_WITH_ASSIST)
    }
}