package it.giorgio.hybridcharge.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val Bg = Color(0xFF0D1117)
    val Card = Color(0xFF161B22)
    val CardHi = Color(0xFF1F2630)
    val Track = Color(0xFF2A313C)
    val Text = Color(0xFFE6EDF3)
    val Muted = Color(0xFF8B949E)

    val Charge = Color(0xFFA78BFA)   // viola
    val Hrv = Color(0xFF2DD4BF)      // verde acqua
    val Stress = Color(0xFFF59E0B)   // ambra
    val Load = Color(0xFF60A5FA)     // blu
    val Good = Color(0xFF34D399)
    val Mid = Color(0xFFFBBF24)
    val Bad = Color(0xFFF87171)
    val Sleep = Color(0xFF6366F1)

    /** Colore per un livello 0-100 dove alto = bene (charge). */
    fun level(v: Double): Color = when {
        v >= 70 -> Good
        v >= 40 -> Charge
        v >= 20 -> Mid
        else -> Bad
    }

    /** Colore per lo stress 0-100 dove alto = male. */
    fun stress(v: Double): Color = when {
        v < 25 -> Color(0xFF3B82F6)
        v < 50 -> Mid
        v < 75 -> Stress
        else -> Bad
    }
}

@Composable
fun HybridTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Charge,
            onPrimary = Color(0xFF1B1035),
            background = Palette.Bg,
            onBackground = Palette.Text,
            surface = Palette.Card,
            onSurface = Palette.Text,
            surfaceVariant = Palette.CardHi,
            onSurfaceVariant = Palette.Muted,
            error = Palette.Bad,
        ),
        content = content,
    )
}
