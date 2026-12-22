package com.example.fitnesstracker.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.fitnesstracker.data.local.entity.WorkoutTemplateEntity
import com.example.fitnesstracker.data.local.entity.WorkoutTemplateItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WorkoutTemplateDao {

    @Query("SELECT * FROM workout_templates ORDER BY isDefault DESC, id ASC")
    fun observeAllTemplates(): Flow<List<WorkoutTemplateEntity>>

    @Query("SELECT * FROM workout_template_items ORDER BY templateId ASC, orderIndex ASC")
    fun observeAllItems(): Flow<List<WorkoutTemplateItemEntity>>

    @Query("SELECT * FROM workout_templates WHERE id = :id")
    suspend fun getTemplateById(id: Long): WorkoutTemplateEntity?

    @Query("SELECT COUNT(*) FROM workout_templates")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTemplate(template: WorkoutTemplateEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<WorkoutTemplateItemEntity>)

    @Query("DELETE FROM workout_templates WHERE id = :id")
    suspend fun deleteTemplateById(id: Long)

    @Query("DELETE FROM workout_template_items WHERE templateId = :templateId")
    suspend fun deleteItemsForTemplate(templateId: Long)

    @Query("DELETE FROM workout_template_items WHERE exerciseId = :exerciseId")
    suspend fun deleteItemsByExerciseId(exerciseId: Long)

    /** Создание шаблона вместе с пунктами (используется при предзаполнении БД). */
    @Transaction
    suspend fun insertTemplateWithItems(
        template: WorkoutTemplateEntity,
        items: List<WorkoutTemplateItemEntity>
    ): Long {
        val templateId = insertTemplate(template)
        val itemsWithId = items.map { it.copy(templateId = templateId) }
        insertItems(itemsWithId)
        return templateId
    }

    /**
     * Создание или полная замена шаблона и его пунктов в одной транзакции.
     * Пункты всегда пересоздаются (id = 0), чтобы не конфликтовать с удалёнными строками.
     */
    @Transaction
    suspend fun saveTemplateWithItems(
        template: WorkoutTemplateEntity,
        items: List<WorkoutTemplateItemEntity>
    ): Long {
        val templateId = insertTemplate(template)
        deleteItemsForTemplate(templateId)
        insertItems(items.map { it.copy(id = 0, templateId = templateId) })
        return templateId
    }
}
