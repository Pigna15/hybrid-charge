package it.giorgio.hybridcharge.engine

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sqrt

/*
 * Motore di calcolo trasparente: porting 1:1 di hybridcharge/engine.py.
 * Formule e fonti: documento "Hybrid Charge: metodi e formule".
 * Unità: timestamp in secondi epoch (UTC), FC in bpm, HRV in ms.
 */

const val DAY = 86_400L

data class Profile(
    val age: Int = 35,
    val sex: Char = 'm',          // 'm' o 'f': coefficienti TRIMP di Banister
    val hrMax: Double? = null,    // null: Tanaka 2001, 208 - 0.7*età
    val hrRest: Double? = null,   // null: stimata dal sonno
) {
    fun hrmax(): Double = hrMax ?: (208.0 - 0.7 * age)
}

data class Minute(
    val ts: Long,
    val hr: Double? = null,
    val steps: Int = 0,
    val sleeping: Boolean = false,
    val stressWatch: Double? = null,
)

data class Params(
    val baselineDays: Int = 7,
    val normalDays: Int = 60,
    val normalK: Double = 0.75,
    val activeSteps: Int = 30,
    val stressHrrFull: Double = 0.15,
    val awakeRefPct: Double = 0.20,
    val atlDays: Double = 7.0,
    val ctlDays: Double = 42.0,
    val recoveryTauH: Double = 16.0,
    val recoveryMinThr: Double = 20.0,
    val sleepGain: Double = 70.0 / 480.0,
    val restDrain: Double = 0.01,
    val awakeDrain: Double = 0.06,
    val stressDrain: Double = 0.12,
    val loadDrain: Double = 0.20,
)

fun clamp(x: Double, lo: Double, hi: Double) = x.coerceIn(lo, hi)

fun percentile(values: List<Double>, p: Double): Double {
    require(values.isNotEmpty()) { "lista vuota" }
    val v = values.sorted()
    val k = (v.size - 1) * p
    val f = floor(k).toInt()
    val c = minOf(f + 1, v.size - 1)
    return v[f] + (v[c] - v[f]) * (k - f)
}

fun estimateHrRest(minutes: List<Minute>): Double? {
    val s = minutes.filter { it.sleeping && it.hr != null }.map { it.hr!! }
    return if (s.size >= 60) percentile(s, 0.05) else null
}

fun estimateAwakeRef(minutes: List<Minute>, p: Params = Params()): Double? {
    val v = minutes.filter { !it.sleeping && it.hr != null && it.steps < p.activeSteps }.map { it.hr!! }
    return if (v.size >= 120) percentile(v, p.awakeRefPct) else null
}

/** Frazione di riserva cardiaca (Karvonen 1957). */
fun hrrFraction(hr: Double, hrRest: Double, hrMax: Double) = (hr - hrRest) / (hrMax - hrRest)

// ---------------------------------------------------------------- 1. HRV ---
data class HrvDay(
    val day: Long,
    val hrvMs: Double,
    val ln: Double,
    val baseline7: Double? = null,
    val meanN: Double? = null,
    val sdN: Double? = null,
    val lower: Double? = null,
    val upper: Double? = null,
    val z: Double? = null,
    val status: String = "calibrazione",
)

private fun mean(v: List<Double>) = v.sum() / v.size
private fun pstdev(v: List<Double>): Double {
    val m = mean(v); return sqrt(v.sumOf { (it - m) * (it - m) } / v.size)
}

/** lnHRV, media mobile 7 gg (Plews 2012), banda 60 gg ± 0.75 SD (Kiviniemi 2007). */
fun hrvStatus(daily: List<Pair<Long, Double>>, p: Params = Params()): List<HrvDay> {
    val out = mutableListOf<HrvDay>()
    for ((d, v) in daily) {
        val lnV = ln(v)
        val win7 = out.filter { d - it.day < p.baselineDays * DAY }.map { it.ln } + lnV
        val winN = out.filter { d - it.day < p.normalDays * DAY }.map { it.ln }
        val b = if (win7.size >= 3) mean(win7) else null
        if (winN.size >= 14) {
            val m = mean(winN)
            val sd = pstdev(winN).takeIf { it > 0 } ?: 1e-6
            val lo = m - p.normalK * sd
            val hi = m + p.normalK * sd
            val st = when {
                b == null -> "calibrazione"
                b < lo -> "basso"
                b > hi -> "alto"
                else -> "equilibrato"
            }
            out += HrvDay(d, v, lnV, b, m, sd, lo, hi, (lnV - m) / sd, st)
        } else {
            out += HrvDay(d, v, lnV, baseline7 = b)
        }
    }
    return out
}

