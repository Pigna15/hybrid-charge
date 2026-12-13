package it.giorgio.hybridcharge

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import it.giorgio.hybridcharge.data.GadgetbridgeReader
import it.giorgio.hybridcharge.data.Summary
import it.giorgio.hybridcharge.data.summarize
import it.giorgio.hybridcharge.engine.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) { Home() }
            }
        }
    }
}

@Composable
private fun Home() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf<Summary?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var schema by remember { mutableStateOf<String?>(null) }
    var showSchema by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        loading = true
        scope.launch {
            try {
                // Copia locale: SQLite non apre direttamente un Uri.
                val f = File(ctx.cacheDir, "gadgetbridge.db")
                val reader = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
                    GadgetbridgeReader(f)
                }
                schema = withContext(Dispatchers.IO) { reader.schema() }
                error = null
                summary = withContext(Dispatchers.IO) { summarize(reader.read(), Profile()) }
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                loading = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Hybrid Charge", style = MaterialTheme.typography.headlineMedium)
        Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !loading) {
            Text(if (loading) "Calcolo…" else "Carica export di Gadgetbridge")
        }
        error?.let { Text("Errore: $it", color = MaterialTheme.colorScheme.error) }
        summary?.let { s -> Dashboard(s) }
        schema?.let { sc ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showSchema = !showSchema }) {
                    Text(if (showSchema) "Nascondi struttura" else "Struttura database")
                }
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(sc)) }) { Text("Copia struttura") }
            }
            if (showSchema) SelectionContainer {
                Text(sc, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Dashboard(s: Summary) {
    val now = s.charge.lastOrNull()?.charge?.roundToInt()
    Metric(
        "Hybrid Charge", now?.let { "$it / 100" } ?: "–",
        "Sale nel sonno in base a FC e HRV della notte, scende con veglia, stress da FC e allenamento.",
    ) { ChargeChart(s) }
    Metric(
        "Stato HRV", s.hrv?.let { "${it.hrvMs.roundToInt()} ms · ${it.status}" } ?: "nessun dato HRV",
        s.hrv?.z?.let { "z = %.2f rispetto alla tua media 60 gg. Media 7 gg confrontata con la banda ±0,75 SD.".format(it) }
            ?: "Servono almeno 14 notti per la banda normale.",
    )
    Metric(
        "Recupero", if (s.recoveryH <= 0.0) "recuperato" else "%.0f h".format(s.recoveryH),
        "Fatica residua TRIMP con τ = 16 h rispetto a metà della tua forma (CTL).",
    )
    Metric(
        "Stress da FC oggi", s.stressAvgToday?.let { "${it.roundToInt()} / 100" } ?: "–",
        "Media dei minuti da sveglio e fermo. Riferimento ${s.hrRef.roundToInt()} bpm, FCmax ${s.hrMax.roundToInt()} bpm.",
    )
    Metric(
        "Carico", s.pmc?.let { "Fatica ${it.atl.roundToInt()} · Forma ${it.ctl.roundToInt()} · TSB ${it.tsb.roundToInt()}" } ?: "–",
        "TRIMP di Banister, medie esponenziali 7 e 42 giorni. FC riposo ${s.hrRest.roundToInt()} bpm.",
    )
    Text("Fonti dati: " + s.notes.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Metric(title: String, value: String, how: String, extra: @Composable () -> Unit = {}) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.headlineSmall)
            extra()
            Text(how, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ChargeChart(s: Summary) {
    val pts = s.charge.takeLast(48 * 60)
    if (pts.size < 2) return
    val color = Color(0xFFB392F0)
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val t0 = pts.first().ts.toFloat()
        val span = (pts.last().ts - pts.first().ts).toFloat().coerceAtLeast(1f)
        fun p(i: Int) = Offset(
            (pts[i].ts - t0) / span * size.width,
            size.height * (1f - pts[i].charge.toFloat() / 100f),
        )
        for (i in 1 until pts.size step 5) drawLine(color, p(i - 1), p(i), strokeWidth = 4f)
    }
}
