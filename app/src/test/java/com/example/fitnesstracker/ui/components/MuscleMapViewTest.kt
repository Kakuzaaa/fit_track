package com.example.fitnesstracker.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MuscleMapViewTest {

    @Test
    fun parseMuscleGroups_mapsPectoralsToChest() {
        val result = parseMuscleGroups(listOf("Большие грудные мышцы"))
        assertTrue(result.contains(MuscleGroup.CHEST))
    }

    @Test
    fun parseMuscleGroups_distinguishesBicepsAndHamstrings() {
        val resultArms = parseMuscleGroups(listOf("Двуглавая мышца плеча (бицепс)"))
        assertTrue(resultArms.contains(MuscleGroup.BICEPS))
        assertTrue(!resultArms.contains(MuscleGroup.HAMSTRINGS))

        val resultLegs = parseMuscleGroups(listOf("Бицепс бедра"))
        assertTrue(resultLegs.contains(MuscleGroup.HAMSTRINGS))
        assertTrue(!resultLegs.contains(MuscleGroup.BICEPS))
    }

    @Test
    fun parseMuscleGroups_mapsBackAndLats() {
        val result = parseMuscleGroups(listOf("Широчайшие мышцы спины", "Трапециевидные"))
        assertTrue(result.contains(MuscleGroup.LATS))
        assertTrue(result.contains(MuscleGroup.TRAPS))
    }

    @Test
    fun parseMuscleGroups_mapsAbsAndObliques() {
        val result = parseMuscleGroups(listOf("Прямая мышца живота (пресс)", "Косые мышцы"))
        assertTrue(result.contains(MuscleGroup.ABS))
        assertTrue(result.contains(MuscleGroup.OBLIQUES))
    }

    @Test
    fun parseMuscleGroups_extensorsOfSpineAreLowerBackNotLats() {
        val result = parseMuscleGroups(listOf("Разгибатели спины"))
        assertTrue("Разгибатели спины должны подсвечивать поясницу", result.contains(MuscleGroup.LOWER_BACK))
        assertFalse("Разгибатели спины не должны подсвечивать широчайшие", result.contains(MuscleGroup.LATS))
    }

    @Test
    fun parseMuscleGroups_spineAlongMusclesMapToLowerBack() {
        val result = parseMuscleGroups(listOf("Мышцы вдоль позвоночника"))
        assertTrue(result.contains(MuscleGroup.LOWER_BACK))
        assertFalse(result.contains(MuscleGroup.LATS))
    }

    @Test
    fun parseMuscleGroups_posteriorThighIsOnlyHamstrings() {
        val result = parseMuscleGroups(listOf("Задняя поверхность бедра"))
        assertTrue(result.contains(MuscleGroup.HAMSTRINGS))
        assertFalse(result.contains(MuscleGroup.QUADS))
    }

    @Test
    fun parseMuscleGroups_anteriorThighIsQuads() {
        val result = parseMuscleGroups(listOf("Передняя поверхность бедра"))
        assertTrue(result.contains(MuscleGroup.QUADS))
        assertFalse(result.contains(MuscleGroup.HAMSTRINGS))
    }

    @Test
    fun parseMuscleGroups_adductorsAndHipFlexorsAreNotMappedToQuadsOrHamstrings() {
        val adductors = parseMuscleGroups(listOf("Приводящие мышцы бедра"))
        assertFalse(adductors.contains(MuscleGroup.QUADS))
        assertFalse(adductors.contains(MuscleGroup.HAMSTRINGS))

        val hipFlexors = parseMuscleGroups(listOf("Сгибатели бедра"))
        assertFalse(hipFlexors.contains(MuscleGroup.QUADS))
        assertFalse(hipFlexors.contains(MuscleGroup.HAMSTRINGS))
    }
}
