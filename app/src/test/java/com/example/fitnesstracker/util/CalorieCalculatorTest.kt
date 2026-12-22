package com.example.fitnesstracker.util

import com.example.fitnesstracker.domain.model.TrackingType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalorieCalculatorTest {

    @Test
    fun metForSpeed_anchorPointsMatchTable() {
        assertEquals(3.0, CalorieCalculator.metForSpeed(4.0), 0.0001)
        assertEquals(4.3, CalorieCalculator.metForSpeed(6.0), 0.0001)
        assertEquals(8.3, CalorieCalculator.metForSpeed(8.0), 0.0001)
        assertEquals(9.8, CalorieCalculator.metForSpeed(10.0), 0.0001)
        assertEquals(11.5, CalorieCalculator.metForSpeed(12.0), 0.0001)
    }

    @Test
    fun metForSpeed_interpolatesLinearlyBetweenAnchors() {
        // 4 км/ч -> 3.0, 5.5 км/ч -> 3.8; на 5.0 км/ч: 3.0 + 0.8 * (1.0 / 1.5)
        assertEquals(3.0 + 0.8 * (1.0 / 1.5), CalorieCalculator.metForSpeed(5.0), 0.0001)
        // 10 км/ч -> 9.8, 12 км/ч -> 11.5; на 11 км/ч ровно середина
        assertEquals(10.65, CalorieCalculator.metForSpeed(11.0), 0.0001)
    }

    @Test
    fun metForSpeed_clampsOutsideTableAndHandlesNaN() {
        assertEquals(2.0, CalorieCalculator.metForSpeed(0.0), 0.0001)
        assertEquals(2.0, CalorieCalculator.metForSpeed(-5.0), 0.0001)
        assertEquals(15.0, CalorieCalculator.metForSpeed(30.0), 0.0001)
        assertEquals(2.0, CalorieCalculator.metForSpeed(Double.NaN), 0.0001)
    }

    @Test
    fun cardioKcal_matchesReferenceValues() {
        // Бег 10 км/ч: 9.8 MET * 75 кг * 0.5 ч = 367.5 -> 368
        assertEquals(368, CalorieCalculator.cardioKcal(75.0, 30.0, 10.0))
        // 1 час бега 10 км/ч: 735
        assertEquals(735, CalorieCalculator.cardioKcal(75.0, 60.0, 10.0))
        // Ходьба 5.5 км/ч 30 мин: 3.8 * 75 * 0.5 = 142.5 -> 143
        assertEquals(143, CalorieCalculator.cardioKcal(75.0, 30.0, 5.5))
    }

    @Test
    fun cardioKcal_guardsInvalidInputs() {
        assertEquals(0, CalorieCalculator.cardioKcal(75.0, 0.0, 10.0))
        assertEquals(0, CalorieCalculator.cardioKcal(75.0, -10.0, 10.0))
        assertEquals(0, CalorieCalculator.cardioKcal(75.0, 30.0, 0.0))
        assertEquals(0, CalorieCalculator.cardioKcal(75.0, 30.0, -5.0))
        assertEquals(0, CalorieCalculator.cardioKcal(0.0, 30.0, 10.0))
        assertEquals(0, CalorieCalculator.cardioKcal(-75.0, 30.0, 10.0))
        assertEquals(0, CalorieCalculator.cardioKcal(Double.NaN, 30.0, 10.0))
        assertEquals(0, CalorieCalculator.cardioKcal(75.0, Double.NaN, 10.0))
        assertEquals(0, CalorieCalculator.cardioKcal(75.0, 30.0, Double.NaN))
        assertEquals(0, CalorieCalculator.cardioKcal(75.0, Double.POSITIVE_INFINITY, 10.0))
    }

    @Test
    fun minutesFromDistance_calculatesTimeAndGuardsBadValues() {
        assertEquals(30.0, CalorieCalculator.minutesFromDistance(5.0, 10.0), 0.0001)
        assertEquals(0.0, CalorieCalculator.minutesFromDistance(0.0, 10.0), 0.0001)
        assertEquals(0.0, CalorieCalculator.minutesFromDistance(5.0, 0.0), 0.0001)
        assertEquals(0.0, CalorieCalculator.minutesFromDistance(Double.NaN, 10.0), 0.0001)
        assertEquals(0.0, CalorieCalculator.minutesFromDistance(5.0, Double.POSITIVE_INFINITY), 0.0001)
    }

    @Test
    fun repsKcal_bodyweightFormula() {
        // 75 кг, 10 отжиманий (0.40) = 4 ккал
        assertEquals(4, CalorieCalculator.repsKcal(75.0, 10, 0.40))
        // 60 кг: 0.40 * (60/75) * 10 = 3.2 -> 3
        assertEquals(3, CalorieCalculator.repsKcal(60.0, 10, 0.40))
        assertEquals(0, CalorieCalculator.repsKcal(75.0, 0, 0.40))
        assertEquals(0, CalorieCalculator.repsKcal(75.0, -5, 0.40))
        assertEquals(0, CalorieCalculator.repsKcal(0.0, 10, 0.40))
        assertEquals(0, CalorieCalculator.repsKcal(Double.NaN, 10, 0.40))
    }

    @Test
    fun repsKcal_extraWeightAddsSmallAmountAndIgnoresInvalidWeight() {
        // (0.30 * 1 + 0.005 * 8) * 10 = 3.4 -> 3
        assertEquals(3, CalorieCalculator.repsKcal(75.0, 10, 0.30, 8f))
        // (0.30 * 1 + 0.005 * 10) * 10 = 3.5 -> 4
        assertEquals(4, CalorieCalculator.repsKcal(75.0, 10, 0.30, 10f))
        // Отрицательный/NaN вес не увеличивает расход
        assertEquals(3, CalorieCalculator.repsKcal(75.0, 10, 0.30, -20f))
        assertEquals(3, CalorieCalculator.repsKcal(75.0, 10, 0.30, Float.NaN))
    }

    @Test
    fun staticHoldKcal_formulaAndGuards() {
        // 3.8 * 75 * (1/60) = 4.75 -> 5
        assertEquals(5, CalorieCalculator.staticHoldKcal(75.0, 1.0))
        // 4.0 * 75 * 1.5/60 = 7.5 -> 8
        assertEquals(8, CalorieCalculator.staticHoldKcal(75.0, 1.5, 4.0))
        assertEquals(0, CalorieCalculator.staticHoldKcal(75.0, 0.0))
        assertEquals(0, CalorieCalculator.staticHoldKcal(0.0, 1.0))
        assertEquals(0, CalorieCalculator.staticHoldKcal(75.0, Double.NaN))
        assertEquals(0, CalorieCalculator.staticHoldKcal(75.0, 1.0, Double.NaN))
    }

    @Test
    fun defaultKcalFactor_matchesDocumentedValues() {
        assertEquals(0.35, CalorieCalculator.defaultKcalFactor(TrackingType.REPS), 0.0001)
        assertEquals(0.30, CalorieCalculator.defaultKcalFactor(TrackingType.REPS_WEIGHT), 0.0001)
        assertEquals(3.8, CalorieCalculator.defaultKcalFactor(TrackingType.DURATION), 0.0001)
        assertEquals(0.0, CalorieCalculator.defaultKcalFactor(TrackingType.CARDIO_SPEED), 0.0001)
    }

    @Test
    fun allCalculations_returnFiniteValuesForExtremeInputs() {
        val values = listOf(0.0, 1e-9, 1.0, 75.0, 250.0, Double.MAX_VALUE, Double.NaN, Double.POSITIVE_INFINITY)
        for (weight in values) {
            for (duration in listOf(0.0, 30.0, Double.NaN)) {
                val cardio = CalorieCalculator.cardioKcal(weight, duration, 10.0)
                val hold = CalorieCalculator.staticHoldKcal(weight, duration)
                assertTrue(cardio >= 0)
                assertTrue(hold >= 0)
            }
        }
    }
}
