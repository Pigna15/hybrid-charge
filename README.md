# Hybrid Charge

App Android personale per Amazfit Active 2 Square (dati via [Gadgetbridge](https://gadgetbridge.org)):
HRV, stress diurno, recupero e un "Hybrid Charge" 0-100 calcolati con formule pubblicate e
regole esplicite, niente scatole nere.

- `engine/`: motore di calcolo in Kotlin puro, con test (`./gradlew :engine:test`)
- `app/`: app Android (Compose). Carica l'export del database di Gadgetbridge e mostra le metriche
- `tools/gb_inspect.py`: stampa solo la struttura del database (tabelle, colonne, date), senza dati
- `tools/python/`: prototipo originale del motore in Python con dati sintetici

**Installare l'APK**: ogni push su `main` compila l'app e la mette nella release
[latest](../../releases/tag/latest). Scarica `app-debug.apk` dal telefono e installalo.

**Stato**: il lettore del database è provvisorio (sceglie le tabelle per nome/colonne e stima
il sonno con un'euristica). Verrà reso esatto dopo aver visto lo schema reale del tuo export.

Formule e fonti: documento "Hybrid Charge: metodi e formule".
