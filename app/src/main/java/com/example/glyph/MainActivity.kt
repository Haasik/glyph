package com.example.glyph

import android.Manifest
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {

    private lateinit var button: Button

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) toggle()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val info = TextView(this).apply {
            text = "Vizualizér pro Glyph Matrix.\nTip: přidej dlaždici „Glyph vizualizér“ do rychlého nastavení."
            gravity = Gravity.CENTER
        }
        button = Button(this).apply {
            setOnClickListener {
                if (VisualizerService.running) toggle()
                else permissions.launch(
                    arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
                )
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            addView(info)
            addView(button)
        })
    }

    override fun onResume() {
        super.onResume()
        updateButton()
    }

    private fun toggle() {
        if (VisualizerService.running) VisualizerService.stop(this)
        else VisualizerService.start(this)
        button.postDelayed({ updateButton() }, 300)
    }

    private fun updateButton() {
        button.text = if (VisualizerService.running) "Vypnout" else "Zapnout"
    }
}