package com.editpro.ai

import android.app.Service
import android.content.Intent
import android.os.IBinder
import kotlin.concurrent.thread

/**
 * Keeps the local AI backend tied to the app's life: it runs while EditPro is in the recents
 * list, and stops the backend when the app is swiped away.
 */
class AiBackendService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    /** The app was removed from the recents list: unload the models and stop the backend. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        thread(name = "ai-stop") { LocalAi.stopBackend() }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }
}
