package com.jarvis.companion.agent

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager

/**
 * Phase 4: Transparent, opt-in MediaProjection consent helper.
 * Always triggers the standard Android 14 user consent dialog before any single-frame capture.
 * Never records silently in the background.
 */
object ScreenCaptureConsentHelper {

    fun createConsentIntent(context: Context): Intent {
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        return manager.createScreenCaptureIntent()
    }
}
