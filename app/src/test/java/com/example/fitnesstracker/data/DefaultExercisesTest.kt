package com.example.fitnesstracker.data

import com.example.fitnesstracker.data.guides.ExerciseGuides
import com.example.fitnesstracker.data.prepopulate.DefaultExercises
import com.example.fitnesstracker.domain.model.ExerciseProgressions
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultExercisesTest {

    @Test
    fun defaultExercises_haveUniqueContiguousIds() {
        val ids = DefaultExercises.all.map { it.id }
        assertEquals("Ожидается 85 предустановленных упражнений", 85, ids.size)
        assertEquals("id должны быть уникальны", ids.size, ids.toSet().size)
        assertEquals("id должны идти от 1 до 85", (1L..85L).toList(), ids.sorted())
        assertEquals(85, DefaultExercises.idToCategory.size)
    }

    @Test
    fun defaultExercises_allDefaultIdsStayBelowCustomFloor() {
        // Пользовательские упражнения начинаются с id 1001 — дефолтные не должны туда попадать.
        assertTrue(DefaultExercises.all.all { it.id in 1L..1000L })
    }

    @Test
    fun guides_coverEveryDefaultExercise() {
        for (exercise in DefaultExercises.all) {
            assertTrue("Нет гайда для id=${exercise.id} (${exercise.name})", ExerciseGuides.hasGuide(exercise.id))
            val guide = ExerciseGuides.guideFor(exercise.id)
            assertNotNull(guide)
            assertEquals(exercise.id, guide!!.exerciseId)
            assertTrue("Пустые шаги в гайде id=${exercise.id}", guide.steps.isNotEmpty())
            assertTrue("Пустые мышцы в гайде id=${exercise.id}", guide.primaryMuscles.isNotEmpty())
        }
    }

    @Test
    fun guides_referencedAnimationsExistInAssets() {
        val candidates = listOf(
            File("src/main/assets/animations"),
            File("app/src/main/assets/animations")
        )
        val animationsDir = candidates.firstOrNull { it.isDirectory }
        assertNotNull("Не найден каталог assets/animations", animationsDir)
        for (exercise in DefaultExercises.all) {
            val asset = ExerciseGuides.guideFor(exercise.id)?.animationAsset ?: continue
            assertTrue(
                "Нет файла анимации $asset для id=${exercise.id}",
                File(animationsDir, asset).isFile
            )
        }
    }

    @Test
    fun progressionChains_onlyReferenceExistingExercises() {
        val ids = DefaultExercises.all.map { it.id }.toSet()
        for (chain in ExerciseProgressions.chains) {
            assertTrue("Пустая цепочка ${chain.title}", chain.orderedIds.isNotEmpty())
            assertTrue(
                "Цепочка ${chain.title} ссылается на несуществующие id",
                chain.orderedIds.all { it in ids }
            )
        }
    }
}
