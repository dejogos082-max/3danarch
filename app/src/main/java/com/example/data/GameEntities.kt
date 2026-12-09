package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "survival_session")
data class SurvivalSessionEntity(
    @PrimaryKey val id: Int = 1,
    val wave: Int,
    val timeOfDay: Float,
    val playerX: Float,
    val playerZ: Float,
    val cameraYaw: Float,
    val cameraMode: String,
    val hp: Float,
    val maxHp: Float,
    val activeWeapon: String,
    val rifleMag: Int,
    val rifleReserve: Int,
    val shotgunMag: Int,
    val shotgunReserve: Int,
    val pistolMag: Int,
    val pistolReserve: Int,
    val ammoParts: Int,
    val scrap: Int,
    val concrete: Int,
    val zombiesKilled: Int,
    val headshots: Int,
    val armorLevel: Int,
    val weaponModLevel: Int,
    val reloadLevel: Int,
    val turretLevel: Int,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "base_structures")
data class BaseStructureEntity(
    @PrimaryKey val uid: String,
    val type: String,
    val posX: Float,
    val posZ: Float,
    val rotationY: Float,
    val hp: Float,
    val maxHp: Float,
    val level: Int
)

@Entity(tableName = "survival_records")
data class SurvivalRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val waveReached: Int,
    val headshots: Int,
    val zombiesEliminated: Int,
    val structuresBuilt: Int,
    val survivedMinutes: Int,
    val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface SurvivalSessionDao {
    @Query("SELECT * FROM survival_session WHERE id = 1")
    fun observeSession(): Flow<SurvivalSessionEntity?>

    @Query("SELECT * FROM survival_session WHERE id = 1")
    suspend fun getSessionOnce(): SurvivalSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSession(session: SurvivalSessionEntity)

    @Query("DELETE FROM survival_session")
    suspend fun clearSession()
}

@Dao
interface BaseStructureDao {
    @Query("SELECT * FROM base_structures")
    suspend fun getAllOnce(): List<BaseStructureEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<BaseStructureEntity>)

    @Query("DELETE FROM base_structures")
    suspend fun clearAll()
}

@Dao
interface SurvivalRecordDao {
    @Query("SELECT * FROM survival_records ORDER BY waveReached DESC, zombiesEliminated DESC LIMIT 20")
    fun observeRecords(): Flow<List<SurvivalRecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecord(record: SurvivalRecordEntity)
}

@Database(
    entities = [
        SurvivalSessionEntity::class,
        BaseStructureEntity::class,
        SurvivalRecordEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class BioRuinDatabase : RoomDatabase() {
    abstract fun sessionDao(): SurvivalSessionDao
    abstract fun structureDao(): BaseStructureDao
    abstract fun recordDao(): SurvivalRecordDao

    companion object {
        @Volatile
        private var instance: BioRuinDatabase? = null

        fun getInstance(context: Context): BioRuinDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    BioRuinDatabase::class.java,
                    "bioruin_local.db"
                )
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}

class GameRepository(private val db: BioRuinDatabase) {
    val activeSession: Flow<SurvivalSessionEntity?> = db.sessionDao().observeSession()
    val records: Flow<List<SurvivalRecordEntity>> = db.recordDao().observeRecords()

    suspend fun loadSnapshot(): Pair<SurvivalSessionEntity, List<BaseStructureEntity>>? {
        val session = db.sessionDao().getSessionOnce() ?: return null
        val structures = db.structureDao().getAllOnce()
        return session to structures
    }

    suspend fun saveSnapshot(
        session: SurvivalSessionEntity,
        structures: List<BaseStructureEntity>
    ) {
        db.sessionDao().saveSession(session)
        db.structureDao().clearAll()
        if (structures.isNotEmpty()) {
            db.structureDao().insertAll(structures)
        }
    }

    suspend fun clearActiveRun() {
        db.sessionDao().clearSession()
        db.structureDao().clearAll()
    }

    suspend fun addRecord(record: SurvivalRecordEntity) {
        db.recordDao().insertRecord(record)
    }
}
