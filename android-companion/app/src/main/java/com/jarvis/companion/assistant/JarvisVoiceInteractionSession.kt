package com.jarvis.companion.assistant

import android.content.Context
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import com.jarvis.companion.activation.ActivationManager
import com.jarvis.companion.activation.ActivationMethod
import com.jarvis.companion.activation.ActivationSource

/**
 * Receives official Android assist invocations (long-press Home, corner-swipe gesture,
 * or OEM Power-button assistant trigger) and launches JARVIS Screen Intelligence cleanly
 * without interfering with normal system navigation.
 *
 * Does NOT read or upload screen contents automatically; Screen Intelligence asks the user
 * before capturing via official MediaProjection consent.
 */
class JarvisVoiceInteractionSession(context: Context) : VoiceInteractionSession(context) {

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        ActivationManager(context).activateScreenIntelligence(
            source = ActivationSource.DEFAULT_ASSISTANT,
            method = ActivationMethod.DEFAULT_ASSISTANT
        )
        hide()
    }
}
