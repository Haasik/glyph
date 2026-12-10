package com.example.glyph

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

object GlyphSettings {
    @Volatile var rangeDb = 28f
    @Volatile var mirror = false
    @Volatile var useMic = false

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences("glyph", Context.MODE_PRIVATE)
        rangeDb = p.getFloat("range", 28f)
        mirror = p.getBoolean("mirror", false)
        useMic = p.getBoolean("mic", false)
    }

    fun save(ctx: Context, value: Float) {
        rangeDb = value
        ctx.getSharedPreferences("glyph", Context.MODE_PRIVATE).edit().putFloat("range", value).apply()
    }

    fun saveMirror(ctx: Context, value: Boolean) {
        mirror = value
        ctx.getSharedPreferences("glyph", Context.MODE_PRIVATE).edit().putBoolean("mirror", value).apply()
    }

    fun saveMic(ctx: Context, value: Boolean) {
        useMic = value
        ctx.getSharedPreferences("glyph", Context.MODE_PRIVATE).edit().putBoolean("mic", value).apply()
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
                    onRangeSaved = { GlyphSettings.save(this, it) },
                    onMirrorSaved = { GlyphSettings.saveMirror(this, it) },
                    onSourceChosen = { mic ->
                        GlyphSettings.saveMic(this, mic)
                        // za běhu: na hudbu bez souhlasu je potřeba ho dodatečně získat
                        if (!mic && VisualizerService.running && !VisualizerService.hasProjection) {
                            startActivity(
                                Intent(this, ProjectionActivity::class.java)
                                    .putExtra(ProjectionActivity.EXTRA_ATTACH, true)
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun Screen(
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRangeSaved: (Float) -> Unit,
    onMirrorSaved: (Boolean) -> Unit,
    onSourceChosen: (Boolean) -> Unit
) {
    var running by remember { mutableStateOf(VisualizerService.running) }
    var range by remember { mutableFloatStateOf(GlyphSettings.rangeDb) }
    var mirror by remember { mutableStateOf(GlyphSettings.mirror) }
    var useMic by remember { mutableStateOf(GlyphSettings.useMic) }
    var t by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        while (true) {
            running = VisualizerService.running
            useMic = GlyphSettings.useMic   // ať se tlačítka srovnají, když se souhlas zruší
            delay(300)
        }
    }
    LaunchedEffect(running) {
        while (running) {
            withFrameNanos { t = it / 1_000_000_000f }
        }
    }

    val red = Color(0xFFD71921)
    val grey = Color(0xFF8A8A90)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Glyph Visualizer", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(4.dp))
        Text(
            if (running) "Běží – matice reaguje na zvuk" else "Vypnuto",
            color = if (running) red else grey
        )

        Spacer(Modifier.height(24.dp))
        MatrixPreview(running = running, t = t, mirror = mirror)
        Spacer(Modifier.height(24.dp))

        Button(
            onClick = { if (running) onStop() else onStart() },
            modifier = Modifier.fillMaxWidth().height(64.dp),
            shape = RoundedCornerShape(32.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (running) Color(0xFF2C2C30) else red,
                contentColor = Color.White
            )
        ) {
            Text(if (running) "Vypnout" else "Zapnout", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        }

        Spacer(Modifier.height(24.dp))
        Text("Zdroj zvuku", color = Color.White, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SourceButton("Přehrávaná hudba", !useMic, Modifier.weight(1f)) {
                useMic = false; onSourceChosen(false)
            }
            SourceButton("Mikrofon", useMic, Modifier.weight(1f)) {
                useMic = true; onSourceChosen(true)
            }
        }
        Text(
            if (useMic) "Poslouchá okolí, žádné okno „Začít“."
            else "Zachytí hudbu přímo z telefonu, při prvním zapnutí se zobrazí okno „Začít“.",
            color = grey, fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
        )
        Text(
            "Zdroj můžeš přepínat i za běhu.",
            color = grey, fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp)
        )

        Spacer(Modifier.height(20.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Od středu", color = Color.White)
                Text("Zrcadlově od prostřední řady, basy uprostřed", color = grey, fontSize = 12.sp)
            }
            Switch(
                checked = mirror,
                onCheckedChange = { mirror = it; onMirrorSaved(it) },
                colors = SwitchDefaults.colors(checkedTrackColor = red, checkedThumbColor = Color.White)
            )
        }

        Spacer(Modifier.height(16.dp))
        Text("Výška sloupců", color = Color.White, modifier = Modifier.fillMaxWidth())
        Slider(
            value = range,
            onValueChange = { range = it; GlyphSettings.rangeDb = it },
            onValueChangeFinished = { onRangeSaved(range) },
            valueRange = 16f..42f,
            colors = SliderDefaults.colors(thumbColor = red, activeTrackColor = red)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("nižší", color = grey, fontSize = 12.sp)
            Text("vyšší", color = grey, fontSize = 12.sp)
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

@Composable
private fun SourceButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) Color(0xFFD71921) else Color(0xFF2C2C30),
            contentColor = Color.White
        ),
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        Text(text, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun MatrixPreview(running: Boolean, t: Float, mirror: Boolean) {
    Canvas(modifier = Modifier.size(260.dp)) {
        val n = 13
        val mid = n / 2
        val pitch = size.width / n
        val radius = pitch * 0.34f
        val dim = Color(0xFF2C2C30)

        for (c in 0 until n) {
            val band = if (mirror) abs(c - mid) * 2 else c
            val level = if (running) {
                (0.5f + 0.45f * sin(t * 3f + band * 0.7f) * sin(t * 1.3f + band * 1.1f))
                    .coerceIn(0.05f, 1f)
            } else 0f

            for (r in 0 until n) {
                if (hypot((c - mid).toFloat(), (r - mid).toFloat()) > 6.6f) continue

                val v = if (mirror) {
                    (level * (mid + 1) - abs(r - mid)).coerceIn(0f, 1f)
                } else {
                    (level * n - (n - 1 - r)).coerceIn(0f, 1f)
                }
                val isTip = level > 0.75f && v > 0.01f && v < 0.99f
                val color = if (isTip) Color(0xFFD71921) else lerp(dim, Color.White, v)
                drawCircle(color, radius, Offset(pitch * (c + 0.5f), pitch * (r + 0.5f)))
            }
        }
    }
}