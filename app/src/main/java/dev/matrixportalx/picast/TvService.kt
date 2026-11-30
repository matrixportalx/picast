package dev.matrixportalx.picast

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.VolumeProviderCompat
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/** TV'ye en son gonderilen video (gecmise konum yazmak ve bildirimde gostermek icin). */
object NowPlaying {
    @Volatile var video: YouTube.Video? = null
    /** TV'deki baslik -> video (siradan kendiliginden baslayanlar icin de gecmis tutulsun). */
    val byTitle = java.util.concurrent.ConcurrentHashMap<String, YouTube.Video>()
}

/**
 * TV kumandasi: bildirim + kilit ekrani + medya tuslari + telefonun ses tuslari.
 *
 * TV'deki oynatmayi Android'e "uzaktan oynatma" olarak tanitir (MediaSession +
 * VolumeProvider); boylece ses tuslari TV'nin sesini degistirir. Pi'nin durumunu
 * 2 sn'de bir okur, konumu izleme gecmisine yazar; TV bosta kalinca kendini kapatir.
 */
class TvService : Service() {
    companion object {
        private const val CHANNEL = "tv"
        private const val NOTIFICATION_ID = 7
        private const val A_TOGGLE = "dev.matrixportalx.picast.TOGGLE"
        private const val A_BACK = "dev.matrixportalx.picast.BACK"
        private const val A_FWD = "dev.matrixportalx.picast.FWD"
        private const val A_NEXT = "dev.matrixportalx.picast.NEXT"
        private const val A_STOP = "dev.matrixportalx.picast.STOP"

        @Volatile var running = false
            private set

        /** Uygulama on plandayken cagrilir (Android arka plandan baslatmaya izin vermez). */
        fun start(ctx: Context) {
            if (running) return
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, TvService::class.java)) }
        }
    }

    private val api = PiApi { Settings.config() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var session: MediaSessionCompat
    private lateinit var volume: VolumeProviderCompat
    private var status: JSONObject? = null
    private var art: Bitmap? = null
    private var artFor: String? = null
    private var idleTicks = 0
    private var volumeTouchedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        Settings.init(this)
        Library.init(this)
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "TV kumandası", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "TV'de oynayan video için kumanda"
                    setShowBadge(false)
                },
            )
        }
        session = MediaSessionCompat(this, "PiCast").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = send("pause", JSONObject().put("value", false))
                override fun onPause() = send("pause", JSONObject().put("value", true))
                override fun onStop() = send("stop")
                override fun onSkipToNext() = send("next")
                override fun onFastForward() = send("seek", JSONObject().put("sec", 30))
                override fun onRewind() = send("seek", JSONObject().put("sec", -10))
                override fun onSeekTo(pos: Long) = send("seek_to", JSONObject().put("pos", pos / 1000.0))
            })
            setSessionActivity(openApp())
            isActive = true
        }
        // TV sesi 0-100 (mpv 130'a kadar cikar ama telefon tuslari icin 100 yeterli)
        volume = object : VolumeProviderCompat(VolumeProviderCompat.VOLUME_CONTROL_ABSOLUTE, 100, 100) {
            override fun onSetVolumeTo(v: Int) {
                currentVolume = v.coerceIn(0, 100)
                volumeTouchedAt = System.currentTimeMillis()
                send("volume_set", JSONObject().put("value", currentVolume))
            }

            override fun onAdjustVolume(direction: Int) {
                if (direction != 0) onSetVolumeTo(currentVolume + direction * 5)
            }
        }
        session.setPlaybackToRemote(volume)
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
        scope.launch { poll() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            A_TOGGLE -> send("pause", JSONObject().put("value", status?.optBoolean("paused") != true))
            A_BACK -> send("seek", JSONObject().put("sec", -10))
            A_FWD -> send("seek", JSONObject().put("sec", 30))
            A_NEXT -> send("next")
            A_STOP -> send("stop")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private fun send(action: String, extra: JSONObject = JSONObject()) {
        scope.launch {
            api.action(action, extra)
            refresh()
        }
    }

    private suspend fun poll() {
        while (scope.isActive) {
            refresh()
            delay(2000)
        }
    }

    private suspend fun refresh() {
        val r = api.status()
        val st = if (r.ok) r.data else null
        val playing = st != null && st.optBoolean("running") && !st.optBoolean("idle")
        if (!playing) {
            if (++idleTicks > 10) {                     // ~20 sn bos: kapan
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            return
        }
        idleTicks = 0
        status = st
        val title = st!!.optString("title")
        val pos = st.optDouble("pos", 0.0).let { if (it.isNaN()) 0.0 else it }
        val dur = st.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it }
        val paused = st.optBoolean("paused")
        val v = NowPlaying.video?.takeIf { it.title == title } ?: NowPlaying.byTitle[title]
        if (v != null && NowPlaying.video != v) {                // siradaki video basladi
            NowPlaying.video = v
            Library.touch(v)
        }

        if (v != null && pos > 0) Library.updatePosition(v.url, pos, dur)
        if (System.currentTimeMillis() - volumeTouchedAt > 3000) {
            volume.currentVolume = st.optDouble("volume", 100.0).let { if (it.isNaN()) 100 else it.toInt() }.coerceIn(0, 100)
        }
        if (v?.thumb != null && artFor != v.thumb) {
            artFor = v.thumb
            art = runCatching {
                val res = imageLoader.execute(ImageRequest.Builder(this).data(v.thumb).allowHardware(false).build())
                (res.drawable as? BitmapDrawable)?.bitmap
            }.getOrNull()
        }

        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, v?.channel ?: "TV")
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, (dur * 1000).toLong())
                .apply { art?.let { putBitmap(MediaMetadataCompat.METADATA_KEY_ART, it) } }
                .build(),
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SEEK_TO or PlaybackStateCompat.ACTION_FAST_FORWARD or
                        PlaybackStateCompat.ACTION_REWIND or PlaybackStateCompat.ACTION_SKIP_TO_NEXT,
                )
                .setState(
                    if (paused) PlaybackStateCompat.STATE_PAUSED else PlaybackStateCompat.STATE_PLAYING,
                    (pos * 1000).toLong(), if (paused) 0f else 1f,
                )
                .build(),
        )
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(title, v?.channel, paused))
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun button(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, TvService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun notification(title: String? = null, channel: String? = null, paused: Boolean = false) =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_tv)
            .setContentTitle(title?.ifBlank { null } ?: "PiCast")
            .setContentText(channel?.ifBlank { null } ?: "TV'de oynatılıyor")
            .setLargeIcon(art)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(R.drawable.ic_n_back, "10 sn geri", button(A_BACK, 1))
            .addAction(
                if (paused) R.drawable.ic_n_play else R.drawable.ic_n_pause,
                if (paused) "Oynat" else "Duraklat", button(A_TOGGLE, 2),
            )
            .addAction(R.drawable.ic_n_forward, "30 sn ileri", button(A_FWD, 3))
            .addAction(R.drawable.ic_n_next, "Sonraki", button(A_NEXT, 4))
            .addAction(R.drawable.ic_n_stop, "Durdur", button(A_STOP, 5))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .build()
}
