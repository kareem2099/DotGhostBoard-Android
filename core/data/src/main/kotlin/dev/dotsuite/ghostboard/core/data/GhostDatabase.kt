package dev.dotsuite.ghostboard.core.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Entity(tableName = "vault_items")
internal class VaultRow(
    @PrimaryKey val id: String,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val sealed: ByteArray,
)

@Dao
internal interface VaultDao {
    @Query("SELECT * FROM vault_items")
    suspend fun all(): List<VaultRow>

    @Upsert
    suspend fun upsert(rows: List<VaultRow>)

    @Query("DELETE FROM vault_items WHERE id = :id")
    suspend fun delete(id: String)
}

/** Readable inside the session, and protected at rest by SQLCipher. */
@Entity(tableName = "clip_history")
internal class ClipRow(
    @PrimaryKey val id: String,
    val content: String,
    val tags: String,
    val pinned: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Dao
internal interface ClipDao {
    @Query("SELECT * FROM clip_history")
    suspend fun all(): List<ClipRow>

    @Upsert
    suspend fun upsert(row: ClipRow)

    @Query("DELETE FROM clip_history WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM clip_history WHERE pinned = 0")
    suspend fun deleteUnpinned()
}

@Database(entities = [VaultRow::class, ClipRow::class], version = 2, exportSchema = false)
internal abstract class GhostDatabase : RoomDatabase() {
    abstract fun vaultDao(): VaultDao
    abstract fun clipDao(): ClipDao

    /** Must run outside a transaction. */
    fun vacuum() {
        openHelper.writableDatabase.query("VACUUM").close()
    }

    companion object {
        const val FILE_NAME = "ghost.db"

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS clip_history (id TEXT NOT NULL, content TEXT NOT NULL, " +
                        "tags TEXT NOT NULL, pinned INTEGER NOT NULL, createdAtMs INTEGER NOT NULL, " +
                        "updatedAtMs INTEGER NOT NULL, PRIMARY KEY(id))",
                )
            }
        }

        init {
            System.loadLibrary("sqlcipher")
        }

        fun open(context: Context, key: ByteArray): GhostDatabase {
            // The `x'…'` form uses the key directly. It is already random, so SQLCipher's
            // own password stretching would only slow every unlock.
            val hex = key.joinToString("") { "%02x".format(it) }
            val rawKey = "x'$hex'".toByteArray(Charsets.US_ASCII)
            return Room.databaseBuilder(context, GhostDatabase::class.java, FILE_NAME)
                .openHelperFactory(SupportOpenHelperFactory(rawKey))
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
