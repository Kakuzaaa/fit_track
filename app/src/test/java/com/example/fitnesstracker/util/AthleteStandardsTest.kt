package com.example.fitnesstracker.util

import com.example.fitnesstracker.data.prepopulate.DefaultExercises
import com.example.fitnesstracker.domain.model.TrackingType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AthleteStandardsTest {

    private val exercisesById = DefaultExercises.all.associateBy { it.id }

    @Test
    fun standards_onlyReferenceExistingExercises() {
        val withStandards = DefaultExercises.all.filter { AthleteStandards.hasStandard(it.id) }
        assertTrue("Ожидаем нормативы хотя бы для 30 упражнений", withStandards.size >= 30)
        assertEquals(36, withStandards.size)
        for (exercise in withStandards) {
            assertNotNull(exercisesById[exercise.id])
        }
    }

    @Test
    fun standards_inSecondsMatchesTrackingTypeForEveryExercise() {
        // Ключевая инварианта: статика (DURATION) измеряется в секундах, остальные — в повторах.
        for (exercise in DefaultExercises.all) {
            val timed = AthleteStandards.isTimedExercise(exercise.id) ?: continue
            assertEquals(
                "Несоответствие единиц норматива для id=${exercise.id} (${exercise.name})",
                exercise.trackingType == TrackingType.DURATION,
                timed
            )
        }
    }

    @Test
    fun standards_healthyBackIdsPointToCorrectExercises() {
        // id 44..49: мостик, супермен, лодочка, боковая планка, гиперэкстензия, мёртвый жук
        val expected = mapOf(
            44L to ("Ягодичный мостик" to 20f),
            45L to ("«Супермен»" to 25f),
            46L to ("Лодочка" to 30f),
            47L to ("Боковая планка" to 40f),
            48L to ("Гиперэкстензия на полу" to 25f),
            49L to ("«Мёртвый жук»" to 20f)
        )
        for ((id, pair) in expected) {
            val (name, firstThreshold) = pair
            val exercise = exercisesById.getValue(id)
            assertEquals(name, exercise.name)
            assertEquals(exercise.trackingType == TrackingType.DURATION, AthleteStandards.isTimedExercise(id))

            assertEquals(AthleteLevel.NEWBIE, AthleteStandards.levelFor(id, 1f))
            assertEquals(AthleteLevel.AVERAGE, AthleteStandards.levelFor(id, firstThreshold))
            assertEquals(AthleteLevel.ELITE, AthleteStandards.levelFor(id, 10_000f))
        }
    }

    @Test
    fun levelFor_returnsNullForUnknownExerciseOrNonPositiveValue() {
        assertNull(AthleteStandards.levelFor(9999L, 50f))
        assertNull(AthleteStandards.levelFor(24L, 0f))
        assertNull(AthleteStandards.levelFor(24L, -10f))
        assertNull(AthleteStandards.levelFor(24L, Float.NaN))
    }

    @Test
    fun levelFor_plankUsesSeconds() {
        assertEquals(AthleteLevel.NEWBIE, AthleteStandards.levelFor(24L, 59f))
        assertEquals(AthleteLevel.AVERAGE, AthleteStandards.levelFor(24L, 60f))
        assertEquals(AthleteLevel.ADVANCED, AthleteStandards.levelFor(24L, 120f))
        assertEquals(AthleteLevel.ELITE, AthleteStandards.levelFor(24L, 210f))
    }
}
