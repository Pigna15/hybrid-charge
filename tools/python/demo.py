"""Demo: calcola tutte le metriche su dati sintetici e disegna un cruscotto PNG."""
import sys
from collections import defaultdict
from datetime import datetime, timezone

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
import matplotlib.dates as mdates

from hybridcharge.engine import (DAY, Params, Profile, atl_ctl, estimate_awake_ref, estimate_hr_rest, hrv_status,
                                 hybrid_charge, recovery_hours, stress_hr, trimp_minute)
from hybridcharge.synthetic import generate

out = sys.argv[1] if len(sys.argv) > 1 else "demo.png"
p = Params()
prof = Profile(age=35, sex="m")
minutes, nightly = generate()
prof.hr_rest = estimate_hr_rest(minutes)
hrmax = prof.hrmax()
hr_ref = estimate_awake_ref(minutes, p)

hrv = hrv_status(nightly, p)
zmap = {h.day: h.z for h in hrv if h.z is not None}

events, daily_load = [], defaultdict(float)
for m in minutes:
    t = trimp_minute(m.hr, prof.hr_rest, hrmax, prof.sex) if m.steps >= p.active_steps else 0.0
    if t:
        events.append((m.ts, t))
        daily_load[m.ts // DAY * DAY] += t
days = sorted({m.ts // DAY * DAY for m in minutes})
loads = [daily_load[d] for d in days]
pmc = atl_ctl(loads, p)

charge = hybrid_charge(minutes, prof, start=60, night_hrv_z=zmap, p=p)

last3 = minutes[-3 * 1440:]
ch3 = charge[-3 * 1440:]
dt = lambda ts: datetime.fromtimestamp(ts, timezone.utc)

fig, ax = plt.subplots(4, 1, figsize=(11, 12))
# HRV
x = [dt(h.day) for h in hrv]
ax[0].plot(x, [h.ln for h in hrv], ".", color="#999", label="lnHRV notte")
ax[0].plot(x, [h.baseline7 for h in hrv], color="#1f6feb", label="media 7 gg")
ax[0].fill_between(x, [h.lower or float("nan") for h in hrv], [h.upper or float("nan") for h in hrv],
                   color="#1f6feb", alpha=.12, label="banda normale (60 gg ± 0.75 SD)")
ax[0].set_title("1. HRV status"); ax[0].legend(fontsize=8)
# carico
xd = [dt(d) for d in days]
ax[1].bar(xd, loads, color="#ccc", label="TRIMP giornaliero")
ax[1].plot(xd, [a for a, c, t in pmc], color="#d1242f", label="Fatica ATL (7 gg)")
ax[1].plot(xd, [c for a, c, t in pmc], color="#1a7f37", label="Forma CTL (42 gg)")
ax[1].set_title("2. Carico di allenamento"); ax[1].legend(fontsize=8)
# stress
xs = [dt(m.ts) for m in last3]
ax[2].plot(xs, [stress_hr(m, hr_ref, hrmax, p) for m in last3], lw=.6, color="#bf8700")
ax[2].set_title("3. Stress da FC (minuti fermi da sveglio), ultimi 3 giorni"); ax[2].set_ylim(0, 105)
# charge
ax[3].plot(xs, [c.charge for c in ch3], color="#8250df")
ax[3].set_title("4. Hybrid Charge, ultimi 3 giorni"); ax[3].set_ylim(0, 100)
for a in ax[2:]:
    a.xaxis.set_major_formatter(mdates.DateFormatter("%d/%m %H:%M"))
fig.tight_layout()
fig.savefig(out, dpi=110)

now = minutes[-1].ts
last = hrv[-1]
rec = recovery_hours(events, days[-2] + 19 * 3600 + 15 * 60, pmc[-2][1], zmap.get(days[-2]), p)
print(f"FC riposo (sonno) {prof.hr_rest:.0f}  riferimento sveglio {hr_ref:.0f}  FCmax {hrmax:.0f}")
print(f"Oggi: HRV {last.hrv_ms:.0f} ms, z={last.z:+.2f}, stato={last.status}")
print(f"ATL {pmc[-1][0]:.0f}  CTL {pmc[-1][1]:.0f}  TSB {pmc[-1][2]:+.0f}")
print(f"Recupero stimato subito dopo l'allenamento del penultimo giorno: {rec:.1f} h")
print(f"Charge a fine dati: {charge[-1].charge:.0f}  massimo ultimi 3 gg: {max(c.charge for c in ch3):.0f}")
print(f"Grafico: {out}")
