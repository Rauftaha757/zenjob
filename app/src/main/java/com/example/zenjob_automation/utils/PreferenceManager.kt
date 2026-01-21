    package com.example.zenjob_automation.utils

    import android.content.Context
    import android.content.SharedPreferences
    import java.text.SimpleDateFormat
    import java.util.*

    class PreferenceManager(context: Context) {
        private val prefs: SharedPreferences = context.getSharedPreferences(
            PREFS_NAME, Context.MODE_PRIVATE
        )

        companion object {
            private const val PREFS_NAME = "zenjob_automation_prefs"
            private const val KEY_AUTO_APPLY_ENABLED = "auto_apply_enabled"
            private const val KEY_JOBS_APPLIED_COUNT = "jobs_applied_count"
            private const val KEY_LAST_APPLIED_TIME = "last_applied_time"
        }

        fun isAutoApplyEnabled(): Boolean {
            return prefs.getBoolean(KEY_AUTO_APPLY_ENABLED, false)
        }

        fun setAutoApplyEnabled(enabled: Boolean) {
            prefs.edit().putBoolean(KEY_AUTO_APPLY_ENABLED, enabled).apply()
        }

        fun getJobsAppliedCount(): Int {
            return prefs.getInt(KEY_JOBS_APPLIED_COUNT, 0)
        }

        fun incrementJobsAppliedCount() {
            val current = getJobsAppliedCount()
            prefs.edit().putInt(KEY_JOBS_APPLIED_COUNT, current + 1).apply()
        }

        fun getLastAppliedTime(): Long {
            return prefs.getLong(KEY_LAST_APPLIED_TIME, 0)
        }

        fun setLastAppliedTime(time: Long) {
            prefs.edit().putLong(KEY_LAST_APPLIED_TIME, time).apply()
        }

        /**
        * Get formatted last applied time string
        * @return Formatted time string or "Never" if no time recorded
        */
        fun getLastAppliedTimeFormatted(): String {
            val time = getLastAppliedTime()
            if (time == 0L) return "Never"
            val sdf = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
            return sdf.format(Date(time))
        }

        /**
        * Reset statistics (jobs count and last applied time)
        */
        fun resetStatistics() {
            prefs.edit()
                .putInt(KEY_JOBS_APPLIED_COUNT, 0)
                .putLong(KEY_LAST_APPLIED_TIME, 0)
                .apply()
        }

        /**
        * Clear all preferences
        */
        fun clearAllPreferences() {
            prefs.edit().clear().apply()
        }
    }
