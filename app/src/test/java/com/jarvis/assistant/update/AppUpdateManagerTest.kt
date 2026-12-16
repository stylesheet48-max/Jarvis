package com.jarvis.assistant.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {
    @Test
    fun onlyStrictlyNewerSemanticVersionsAreOffered() {
        assertTrue(AppUpdateManager.isRemoteVersionNewer("v1.8.8", "1.8.7"))
        assertTrue(AppUpdateManager.isRemoteVersionNewer("release-2.0.0", "1.9.99"))
        assertFalse(AppUpdateManager.isRemoteVersionNewer("v1.8.7", "1.8.7"))
        assertFalse(AppUpdateManager.isRemoteVersionNewer("v1.8.6", "1.8.7"))
        assertFalse(AppUpdateManager.isRemoteVersionNewer("latest", "1.8.7"))
        assertFalse(AppUpdateManager.isRemoteVersionNewer("unknown", "1.8.7"))
    }
}
