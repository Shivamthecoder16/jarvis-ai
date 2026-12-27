package com.jarvis.companion.assistant

import android.service.voice.VoiceInteractionService

/**
 * Official Android VoiceInteractionService making JARVIS eligible to be selected
 * as the device's Default Digital Assistant (long-press Home, corner-swipe gesture,
 * and OEM Power-button assistant assignment where officially permitted).
 *
 * Privacy guarantee: Performs NO continuous background listening or wake-word recording.
 */
class JarvisVoiceInteractionService : VoiceInteractionService()
