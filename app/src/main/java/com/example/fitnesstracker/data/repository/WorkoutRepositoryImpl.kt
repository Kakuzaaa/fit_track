package com.example.fitnesstracker.data.repository

import com.example.fitnesstracker.data.local.dao.ExerciseDao
import com.example.fitnesstracker.data.local.dao.WorkoutLogDao
import com.example.fitnesstracker.data.local.dao.WorkoutTemplateDao
import com.example.fitnesstracker.data.local.entity.WorkoutTemplateEntity
import com.example.fitnesstracker.data.local.entity.WorkoutTemplateItemEntity
import com.example.fitnesstracker.data.mapper.toDomain
import com.example.fitnesstracker.data.mapper.toEntity
import com.example.fitnesstracker.domain.model.BestExerciseStats
import com.example.fitnesstracker.domain.model.DayStats
import com.example.fitnesstracker.domain.model.WorkoutLog
import com.example.fitnesstracker.domain.model.WorkoutTemplate
import com.example.fitnesstracker.domain.model.WorkoutTemplateItem
import com.example.fitnesstracker.domain.repository.WorkoutRepository
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class WorkoutRepositoryImpl(
    private val dao: WorkoutLogDao,
    private val templateDao: WorkoutTemplateDao,
    private val exerciseDao: ExerciseDao
) : WorkoutRepository {

    override fun observeLogsForDay(dateEpochDay: Long): Flow<List<WorkoutLog>> =
        dao.observeLogsForDay(dateEpochDay).map { list -> list.map { it.toDomain() } }

    override fun observeLogsForExercise(exerciseId: Long): Flow<List<WorkoutLog>> =
        dao.observeLogsForExercise(exerciseId).map { list -> list.map { it.toDomain() } }

    override suspend fun getLogsForExercise(exerciseId: Long): List<WorkoutLog> =
        dao.getLogsForExercise(exerciseId).map { it.toDomain() }

    override fun observeDayStats(): Flow<List<DayStats>> =
        dao.observeDayStats().map { list -> list.map { it.toDomain() } }

    override suspend fun getBestStats(): List<BestExerciseStats> =
        dao.getBestStats().map { it.toDomain() }

    override suspend fun getAllLogs(): List<WorkoutLog> =
        dao.getAllLogs().map { it.toDomain() }

    override fun observeAllLogs(): Flow<List<WorkoutLog>> =
        dao.observeAllLogs().map { list -> list.map { it.toDomain() } }

    override suspend fun getLastUsedWeight(exerciseId: Long): Float? =
        dao.getLastUsedWeight(exerciseId)

    override suspend fun insert(log: WorkoutLog): Long =
        dao.insert(log.toEntity())

    override suspend fun insertAll(logs: List<WorkoutLog>): List<Long> =
        dao.insertAll(logs.map { it.toEntity() })

    override suspend fun update(log: WorkoutLog) {
        dao.update(log.toEntity())
    }

    override suspend fun delete(log: WorkoutLog) {
        dao.delete(log.toEntity())
    }

    override suspend fun clearAllLogs() {
        dao.clearAll()
    }

    // ── Шаблоны тренировок ──────────────────────────────────────

    override fun observeTemplates(): Flow<List<WorkoutTemplate>> = combine(
        templateDao.observeAllTemplates(),
        templateDao.observeAllItems(),
        exerciseDao.observeAll()
    ) { templates, items, exercises ->
        val namesById = exercises.associate { it.id to it.toDomain().displayName }
        val itemsByTemplate = items.groupBy { it.templateId }
        templates.map { entity ->
            val templateItems = itemsByTemplate[entity.id].orEmpty().map { item ->
                WorkoutTemplateItem(
                    id = item.id,
                    templateId = item.templateId,
                    exerciseId = item.exerciseId,
                    exerciseName = namesById[item.exerciseId] ?: "Упражнение #${item.exerciseId}",
                    orderIndex = item.orderIndex,
                    targetSets = item.targetSets,
                    targetReps = item.targetReps,
                    targetWeightKg = item.targetWeightKg,
                    targetDurationMinutes = item.targetDurationMinutes
                )
            }
            WorkoutTemplate(
                id = entity.id,
                title = entity.title,
                description = entity.description,
                iconName = entity.iconName,
                isDefault = entity.isDefault,
                items = templateItems
            )
        }
    }

    override suspend fun saveTemplate(template: WorkoutTemplate): Long {
        val existing = template.id.takeIf { it != 0L }?.let { templateDao.getTemplateById(it) }
        val entity = WorkoutTemplateEntity(
            id = template.id,
            title = template.title.trim(),
            description = template.description.trim(),
            iconName = template.iconName,
            isDefault = template.isDefault,
            createdAtEpochDay = existing?.createdAtEpochDay ?: LocalDate.now().toEpochDay()
        )
        val items = template.items.mapIndexed { index, item ->
            WorkoutTemplateItemEntity(
                id = 0L,
                templateId = template.id,
                exerciseId = item.exerciseId,
                orderIndex = index,
                targetSets = item.targetSets,
                targetReps = item.targetReps,
                targetWeightKg = item.targetWeightKg,
                targetDurationMinutes = item.targetDurationMinutes
            )
        }
        return templateDao.saveTemplateWithItems(entity, items)
    }

    override suspend fun deleteTemplate(id: Long) {
        templateDao.deleteTemplateById(id)
    }
}
