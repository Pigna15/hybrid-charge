"""Ispeziona un database esportato da Gadgetbridge SENZA leggere i tuoi dati sanitari.

Stampa solo: nomi tabelle, colonne, numero di righe e intervallo di date.
Uso:  python3 gb_inspect.py /percorso/Gadgetbridge
Mandami l'output: mi serve per scrivere il lettore esatto per il tuo orologio.
"""
import sqlite3
import sys
from datetime import datetime, timezone

INTERESTING = ("SAMPLE", "HRV", "STRESS", "SLEEP", "SPO2", "HEART", "PAI", "RESPIR", "TEMPERATURE")


def ts_to_date(v):
    if v is None:
        return "-"
    v = v / 1000 if v > 10**11 else v  # alcune tabelle usano millisecondi
    return datetime.fromtimestamp(v, timezone.utc).date().isoformat()


def main(path):
    con = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
    tables = [r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name")]
    for t in tables:
        if not any(k in t.upper() for k in INTERESTING):
            continue
        cols = [r[1] for r in con.execute(f'PRAGMA table_info("{t}")')]
        n = con.execute(f'SELECT COUNT(*) FROM "{t}"').fetchone()[0]
        rng = ""
        if "TIMESTAMP" in cols and n:
            lo, hi = con.execute(f'SELECT MIN(TIMESTAMP), MAX(TIMESTAMP) FROM "{t}"').fetchone()
            rng = f"  [{ts_to_date(lo)} → {ts_to_date(hi)}]"
        print(f"{t}  ({n} righe){rng}\n    {', '.join(cols)}")


if __name__ == "__main__":
    main(sys.argv[1])
