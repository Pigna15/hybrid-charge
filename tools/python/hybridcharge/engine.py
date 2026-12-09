"""Motore di calcolo trasparente: HRV status, stress da FC, carico, recupero, Hybrid Charge.

Ogni formula ha un riferimento nel documento "Metodi" del progetto. Puro Python, senza dipendenze,
per poterlo portare 1:1 in Kotlin nell'app Android.

Unità: timestamp in secondi epoch (UTC), FC in bpm, HRV in ms.
"""
from __future__ import annotations

import math
from dataclasses import dataclass, field
from statistics import mean, pstdev
from typing import Iterable, Optional

DAY = 86400


# ---------------------------------------------------------------- profilo ---
@dataclass
class Profile:
    age: int = 35
    sex: str = "m"                 # "m" o "f" (cambia i coefficienti TRIMP di Banister)
    hr_max: Optional[float] = None  # se None: Tanaka 2001, 208 - 0.7*età
    hr_rest: Optional[float] = None  # se None: stimata dai dati (5° percentile FC nel sonno)

    def hrmax(self) -> float:
        return self.hr_max if self.hr_max else 208.0 - 0.7 * self.age


@dataclass
class Minute:
    ts: int
    hr: Optional[float] = None
    steps: int = 0
    sleeping: bool = False
    stress_watch: Optional[float] = None  # valore 0-100 dell'orologio, solo da mostrare


@dataclass
class Params:
    # HRV status (Plews 2012/2013, Kiviniemi 2007, Altini/HRV4Training)
    baseline_days: int = 7
    normal_days: int = 60
    normal_k: float = 0.75          # ampiezza banda normale in SD
    # Stress da FC
    active_steps: int = 30          # passi/min oltre cui il minuto è "attività"
    stress_hrr_full: float = 0.15   # frazione di riserva cardiaca sopra il riferimento che vale stress 100
    awake_ref_pct: float = 0.20     # percentile della FC da sveglio e fermo usato come riferimento
    # Carico / recupero
    atl_days: float = 7.0
    ctl_days: float = 42.0
    recovery_tau_h: float = 16.0
    recovery_min_thr: float = 20.0
    # Hybrid Charge (punti per minuto) - euristica, vedi documento Metodi
    sleep_gain: float = 70.0 / 480.0
    rest_drain: float = 0.01        # veglia rilassata: consumo quasi nullo
    awake_drain: float = 0.06
    stress_drain: float = 0.12
    load_drain: float = 0.20


# --------------------------------------------------------------- utilità ---
def clamp(x: float, lo: float, hi: float) -> float:
    return max(lo, min(hi, x))


def percentile(values: list[float], p: float) -> float:
    v = sorted(values)
    if not v:
        raise ValueError("lista vuota")
    k = (len(v) - 1) * p
    f = math.floor(k)
    c = min(f + 1, len(v) - 1)
    return v[f] + (v[c] - v[f]) * (k - f)


def estimate_hr_rest(minutes: Iterable[Minute]) -> Optional[float]:
    sleep_hr = [m.hr for m in minutes if m.sleeping and m.hr]
    return percentile(sleep_hr, 0.05) if len(sleep_hr) >= 60 else None


def estimate_awake_ref(minutes: Iterable[Minute], p: "Params" = None) -> Optional[float]:
    """FC di riferimento da sveglio e fermo: 20° percentile dei minuti senza passi."""
    p = p or Params()
    v = [m.hr for m in minutes if not m.sleeping and m.hr and m.steps < p.active_steps]
    return percentile(v, p.awake_ref_pct) if len(v) >= 120 else None


def hrr_fraction(hr: float, hr_rest: float, hr_max: float) -> float:
    """Frazione di riserva cardiaca (Karvonen 1957)."""
    return (hr - hr_rest) / (hr_max - hr_rest)


# ---------------------------------------------------------- 1. HRV status ---
@dataclass
class HrvDay:
    day: int
    hrv_ms: float
    ln: float
    baseline7: Optional[float] = None   # media mobile 7gg di lnHRV
    mean_n: Optional[float] = None      # media lunga (60gg)
    sd_n: Optional[float] = None
    lower: Optional[float] = None
    upper: Optional[float] = None
    z: Optional[float] = None
    status: str = "calibrazione"


def hrv_status(daily: list[tuple[int, float]], p: Params = Params()) -> list[HrvDay]:
    """daily = [(giorno_epoch, HRV notturna ms)], ordinati.

    lnRMSSD per normalizzare la distribuzione; baseline = media mobile 7 gg
    (Plews et al. 2012); banda normale = media 60 gg ± 0.75 SD
    (approccio HRV4Training/Altini, derivato da Kiviniemi 2007).
    """
    out: list[HrvDay] = []
    for i, (d, v) in enumerate(daily):
        r = HrvDay(day=d, hrv_ms=v, ln=math.log(v))
        out.append(r)
        win7 = [x.ln for x in out if d - x.day < p.baseline_days * DAY]
        winN = [x.ln for x in out[:-1] if d - x.day < p.normal_days * DAY]
        if len(win7) >= 3:
            r.baseline7 = mean(win7)
        if len(winN) >= 14:
            r.mean_n = mean(winN)
            r.sd_n = pstdev(winN) or 1e-6
            r.lower = r.mean_n - p.normal_k * r.sd_n
            r.upper = r.mean_n + p.normal_k * r.sd_n
            r.z = (r.ln - r.mean_n) / r.sd_n
            b = r.baseline7
            if b is None:
                r.status = "calibrazione"
            elif b < r.lower:
                r.status = "basso"
            elif b > r.upper:
                r.status = "alto"
            else:
                r.status = "equilibrato"
    return out


