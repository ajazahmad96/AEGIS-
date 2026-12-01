package com.ajaz.aegis.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ajaz.aegis.data.remote.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.aegisDataStore by preferencesDataStore(name = "aegis_settings")

/** Light is the default. */
enum class ThemeMode(val title: String) { Light("Light"), Dark("Dark"), System("System") }

/** Reduced removes movement and keeps gentle fades. System follows the device's "remove animations" setting. */
enum class MotionMode(val title: String) { Normal("Normal"), Reduced("Reduced"), System("System") }

/** Values map to the backend's modelOverride field (core/input.js). null = "auto". */
enum class ModelChoice(val wire: String?, val title: String, val subtitle: String) {
    Auto(null, "Auto", "AEGIS picks the best model for each message"),
    Main("mainBrain", "GPT-OSS 120B", "Best for complex reasoning, coding & planning"),
    Fast("fastBrain", "GPT-OSS 20B", "Fastest, for everyday conversation"),
    Vision("vision", "Qwen 3.8 27B", "Best for images, screenshots & diagrams"),
    Fallback("fallback", "Gemini", "AEGIS's secondary AI provider")
}

const val DEFAULT_PROFILE_NAME = "Ajaz"

data class AppSettings(
    val baseUrl: String = "",
    /** Also speak the reply to microphone (voice-input) messages. Voice mode always speaks. */
    val voiceInputReply: Boolean = false,
    val model: ModelChoice = ModelChoice.Auto,
    val theme: ThemeMode = ThemeMode.Light,
    val motion: MotionMode = MotionMode.System,
    val profileName: String = DEFAULT_PROFILE_NAME,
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
        val voiceInputReply = booleanPreferencesKey("voice_input_reply")
        val model = stringPreferencesKey("model_choice")
        val theme = stringPreferencesKey("theme_mode")
        val motion = stringPreferencesKey("motion_mode")
        val name = stringPreferencesKey("profile_name")
        val profession = stringPreferencesKey("profile_profession")
        val about = stringPreferencesKey("profile_about")
    }

    val settings: Flow<AppSettings> = context.aegisDataStore.data.map { p ->
        AppSettings(
            baseUrl = p[Keys.baseUrl].orEmpty(),
            voiceInputReply = p[Keys.voiceInputReply] ?: false,
            model = p[Keys.model]?.let { runCatching { ModelChoice.valueOf(it) }.getOrNull() } ?: ModelChoice.Auto,
            theme = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.Light,
            motion = p[Keys.motion]?.let { runCatching { MotionMode.valueOf(it) }.getOrNull() } ?: MotionMode.System,
            // the name key is absent until the user edits the profile; "Ajaz" is the initial value
            profileName = p[Keys.name] ?: DEFAULT_PROFILE_NAME,
            profession = p[Keys.profession].orEmpty(),
            about = p[Keys.about].orEmpty()
        )
    }

    suspend fun setBaseUrl(value: String) = context.aegisDataStore.edit { it[Keys.baseUrl] = value }
    suspend fun setVoiceInputReply(value: Boolean) = context.aegisDataStore.edit { it[Keys.voiceInputReply] = value }
    suspend fun setModel(value: ModelChoice) = context.aegisDataStore.edit { it[Keys.model] = value.name }
    suspend fun setTheme(value: ThemeMode) = context.aegisDataStore.edit { it[Keys.theme] = value.name }
    suspend fun setMotion(value: MotionMode) = context.aegisDataStore.edit { it[Keys.motion] = value.name }
    suspend fun setName(name: String, profession: String) = context.aegisDataStore.edit {
        it[Keys.name] = name.trim().take(60)
        it[Keys.profession] = profession.trim().take(100)
    }
    suspend fun setAbout(about: String) = context.aegisDataStore.edit { it[Keys.about] = about.trim().take(1500) }

    suspend fun current(): AppSettings = settings.first()

    /** True once the user has typed something into the profile (the default name alone does not count). */
    suspend fun hasEditedProfile(): Boolean {
        val p = context.aegisDataStore.data.first()
        return p[Keys.name] != null || !p[Keys.profession].isNullOrEmpty() || !p[Keys.about].isNullOrEmpty()
    }

    /** Profile values that arrived from the account (cloud). */
    suspend fun applyCloudProfile(name: String, profession: String, about: String) = context.aegisDataStore.edit {
        if (name.isNotEmpty()) it[Keys.name] = name.take(60)
        it[Keys.profession] = profession.take(100)
        it[Keys.about] = about.take(1500)
    }

    /** Forget the per-account profile (explicit sign-out). Device preferences (theme, server URL...) are kept. */
    suspend fun clearProfile() = context.aegisDataStore.edit {
        it.remove(Keys.name); it.remove(Keys.profession); it.remove(Keys.about)
    }
}
