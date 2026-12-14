package com.curbspot.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** The active session is the single row whose endedAt is null. */
@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val segmentId: String?,
    val cityId: String,
    val address: String,
    val lat: Double,
    val lng: Double,
    val accuracyMeters: Float?,
    val side: String?,
    val parkingZoneId: String?,
    val timeZoneId: String,
    val startedAt: Long,
    val expectedEndAt: Long,
    val endedAt: Long?,
    val costCents: Long,
    val cleaningWindows: String,
    val expiryNotified: Boolean,
    val cleaningNotifiedFor: Long?,
    @ColumnInfo(defaultValue = "''") val note: String,
    val photoPath: String?,
    @ColumnInfo(defaultValue = "0") val facingReversed: Boolean,
    /** Ban times and time limits; empty when the signs were not all read. */
    @ColumnInfo(defaultValue = "''") val curbTerms: String,
    @ColumnInfo(defaultValue = "0") val timeChosen: Boolean,
    val tempMoveBy: Long?,
    val tempSignPhoto: String?,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long,
    val segmentId: String?,
    val cityId: String,
    val label: String,
    val lat: Double,
    val lng: Double,
    val createdAt: Long,
    val lastAlertAt: Long?,
)

@Entity(tableName = "vehicle")
data class VehicleEntity(
    @PrimaryKey val id: Int = SINGLE_ID,
    val vin: String,
    val make: String,
    val model: String,
    val year: Int?,
    val color: String,
    val plate: String,
    val plateRegion: String,
) {
    companion object {
        const val SINGLE_ID = 1
    }
}

@Dao
abstract class SessionDao {
    @Query("SELECT * FROM sessions WHERE endedAt IS NULL LIMIT 1")
    abstract fun observeActive(): Flow<SessionEntity?>

    @Query("SELECT * FROM sessions ORDER BY startedAt DESC")
    abstract fun observeAll(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE endedAt IS NULL LIMIT 1")
    abstract suspend fun active(): SessionEntity?

    @Query("SELECT * FROM sessions WHERE id = :id")
    abstract suspend fun get(id: Long): SessionEntity?

    @Insert
    abstract suspend fun insert(session: SessionEntity): Long

    @Update
    abstract suspend fun update(session: SessionEntity)

    @Query("DELETE FROM sessions WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Transaction
    open suspend fun insertIfIdle(session: SessionEntity): Long? =
        if (active() == null) insert(session) else null
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites WHERE id = :id")
    suspend fun get(id: Long): FavoriteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(favorite: FavoriteEntity): Long

    @Query("DELETE FROM favorites WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE favorites SET lastAlertAt = :at WHERE id = :id")
    suspend fun markAlerted(id: Long, at: Long)
}

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicle WHERE id = 1")
    fun observe(): Flow<VehicleEntity?>

    @Upsert
    suspend fun upsert(vehicle: VehicleEntity)

    @Query("DELETE FROM vehicle")
    suspend fun clear()
}

/** Keeps sessions saved by version 1. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sessions ADD COLUMN note TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE sessions ADD COLUMN photoPath TEXT")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sessions ADD COLUMN facingReversed INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sessions ADD COLUMN curbTerms TEXT NOT NULL DEFAULT ''")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sessions ADD COLUMN timeChosen INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sessions ADD COLUMN tempMoveBy INTEGER")
        db.execSQL("ALTER TABLE sessions ADD COLUMN tempSignPhoto TEXT")
    }
}

/** Add a Migration like the one above before changing entities. */
@Database(
    entities = [SessionEntity::class, FavoriteEntity::class, VehicleEntity::class],
    version = 6,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun vehicleDao(): VehicleDao
}
