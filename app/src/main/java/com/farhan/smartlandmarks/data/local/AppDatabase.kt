package com.farhan.smartlandmarks.data.local

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "landmarks")
data class LandmarkEntity(
    @PrimaryKey val id: Int,
    val title: String,
    val lat: Double,
    val lon: Double,
    val image: String?,
    val visitCount: Int,
    val avgDistance: Double,
    val score: Double
)

@Entity(tableName = "visits")
data class VisitEntity(
    @PrimaryKey(autoGenerate = true) val localId: Long = 0,
    val landmarkId: Int,
    val landmarkTitle: String,
    val userLat: Double,
    val userLon: Double,
    val createdAt: Long,
    val jobId: Int? = null,
    val status: String,
    val distance: Double? = null,
    val message: String? = null
)

@Dao
abstract class LandmarkDao {
    @Query("SELECT * FROM landmarks")
    abstract fun observeAll(): Flow<List<LandmarkEntity>>

    @Query("DELETE FROM landmarks")
    abstract suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun insertAll(items: List<LandmarkEntity>)

    @Transaction
    open suspend fun replaceAll(items: List<LandmarkEntity>) {
        clear()
        insertAll(items)
    }
}

@Dao
interface VisitDao {
    @Insert
    suspend fun insert(v: VisitEntity): Long

    @Update
    suspend fun update(v: VisitEntity)

    @Query("SELECT * FROM visits ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<VisitEntity>>

    @Query("SELECT * FROM visits WHERE status = 'QUEUED'")
    suspend fun getQueued(): List<VisitEntity>

    @Query("SELECT * FROM visits WHERE status = 'PENDING'")
    suspend fun getPending(): List<VisitEntity>
}

@Database(entities = [LandmarkEntity::class, VisitEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun landmarkDao(): LandmarkDao
    abstract fun visitDao(): VisitDao

    companion object {
        @Volatile private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext, AppDatabase::class.java, "landmarks.db"
                ).build().also { instance = it }
            }
    }
}