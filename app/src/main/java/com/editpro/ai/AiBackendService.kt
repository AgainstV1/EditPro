package com.editpro.ai

import android.app.Service
import android.content.Intent
import android.os.IBinder

/**
 * Keeps the on-device Local AI models tied to EditPro's lifecycle: models stay warm while
 * the app is open in recents and are unloaded when the app is swiped away.
 */
class AiBackendService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    /** The app was removed from the recents list: unload in-app AI models cleanly. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        LocalAi.stop(applicationContext)
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }
}
