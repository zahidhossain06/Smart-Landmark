package com.cse489.landmarks.data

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

/** One cached landmark. `deleted` is a LOCAL flag: the server hides soft-deleted rows, we keep them so they can be restored. */
@Entity(tableName = "landmarks")
data class LandmarkEntity(
    @PrimaryKey val id: Int,
    val title: String,
    val lat: Double,
    val lon: Double,
    val image: String?,
    val visitCount: Int,
    val avgDistance: Double?,
    val score: Double,
    val deleted: Boolean = false
)

/** Visit lifecycle: QUEUED (saved, not yet sent) -> PENDING (server gave job_id) -> DONE or FAILED. */
object VisitStatus {
    const val QUEUED = "QUEUED"
    const val PENDING = "PENDING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
}

/** A row is both the offline queue AND the activity history. */
@Entity(tableName = "visits")
data class VisitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val landmarkId: Int,
    val landmarkTitle: String,
    val userLat: Double,
    val userLon: Double,
    val createdAt: Long,
    val status: String = VisitStatus.QUEUED,
    val jobId: Int? = null,
    val distance: Double? = null,
    val error: String? = null
)

@Dao
interface LandmarkDao {
    @Query("SELECT * FROM landmarks WHERE deleted = 0")
    fun observeActive(): Flow<List<LandmarkEntity>>

    @Query("SELECT * FROM landmarks WHERE deleted = 1 ORDER BY title")
    fun observeDeleted(): Flow<List<LandmarkEntity>>

    @Query("SELECT id FROM landmarks WHERE deleted = 1")
    suspend fun deletedIds(): List<Int>

    @Query("SELECT id FROM landmarks")
    suspend fun allIds(): List<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LandmarkEntity>)

    @Query("DELETE FROM landmarks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Int>)

    @Query("UPDATE landmarks SET deleted = :deleted WHERE id = :id")
    suspend fun setDeleted(id: Int, deleted: Boolean)
}

@Dao
interface VisitDao {
    @Query("SELECT * FROM visits ORDER BY createdAt DESC LIMIT 100")
    fun observeRecent(): Flow<List<VisitEntity>>

    @Query("SELECT * FROM visits WHERE status = :status ORDER BY createdAt")
    suspend fun byStatus(status: String): List<VisitEntity>

    @Insert
    suspend fun insert(visit: VisitEntity): Long

    @androidx.room.Update
    suspend fun update(visit: VisitEntity)
}

@Database(entities = [LandmarkEntity::class, VisitEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun landmarks(): LandmarkDao
    abstract fun visits(): VisitDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "landmarks.db").build()
    }
}
