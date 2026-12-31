package com.darkxassistant.dxr

import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession

class DxrVoiceInteractionService : VoiceInteractionService() {
    override fun onLaunchVoiceAssistFromKeyguard() {
        showSession(android.os.Bundle(), VoiceInteractionSession.SHOW_WITH_ASSIST)
    }
}