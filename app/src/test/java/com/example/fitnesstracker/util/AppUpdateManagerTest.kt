package com.example.fitnesstracker.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

    @Test
    fun isNewerVersion_detectsNewPatchVersion() {
        assertTrue(AppUpdateManager.isNewerVersion("1.4.2", "1.4.1"))
        assertTrue(AppUpdateManager.isNewerVersion("v1.4.2", "1.4.1"))
        assertTrue(AppUpdateManager.isNewerVersion("v1.4.2", "v1.4.1"))
    }

    @Test
    fun isNewerVersion_detectsNewMinorAndMajorVersion() {
        assertTrue(AppUpdateManager.isNewerVersion("1.5.0", "1.4.9"))
        assertTrue(AppUpdateManager.isNewerVersion("2.0.0", "1.9.9"))
    }

    @Test
    fun isNewerVersion_handlesDoubleDigitNumbers() {
        assertTrue(AppUpdateManager.isNewerVersion("1.4.10", "1.4.2"))
        assertFalse(AppUpdateManager.isNewerVersion("1.4.2", "1.4.10"))
    }

    @Test
    fun isNewerVersion_returnsFalseForSameOrOlderVersion() {
        assertFalse(AppUpdateManager.isNewerVersion("1.4.1", "1.4.1"))
        assertFalse(AppUpdateManager.isNewerVersion("v1.4.1", "1.4.1"))
        assertFalse(AppUpdateManager.isNewerVersion("1.4.0", "1.4.1"))
        assertFalse(AppUpdateManager.isNewerVersion("1.3.9", "1.4.1"))
    }

    @Test
    fun isNewerVersion_handlesPrereleaseAndVFixtureTags() {
        assertTrue(AppUpdateManager.isNewerVersion("1.6.5-beta", "1.6.4"))
        assertTrue(AppUpdateManager.isNewerVersion("v1.7.0-rc1", "1.6.4"))
        // Пре-релиз той же версии не считается обновлением поверх релиза.
        assertFalse(AppUpdateManager.isNewerVersion("1.6.4-beta", "1.6.4"))
        assertFalse(AppUpdateManager.isNewerVersion("v1.6.5", "1.6.5"))
    }

    @Test
    fun isNewerVersion_handlesGarbageWithoutCrash() {
        assertFalse(AppUpdateManager.isNewerVersion("latest", "1.6.4"))
        assertTrue(AppUpdateManager.isNewerVersion("2.0.0", "unknown"))
        assertFalse(AppUpdateManager.isNewerVersion("", ""))
    }
}