// ------------------------------------------------------------- 2. stress ---
/** Stress 0-100 da FC, solo da sveglio e fermo. null se dormi, ti muovi o manca FC. */
fun stressHr(m: Minute, hrRef: Double, hrMax: Double, p: Params = Params()): Double? {
    if (m.sleeping || m.hr == null || m.steps >= p.activeSteps) return null
    return 100.0 * clamp(hrrFraction(m.hr, hrRef, hrMax) / p.stressHrrFull, 0.0, 1.0)
}

// ------------------------------------------------------------- 3. carico ---
/** TRIMP di Banister (1991) per 1 minuto. */
fun trimpMinute(hr: Double?, hrRest: Double, hrMax: Double, sex: Char = 'm'): Double {
    if (hr == null) return 0.0
    val x = clamp(hrrFraction(hr, hrRest, hrMax), 0.0, 1.0)
    if (x < 0.3) return 0.0
    val (a, b) = if (sex == 'm') 0.64 to 1.92 else 0.86 to 1.67
    return x * a * exp(b * x)
}

data class Pmc(val atl: Double, val ctl: Double, val tsb: Double)

/** Modello fitness-fatica (Banister 1975), medie esponenziali 7 e 42 gg. */
fun atlCtl(dailyLoad: List<Double>, p: Params = Params()): List<Pmc> {
    val ka = 1 - exp(-1 / p.atlDays)
    val kc = 1 - exp(-1 / p.ctlDays)
    var atl = 0.0
    var ctl = 0.0
    return dailyLoad.map { load ->
        atl += ka * (load - atl)
        ctl += kc * (load - ctl)
        Pmc(atl, ctl, ctl - atl)
    }
}

// ----------------------------------------------------------- 4. recupero ---
/** Ore di recupero: τ·ln(R/R*), euristica (vedi documento Metodi). */
fun recoveryHours(
    trimpEvents: List<Pair<Long, Double>>, now: Long, ctl: Double,
    hrvZ: Double? = null, p: Params = Params(),
): Double {
    val tau = p.recoveryTauH * 3600
    val r = trimpEvents.filter { it.first <= now }.sumOf { (t, v) -> v * exp(-(now - t) / tau) }
    val thr = maxOf(0.5 * ctl, p.recoveryMinThr)
    if (r <= thr) return 0.0
    var h = p.recoveryTauH * ln(r / thr)
    if (hrvZ != null) h *= if (hrvZ < -1) 1.25 else if (hrvZ > 1) 0.9 else 1.0
    return h
}

// ------------------------------------------------------ 5. Hybrid Charge ---
enum class Mode { SONNO, RIPOSO, STRESS, ATTIVITA, SVEGLIO }

data class ChargePoint(val ts: Long, val charge: Double, val mode: Mode)

fun hybridCharge(
    minutes: List<Minute>, prof: Profile, start: Double = 50.0,
    nightHrvZ: Map<Long, Double> = emptyMap(), p: Params = Params(),
): List<ChargePoint> {
    val hrRest = prof.hrRest ?: estimateHrRest(minutes) ?: 60.0
    val hrMax = prof.hrmax()
    val hrRef = estimateAwakeRef(minutes, p) ?: (hrRest + 10)
    var c = start
    return minutes.map { m ->
        val (d, mode) = when {
            m.sleeping -> {
                val q = if (m.hr == null) 1.0 else clamp(1.2 - hrrFraction(m.hr, hrRest, hrMax) / 0.15, 0.2, 1.2)
                val z = nightHrvZ[m.ts / DAY * DAY]
                val f = if (z == null) 1.0 else clamp(1 + 0.15 * z, 0.6, 1.3)
                p.sleepGain * q * f to Mode.SONNO
            }
            m.hr != null && m.steps >= p.activeSteps ->
                -(p.awakeDrain + p.loadDrain * trimpMinute(m.hr, hrRest, hrMax, prof.sex)) to Mode.ATTIVITA
            else -> {
                val s = stressHr(m, hrRef, hrMax, p)
                when {
                    s == null -> -p.awakeDrain to Mode.SVEGLIO
                    s < 25 -> -p.restDrain to Mode.RIPOSO
                    else -> -(p.awakeDrain + p.stressDrain * s / 100) to Mode.STRESS
                }
            }
        }
        c = clamp(c + d, 0.0, 100.0)
        ChargePoint(m.ts, c, mode)
    }
}
