package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.model.BlockRuleType
import com.example.model.DEFAULT_BLACKLIST
import com.example.model.DEFAULT_ONNX_MODEL_URL
import com.example.model.DEFAULT_REMOTE_RULES_URL
import com.example.model.LaunchMode
import com.example.model.OLD_DEAD_ONNX_MODEL_URL
import com.example.model.OLD_DEAD_RULES_URL
import com.example.model.ShieldSettings
import com.example.model.ShieldStats
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ShieldPreferencesRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): ShieldSettings {
        val rawBlacklist = prefs.getStringSet(KEY_BLACKLIST, null)
        val sortedList = rawBlacklist?.toList()?.sorted() ?: DEFAULT_BLACKLIST
        val rawDisliked = prefs.getStringSet(KEY_DISLIKED_TOPICS, null)
        val sortedDisliked = rawDisliked?.toList()?.sorted().orEmpty()

        var storedModelUrl = prefs.getString(KEY_ONNX_MODEL_URL, DEFAULT_ONNX_MODEL_URL)
            ?.trim().orEmpty()
        if (storedModelUrl.isBlank() || storedModelUrl == OLD_DEAD_ONNX_MODEL_URL) {
            storedModelUrl = DEFAULT_ONNX_MODEL_URL
            prefs.edit().putString(KEY_ONNX_MODEL_URL, storedModelUrl).apply()
        }

        var storedRulesUrl = prefs.getString(KEY_REMOTE_RULES_URL, DEFAULT_REMOTE_RULES_URL)
            ?.trim().orEmpty()
        if (storedRulesUrl == OLD_DEAD_RULES_URL) {
            storedRulesUrl = DEFAULT_REMOTE_RULES_URL
            prefs.edit().putString(KEY_REMOTE_RULES_URL, storedRulesUrl).apply()
        }

        val firstSimplifiedRun = !prefs.getBoolean(KEY_SIMPLIFIED_ALL_ON_V1, false)
        if (firstSimplifiedRun) {
            prefs.edit()
                .putBoolean(KEY_SIMPLIFIED_ALL_ON_V1, true)
                .putBoolean(KEY_EMBEDDED_V1_INITIALIZED, true)
                .putBoolean(KEY_HIDE_DEFAULT_V1_INIT, true)
                .putBoolean(KEY_SHIELD_ACTIVE, true)
                .putBoolean(KEY_HIDE_COMPLETELY, true)
                .putBoolean(KEY_BLOCK_SPAM_PROFILES, true)
                .putBoolean(KEY_BLOCK_ADS, true)
                .putBoolean(KEY_LOCAL_AI_ENABLED, true)
                .apply()
        }

        val isShieldActive = if (firstSimplifiedRun) true else prefs.getBoolean(KEY_SHIELD_ACTIVE, true)
        val hideCompletely = if (firstSimplifiedRun) true else prefs.getBoolean(KEY_HIDE_COMPLETELY, true)
        val blockKnownSpamProfiles = if (firstSimplifiedRun) true else prefs.getBoolean(KEY_BLOCK_SPAM_PROFILES, true)
        val blockAdsEnabled = if (firstSimplifiedRun) true else prefs.getBoolean(KEY_BLOCK_ADS, true)
        val localAiEnabled = if (firstSimplifiedRun) true else prefs.getBoolean(KEY_LOCAL_AI_ENABLED, true)

        return ShieldSettings(
            isShieldActive = isShieldActive,
            hideCompletely = hideCompletely,
            blockKnownSpamProfiles = blockKnownSpamProfiles,
            blockAdsEnabled = blockAdsEnabled,
            localAiEnabled = localAiEnabled,
            preferredLaunchMode = LaunchMode.fromId(prefs.getString(KEY_PREFERRED_LAUNCH_MODE, LaunchMode.PWA.id)),
            onnxModelUrl = storedModelUrl,
            remoteRulesUrl = storedRulesUrl,
            blacklistedProfiles = sortedList,
            dislikedTopics = sortedDisliked,
        )
    }

    fun loadStats(): ShieldStats {
        val todayKey = currentDateKey()
        val storedDate = prefs.getString(KEY_LAST_RESET_DATE, todayKey) ?: todayKey
        val blockedToday = if (storedDate == todayKey) {
            prefs.getInt(KEY_BLOCKED_TODAY, 0)
        } else {
            prefs.edit()
                .putString(KEY_LAST_RESET_DATE, todayKey)
                .putInt(KEY_BLOCKED_TODAY, 0)
                .apply()
            0
        }
        return ShieldStats(
            blockedToday = blockedToday,
            blockedTotal = prefs.getInt(KEY_BLOCKED_TOTAL, 0),
            blockedByLabel = prefs.getInt(KEY_BLOCKED_LABEL, 0),
            blockedByBlacklist = prefs.getInt(KEY_BLOCKED_BLACKLIST, 0),
            blockedByHeuristic = prefs.getInt(KEY_BLOCKED_HEURISTIC, 0),
            blockedByOnnx = prefs.getInt(KEY_BLOCKED_ONNX, 0),
            blockedByAd = prefs.getInt(KEY_BLOCKED_AD, 0),
            lastResetDate = todayKey,
        )
    }

    fun setShieldActive(active: Boolean) {
        prefs.edit().putBoolean(KEY_SHIELD_ACTIVE, active).apply()
    }

    fun setHideCompletely(hide: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_COMPLETELY, hide).apply()
    }

    fun setBlockKnownSpamProfiles(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLOCK_SPAM_PROFILES, enabled).apply()
    }

    fun setBlockAdsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLOCK_ADS, enabled).apply()
    }

    fun setLocalAiEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LOCAL_AI_ENABLED, enabled).apply()
    }

    fun setPreferredLaunchMode(mode: LaunchMode) {
        prefs.edit().putString(KEY_PREFERRED_LAUNCH_MODE, mode.id).apply()
    }

    fun setOnnxModelUrl(url: String) {
        prefs.edit().putString(KEY_ONNX_MODEL_URL, url.trim()).apply()
    }

    fun setRemoteRulesUrl(url: String) {
        prefs.edit().putString(KEY_REMOTE_RULES_URL, url.trim()).apply()
    }

    fun saveBlacklist(profiles: List<String>) {
        prefs.edit().putStringSet(KEY_BLACKLIST, profiles.toSet()).apply()
    }

    fun saveDislikedTopics(topics: List<String>) {
        prefs.edit().putStringSet(KEY_DISLIKED_TOPICS, topics.toSet()).apply()
    }

    fun recordBlocked(count: Int, rule: BlockRuleType): ShieldStats {
        val current = loadStats()
        val safeCount = count.coerceAtLeast(1)
        val newToday = current.blockedToday + safeCount
        val newTotal = current.blockedTotal + safeCount
        val newLabel = current.blockedByLabel + if (rule == BlockRuleType.NATIVE_LABEL) safeCount else 0
        val newBlacklist = current.blockedByBlacklist + if (rule == BlockRuleType.BLACKLIST) safeCount else 0
        val newHeuristic = current.blockedByHeuristic + if (rule == BlockRuleType.HEURISTIC) safeCount else 0
        val newOnnx = current.blockedByOnnx + if (rule == BlockRuleType.ONNX_VISUAL) safeCount else 0
        val newAd = current.blockedByAd + if (rule == BlockRuleType.AD) safeCount else 0

        prefs.edit()
            .putString(KEY_LAST_RESET_DATE, current.lastResetDate)
            .putInt(KEY_BLOCKED_TODAY, newToday)
            .putInt(KEY_BLOCKED_TOTAL, newTotal)
            .putInt(KEY_BLOCKED_LABEL, newLabel)
            .putInt(KEY_BLOCKED_BLACKLIST, newBlacklist)
            .putInt(KEY_BLOCKED_HEURISTIC, newHeuristic)
            .putInt(KEY_BLOCKED_ONNX, newOnnx)
            .putInt(KEY_BLOCKED_AD, newAd)
            .apply()

        return current.copy(
            blockedToday = newToday,
            blockedTotal = newTotal,
            blockedByLabel = newLabel,
            blockedByBlacklist = newBlacklist,
            blockedByHeuristic = newHeuristic,
            blockedByOnnx = newOnnx,
            blockedByAd = newAd,
        )
    }

    fun resetStats(): ShieldStats {
        val todayKey = currentDateKey()
        prefs.edit()
            .putString(KEY_LAST_RESET_DATE, todayKey)
            .putInt(KEY_BLOCKED_TODAY, 0)
            .putInt(KEY_BLOCKED_TOTAL, 0)
            .putInt(KEY_BLOCKED_LABEL, 0)
            .putInt(KEY_BLOCKED_BLACKLIST, 0)
            .putInt(KEY_BLOCKED_HEURISTIC, 0)
            .putInt(KEY_BLOCKED_ONNX, 0)
            .putInt(KEY_BLOCKED_AD, 0)
            .apply()
        return ShieldStats(lastResetDate = todayKey)
    }

    private fun currentDateKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    companion object {
        private const val PREFS_NAME = "escudo_anti_ia_prefs"
        private const val KEY_SHIELD_ACTIVE = "shield_active"
        private const val KEY_HIDE_COMPLETELY = "hide_completely"
        private const val KEY_HIDE_DEFAULT_V1_INIT = "hide_completely_v1_init"
        private const val KEY_SIMPLIFIED_ALL_ON_V1 = "simplified_all_on_v1"
        private const val KEY_BLOCK_SPAM_PROFILES = "block_spam_profiles"
        private const val KEY_BLOCK_ADS = "block_ads_enabled"
        private const val KEY_LOCAL_AI_ENABLED = "local_ai_enabled"
        private const val KEY_PREFERRED_LAUNCH_MODE = "preferred_launch_mode"
        private const val KEY_EMBEDDED_V1_INITIALIZED = "embedded_onnx_v1_init"
        private const val KEY_ONNX_MODEL_URL = "onnx_model_url"
        private const val KEY_REMOTE_RULES_URL = "remote_rules_url"
        private const val KEY_BLACKLIST = "blacklisted_profiles"
        private const val KEY_DISLIKED_TOPICS = "disliked_topics"
        private const val KEY_BLOCKED_TODAY = "blocked_today"
        private const val KEY_BLOCKED_TOTAL = "blocked_total"
        private const val KEY_BLOCKED_LABEL = "blocked_label"
        private const val KEY_BLOCKED_BLACKLIST = "blocked_blacklist"
        private const val KEY_BLOCKED_HEURISTIC = "blocked_heuristic"
        private const val KEY_BLOCKED_ONNX = "blocked_onnx"
        private const val KEY_BLOCKED_AD = "blocked_ad"
        private const val KEY_LAST_RESET_DATE = "last_reset_date"
    }
}
