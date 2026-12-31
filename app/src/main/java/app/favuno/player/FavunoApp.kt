package app.favuno.player

import android.app.Application
import android.content.Context
import android.media.AudioManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.favuno.player.data.SourceRepository
import app.favuno.player.data.db.FavunoDatabase
import app.favuno.player.data.db.SourceEntity
import app.favuno.player.data.db.SourceType
import app.favuno.player.data.net.CleartextBlockedException
import app.favuno.player.data.net.Http
import app.favuno.player.data.prefs.Settings
import app.favuno.player.data.prefs.SettingsStore
import app.favuno.player.data.prefs.favunoDataStore
import app.favuno.player.data.secure.KeystoreSecretBox
import app.favuno.player.data.secure.SecretBox
import app.favuno.player.playback.PlaybackController
import app.favuno.player.playback.BrightnessKeeper
import app.favuno.player.playback.VolumeKeeper
import app.favuno.player.reminders.ReminderManager
import app.favuno.player.work.RefreshWorker
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Aktive Quelle, Freigabe des Jugendschutzes und Uhr, von allen Ansichten geteilt. */
@OptIn(ExperimentalCoroutinesApi::class)
class Session(scope: CoroutineScope, db: FavunoDatabase, settings: SettingsStore, val now: () -> Long) {
    val settings: StateFlow<Settings?> = settings.flow.stateIn(scope, SharingStarted.Eagerly, null)
    val source: StateFlow<SourceEntity?> = settings.flow.map { it.activeSource }.distinctUntilChanged()
        .flatMapLatest { if (it == null) flowOf(null) else db.sources().observe(it) }.stateIn(scope, SharingStarted.Eagerly, null)
    val sourceId: Flow<Long?> = settings.flow.map { it.activeSource }.distinctUntilChanged()
    val unlocked = MutableStateFlow(false)
    /** True, wenn gesperrte Inhalte sichtbar sein duerfen. */
    val showLocked: Flow<Boolean> = combine(settings.flow, unlocked) { s, u -> !s.parental || u }.distinctUntilChanged()
    val gate: Flow<Pair<Long, Boolean>> = combine(sourceId, showLocked) { id, show -> (id ?: -1L) to show }.distinctUntilChanged()

    /** Jede volle Minute, zusaetzlich genau zum Ablauf des Kontos und beim Wechsel unter 24 Stunden. */
    val clock: Flow<Long> = source.map { it?.expiresAt }.distinctUntilChanged().flatMapLatest { expiry ->
        flow {
            while (true) {
                val t = now()
                emit(t)
                val next = listOfNotNull(t - t % 60_000 + 60_000, expiry?.takeIf { it > t }, expiry?.let { it - 86_400_000 + 1 }?.takeIf { it > t }).min()
                delay((next - t).coerceIn(1, 60_000))
            }
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(), now())
}

class AppContainer(val context: Context, val box: SecretBox, val db: FavunoDatabase, val settings: SettingsStore, val now: () -> Long = System::currentTimeMillis, httpBase: OkHttpClient = OkHttpClient()) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val http = Http(httpBase)
    val sources = SourceRepository(db, http, box, context.contentResolver, now)
    val reminders = ReminderManager(context, db, settings, now)
    val session = Session(scope, db, settings, now)
    val brightness = BrightnessKeeper(context)
    val volume = VolumeKeeper(context.getSystemService(AudioManager::class.java))
    val playback = PlaybackController(context, scope, sources, db, http, settings, now)
}

open class FavunoApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        protected set

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) { container.playback.onBackground(); container.session.unlocked.value = false }
            override fun onStart(owner: LifecycleOwner) { container.playback.onForeground(); container.scope.launch { refreshOnReturn() } }
        })
        startBackgroundWork()
    }

    protected open val crossfade = true
    protected open fun createContainer() = AppContainer(this, KeystoreSecretBox(this), FavunoDatabase.open(this), SettingsStore(favunoDataStore))
    protected open fun startBackgroundWork() { container.scope.launch { RefreshWorker.schedule(this@FavunoApp, container.settings.current()); container.reminders.rescheduleAll() } }

    /** Kontostatus hoechstens alle 15 Minuten neu abfragen. Fehler bleiben still, der Stand wird als veraltet gekennzeichnet. */
    private suspend fun refreshOnReturn() {
        val id = container.settings.current().activeSource ?: return
        val source = container.db.sources().get(id) ?: return
        when (source.type) {
            SourceType.XTREAM -> if (container.now() - (source.lastAccountCheckAt ?: 0) > 15 * 60_000) runCatching { container.sources.refreshAccount(id) }
            SourceType.DEMO -> if (container.now() - (source.epgSyncAt ?: 0) > 12 * 3_600_000) runCatching { container.sources.importContent(id) }
            else -> Unit
        }
    }

    override fun newImageLoader(context: coil3.PlatformContext): ImageLoader {
        // Bilder ueber http nur, wenn die aktive Quelle unverschluesselte Verbindungen erlaubt.
        val client = OkHttpClient.Builder().addNetworkInterceptor { chain ->
            if (!chain.request().isHttps && container.session.source.value?.allowInsecure != true) throw CleartextBlockedException()
            chain.proceed(chain.request())
        }.build()
        return ImageLoader.Builder(context).components { add(OkHttpNetworkFetcherFactory(callFactory = { client })) }
            .diskCache { DiskCache.Builder().directory(cacheDir.resolve("images")).maxSizeBytes(150L * 1024 * 1024).build() }.crossfade(crossfade).build()
    }
}
