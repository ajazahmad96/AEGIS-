package com.ajaz.aegis.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ajaz.aegis.data.remote.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.aegisDataStore by preferencesDataStore(name = "aegis_settings")

enum class ThemeMode(val title: String) { Dark("Dark"), Light("Light"), System("System") }

/** Values map to the backend's modelOverride field (core/input.js). null = "auto". */
enum class ModelChoice(val wire: String?, val title: String, val subtitle: String) {
    Auto(null, "Auto", "AEGIS picks the best model for each request"),
    Main("mainBrain", "Main brain", "Complex reasoning, coding and planning"),
    Fast("fastBrain", "Fast brain", "Quick, conversational answers"),
    Fallback("fallback", "Gemini", "Use the fallback provider directly")
}

data class AppSettings(
    val baseUrl: String = "",
    val voiceReply: Boolean = false,
    val model: ModelChoice = ModelChoice.Auto,
    val theme: ThemeMode = ThemeMode.Dark,
    val profileName: String = "",
    val profession: String = "",
    val about: String = ""
) {
    val serverConfigured: Boolean get() = baseUrl.isNotBlank()

    fun userProfile(): UserProfile? {
        val n = profileName.trim().ifEmpty { null }
        val p = profession.trim().ifEmpty { null }
        val a = about.trim().ifEmpty { null }
        return if (n == null && p == null && a == null) null else UserProfile(n, p, a)
    }
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val baseUrl = stringPreferencesKey("base_url")
        val voiceReply = booleanPreferencesKey("voice_reply")
        val model = stringPreferencesKey("model_choice")
        val theme = stringPreferencesKey("theme_mode")
        val name = stringPreferencesKey("profile_name")
        val profession = stringPreferencesKey("profile_profession")
        val about = stringPreferencesKey("profile_about")
    }

    val settings: Flow<AppSettings> = context.aegisDataStore.data.map { p ->
        AppSettings(
            baseUrl = p[Keys.baseUrl].orEmpty(),
            voiceReply = p[Keys.voiceReply] ?: false,
            model = p[Keys.model]?.let { runCatching { ModelChoice.valueOf(it) }.getOrNull() } ?: ModelChoice.Auto,
            theme = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.Dark,
            profileName = p[Keys.name].orEmpty(),
            profession = p[Keys.profession].orEmpty(),
            about = p[Keys.about].orEmpty()
        )
    }

    suspend fun setBaseUrl(value: String) = context.aegisDataStore.edit { it[Keys.baseUrl] = value }
    suspend fun setVoiceReply(value: Boolean) = context.aegisDataStore.edit { it[Keys.voiceReply] = value }
    suspend fun setModel(value: ModelChoice) = context.aegisDataStore.edit { it[Keys.model] = value.name }
    suspend fun setTheme(value: ThemeMode) = context.aegisDataStore.edit { it[Keys.theme] = value.name }
    suspend fun setProfile(name: String, profession: String, about: String) =
        context.aegisDataStore.edit {
            it[Keys.name] = name.trim().take(100)
            it[Keys.profession] = profession.trim().take(100)
            it[Keys.about] = about.trim().take(1500)
        }
}
