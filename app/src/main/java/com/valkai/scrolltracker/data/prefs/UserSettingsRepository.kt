package com.valkai.scrolltracker.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.valkai.scrolltracker.domain.model.CustomIdOverrides
import com.valkai.scrolltracker.domain.model.RuleConfig
import com.valkai.scrolltracker.domain.model.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.scrollTrackerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "scroll_tracker_settings",
)

class UserSettingsRepository(private val context: Context) {

    private object Keys {
        val MAIN_FEED_DAILY_CAP = intPreferencesKey("main_feed_daily_cap")
        val REELS_DAILY_CAP = intPreferencesKey("reels_daily_cap")
        val DAILY_RESET_HOUR = intPreferencesKey("daily_reset_hour")
        val SESSION_LIMITS_ENABLED = booleanPreferencesKey("session_limits_enabled")
        val SESSION_MAIN_FEED_CAP = intPreferencesKey("session_main_feed_cap")
        val SESSION_REELS_CAP = intPreferencesKey("session_reels_cap")
        val SESSION_COOLDOWN_MINUTES = intPreferencesKey("session_cooldown_minutes")
        val SMART_FEED_GRACE_FRACTION = floatPreferencesKey("smart_feed_grace_fraction")
        val TRACKING_PAUSED = booleanPreferencesKey("tracking_paused")

        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val OVERLAY_ENABLED = booleanPreferencesKey("overlay_enabled")
        val OVERLAY_SNAP_RIGHT = booleanPreferencesKey("overlay_snap_right")
        val OVERLAY_VERTICAL_FRACTION = floatPreferencesKey("overlay_vertical_fraction")

        val OVERRIDE_FEED_CONTAINER_IDS = stringPreferencesKey("override_feed_container_ids")
        val OVERRIDE_FEED_POST_HEADER_IDS = stringPreferencesKey("override_feed_post_header_ids")
        val OVERRIDE_REELS_VIEWER_IDS = stringPreferencesKey("override_reels_viewer_ids")
        val OVERRIDE_FEED_TAB_IDS = stringPreferencesKey("override_feed_tab_ids")
        val OVERRIDE_REELS_TAB_IDS = stringPreferencesKey("override_reels_tab_ids")
        val OVERRIDE_DM_INBOX_IDS = stringPreferencesKey("override_dm_inbox_ids")
        val OVERRIDE_IGNORED_SCREEN_IDS = stringPreferencesKey("override_ignored_screen_ids")
    }

    val settingsFlow: Flow<UserSettings> = context.scrollTrackerDataStore.data.map { prefs ->
        UserSettings(
            ruleConfig = RuleConfig(
                mainFeedDailyCap = prefs[Keys.MAIN_FEED_DAILY_CAP] ?: RuleConfig.DEFAULT_MAIN_FEED_DAILY_CAP,
                reelsDailyCap = prefs[Keys.REELS_DAILY_CAP] ?: RuleConfig.DEFAULT_REELS_DAILY_CAP,
                dailyResetHour = prefs[Keys.DAILY_RESET_HOUR] ?: 0,
                sessionLimitsEnabled = prefs[Keys.SESSION_LIMITS_ENABLED] ?: false,
                sessionMainFeedCap = prefs[Keys.SESSION_MAIN_FEED_CAP] ?: 15,
                sessionReelsCap = prefs[Keys.SESSION_REELS_CAP] ?: 10,
                sessionCooldownMinutes = prefs[Keys.SESSION_COOLDOWN_MINUTES] ?: 20,
                smartFeedGraceFraction = prefs[Keys.SMART_FEED_GRACE_FRACTION] ?: 0.25f,
                trackingPaused = prefs[Keys.TRACKING_PAUSED] ?: false,
            ),
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            overlayEnabled = prefs[Keys.OVERLAY_ENABLED] ?: true,
            overlaySnapRight = prefs[Keys.OVERLAY_SNAP_RIGHT] ?: true,
            overlayVerticalFraction = prefs[Keys.OVERLAY_VERTICAL_FRACTION] ?: 0.28f,
            customIdOverrides = CustomIdOverrides(
                feedContainerIds = prefs[Keys.OVERRIDE_FEED_CONTAINER_IDS].orEmpty(),
                feedPostHeaderIds = prefs[Keys.OVERRIDE_FEED_POST_HEADER_IDS].orEmpty(),
                reelsViewerIds = prefs[Keys.OVERRIDE_REELS_VIEWER_IDS].orEmpty(),
                feedTabIds = prefs[Keys.OVERRIDE_FEED_TAB_IDS].orEmpty(),
                reelsTabIds = prefs[Keys.OVERRIDE_REELS_TAB_IDS].orEmpty(),
                dmInboxButtonIds = prefs[Keys.OVERRIDE_DM_INBOX_IDS].orEmpty(),
                ignoredScreenIds = prefs[Keys.OVERRIDE_IGNORED_SCREEN_IDS].orEmpty(),
            ),
        )
    }

