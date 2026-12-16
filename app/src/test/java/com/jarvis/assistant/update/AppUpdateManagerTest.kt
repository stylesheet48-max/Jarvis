package com.jarvis.assistant.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {
    @Test
    fun acceptsOnlyExactOfficialReleaseAssetUrls() {
        assertTrue(
            AppUpdateManager.isTrustedReleaseAsset(
                "https://github.com/stylesheet48-max/Jarvis/releases/download/v1.8.8/app-release.apk",
                "app-release.apk"
            )
        )
        assertTrue(
            AppUpdateManager.isTrustedReleaseAsset(
                "https://github.com/stylesheet48-max/Jarvis/releases/download/v1.8.8/app-release.apk.sha256",
                "app-release.apk.sha256"
            )
        )
        assertFalse(
            AppUpdateManager.isTrustedReleaseAsset(
                "https://github.com.evil.example/stylesheet48-max/Jarvis/releases/download/v1.8.8/app-release.apk",
                "app-release.apk"
            )
        )
        assertFalse(
            AppUpdateManager.isTrustedReleaseAsset(
                "https://github.com/another-owner/Jarvis/releases/download/v1.8.8/app-release.apk",
                "app-release.apk"
            )
        )
        assertFalse(
            AppUpdateManager.isTrustedReleaseAsset(
                "https://github.com/stylesheet48-max/Jarvis/releases/download/v1.8.8/app-debug.apk",
                "app-release.apk"
            )
        )
    }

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
