package it.giorgio.hybridcharge.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.giorgio.hybridcharge.data.Summary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

private val Shape = RoundedCornerShape(24.dp)

/** I timestamp del Summary sono già in ora locale: si formattano come UTC. */
private fun fmt(ts: Long, pattern: String): String =
    SimpleDateFormat(pattern, Locale.ITALIAN).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ts * 1000))

@Composable
fun Dashboard(s: Summary) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            "Dati fino a " + fmt(s.lastTs, "EEEE d MMMM, HH:mm"),
            color = Palette.Muted, style = MaterialTheme.typography.bodyMedium,
        )
        ChargeHero(s)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            RecoveryTile(s, Modifier.weight(1f))
            HrvTile(s, Modifier.weight(1f))
        }
        Section(
            "Hybrid Charge · ultime 48 ore", Palette.Charge,
            "Ogni minuto: nel sonno sale in base a quanto la FC è vicina al riposo e all'HRV della notte; " +
                "da sveglio scende piano, più in fretta con stress da FC e allenamento (TRIMP). Le bande viola sono il sonno.",
        ) {
            ChargeArea(s.charge)
            Legend(listOf(Palette.Charge to "charge", Palette.Sleep to "sonno"))
        }
        Section(
            "HRV notturna · 30 notti", Palette.Hrv,
            "Punti: ln dell'HRV di ogni notte (mediana 00-06). Linea: media 7 giorni (Plews 2012). " +
                "Banda: tua media 60 giorni ± 0,75 deviazioni standard. Punti gialli = notti fuori banda.",
        ) {
            if (s.hrvHistory.size >= 2) HrvChart(s.hrvHistory) else Empty("Servono almeno 2 notti con HRV")
            s.hrv?.z?.let {
                Text("Oggi: z = %+.2f rispetto alla tua norma".format(it), color = Palette.Muted, fontSize = 13.sp)
            }
        }
        Section(
            "Stress da FC · oggi", Palette.Stress,
            "Solo nei minuti da sveglio e fermo: quanto la FC supera il tuo riferimento (${s.hrRef.roundToInt()} bpm), " +
                "in proporzione alla riserva cardiaca. 100 = circa 15% della riserva sopra il riferimento.",
            trailing = s.stressAvgToday?.let { "media ${it.roundToInt()}" },
        ) {
            StressBars(s.stressQuarters)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("00", "06", "12", "18", "24").forEach { Text(it, color = Palette.Muted, fontSize = 11.sp) }
            }
            Legend(
                listOf(
                    Palette.stress(10.0) to "riposo", Palette.stress(30.0) to "basso",
                    Palette.stress(60.0) to "medio", Palette.stress(90.0) to "alto",
                ),
            )
        }
        Section(
            "Carico · 14 giorni", Palette.Load,
            "TRIMP di Banister per minuto, solo quando ti muovi e sei sopra il 30% della riserva cardiaca. " +
                "Fatica = media esponenziale 7 giorni, Forma = 42 giorni, Bilancio = Forma − Fatica.",
        ) {
            LoadBars(s.dailyLoad.map { it.second })
            s.pmc?.let {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("Fatica", it.atl.roundToInt().toString())
                    Stat("Forma", it.ctl.roundToInt().toString())
                    Stat("Bilancio", "%+d".format(it.tsb.roundToInt()))
                }
            }
        }
        Section("Il tuo profilo calcolato", Palette.Muted, null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("FC riposo", "${s.hrRest.roundToInt()}")
                Stat("Riferimento", "${s.hrRef.roundToInt()}")
                Stat("FC max", "${s.hrMax.roundToInt()}")
            }
        }
    }
}

@Composable
private fun ChargeHero(s: Summary) {
    val v = s.charge.lastOrNull()?.charge
    val color = v?.let { Palette.level(it) } ?: Palette.Muted
    val label = when {
        v == null -> "nessun dato"
        v >= 70 -> "Carico"
        v >= 40 -> "Nella norma"
        v >= 20 -> "In calo"
        else -> "Scarico"
    }
    Box(
        Modifier.fillMaxWidth().clip(Shape)
            .background(Palette.Card).padding(vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                Gauge(v, color, 210.dp, 18.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("HYBRID CHARGE", color = Palette.Muted, fontSize = 12.sp, letterSpacing = 2.sp)
                    Text(
                        v?.roundToInt()?.toString() ?: "–",
                        fontSize = 64.sp, fontWeight = FontWeight.Bold, color = Palette.Text,
                    )
                    Text(label, color = color, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                s.chargeGainLastSleep?.let { Delta("nella notte", it) }
                s.chargeDrainSinceWake?.let { Delta("da sveglio", -it) }
            }
        }
    }
}

@Composable
private fun Delta(label: String, v: Double) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "%+d".format(v.roundToInt()), fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
            color = if (v >= 0) Palette.Good else Palette.Bad,
        )
        Text(label, color = Palette.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun RecoveryTile(s: Summary, modifier: Modifier) {
    val h = s.recoveryH
    Tile(modifier, "Recupero", Palette.Load) {
        Text(
            if (h <= 0.5) "Pronto" else "${h.roundToInt()} h",
            fontSize = 30.sp, fontWeight = FontWeight.Bold,
        )
        Text(
            if (h <= 0.5) "nessuna fatica residua" else "fatica residua da smaltire",
            color = Palette.Muted, fontSize = 12.sp,
        )
    }
}

@Composable
private fun HrvTile(s: Summary, modifier: Modifier) {
    val hv = s.hrv
    val (txt, col) = when (hv?.status) {
        "equilibrato" -> "Equilibrata" to Palette.Good
        "basso" -> "Sotto norma" to Palette.Bad
        "alto" -> "Sopra norma" to Palette.Mid
        null -> "Nessun dato" to Palette.Muted
        else -> "Calibrazione" to Palette.Muted
    }
    Tile(modifier, "HRV notte", Palette.Hrv) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(hv?.hrvMs?.roundToInt()?.toString() ?: "–", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text(" ms", color = Palette.Muted, modifier = Modifier.padding(bottom = 5.dp))
        }
        Chip(txt, col)
    }
}

@Composable
private fun Tile(modifier: Modifier, title: String, accent: Color, content: @Composable () -> Unit) {
    Column(
        modifier.clip(Shape).background(Palette.Card).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(8.dp))
            Text(title, color = Palette.Muted, fontSize = 13.sp)
        }
        content()
    }
}

@Composable
private fun Section(
    title: String, accent: Color, how: String?, trailing: String? = null,
    content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(Shape).background(Palette.Card).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
            Spacer(Modifier.width(8.dp))
            Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            trailing?.let { Text(it, color = Palette.Muted, fontSize = 13.sp) }
        }
        content()
        if (how != null) {
            Text(
                if (open) "Nascondi il calcolo" else "Come si calcola",
                color = accent, fontSize = 13.sp,
                modifier = Modifier.clickable { open = !open },
            )
            AnimatedVisibility(open) {
                Text(how, color = Palette.Muted, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
    }
}

@Composable
private fun Chip(text: String, color: Color) {
    Text(
        text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.15f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(label, color = Palette.Muted, fontSize = 12.sp)
    }
}

@Composable
private fun Legend(items: List<Pair<Color, String>>) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items.forEach { (c, l) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(c))
                Spacer(Modifier.width(5.dp))
                Text(l, color = Palette.Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun Empty(text: String) {
    Text(text, color = Palette.Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 20.dp))
}