    suspend fun updateRuleConfig(ruleConfig: RuleConfig) {
        context.scrollTrackerDataStore.edit { prefs ->
            prefs[Keys.MAIN_FEED_DAILY_CAP] = ruleConfig.mainFeedDailyCap
            prefs[Keys.REELS_DAILY_CAP] = ruleConfig.reelsDailyCap
            prefs[Keys.DAILY_RESET_HOUR] = ruleConfig.dailyResetHour.coerceIn(0, 23)
            prefs[Keys.SESSION_LIMITS_ENABLED] = ruleConfig.sessionLimitsEnabled
            prefs[Keys.SESSION_MAIN_FEED_CAP] = ruleConfig.sessionMainFeedCap.coerceAtLeast(1)
            prefs[Keys.SESSION_REELS_CAP] = ruleConfig.sessionReelsCap.coerceAtLeast(1)
            prefs[Keys.SESSION_COOLDOWN_MINUTES] = ruleConfig.sessionCooldownMinutes.coerceAtLeast(1)
            prefs[Keys.SMART_FEED_GRACE_FRACTION] = ruleConfig.smartFeedGraceFraction.coerceIn(0.10f, 0.50f)
            prefs[Keys.TRACKING_PAUSED] = ruleConfig.trackingPaused
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.scrollTrackerDataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_COMPLETED] = completed
        }
    }

    suspend fun setOverlayEnabled(enabled: Boolean) {
        context.scrollTrackerDataStore.edit { prefs ->
            prefs[Keys.OVERLAY_ENABLED] = enabled
        }
    }

    suspend fun saveOverlayPosition(snapRight: Boolean, verticalFraction: Float) {
        context.scrollTrackerDataStore.edit { prefs ->
            prefs[Keys.OVERLAY_SNAP_RIGHT] = snapRight
            prefs[Keys.OVERLAY_VERTICAL_FRACTION] = verticalFraction.coerceIn(0.05f, 0.90f)
        }
    }

    suspend fun resetOverlayPosition() {
        saveOverlayPosition(snapRight = true, verticalFraction = 0.28f)
    }

    suspend fun saveCustomIdOverrides(overrides: CustomIdOverrides) {
        context.scrollTrackerDataStore.edit { prefs ->
            prefs[Keys.OVERRIDE_FEED_CONTAINER_IDS] = overrides.feedContainerIds
            prefs[Keys.OVERRIDE_FEED_POST_HEADER_IDS] = overrides.feedPostHeaderIds
            prefs[Keys.OVERRIDE_REELS_VIEWER_IDS] = overrides.reelsViewerIds
            prefs[Keys.OVERRIDE_FEED_TAB_IDS] = overrides.feedTabIds
            prefs[Keys.OVERRIDE_REELS_TAB_IDS] = overrides.reelsTabIds
            prefs[Keys.OVERRIDE_DM_INBOX_IDS] = overrides.dmInboxButtonIds
            prefs[Keys.OVERRIDE_IGNORED_SCREEN_IDS] = overrides.ignoredScreenIds
        }
    }
}
