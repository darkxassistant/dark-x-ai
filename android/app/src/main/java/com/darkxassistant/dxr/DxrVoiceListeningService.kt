package com.darkxassistant.dxr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * User-started, visible-notification voice listening session.
 * This is not a hotword engine: Android may pause recognition under battery,
 * privacy, or vendor restrictions. The user can always stop it from the notification.
 */
class DxrVoiceListeningService : Service() {
    companion object {
        const val ACTION_START = "com.darkxassistant.dxr.voice.START"
        const val ACTION_STOP = "com.darkxassistant.dxr.voice.STOP"
        const val ACTION_TEXT = "com.darkxassistant.dxr.voice.TEXT"
        const val EXTRA_TEXT = "recognized_text"
        private const val CHANNEL_ID = "dxr_voice_session"
        private const val NOTIFICATION_ID = 7401
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSession()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_START || intent == null) {
            stopping = false
            createChannel()
            startForeground(NOTIFICATION_ID, notification("Listening is starting…"))
            beginListening()
        }
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, "DARK X AI voice session", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Shows when continuous voice listening is active." })
        }
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, DxrVoiceListeningService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        )
        @Suppress("DEPRECATION")
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
            else Notification.Builder(this)
        return builder.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("DARK X AI voice is active")
            .setContentText(message)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop listening", stop)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    private fun beginListening() {
        if (stopping || listening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("Speech recognition is unavailable on this device.")
            stopSession()
            return
        }
        try {
            if (recognizer == null) recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listening = true
                    updateNotification("Listening. Say “OK thanks” to stop.")
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false }
                override fun onError(error: Int) {
                    listening = false
                    if (!stopping) handler.postDelayed({ beginListening() }, 900)
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                    if (spoken.isNotBlank()) {
                        val normalized = spoken.lowercase(java.util.Locale.ROOT).trim().trimEnd('.', '!', '?')
                        val stopPhrases = setOf("ok thanks", "okay thanks", "thanks", "thank you",
                            "বন্ধ করো", "বন্ধ করুন", "ধন্যবাদ", "ঠিক আছে ধন্যবাদ")
                        if (normalized in stopPhrases) {
                            updateNotification("Voice session stopped.")
                            stopSession()
                            return
                        }
                        getSharedPreferences("dxr_voice", MODE_PRIVATE).edit()
                            .putString("pendingVoiceText", spoken).apply()
                        sendBroadcast(Intent(ACTION_TEXT).setPackage(packageName).putExtra(EXTRA_TEXT, spoken))
                        updateNotification("Heard: " + spoken.take(90) + " · Tap to open DARK X AI")
                    }
                    if (!stopping) handler.postDelayed({ beginListening() }, 650)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            recognizer?.startListening(request)
        } catch (_: Exception) {
            listening = false
            if (!stopping) handler.postDelayed({ beginListening() }, 1500)
        }
    }

    private fun stopSession() {
        if (stopping) return
        stopping = true
        handler.removeCallbacksAndMessages(null)
        listening = false
        try { recognizer?.cancel() } catch (_: Exception) {}
        try { recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopping = true
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        super.onDestroy()
    }
}
