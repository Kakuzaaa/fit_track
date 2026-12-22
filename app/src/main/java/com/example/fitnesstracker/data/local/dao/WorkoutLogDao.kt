package com.example.fitnesstracker.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.fitnesstracker.data.local.entity.WorkoutLogEntity
import kotlinx.coroutines.flow.Flow

/**
 * POJO для агрегированной статистики за день (результат GROUP BY-запроса).
 */
data class DayStatsRow(
    val dateEpochDay: Long,
    val totalCalories: Int,
    val totalReps: Int,
    val entries: Int
)

/**
 * POJO: лучший результат по каждому упражнению за всю историю (нормативы).
 */
data class BestStatsRow(
    val exerciseId: Long,
    val bestReps: Int,
    val bestSeconds: Int,
    val bestWeightKg: Float? = null
)

@Dao
interface WorkoutLogDao {

    @Query("SELECT * FROM workout_logs WHERE dateEpochDay = :dateEpochDay ORDER BY timestamp DESC")
    fun observeLogsForDay(dateEpochDay: Long): Flow<List<WorkoutLogEntity>>

    @Query("SELECT * FROM workout_logs WHERE exerciseId = :exerciseId ORDER BY timestamp ASC")
    fun observeLogsForExercise(exerciseId: Long): Flow<List<WorkoutLogEntity>>

    @Query("SELECT * FROM workout_logs WHERE exerciseId = :exerciseId ORDER BY timestamp ASC")
    suspend fun getLogsForExercise(exerciseId: Long): List<WorkoutLogEntity>

    @Query(
        "SELECT dateEpochDay, SUM(caloriesBurned) AS totalCalories, " +
            "COALESCE(SUM(reps), 0) AS totalReps, COUNT(*) AS entries " +
            "FROM workout_logs GROUP BY dateEpochDay ORDER BY dateEpochDay DESC"
    )
    fun observeDayStats(): Flow<List<DayStatsRow>>

    @Query(
        "SELECT exerciseId, MAX(COALESCE(reps, 0)) AS bestReps, " +
            "CAST(MAX(COALESCE(durationMinutes, 0)) * 60 AS INTEGER) AS bestSeconds, " +
            "MAX(weightKg) AS bestWeightKg " +
            "FROM workout_logs GROUP BY exerciseId"
    )
    suspend fun getBestStats(): List<BestStatsRow>

    @Query("SELECT * FROM workout_logs ORDER BY timestamp DESC")
    suspend fun getAllLogs(): List<WorkoutLogEntity>

    @Query("SELECT * FROM workout_logs ORDER BY dateEpochDay DESC, timestamp DESC")
    fun observeAllLogs(): Flow<List<WorkoutLogEntity>>

    @Query(
        "SELECT weightKg FROM workout_logs WHERE exerciseId = :exerciseId AND weightKg IS NOT NULL " +
            "ORDER BY timestamp DESC LIMIT 1"
    )
    suspend fun getLastUsedWeight(exerciseId: Long): Float?

    @Insert
    suspend fun insert(log: WorkoutLogEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(logs: List<WorkoutLogEntity>): List<Long>

    @Update
    suspend fun update(log: WorkoutLogEntity)

    @Delete
    suspend fun delete(log: WorkoutLogEntity)

    @Query("DELETE FROM workout_logs")
    suspend fun clearAll()
}
