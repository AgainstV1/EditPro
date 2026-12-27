package com.editpro.ai

import android.content.Context

/** The Local AI switch. On by default: the backend wakes when EditPro starts. */
object AiPrefs {
    private const val PREFS = "editpro_settings"
    private const val KEY_ENABLED = "local_ai_enabled"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, on).apply()
    }
}
