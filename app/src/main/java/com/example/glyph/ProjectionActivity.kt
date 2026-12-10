package com.example.glyph

import android.Manifest
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class ProjectionActivity : ComponentActivity() {

    companion object {
        const val EXTRA_ATTACH = "attach"
    }

    private var attach = false

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            if (attach) VisualizerService.attach(this, result.resultCode, data)
            else VisualizerService.start(this, result.resultCode, data)
        } else if (attach) {
            // zrušeno: vrať se k mikrofonu, ať matice nezůstane tichá
            GlyphSettings.saveMic(this, true)
        }
        finish()
    }

    private val permissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] != true) {
            if (attach) GlyphSettings.saveMic(this, true)
            finish()
        } else if (!attach && GlyphSettings.useMic) {
            VisualizerService.start(this)
            finish()
        } else {
            val mpm = getSystemService(MediaProjectionManager::class.java)
            projectionLauncher.launch(mpm.createScreenCaptureIntent())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GlyphSettings.load(this)
        attach = intent.getBooleanExtra(EXTRA_ATTACH, false)

        if ((VisualizerService.running && !attach) || (attach && !VisualizerService.running)) {
            finish()
            return
        }
        permissions.launch(
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        )
    }
}