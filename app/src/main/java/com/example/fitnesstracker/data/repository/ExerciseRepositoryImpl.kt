package com.example.fitnesstracker.data.repository

import com.example.fitnesstracker.data.local.dao.ExerciseDao
import com.example.fitnesstracker.data.local.dao.WorkoutTemplateDao
import com.example.fitnesstracker.data.local.entity.ExerciseEntity
import com.example.fitnesstracker.data.mapper.toDomain
import com.example.fitnesstracker.data.mapper.toEntity
import com.example.fitnesstracker.domain.model.Exercise
import com.example.fitnesstracker.domain.model.ExerciseCategory
import com.example.fitnesstracker.domain.model.TrackingType
import com.example.fitnesstracker.domain.repository.ExerciseRepository
import com.example.fitnesstracker.util.CalorieCalculator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ExerciseRepositoryImpl(
    private val dao: ExerciseDao,
    private val templateDao: WorkoutTemplateDao
) : ExerciseRepository {

    override fun observeExercises(): Flow<List<Exercise>> =
        dao.observeAll().map { list -> list.map { it.toDomain() } }

    override suspend fun getExercise(id: Long): Exercise? =
        dao.getById(id)?.toDomain()

    override suspend fun createCustomExercise(
        name: String,
        category: ExerciseCategory,
        gripType: String?,
        trackingType: TrackingType
    ): Long {
        // Пользовательские упражнения получают id начиная с 1001, чтобы будущие
        // предустановленные упражнения (id 1..1000) никогда не конфликтовали с ними.
        val nextId = maxOf(dao.maxId() ?: 0L, CUSTOM_ID_FLOOR) + 1L
        val entity = ExerciseEntity(
            id = nextId,
            name = name.trim(),
            category = category,
            gripType = gripType?.trim()?.takeIf { it.isNotEmpty() },
            trackingType = trackingType,
            baseMetOrKcalFactor = CalorieCalculator.defaultKcalFactor(trackingType),
            isCustom = true
        )
        dao.insert(entity)
        return nextId
    }

    override suspend fun updateCustomExercise(exercise: Exercise) {
        if (!exercise.isCustom) return
        dao.update(exercise.toEntity())
    }

    override suspend fun deleteCustomExercise(exercise: Exercise) {
        if (!exercise.isCustom) return
        // Убираем пункты шаблонов, ссылающиеся на упражнение, затем удаляем само упражнение
        // (его записи удаляются каскадом по внешнему ключу).
        templateDao.deleteItemsByExerciseId(exercise.id)
        dao.delete(exercise.toEntity())
    }

    private companion object {
        const val CUSTOM_ID_FLOOR = 1000L
    }
}
