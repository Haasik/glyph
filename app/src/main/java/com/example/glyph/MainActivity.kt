package com.example.glyph

import android.Manifest
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_AUTOSTART = "autostart"
    }

    private lateinit var button: Button

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            VisualizerService.start(this, result.resultCode, data)
        }
        button.postDelayed({ updateButton() }, 500)
    }

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) requestProjection()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val info = TextView(this).apply {
            text = "Vizualizér pro Glyph Matrix.\nReaguje na hudbu přehrávanou v telefonu.\n" +
                    "V dialogu vyber „Celá obrazovka“ a potvrď."
            gravity = Gravity.CENTER
        }
        button = Button(this).apply {
            setOnClickListener {
                if (VisualizerService.running) {
                    VisualizerService.stop(this@MainActivity)
                    postDelayed({ updateButton() }, 300)
                } else {
                    startFlow()
                }
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            addView(info)
            addView(button)
        })
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_AUTOSTART, false) == true && !VisualizerService.running) {
            intent.removeExtra(EXTRA_AUTOSTART)
            startFlow()
        }
    }

    private fun startFlow() {
        permissions.launch(
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        )
    }

    private fun requestProjection() {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        projectionLauncher.launch(mpm.createScreenCaptureIntent())
    }

    override fun onResume() {
        super.onResume()
        updateButton()
    }

    private fun updateButton() {
        button.text = if (VisualizerService.running) "Vypnout" else "Zapnout"
    }
}