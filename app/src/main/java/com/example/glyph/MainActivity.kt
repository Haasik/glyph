package com.example.glyph

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.sin

object GlyphSettings {
    @Volatile
    var rangeDb = 28f

    fun load(ctx: Context) {
        rangeDb = ctx.getSharedPreferences("glyph", Context.MODE_PRIVATE).getFloat("range", 28f)
    }

    fun save(ctx: Context, value: Float) {
        rangeDb = value
        ctx.getSharedPreferences("glyph", Context.MODE_PRIVATE).edit().putFloat("range", value).apply()
    }
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        GlyphSettings.load(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFD71921),
                    onPrimary = Color.White,
                    background = Color(0xFF0B0B0C),
                    surface = Color(0xFF17171A)
                )
            ) {
                Screen(
                    onStart = { startActivity(Intent(this, ProjectionActivity::class.java)) },
                    onStop = { VisualizerService.stop(this) },
                    onRangeSaved = { GlyphSettings.save(this, it) }
                )
            }
        }
    }
}

@Composable
private fun Screen(onStart: () -> Unit, onStop: () -> Unit, onRangeSaved: (Float) -> Unit) {
    var running by remember { mutableStateOf(VisualizerService.running) }
    var range by remember { mutableFloatStateOf(GlyphSettings.rangeDb) }
    var t by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            running = VisualizerService.running
            delay(300)
        }
    }
    LaunchedEffect(running) {
        while (running) {
            withFrameNanos { t = it / 1_000_000_000f }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Glyph Visualizer", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(4.dp))
            Text(
                if (running) "Běží – matice reaguje na hudbu" else "Vypnuto",
                color = if (running) Color(0xFFD71921) else Color(0xFF8A8A90)
            )
        }

        MatrixPreview(running = running, t = t)

        Column(Modifier.fillMaxWidth()) {
            Button(
                onClick = { if (running) onStop() else onStart() },
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(32.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (running) Color(0xFF2C2C30) else Color(0xFFD71921),
                    contentColor = Color.White
                )
            ) {
                Text(if (running) "Vypnout" else "Zapnout", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(20.dp))
            Text("Výška sloupců", color = Color.White)
            Slider(
                value = range,
                onValueChange = { range = it; GlyphSettings.rangeDb = it },
                onValueChangeFinished = { onRangeSaved(range) },
                valueRange = 16f..42f,
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFFD71921),
                    activeTrackColor = Color(0xFFD71921)
                )
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("nižší", color = Color(0xFF8A8A90), fontSize = 12.sp)
                Text("vyšší", color = Color(0xFF8A8A90), fontSize = 12.sp)
            }

            Spacer(Modifier.height(16.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    "Rychlé ovládání: stáhni dolů horní panel, klepni na tužku a přetáhni " +
                            "dlaždici „Glyph vizualizér“ do panelu. Pak stačí jedno klepnutí.",
                    modifier = Modifier.padding(16.dp),
                    color = Color(0xFFB5B5BA),
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun MatrixPreview(running: Boolean, t: Float) {
    Canvas(modifier = Modifier.size(280.dp)) {
        val n = 13
        val pitch = size.width / n
        val radius = pitch * 0.34f
        val mid = (n - 1) / 2f
        for (c in 0 until n) {
            val h = if (running) {
                (0.5f + 0.45f * sin(t * 3f + c * 0.7f) * sin(t * 1.3f + c * 1.1f)).coerceIn(0.05f, 1f)
            } else 0.08f
            val lit = h * n
            for (r in 0 until n) {
                if (hypot(c - mid, r - mid) > 6.6f) continue
                val fromBottom = n - 1 - r
                val color = when {
                    fromBottom < lit && fromBottom >= lit - 1f && lit > 9f -> Color(0xFFD71921)
                    fromBottom < lit -> Color.White
                    else -> Color(0xFF2C2C30)
                }
                drawCircle(color, radius, Offset(pitch * (c + 0.5f), pitch * (r + 0.5f)))
            }
        }
    }
}