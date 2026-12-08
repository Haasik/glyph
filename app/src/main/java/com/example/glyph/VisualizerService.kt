package com.example.glyph

import android.annotation.SuppressLint
import android.app.*
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.IBinder
import android.os.SystemClock
import android.service.quicksettings.TileService
import com.nothing.ketchum.Glyph
import com.nothing.ketchum.GlyphMatrixManager

class VisualizerService : Service() {

    companion object {
        const val ACTION_STOP = "com.example.comexampleglyphviz.STOP"
        private const val CHANNEL_ID = "glyph_viz"
        private const val NOTIF_ID = 1
        private const val SAMPLE_RATE = 44100
        private const val FRAME = 1024
        private const val MATRIX = 13
        private const val FRAME_INTERVAL_MS = 50L

        @Volatile
        var running = false
            private set

        fun start(ctx: Context) =
            ctx.startForegroundService(Intent(ctx, VisualizerService::class.java))

        fun stop(ctx: Context) =
            ctx.startService(Intent(ctx, VisualizerService::class.java).setAction(ACTION_STOP))
    }

    private var gm: GlyphMatrixManager? = null
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (running) return START_NOT_STICKY

        startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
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
        worker = Thread {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, FRAME * 4)
            )
            val analyzer = SpectrumAnalyzer(MATRIX, SAMPLE_RATE, FRAME)
            val buf = ShortArray(FRAME)
            var last = 0L
            try {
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
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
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
        worker = null
        gm?.let {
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
