package it.giorgio.hybridcharge

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.giorgio.hybridcharge.data.GadgetbridgeReader
import it.giorgio.hybridcharge.data.Summary
import it.giorgio.hybridcharge.data.summarize
import it.giorgio.hybridcharge.engine.Profile
import it.giorgio.hybridcharge.ui.Dashboard
import it.giorgio.hybridcharge.ui.HybridTheme
import it.giorgio.hybridcharge.ui.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { HybridTheme { Home() } }
    }
}

@Composable
private fun Home() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var summary by remember { mutableStateOf<Summary?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var schema by remember { mutableStateOf<String?>(null) }
    var showSchema by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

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
    val load: () -> Unit = { picker.launch(arrayOf("*/*")) }

    Column(
        Modifier.fillMaxSize().background(Palette.Bg).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Oggi", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (loading) {
                CircularProgressIndicator(Modifier.padding(4.dp), strokeWidth = 2.dp)
            } else if (summary != null) {
                TextButton(onClick = load) { Text("Aggiorna") }
            }
        }

        error?.let {
            Text(
                "Errore: $it", color = Palette.Bad,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Palette.Bad.copy(alpha = 0.12f)).padding(14.dp),
            )
        }

        val s = summary
        if (s == null) Welcome(loading, load) else Dashboard(s)

        if (s != null || schema != null) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Palette.Card).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Dati usati", fontWeight = FontWeight.SemiBold)
                s?.notes?.forEach { Text("• $it", color = Palette.Muted, fontSize = 13.sp) }
                val sc = schema
                if (sc != null) {
                    Row {
                        TextButton(onClick = { showSchema = !showSchema }) {
                            Text(if (showSchema) "Nascondi struttura" else "Struttura database")
                        }
                        TextButton(onClick = { clipboard.setText(AnnotatedString(sc)); copied = true }) {
                            Text(if (copied) "Copiata ✓" else "Copia struttura")
                        }
                    }
                    if (showSchema) {
                        SelectionContainer {
                            Text(sc, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Palette.Muted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Welcome(loading: Boolean, load: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Palette.Card).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Benvenuto in Hybrid Charge", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Carica il database esportato da Gadgetbridge (file \"Gadgetbridge\", senza estensione). " +
                "Tutto viene calcolato sul telefono, niente lascia il dispositivo.",
            color = Palette.Muted, fontSize = 14.sp, lineHeight = 20.sp,
        )
        Button(onClick = load, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
            Text(if (loading) "Calcolo in corso…" else "Carica export di Gadgetbridge")
        }
        Text(
            "Gadgetbridge > Impostazioni > Esportazione automatica: scegli una cartella (es. Download) " +
                "e tocca \"Esegui ora\".",
            color = Palette.Muted, fontSize = 12.sp, lineHeight = 17.sp,
        )
    }
}