# ------------------------------------------------------ 2. stress da FC ---
def stress_hr(m: Minute, hr_ref: float, hr_max: float, p: Params = Params()) -> Optional[float]:
    """Attivazione 0-100 nei minuti da sveglio SENZA movimento.

    FC sopra il TUO riferimento da sveglio e fermo, quando non ci si muove,
    = attivazione simpatica non spiegata dal movimento ("additional HR",
    Myrtek 2004; vedi anche Thayer 2012). Normalizzata sulla riserva cardiaca.
    Restituisce None se dormi, ti muovi o manca la FC.
    """
    if m.sleeping or m.hr is None or m.steps >= p.active_steps:
        return None
    return 100.0 * clamp(hrr_fraction(m.hr, hr_ref, hr_max) / p.stress_hrr_full, 0.0, 1.0)


# ----------------------------------------------------------- 3. carico ---
def trimp_minute(hr: Optional[float], hr_rest: float, hr_max: float, sex: str = "m") -> float:
    """TRIMP di Banister (1991) per 1 minuto: Δt · HRr · a · e^(b·HRr)."""
    if hr is None:
        return 0.0
    x = clamp(hrr_fraction(hr, hr_rest, hr_max), 0.0, 1.0)
    if x < 0.3:  # sotto ~30% HRR non è allenamento (evita di contare la vita quotidiana)
        return 0.0
    a, b = (0.64, 1.92) if sex == "m" else (0.86, 1.67)
    return x * a * math.exp(b * x)


def atl_ctl(daily_load: list[float], p: Params = Params()) -> list[tuple[float, float, float]]:
    """Modello fitness-fatica (Banister 1975), medie esponenziali 7 e 42 gg.
    Restituisce (ATL fatica, CTL forma, TSB=CTL-ATL) per giorno."""
    ka = 1 - math.exp(-1 / p.atl_days)
    kc = 1 - math.exp(-1 / p.ctl_days)
    atl = ctl = 0.0
    out = []
    for load in daily_load:
        atl += ka * (load - atl)
        ctl += kc * (load - ctl)
        out.append((atl, ctl, ctl - atl))
    return out


# --------------------------------------------------------- 4. recupero ---
def recovery_hours(trimp_events: list[tuple[int, float]], now: int, ctl: float,
                   hrv_z: Optional[float] = None, p: Params = Params()) -> float:
    """Ore stimate di recupero.

    Fatica residua R = Σ TRIMP_i · e^(-(now - t_i)/τ)  (decadimento esponenziale
    come nella componente fatica di Banister, ma con τ in ore).
    Soglia R* = max(0.5·CTL, minimo): il carico residuo che il tuo corpo
    smaltisce normalmente. Recupero = τ · ln(R / R*), allungato del 25% se
    l'HRV di stamattina è sotto la norma (z < -1), accorciato del 10% se sopra.
    EURISTICA: parametri da tarare sui tuoi dati.
    """
    tau = p.recovery_tau_h * 3600
    r = sum(v * math.exp(-(now - t) / tau) for t, v in trimp_events if t <= now)
    thr = max(0.5 * ctl, p.recovery_min_thr)
    if r <= thr:
        return 0.0
    h = p.recovery_tau_h * math.log(r / thr)
    if hrv_z is not None:
        h *= 1.25 if hrv_z < -1 else (0.9 if hrv_z > 1 else 1.0)
    return h


# ----------------------------------------------------- 5. Hybrid Charge ---
@dataclass
class ChargePoint:
    ts: int
    charge: float
    mode: str  # sonno / riposo / stress / attivita / sveglio


def hybrid_charge(minutes: list[Minute], prof: Profile, start: float = 50.0,
                  night_hrv_z: Optional[dict[int, float]] = None,
                  p: Params = Params()) -> list[ChargePoint]:
    """Bilancio energetico 0-100 minuto per minuto.

    + sonno: guadagno ∝ qualità (FC vicina al riposo) × fattore HRV notturna
    ~ veglia rilassata (stress < 25): consumo minimo
    - veglia: consumo di base + consumo ∝ stress da FC
    - attività: consumo di base + consumo ∝ TRIMP
    Ispirato al concetto di "risorse" di Firstbeat (white paper pubblico),
    ma con regole esplicite e parametri modificabili.
    """
    night_hrv_z = night_hrv_z or {}
    hr_rest = prof.hr_rest or estimate_hr_rest(minutes) or 60.0
    hr_max = prof.hrmax()
    hr_ref = estimate_awake_ref(minutes, p) or hr_rest + 10
    c = start
    out = []
    for m in minutes:
        if m.sleeping:
            q = 1.0 if m.hr is None else clamp(1.2 - hrr_fraction(m.hr, hr_rest, hr_max) / 0.15, 0.2, 1.2)
            z = night_hrv_z.get(m.ts // DAY * DAY)
            f = 1.0 if z is None else clamp(1 + 0.15 * z, 0.6, 1.3)
            d, mode = p.sleep_gain * q * f, "sonno"
        elif m.hr is not None and m.steps >= p.active_steps:
            d, mode = -(p.awake_drain + p.load_drain * trimp_minute(m.hr, hr_rest, hr_max, prof.sex)), "attivita"
        else:
            s = stress_hr(m, hr_ref, hr_max, p)
            if s is None:
                d, mode = -p.awake_drain, "sveglio"
            elif s < 25:
                d, mode = -p.rest_drain, "riposo"
            else:
                d, mode = -(p.awake_drain + p.stress_drain * s / 100), "stress"
        c = clamp(c + d, 0.0, 100.0)
        out.append(ChargePoint(m.ts, c, mode))
    return out
