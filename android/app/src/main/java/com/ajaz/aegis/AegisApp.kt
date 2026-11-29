package com.ajaz.aegis

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.room.Room
import com.ajaz.aegis.audio.AudioPlayer
import com.ajaz.aegis.audio.AudioRecorder
import com.ajaz.aegis.data.ChatRepository
import com.ajaz.aegis.data.local.AppDatabase
import com.ajaz.aegis.data.prefs.SettingsStore
import com.ajaz.aegis.data.remote.AegisApi
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

class AegisApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
        CoroutineScope(Dispatchers.IO).launch { runCatching { container.cleanUpTemporary() } }
    }
}

/** Tiny manual dependency container (no DI framework needed for an app this size). */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext

    @OptIn(ExperimentalSerializationApi::class)
    val json: Json = Json {
        ignoreUnknownKeys = true   // backend may add fields
        encodeDefaults = true      // always send "images": [] etc., like the web client
        explicitNulls = false      // omit null fields (audio, modelOverride, userProfile)
    }

    val settings = SettingsStore(context)

    private val database: AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "aegis.db")
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .build()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(100, TimeUnit.SECONDS) // reasoning models + optional speech synthesis can be slow
        .build()

    // Retrofit requires a base URL to be built. Every call passes its own absolute URL via @Url,
    // so this value is never used for a request. The real server address comes from Settings.
    private val api: AegisApi = Retrofit.Builder()
        .baseUrl("https://localhost/")
        .client(httpClient)
        .addConverterFactory(json.asConverterFactory("application/json; charset=UTF-8".toMediaType()))
        .build()
        .create(AegisApi::class.java)

    val repository = ChatRepository(database.chatDao(), api, json)
    val recorder = AudioRecorder(context)

    /** Temporary chats never survive a restart. */
    suspend fun cleanUpTemporary() = repository.deleteTemporary()
    val player = AudioPlayer(context)
}
