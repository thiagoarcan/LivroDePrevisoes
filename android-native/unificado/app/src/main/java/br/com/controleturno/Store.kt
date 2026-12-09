package br.com.controleturno

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import android.util.AtomicFile
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

data class Snapshot(val name: String, val body: String)

@Entity(tableName = "snapshots", primaryKeys = ["name", "part"])
data class SnapshotPart(val name: String, val part: Int, val body: String)

@Dao
abstract class SnapshotDao {
    @Query("SELECT body FROM snapshots WHERE name = :name ORDER BY part")
    abstract fun parts(name: String): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract fun insert(parts: List<SnapshotPart>)

    @Query("DELETE FROM snapshots WHERE name = :name")
    abstract fun clear(name: String)

    fun read(name: String): String? = parts(name).takeIf { it.isNotEmpty() }?.joinToString("")

    @Transaction
    open fun write(record: Snapshot) {
        clear(record.name)
        // Split at UTF-16 character boundaries so SQLite never receives half of a surrogate pair.
        val parts = mutableListOf<SnapshotPart>()
        var start = 0
        while (start < record.body.length) {
            var end = minOf(record.body.length, start + 32768)
            if (end < record.body.length && record.body[end - 1].isHighSurrogate()) end--
            parts += SnapshotPart(record.name, parts.size, record.body.substring(start, end))
            start = end
        }
        insert(parts)
    }
}

@Database(entities = [SnapshotPart::class], version = 2, exportSchema = false)
abstract class TurnDatabase : RoomDatabase() {
    abstract fun snapshots(): SnapshotDao

    companion object {
        @Volatile private var instance: TurnDatabase? = null
        private val chunks = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE snapshots RENAME TO snapshots_v1")
                db.execSQL("CREATE TABLE snapshots (name TEXT NOT NULL, part INTEGER NOT NULL, body TEXT NOT NULL, PRIMARY KEY(name, part))")
                db.query("SELECT name, length(body) FROM snapshots_v1").use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(0)
                        val length = cursor.getLong(1)
                        var offset = 0L
                        while (offset < length) {
                            db.execSQL("INSERT INTO snapshots SELECT name, ?, substr(body, ?, 32768) FROM snapshots_v1 WHERE name = ?",
                                arrayOf(offset / 32768, offset + 1, name))
                            offset += 32768
                        }
                    }
                }
                db.execSQL("DROP TABLE snapshots_v1")
            }
        }

        fun open(context: Context): TurnDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, TurnDatabase::class.java, "controle-turno.db"
            ).addMigrations(chunks).allowMainThreadQueries().build().also { instance = it }
        }
    }
}

internal object AppStore {
    private var instance: Store? = null
    @Synchronized fun get(context: Context): Store = instance ?: Store(context).also { instance=it }
}
class Store(context: Context) {
    internal var locationRevision by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    internal fun locationChanged() { locationRevision++ }
    private val context = context.applicationContext
    private val db = TurnDatabase.open(this.context)
    private val dao = db.snapshots()
    private val engine by lazy { Engine(this.context) }
    private val recovery = AtomicFile(File(this.context.noBackupFilesDir, "recuperacao.json"))
    private var saved: String
    val data: JSONObject

    init {
        synchronized(diskLock) {
            val current = try {
                dao.read(CURRENT)
            } catch (e: android.database.sqlite.SQLiteDatabaseCorruptException) {
                // Android's corruption handler removes the broken file; a new database can load the mirror.
                dao.read(CURRENT)
            }
            val parsed = current?.let { runCatching { JSONObject(it) }.getOrNull() }
            val candidate = parsed ?: runCatching {
                recovery.openRead().bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
            }.getOrNull() ?: dao.read(PREVIOUS)?.let { JSONObject(it) }
            check(candidate != null || current == null) { "A base está ilegível e não há cópia de recuperação disponível." }
            data = candidate ?: JSONObject()
            saved = parsed?.let { current } ?: data.toString()
            if (parsed == null) dao.write(Snapshot(CURRENT, saved))
        }
    }

    fun save(note: String = "") {
        val changed = synchronized(diskLock) {
            val before = JSONObject(saved)
            try {
                engine.validate(data)
                validateAlarmSettings(data)
                val history = before.optJSONArray("history") ?: JSONArray()
                val records = mutableListOf<JSONObject>()
                changes(before, data, "", records, Instant.now().toString(), note)
                if (records.isEmpty()) return
                records.forEach { history.put(it) }
                data.put("history", history)
                persist(beforeRestore = false)
                true
            } catch (problem: Exception) {
                replaceData(JSONObject(dao.read(CURRENT) ?: saved))
                saved = dao.read(CURRENT) ?: saved
                throw problem
            }
        }
        if (changed) ShiftAlarms.refreshSafely(context, data, force = false)
    }

