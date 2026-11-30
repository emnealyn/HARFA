package com.example.harpapp.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.harpapp.domain.model.ThemeMode
import com.example.harpapp.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val THEME_MODE = intPreferencesKey("theme_mode")
private val APP_LANGUAGE = stringPreferencesKey("app_language")
private val SHOW_GUIDE_BUTTON = booleanPreferencesKey("show_guide_button")

class DataStoreSettingsRepository(
    private val dataStore: DataStore<Preferences>
) : SettingsRepository {
    override val themeMode: Flow<ThemeMode> = dataStore.data
        .map { preferences -> ThemeMode.fromInt(preferences[THEME_MODE]) }

    override val language: Flow<String> = dataStore.data
        .map { preferences -> preferences[APP_LANGUAGE] ?: "en" }

    override val showGuideButton: Flow<Boolean> = dataStore.data
        .map { preferences -> preferences[SHOW_GUIDE_BUTTON] ?: true }

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { preferences ->
            preferences[THEME_MODE] = mode.value
        }
    }

    override suspend fun setLanguage(languageCode: String) {
        dataStore.edit { preferences ->
            preferences[APP_LANGUAGE] = languageCode
        }
    }

    override suspend fun setShowGuideButton(show: Boolean) {
        dataStore.edit { preferences ->
            preferences[SHOW_GUIDE_BUTTON] = show
        }
    }
}
