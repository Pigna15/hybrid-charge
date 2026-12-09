import math
from hybridcharge.engine import (DAY, Minute, Params, Profile, atl_ctl, hrv_status, hybrid_charge,
                                 recovery_hours, stress_hr, trimp_minute)


def test_trimp_banister_formula():
    # HRr = 0.5 -> 0.5 * 0.64 * e^(0.96)
    assert math.isclose(trimp_minute(115, 50, 180), 0.5 * 0.64 * math.exp(1.92 * 0.5), rel_tol=1e-9)
    assert trimp_minute(60, 50, 180) == 0.0  # sotto 30% HRR non conta


def test_hrv_status_detects_drop():
    days = [(i * DAY, 50.0 * (1 + 0.05 * ((-1) ** i))) for i in range(40)]
    days += [(i * DAY, 30.0) for i in range(40, 47)]
    st = hrv_status(days)
    assert st[30].status == "equilibrato"
    assert st[-1].status == "basso" and st[-1].z < -2


def test_stress_only_when_still_and_awake():
    assert stress_hr(Minute(0, hr=90, steps=100), 60, 180) is None
    assert stress_hr(Minute(0, hr=90, sleeping=True), 60, 180) is None
    assert stress_hr(Minute(0, hr=60), 60, 180) == 0
    assert stress_hr(Minute(0, hr=90), 60, 180) == 100


def test_atl_ctl_converge_to_constant_load():
    a, c, t = atl_ctl([100.0] * 400)[-1]
    assert abs(a - 100) < 1 and abs(c - 100) < 1 and abs(t) < 1


def test_recovery_decreases_with_time():
    ev = [(0, 200.0)]
    r1 = recovery_hours(ev, 3600, ctl=50)
    r2 = recovery_hours(ev, 12 * 3600, ctl=50)
    assert r1 > r2 >= 0
    assert recovery_hours(ev, 3600, ctl=50, hrv_z=-2) > r1


def test_charge_sleep_up_day_down():
    prof = Profile(hr_rest=50)
    sleep = [Minute(i * 60, hr=50, sleeping=True) for i in range(480)]
    day = [Minute((480 + i) * 60, hr=80) for i in range(600)]
    ch = hybrid_charge(sleep + day, prof, start=20)
    assert ch[479].charge > 70
    assert ch[-1].charge < ch[479].charge
    assert all(0 <= c.charge <= 100 for c in ch)
