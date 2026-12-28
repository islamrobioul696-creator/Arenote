package com.arenote.app

import android.app.Application
import androidx.room.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "notes")
data class Note(
    @PrimaryKey val id: Long,
    val title: String = "",
    val body: String = "", // checklist: one item per line, first char 1 = done
    val isChecklist: Boolean = false,
    val color: Int = 0,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val media: String = "", // file name in private storage
    val format: String = "" // bold, italic, underline ranges
) {
    val isBlank get() = media.isEmpty() && title.isBlank() &&
        if (isChecklist) body.lines().all { it.drop(1).isBlank() } else body.isBlank()
}

@Dao interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY pinned DESC, updatedAt DESC") fun all(): Flow<List<Note>>
    @Query("SELECT * FROM notes WHERE id = :id") suspend fun get(id: Long): Note?
    @Query("SELECT media FROM notes") suspend fun allMedia(): List<String>
    @Upsert suspend fun save(note: Note)
    @Query("DELETE FROM notes WHERE id = :id") suspend fun delete(id: Long)
}

@Database(entities = [Note::class], version = 3, exportSchema = false)
abstract class Db : RoomDatabase() { abstract fun notes(): NoteDao }

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO) // writes outlive screens
    @OptIn(ExperimentalCoroutinesApi::class) val disk = Dispatchers.IO.limitedParallelism(1)
    val lock = kotlinx.coroutines.sync.Mutex() // orders note writes across screens
    fun file(name: String) = java.io.File(filesDir, name)

    val prefs by lazy { AppPrefs(this) }
    val reminders by lazy { ReminderManager(this) }

    val dao by lazy {
        Room.databaseBuilder(this, Db::class.java, "arenote.db").addMigrations(
            object : androidx.room.migration.Migration(1, 2) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) =
                    db.execSQL("ALTER TABLE notes ADD COLUMN media TEXT NOT NULL DEFAULT ''")
            },
            object : androidx.room.migration.Migration(2, 3) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) =
                    db.execSQL("ALTER TABLE notes ADD COLUMN format TEXT NOT NULL DEFAULT ''")
            }
        ).build().notes()
    }

    override fun onCreate() {
        super.onCreate()
        // Restore any scheduled local reminders on app launch (without touching DB schema)
        runCatching { reminders.rescheduleAll(prefs.notificationsEnabled) }
    }
}
