package it.giorgio.hybridcharge.data

import android.database.sqlite.SQLiteDatabase
import it.giorgio.hybridcharge.engine.DAY
import it.giorgio.hybridcharge.engine.Minute
import java.io.File
import java.util.TimeZone

/**
 * Lettore PROVVISORIO del database esportato da Gadgetbridge.
 *
 * Non conosciamo ancora lo schema esatto per l'Active 2 Square, quindi:
 * - attività/FC: la tabella con TIMESTAMP + HEART_RATE + STEPS che ha più righe
 *   (per Huami/Zepp OS di solito MI_BAND_ACTIVITY_SAMPLE);
 * - HRV: una tabella il cui nome contiene "HRV" e una colonna valore;
 * - sonno: euristica (blocco più lungo >= 3 h senza passi tra 20:00 e 12:00).
 * Verrà sostituito dal lettore esatto dopo l'output di gb_inspect.py.
 *
 * I timestamp restituiti sono spostati nell'ora locale, così i giorni del
 * motore (ts / DAY) coincidono con i giorni del calendario.
 */
class GadgetbridgeReader(private val dbFile: File, private val tz: TimeZone = TimeZone.getDefault()) {

    data class Result(
        val minutes: List<Minute>,
        val nightlyHrv: List<Pair<Long, Double>>,
        val notes: List<String>,
    )

    /** Solo struttura: tabelle interessanti, colonne, righe, intervallo date. Nessun dato sanitario. */
    fun schema(): String = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        val keys = listOf("SAMPLE", "HRV", "STRESS", "SLEEP", "SPO2", "HEART", "PAI", "RESPIR", "TEMPERATURE", "DEVICE")
        val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }.filter { t -> keys.any { t.uppercase().contains(it) } }
        buildString {
            for (t in tables) {
                val cols = db.rawQuery("PRAGMA table_info(\"$t\")", null).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(1)) }
                }
                val n = db.rawQuery("SELECT COUNT(*) FROM \"$t\"", null).use { it.moveToFirst(); it.getLong(0) }
                var range = ""
                if (n > 0 && cols.any { it.equals("TIMESTAMP", true) }) {
                    db.rawQuery("SELECT MIN(TIMESTAMP), MAX(TIMESTAMP) FROM \"$t\"", null).use {
                        it.moveToFirst()
                        val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT)
                        fun d(v: Long) = f.format(java.util.Date(if (v > 100_000_000_000L) v else v * 1000))
                        range = " [${d(it.getLong(0))} → ${d(it.getLong(1))}]"
                    }
                }
                append("$t ($n righe)$range\n    ${cols.joinToString()}\n")
            }
        }
    }

    fun read(daysBack: Int = 90): Result {
        val notes = mutableListOf<String>()
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(0)) }
            }
            fun cols(t: String) = db.rawQuery("PRAGMA table_info(\"$t\")", null).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(1).uppercase()) }
            }
            fun count(t: String) = db.rawQuery("SELECT COUNT(*) FROM \"$t\"", null).use { it.moveToFirst(); it.getLong(0) }

            val act = tables.filter { cols(it).containsAll(listOf("TIMESTAMP", "HEART_RATE", "STEPS")) }
                .maxByOrNull { count(it) } ?: error("Nessuna tabella con FC e passi trovata")
            notes += "Attività/FC da $act"

            val since = System.currentTimeMillis() / 1000 - daysBack * DAY
            val raw = db.rawQuery(
                "SELECT TIMESTAMP, HEART_RATE, STEPS FROM \"$act\" WHERE TIMESTAMP >= ? ORDER BY TIMESTAMP",
                arrayOf(since.toString()),
            ).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val ts = c.getLong(0)
                        val hr = c.getInt(1).takeIf { it in 25..230 }?.toDouble()  // 255/0 = assente
                        val steps = c.getInt(2).coerceAtLeast(0)
                        add(Minute(local(ts), hr, steps))
                    }
                }
            }
            val minutes = markSleep(raw)
            notes += "${minutes.size} minuti, ${minutes.count { it.sleeping }} classificati come sonno (euristica)"

            val hrvTable = tables.firstOrNull { it.uppercase().contains("HRV") }
            val nightly = if (hrvTable == null) {
                notes += "Nessuna tabella HRV trovata"
                emptyList()
            } else {
                val c = cols(hrvTable)
                val valueCol = c.firstOrNull { it == "VALUE" || it == "HRV" || it.contains("RMSSD") }
                    ?: c.firstOrNull { it.contains("VALUE") || it.contains("HRV") }
                if (valueCol == null || "TIMESTAMP" !in c) {
                    notes += "Tabella $hrvTable: colonne non riconosciute (${c.joinToString()})"
                    emptyList()
                } else {
                    notes += "HRV da $hrvTable.$valueCol (mediana 00-06 di ogni notte)"
                    nightlyHrv(db, hrvTable, valueCol, since)
                }
            }
            return Result(minutes, nightly, notes)
        }
    }

    private fun local(ts: Long): Long {
        val s = if (ts > 100_000_000_000L) ts / 1000 else ts   // alcune tabelle sono in ms
        return s + tz.getOffset(s * 1000) / 1000
    }

    private fun nightlyHrv(db: SQLiteDatabase, t: String, col: String, since: Long): List<Pair<Long, Double>> {
        val samples = db.rawQuery("SELECT TIMESTAMP, \"$col\" FROM \"$t\" ORDER BY TIMESTAMP", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val ts = local(c.getLong(0))
                    val v = c.getDouble(1)
                    if (ts >= since && v in 5.0..300.0) add(ts to v)
                }
            }
        }
        return samples.filter { (ts, _) -> (ts % DAY) < 6 * 3600 }
            .groupBy { (ts, _) -> ts / DAY * DAY }
            .map { (day, list) -> day to list.map { it.second }.sorted().let { it[it.size / 2] } }
            .sortedBy { it.first }
    }

    /** Sonno = blocco più lungo (>= 3 h) senza passi che inizia tra 20:00 e 04:00. */
    private fun markSleep(m: List<Minute>): List<Minute> {
        val sleeping = BooleanArray(m.size)
        var i = 0
        while (i < m.size) {
            if (m[i].steps > 0) { i++; continue }
            var j = i
            while (j + 1 < m.size && m[j + 1].steps == 0 && m[j + 1].ts - m[j].ts <= 600) j++
            val startHour = (m[i].ts % DAY) / 3600
            val nightStart = startHour >= 20 || startHour < 4
            if (nightStart && m[j].ts - m[i].ts >= 3 * 3600) for (k in i..j) sleeping[k] = true
            i = j + 1
        }
        return m.mapIndexed { k, x -> x.copy(sleeping = sleeping[k]) }
    }
}
