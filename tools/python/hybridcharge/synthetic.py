"""Dati finti realistici per provare il motore prima di avere i dati veri."""
from __future__ import annotations

import math
import random

from .engine import DAY, Minute

START = 1764547200  # 2025-12-01 00:00 UTC, solo un'ancora


def generate(days: int = 70, seed: int = 1):
    rnd = random.Random(seed)
    minutes: list[Minute] = []
    nightly_hrv: list[tuple[int, float]] = []
    hrv_base = 45.0
    for d in range(days):
        day0 = START + d * DAY
        workout = d % 7 in (1, 3, 5)
        hard = d % 7 == 5
        bad_night = d in (days - 6, days - 5)   # due notti brutte verso la fine
        stressful = d % 7 == 2
        # HRV notturna: rumore + calo dopo giorno duro + calo nelle notti brutte
        hrv = hrv_base * math.exp(rnd.gauss(0, 0.08))
        if (d - 1) % 7 == 5:
            hrv *= 0.88
        if bad_night:
            hrv *= 0.7
        nightly_hrv.append((day0, hrv))
        wake = 7 * 60 + rnd.randint(-20, 20)
        sleep_at = 23 * 60 + rnd.randint(-30, 30)
        for i in range(1440):
            ts = day0 + i * 60
            sleeping = i < wake or i >= sleep_at
            steps = 0
            if sleeping:
                hr = 52 + rnd.gauss(0, 2) + (6 if bad_night else 0)
            else:
                hr = 68 + rnd.gauss(0, 4)
                if rnd.random() < 0.08:
                    steps = rnd.randint(40, 110)
                    hr += 15
                if stressful and 14 * 60 <= i < 17 * 60:
                    hr += 18
                if workout and 18 * 60 <= i < 18 * 60 + (75 if hard else 45):
                    steps = 150
                    hr = (160 if hard else 140) + rnd.gauss(0, 5)
            minutes.append(Minute(ts=ts, hr=round(hr), steps=steps, sleeping=sleeping))
    return minutes, nightly_hrv
