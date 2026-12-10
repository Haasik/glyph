package com.example.glyph

import android.annotation.SuppressLint
import android.app.*
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.IBinder
import android.os.SystemClock
import android.service.quicksettings.TileService
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphMatrixManager
import kotlin.math.abs

class VisualizerService : Service() {

    companion object {
        const val ACTION_STOP = "com.example.glyph.STOP"
        const val ACTION_ATTACH = "com.example.glyph.ATTACH"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val CHANNEL_ID = "glyph_viz"
        private const val NOTIF_ID = 1
        private const val SAMPLE_RATE = 44100
        private const val FRAME = 1024
        private const val MATRIX = 13
        private const val HALF = MATRIX / 2 + 1      // 7 pásem pro polovinu matice
        private const val FRAME_INTERVAL_MS = 50L

        /** true = v režimu „od středu" basy na krajích, výšky uprostřed. false = basy uprostřed. */
        private const val BASS_AT_EDGES = false

        private const val TYPES_BOTH =
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE

        @Volatile
        var running = false
            private set

        @Volatile
        var hasProjection = false
            private set

        fun start(ctx: Context, resultCode: Int = 0, data: Intent? = null) {
            val i = Intent(ctx, VisualizerService::class.java)
            if (data != null) {
                i.putExtra(EXTRA_CODE, resultCode)
                i.putExtra(EXTRA_DATA, data)
            }
            ctx.startForegroundService(i)
        }

        fun attach(ctx: Context, resultCode: Int, data: Intent) {
            ctx.startService(
                Intent(ctx, VisualizerService::class.java)
                    .setAction(ACTION_ATTACH)
                    .putExtra(EXTRA_CODE, resultCode)
                    .putExtra(EXTRA_DATA, data)
            )
        }

        fun stop(ctx: Context) =
            ctx.startService(Intent(ctx, VisualizerService::class.java).setAction(ACTION_STOP))
    }

    private var gm: GlyphMatrixManager? = null
    private var worker: Thread? = null

