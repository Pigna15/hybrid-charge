# Hybrid Charge: prototipo del motore di calcolo

Motore trasparente per Amazfit Active 2 Square (dati via Gadgetbridge).
Puro Python, nessuna dipendenza: verrà portato 1:1 in Kotlin nell'app Android.

- `hybridcharge/engine.py`: HRV status, stress da FC, TRIMP, fitness/fatica, recupero, Hybrid Charge
- `hybridcharge/synthetic.py`: 70 giorni di dati finti per provarlo
- `demo.py`: calcola tutto e disegna `demo.png` (serve matplotlib)
- `gb_inspect.py`: legge SOLO la struttura del database di Gadgetbridge (tabelle, colonne, conteggi, date)
- `tests/`: `python3 -m pytest -q tests`

Formule e fonti: documento "Metodi" del progetto.
