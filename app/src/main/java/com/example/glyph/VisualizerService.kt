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
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.IBinder
import android.os.SystemClock
import android.service.quicksettings.TileService
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphMatrixManager

class VisualizerService : Service() {

    companion object {
        const val ACTION_STOP = "com.example.glyph.STOP"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val CHANNEL_ID = "glyph_viz"
        private const val NOTIF_ID = 1
        private const val SAMPLE_RATE = 44100
        private const val FRAME = 1024
        private const val MATRIX = 13
        private const val FRAME_INTERVAL_MS = 50L

        @Volatile
        var running = false
            private set

        fun start(ctx: Context, resultCode: Int, data: Intent) {
            val i = Intent(ctx, VisualizerService::class.java)
                .putExtra(EXTRA_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) =
            ctx.startService(Intent(ctx, VisualizerService::class.java).setAction(ACTION_STOP))
    }

    private var gm: GlyphMatrixManager? = null
    private var worker: Thread? = null
    private var projection: MediaProjection? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY

        val resultCode = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        val data = intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)

        startForeground(
            NOTIF_ID, buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            val proj = mpm.getMediaProjection(resultCode, data)
            if (proj == null) {
                stopSelf()
                return START_NOT_STICKY
            }
            proj.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            }, null)
            projection = proj
        } catch (e: Exception) {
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

    @SuppressLint("MissingPermission")
    private fun startAudioThread(manager: GlyphMatrixManager) {
        val proj = projection ?: return
        worker = Thread {
            var rec: AudioRecord? = null
            try {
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
                rec = AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(config)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(FRAME * 8)
                    .build()

                val analyzer = SpectrumAnalyzer(MATRIX, SAMPLE_RATE, FRAME)
                val buf = ShortArray(FRAME)
                var last = 0L
                rec.startRecording()
                while (running && !Thread.currentThread().isInterrupted) {
                    val read = rec.read(buf, 0, FRAME)
                    if (read < FRAME) continue
                    val levels = analyzer.process(buf)
                    val now = SystemClock.elapsedRealtime()
                    if (now - last >= FRAME_INTERVAL_MS) {
                        manager.setAppMatrixFrame(render(levels))
                        last = now
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { rec?.stop() } catch (_: Exception) {}
                rec?.release()

                try { manager.setAppMatrixFrame(IntArray(MATRIX * MATRIX)) } catch (_: Exception) {}
            }
        }.also { it.start() }
    }

    private fun render(levels: FloatArray): IntArray {
        val out = IntArray(MATRIX * MATRIX)
        for (x in 0 until MATRIX) {
            val h = levels[x] * MATRIX
            for (row in 0 until MATRIX) {
                val v = (h - row).coerceIn(0f, 1f)
                out[(MATRIX - 1 - row) * MATRIX + x] = (v * 255).toInt()
            }
        }
        return out
    }

    override fun onDestroy() {
        running = false
        worker?.interrupt()
        // počkej, až vlákno pošle prázdný snímek (nejvýš půl sekundy)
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
            .setContentText("Matice reaguje na přehrávanou hudbu")
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null, "Vypnout", stopIntent).build())
            .setOngoing(true)
            .build()
    }
}