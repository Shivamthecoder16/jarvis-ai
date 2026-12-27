package com.jarvis.companion.assistant

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * Minimal compliant RecognitionService required by Android's voice-interaction-service
 * metadata contract. Never listens in the background.
 */
class JarvisRecognitionService : RecognitionService() {

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        // Honest behavior: direct voice input uses the on-device RecognizerIntent inside the app/overlay.
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) {
        // No background recognition session held.
    }

    override fun onStopListening(listener: Callback?) {
        // No background recognition session held.
    }
}