    @Volatile
    private var projection: MediaProjection? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_ATTACH -> {
                if (running) {
                    val data = intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                    if (data != null) attachProjection(intent.getIntExtra(EXTRA_CODE, 0), data)
                }
                return START_NOT_STICKY
            }
        }
        if (running) return START_NOT_STICKY

        val resultCode = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data = intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)

        startForeground(
            NOTIF_ID, buildNotification(),
            if (data != null) TYPES_BOTH else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        )

        if (data != null) {
            if (!createProjection(resultCode, data)) {
                stopSelf()
                return START_NOT_STICKY
            }
        } else if (!GlyphSettings.useMic) {
            stopSelf()
            return START_NOT_STICKY
        }

        running = true
        refreshTile()

        val manager = GlyphMatrixManager.getInstance(applicationContext)
        gm = manager
        manager.init(object : GlyphMatrixManager.Callback {
            override fun onServiceConnected(name: ComponentName) {
                manager.register(Glyph.DEVICE_25111p)
                startAudioThread(manager)
            }
            override fun onServiceDisconnected(name: ComponentName) {}
        })
        return START_NOT_STICKY
    }

    private fun createProjection(resultCode: Int, data: Intent): Boolean {
        return try {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            val proj = mpm.getMediaProjection(resultCode, data) ?: return false
            proj.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            }, null)
            projection = proj
            hasProjection = true
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun attachProjection(resultCode: Int, data: Intent) {
        try {
            if (createProjection(resultCode, data)) {
                startForeground(NOTIF_ID, buildNotification(), TYPES_BOTH)
            }
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    private fun createRecord(useMic: Boolean): AudioRecord? {
        return if (useMic) {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, FRAME * 4)
            )
        } else {
            val proj = projection ?: return null
            val config = AudioPlaybackCaptureConfiguration.Builder(proj)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(config)
                .setAudioFormat(format)
                .setBufferSizeInBytes(FRAME * 8)
                .build()
        }
    }

    private fun makeAnalyzer(fromCenter: Boolean) =
        SpectrumAnalyzer(if (fromCenter) HALF else MATRIX, SAMPLE_RATE, FRAME)

    private fun startAudioThread(manager: GlyphMatrixManager) {
        worker = Thread {
            var analyzerMirror = GlyphSettings.mirror
            var analyzer = makeAnalyzer(analyzerMirror)
            val buf = ShortArray(FRAME)
            var last = 0L
            try {
                while (running && !Thread.currentThread().isInterrupted) {
                    val wantMic = GlyphSettings.useMic
                    val rec = try { createRecord(wantMic) } catch (e: Exception) { null }
                    if (rec == null) {
                        try { manager.setAppMatrixFrame(IntArray(MATRIX * MATRIX)) } catch (_: Exception) {}
                        Thread.sleep(200)
                        continue
                    }
                    try {
                        rec.startRecording()
                        while (running && !Thread.currentThread().isInterrupted &&
                            GlyphSettings.useMic == wantMic
                        ) {
                            val read = rec.read(buf, 0, FRAME)
                            if (read < 0) { Thread.sleep(100); break }
                            if (read < FRAME) continue

                            // přepnutí režimu za běhu: jiný počet pásem
                            val mirrorNow = GlyphSettings.mirror
                            if (mirrorNow != analyzerMirror) {
                                analyzerMirror = mirrorNow
                                analyzer = makeAnalyzer(mirrorNow)
                            }

                            val levels = analyzer.process(buf)
                            val now = SystemClock.elapsedRealtime()
                            if (now - last >= FRAME_INTERVAL_MS) {
                                manager.setAppMatrixFrame(render(levels, analyzerMirror))
                                last = now
                            }
                        }
                    } finally {
                        try { rec.stop() } catch (_: Exception) {}
                        rec.release()
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { manager.setAppMatrixFrame(IntArray(MATRIX * MATRIX)) } catch (_: Exception) {}
            }
        }.also { it.start() }
    }

    private fun render(levels: FloatArray, fromCenter: Boolean): IntArray {
        val out = IntArray(MATRIX * MATRIX)
        val mid = MATRIX / 2
        for (x in 0 until MATRIX) {
            val band = if (fromCenter) {
                val d = abs(x - mid)                       // 0 uprostřed .. 6 na kraji
                if (BASS_AT_EDGES) mid - d else d
            } else x
            val level = levels[band.coerceIn(0, levels.size - 1)]
            for (row in 0 until MATRIX) {
                val v = if (fromCenter) {
                    (level * (mid + 1) - abs(row - mid)).coerceIn(0f, 1f)
                } else {
                    (level * MATRIX - (MATRIX - 1 - row)).coerceIn(0f, 1f)
                }
                out[row * MATRIX + x] = (v * 255).toInt()
            }
        }
        return out
    }

    override fun onDestroy() {
        running = false
        hasProjection = false
        worker?.interrupt()
        try { worker?.join(500) } catch (_: Exception) {}
        worker = null
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        gm?.let {
            try { it.setAppMatrixFrame(IntArray(MATRIX * MATRIX)) } catch (_: Exception) {}
            try { Thread.sleep(100) } catch (_: Exception) {}
            try { it.closeAppMatrix() } catch (_: Exception) {}
            try { it.unInit() } catch (_: Exception) {}
        }
        gm = null
        refreshTile()
        super.onDestroy()
    }

    private fun refreshTile() {
        TileService.requestListeningState(
            this, ComponentName(this, VisualizerTileService::class.java)
        )
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Glyph vizualizér", NotificationManager.IMPORTANCE_LOW)
        )
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, VisualizerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Glyph vizualizér běží")
            .setContentText("Matice reaguje na zvuk")
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null, "Vypnout", stopIntent).build())
            .setOngoing(true)
            .build()
    }
}