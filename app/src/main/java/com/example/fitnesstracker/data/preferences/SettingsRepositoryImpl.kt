package com.example.fitnesstracker.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.fitnesstracker.domain.model.ThemeMode
import com.example.fitnesstracker.domain.model.UserSettings
import com.example.fitnesstracker.domain.repository.SettingsRepository
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.userSettingsDataStore by preferencesDataStore(name = "user_settings")

/**
 * Реализация настроек пользователя поверх Jetpack DataStore.
 *
 * Повреждённый/нечитаемый файл настроек не должен ронять приложение:
 * при IOException отдаём значения по умолчанию.
 */
class SettingsRepositoryImpl(context: Context) : SettingsRepository {

    private val appContext: Context = context.applicationContext

    private object Keys {
        val BODY_WEIGHT = doublePreferencesKey("body_weight_kg")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DAILY_GOAL = intPreferencesKey("daily_goal_kcal")
        val REST_TIMER = intPreferencesKey("rest_timer_seconds")
    }

    override val settings: Flow<UserSettings> = appContext.userSettingsDataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            val storedWeight = prefs[Keys.BODY_WEIGHT]
            val weight = storedWeight
                ?.takeIf { it.isFinite() && it in MIN_WEIGHT_KG..MAX_WEIGHT_KG }
                ?: UserSettings.DEFAULT_BODY_WEIGHT_KG
            UserSettings(
                bodyWeightKg = weight,
                themeMode = prefs[Keys.THEME_MODE]?.let { stored ->
                    ThemeMode.entries.firstOrNull { it.name == stored }
                } ?: ThemeMode.SYSTEM,
                dailyGoalKcal = (prefs[Keys.DAILY_GOAL] ?: UserSettings.DEFAULT_DAILY_GOAL_KCAL)
                    .coerceIn(0, MAX_DAILY_GOAL_KCAL),
                restTimerSeconds = (prefs[Keys.REST_TIMER] ?: UserSettings.DEFAULT_REST_TIMER_SECONDS)
                    .coerceIn(0, MAX_REST_TIMER_SECONDS)
            )
        }
        .distinctUntilChanged()

    override suspend fun setBodyWeight(weightKg: Double) {
        if (!weightKg.isFinite()) return
        appContext.userSettingsDataStore.edit { prefs ->
            prefs[Keys.BODY_WEIGHT] = weightKg.coerceIn(MIN_WEIGHT_KG, MAX_WEIGHT_KG)
        }
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        appContext.userSettingsDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    override suspend fun setDailyGoalKcal(goalKcal: Int) {
        appContext.userSettingsDataStore.edit { prefs ->
            prefs[Keys.DAILY_GOAL] = goalKcal.coerceIn(0, MAX_DAILY_GOAL_KCAL)
        }
    }

    override suspend fun setRestTimerSeconds(seconds: Int) {
        appContext.userSettingsDataStore.edit { prefs ->
            prefs[Keys.REST_TIMER] = seconds.coerceIn(0, MAX_REST_TIMER_SECONDS)
        }
    }

    private companion object {
        const val MIN_WEIGHT_KG = 30.0
        const val MAX_WEIGHT_KG = 250.0
        const val MAX_DAILY_GOAL_KCAL = 10_000
        const val MAX_REST_TIMER_SECONDS = 600
    }
}
