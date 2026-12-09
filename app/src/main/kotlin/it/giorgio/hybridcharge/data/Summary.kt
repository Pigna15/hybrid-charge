package it.giorgio.hybridcharge.data

import it.giorgio.hybridcharge.engine.ChargePoint
import it.giorgio.hybridcharge.engine.DAY
import it.giorgio.hybridcharge.engine.HrvDay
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

/** Tutti i numeri della schermata "Oggi", calcolati dal motore. */
data class Summary(
    val hrRest: Double,
    val hrRef: Double,
    val hrMax: Double,
    val hrv: HrvDay?,
    val pmc: Pmc?,
    val recoveryH: Double,
    val stressAvgToday: Double?,
    val charge: List<ChargePoint>,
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
    val today = m.filter { it.ts / DAY == lastDay }
        .mapNotNull { stressHr(it, hrRef, hrMax, p) }
    val charge = hybridCharge(m.takeLast(14 * 1440), prof, start = 50.0, nightHrvZ = zMap, p = p)

    return Summary(
        hrRest = hrRest, hrRef = hrRef, hrMax = hrMax,
        hrv = hrv.lastOrNull(),
        pmc = pmc.lastOrNull(),
        recoveryH = recoveryHours(events, now, pmc.lastOrNull()?.ctl ?: 0.0, hrv.lastOrNull()?.z, p),
        stressAvgToday = today.takeIf { it.isNotEmpty() }?.average(),
        charge = charge,
        notes = r.notes,
    )
}