    fun replaceFromBackup(incoming: JSONObject) {
        synchronized(diskLock) {
            val replacement = JSONObject(incoming.toString())
            checkIncoming(replacement)
            val history = replacement.optJSONArray("history") ?: JSONArray()
            history.put(JSONObject().put("timestamp", Instant.now().toString()).put("path", "Restauro")
                .put("note", "Base substituída a partir de cópia de segurança."))
            replacement.put("history", history)
            replaceData(replacement)
            try {
                persist(beforeRestore = true)
            } catch (problem: Exception) {
                saved = dao.read(CURRENT) ?: saved
                replaceData(JSONObject(saved))
                throw problem
            }
        }
        ShiftAlarms.refreshSafely(context, data)
    }

    fun localRecovery(beforeRestore: Boolean): JSONObject? = synchronized(diskLock) {
        dao.read(if (beforeRestore) BEFORE_RESTORE else PREVIOUS)?.let { JSONObject(it) }
    }

    fun checkIncoming(obj: JSONObject) {
        for (key in listOf("records", "overrides", "profile")) {
            require(!obj.has(key) || obj.optJSONObject(key) != null) { "Seção inválida no backup: $key." }
        }
        for (key in listOf("groups", "tolerances", "uses", "periods", "vacations", "swaps", "history")) {
            require(!obj.has(key) || obj.optJSONArray(key) != null) { "Seção inválida no backup: $key." }
            obj.rows(key)
        }
        engine.validate(obj)
        validateAlarmSettings(obj)
    }

    private fun persist(beforeRestore: Boolean) {
        val next = data.toString()
        db.runInTransaction {
            check(dao.read(CURRENT) == saved) { "Os dados mudaram. Revise a versão atual e tente novamente." }
            dao.write(Snapshot(PREVIOUS, saved))
            if (beforeRestore) dao.write(Snapshot(BEFORE_RESTORE, saved))
            dao.write(Snapshot(CURRENT, next))
        }
        saved = next
        // The transaction already holds the previous version if external mirror writing fails.
        runCatching {
            val stream = recovery.startWrite()
            try {
                stream.write(next.toByteArray(Charsets.UTF_8))
                recovery.finishWrite(stream)
            } catch (e: Exception) {
                recovery.failWrite(stream)
                throw e
            }
        }.onFailure { android.util.Log.w("ControleTurno", "Cópia local adicional indisponível.", it) }
    }

    private fun replaceData(next: JSONObject) {
        data.keys().asSequence().toList().forEach { data.remove(it) }
        next.keys().forEach { data.put(it, next.get(it)) }
    }

    companion object {
        private val diskLock = Any()
        private const val CURRENT = "current"
        private const val PREVIOUS = "previous"
        private const val BEFORE_RESTORE = "before_restore"
    }
}

private fun changes(old: Any?, new: Any?, path: String, out: MutableList<JSONObject>, timestamp: String, note: String) {
    if (old is JSONObject && new is JSONObject) {
        val keys = (old.keys().asSequence() + new.keys().asSequence()).toSortedSet()
        for (key in keys) {
            if (path.isEmpty() && key == "history") continue
            changes(old.opt(key), new.opt(key), if (path.isEmpty()) key else "$path/$key", out, timestamp, note)
        }
    } else if (old is JSONArray && new is JSONArray) {
        // Stable IDs keep an insertion/deletion from looking like unrelated edits farther down.
        val olds = old.indexedObjects()
        val news = new.indexedObjects()
        if (olds != null && news != null) {
            for (key in olds.keys + news.keys) changes(olds[key], news[key], "$path/$key", out, timestamp, note)
        } else {
            for (i in 0 until maxOf(old.length(), new.length())) changes(old.opt(i), new.opt(i), "$path/$i", out, timestamp, note)
        }
    } else if (old?.toString() != new?.toString()) {
        out += JSONObject().put("timestamp", timestamp).put("path", path).put("note", note)
            .put("before", old ?: JSONObject.NULL).put("after", new ?: JSONObject.NULL)
    }
}

private fun JSONArray.indexedObjects(): Map<String, JSONObject>? {
    val map = mutableMapOf<String, JSONObject>()
    for (i in 0 until length()) {
        val row = optJSONObject(i) ?: return null
        val id = row.optString("id")
        if (id.isBlank() || map.put(id, row) != null) return null
    }
    return map
}
