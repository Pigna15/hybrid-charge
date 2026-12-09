package it.giorgio.hybridcharge.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EngineTest {
    @Test fun trimpBanister() {
        assertEquals(0.5 * 0.64 * exp(1.92 * 0.5), trimpMinute(115.0, 50.0, 180.0), 1e-9)
        assertEquals(0.0, trimpMinute(60.0, 50.0, 180.0))
    }

    @Test fun hrvDetectsDrop() {
        val days = (0 until 40).map { it * DAY to 50.0 * (1 + 0.05 * (if (it % 2 == 0) 1 else -1)) } +
            (40 until 47).map { it * DAY to 30.0 }
        val st = hrvStatus(days)
        assertEquals("equilibrato", st[30].status)
        assertEquals("basso", st.last().status)
        assertTrue(st.last().z!! < -2)
    }

    @Test fun stressOnlyStillAwake() {
        assertNull(stressHr(Minute(0, hr = 90.0, steps = 100), 60.0, 180.0))
        assertNull(stressHr(Minute(0, hr = 90.0, sleeping = true), 60.0, 180.0))
        assertEquals(0.0, stressHr(Minute(0, hr = 60.0), 60.0, 180.0))
        assertEquals(100.0, stressHr(Minute(0, hr = 90.0), 60.0, 180.0))
    }

    @Test fun atlCtlConverge() {
        val last = atlCtl(List(400) { 100.0 }).last()
        assertTrue(abs(last.atl - 100) < 1 && abs(last.ctl - 100) < 1 && abs(last.tsb) < 1)
    }

    @Test fun recoveryDecays() {
        val ev = listOf(0L to 200.0)
        val r1 = recoveryHours(ev, 3600, 50.0)
        val r2 = recoveryHours(ev, 12 * 3600, 50.0)
        assertTrue(r1 > r2 && r2 >= 0)
        assertTrue(recoveryHours(ev, 3600, 50.0, hrvZ = -2.0) > r1)
    }

    @Test fun chargeSleepUpDayDown() {
        val sleep = (0 until 480).map { Minute(it * 60L, hr = 50.0, sleeping = true) }
        val day = (0 until 600).map { Minute((480 + it) * 60L, hr = 80.0) }
        val ch = hybridCharge(sleep + day, Profile(hrRest = 50.0), start = 20.0)
        assertTrue(ch[479].charge > 70)
        assertTrue(ch.last().charge < ch[479].charge)
        assertTrue(ch.all { it.charge in 0.0..100.0 })
    }
}
