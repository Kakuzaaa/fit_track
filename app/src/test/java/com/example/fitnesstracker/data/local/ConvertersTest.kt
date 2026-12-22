package com.example.fitnesstracker.data.local

import com.example.fitnesstracker.domain.model.ExerciseCategory
import com.example.fitnesstracker.domain.model.TrackingType
import org.junit.Assert.assertEquals
import org.junit.Test

class ConvertersTest {

    private val converters = Converters()

    @Test
    fun categories_roundTripEveryValue() {
        for (category in ExerciseCategory.entries) {
            val ordinal = converters.categoryToOrdinal(category)
            assertEquals(category, converters.ordinalToCategory(ordinal))
        }
    }

    @Test
    fun trackingTypes_roundTripEveryValue() {
        for (type in TrackingType.entries) {
            val ordinal = converters.trackingTypeToOrdinal(type)
            assertEquals(type, converters.ordinalToTrackingType(ordinal))
        }
    }

    @Test
    fun unknownOrdinals_fallBackInsteadOfCrashing() {
        assertEquals(ExerciseCategory.BODYWEIGHT, converters.ordinalToCategory(-1))
        assertEquals(ExerciseCategory.BODYWEIGHT, converters.ordinalToCategory(99))
        assertEquals(TrackingType.REPS, converters.ordinalToTrackingType(-5))
        assertEquals(TrackingType.REPS, converters.ordinalToTrackingType(42))
    }

    @Test
    fun enumOrderIsStableForExistingRoomData() {
        // Порядок ordinal-ов зафиксирован миграцией: новые значения можно добавлять только в конец.
        assertEquals(
            listOf("BODYWEIGHT", "PULL_UP_BAR", "DUMBBELLS", "ABS", "CARDIO", "BARBELL"),
            ExerciseCategory.entries.map { it.name }
        )
        assertEquals(
            listOf("REPS", "REPS_WEIGHT", "CARDIO_SPEED", "DURATION"),
            TrackingType.entries.map { it.name }
        )
    }
}
