package com.editpro.ai

import android.content.Context

/** Local AI settings and active model selection per task. On by default. */
object AiPrefs {
    private const val PREFS = "editpro_settings"
    private const val KEY_ENABLED = "local_ai_enabled"
    private const val KEY_ACTIVE_PREFIX = "local_ai_active_"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, on).apply()
    }

    fun getActiveModel(context: Context, task: AiTask): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_PREFIX + task.id, null)
            ?.takeIf { it.isNotBlank() }

    fun setActiveModel(context: Context, task: AiTask, fileName: String?) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (fileName.isNullOrBlank()) editor.remove(KEY_ACTIVE_PREFIX + task.id)
        else editor.putString(KEY_ACTIVE_PREFIX + task.id, fileName)
        editor.apply()
    }
}
