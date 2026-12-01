package com.ajaz.aegis

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import androidx.room.Room
import com.ajaz.aegis.audio.AudioPlayer
import com.ajaz.aegis.audio.AudioRecorder
import com.ajaz.aegis.data.ChatRepository
import com.ajaz.aegis.data.auth.AuthInterceptor
import com.ajaz.aegis.data.auth.AuthRepository
import com.ajaz.aegis.data.auth.AuthState
import com.ajaz.aegis.data.auth.TokenAuthenticator
import com.ajaz.aegis.data.cloud.MemoryRepository
import com.ajaz.aegis.data.cloud.SupabaseRest
import com.ajaz.aegis.data.cloud.SyncEngine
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
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { container.cleanUpTemporary() }
            runCatching { container.auth.restore() }   // restores the saved (encrypted) session; offline-safe
        }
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

    /** App-wide scope for background work (token refresh, sync). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val auth = AuthRepository(context, appScope)

    private val database: AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "aegis.db")
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .build()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(100, TimeUnit.SECONDS) // reasoning models + optional speech synthesis can be slow
        .addInterceptor(AuthInterceptor(auth))      // Supabase access token on /api/chat and /api/memory
        .authenticator(TokenAuthenticator(auth))    // refresh once on 401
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

    private val rest = SupabaseRest(auth)
    val memory = MemoryRepository(rest, appContext.getSharedPreferences("aegis_sync", Context.MODE_PRIVATE), api)
    val sync = SyncEngine(context, database.chatDao(), rest, auth, settings, memory, appScope)
    init {
        repository.sync = sync
        // Sync runs exactly while a verified session exists (independent of which screen is open).
        appScope.launch {
            auth.state.collect { st ->
                when (st) {
                    is AuthState.SignedIn -> sync.start(st.account.userId)
                    is AuthState.SignedOut -> sync.stop()
                    else -> Unit
                }
            }
        }
    }
    val recorder = AudioRecorder(context)

    /** Temporary chats never survive a restart. */
    suspend fun cleanUpTemporary() = repository.deleteTemporary()
    val player = AudioPlayer(context)
}
