package it.giorgio.hybridcharge.data

import it.giorgio.hybridcharge.engine.ChargePoint
import it.giorgio.hybridcharge.engine.DAY
import it.giorgio.hybridcharge.engine.HrvDay
import it.giorgio.hybridcharge.engine.Mode
import it.giorgio.hybridcharge.engine.Params
import it.giorgio.hybridcharge.engine.Pmc
import it.giorgio.hybridcharge.engine.Profile
import it.giorgio.hybridcharge.engine.atlCtl
import it.giorgio.hybridcharge.engine.estimateAwakeRef
import it.giorgio.hybridcharge.engine.estimateHrRest
import it.giorgio.hybridcharge.engine.hrvStatus
import it.giorgio.hybridcharge.engine.hybridCharge
import it.giorgio.hybridcharge.engine.recoveryHours
import it.giorgio.hybridcharge.engine.stressHr
import it.giorgio.hybridcharge.engine.trimpMinute

/** Tutti i numeri e le serie della schermata, calcolati dal motore. Timestamp in ora locale. */
data class Summary(
    val lastTs: Long,
    val hrRest: Double,
    val hrRef: Double,
    val hrMax: Double,
    val hrv: HrvDay?,
    val hrvHistory: List<HrvDay>,          // ultime 30 notti
    val pmc: Pmc?,
    val dailyLoad: List<Pair<Long, Double>>, // ultimi 14 giorni
    val recoveryH: Double,
    val stressAvgToday: Double?,
    val stressQuarters: List<Double?>,     // 96 quarti d'ora di oggi, null = nessun minuto valido
    val charge: List<ChargePoint>,         // ultime 48 h
    val chargeGainLastSleep: Double?,
    val chargeDrainSinceWake: Double?,
    val notes: List<String>,
)

fun summarize(r: GadgetbridgeReader.Result, profile: Profile, p: Params = Params()): Summary {
    val m = r.minutes
    require(m.isNotEmpty()) { "Nessun dato nel periodo" }
    val hrRest = profile.hrRest ?: estimateHrRest(m) ?: 60.0
    val prof = profile.copy(hrRest = hrRest)
    val hrMax = prof.hrmax()
    val hrRef = estimateAwakeRef(m, p) ?: (hrRest + 10)

    val hrv = hrvStatus(r.nightlyHrv, p)
    val zMap = hrv.mapNotNull { h -> h.z?.let { h.day to it } }.toMap()

    val events = m.filter { it.steps >= p.activeSteps }
        .map { it.ts to trimpMinute(it.hr, hrRest, hrMax, prof.sex) }
        .filter { it.second > 0 }
    val firstDay = m.first().ts / DAY
    val lastDay = m.last().ts / DAY
    val daily = DoubleArray((lastDay - firstDay + 1).toInt())
    events.forEach { (ts, v) -> daily[(ts / DAY - firstDay).toInt()] += v }
    val pmc = atlCtl(daily.toList(), p)

    val now = m.last().ts
    val todayMin = m.filter { it.ts / DAY == lastDay }
    val todayStress = todayMin.mapNotNull { stressHr(it, hrRef, hrMax, p) }
    val quarters = (0 until 96).map { q ->
        todayMin.filter { ((it.ts % DAY) / 900).toInt() == q }
            .mapNotNull { stressHr(it, hrRef, hrMax, p) }
            .takeIf { it.isNotEmpty() }?.average()
    }

    val chargeAll = hybridCharge(m.takeLast(14 * 1440), prof, start = 50.0, nightHrvZ = zMap, p = p)
    val charge48 = chargeAll.filter { it.ts > now - 2 * DAY }

    // Ultimo blocco di sonno e ricarica ottenuta; consumo da quando sei sveglio.
    val lastSleepEnd = chargeAll.indexOfLast { it.mode == Mode.SONNO }
    var gain: Double? = null
    var drain: Double? = null
    if (lastSleepEnd > 0) {
        var s = lastSleepEnd
        while (s > 0 && chargeAll[s - 1].mode == Mode.SONNO) s--
        val before = if (s > 0) chargeAll[s - 1].charge else chargeAll[s].charge
        gain = chargeAll[lastSleepEnd].charge - before
        if (lastSleepEnd < chargeAll.lastIndex) drain = chargeAll[lastSleepEnd].charge - chargeAll.last().charge
    }

    return Summary(
        lastTs = now,
        hrRest = hrRest, hrRef = hrRef, hrMax = hrMax,
        hrv = hrv.lastOrNull(),
        hrvHistory = hrv.takeLast(30),
        pmc = pmc.lastOrNull(),
        dailyLoad = daily.toList().mapIndexed { i, v -> (firstDay + i) * DAY to v }.takeLast(14),
        recoveryH = recoveryHours(events, now, pmc.lastOrNull()?.ctl ?: 0.0, hrv.lastOrNull()?.z, p),
        stressAvgToday = todayStress.takeIf { it.isNotEmpty() }?.average(),
        stressQuarters = quarters,
        charge = charge48,
        chargeGainLastSleep = gain,
        chargeDrainSinceWake = drain,
        notes = r.notes,
    )
}
