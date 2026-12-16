package com.jarvis.assistant.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jarvis.assistant.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object AppUpdateManager {

    private const val TAG = "AppUpdateManager"
    const val GITHUB_OWNER = "stylesheet48-max"
    const val GITHUB_REPO = "Jarvis"
    private const val RELEASES_API_URL = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    data class UpdateInfo(
        val tagName: String,
        val downloadUrl: String,
        val releaseNotes: String,
        val sizeBytes: Long,
        val publishedAt: String,
        val sha256Url: String,
        val isNewer: Boolean
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun checkForUpdate(
        scope: CoroutineScope,
        onResult: (Result<UpdateInfo?>) -> Unit
    ) {
        scope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(RELEASES_API_URL)
                    .header("Accept", "application/vnd.github.v3+json")
                    .header("User-Agent", "JARVIS-Assistant-Updater")
                    .build()

                val response = httpClient.newCall(request).execute()
                if (!response.isSuccessful) {
                    val code = response.code
                    if (code == 404) {
                        // No release published yet
                        withContext(Dispatchers.Main) { onResult(Result.success(null)) }
                        return@launch
                    }
                    throw IllegalStateException("GitHub API returned error HTTP $code")
                }

                val bodyStr = response.body?.string().orEmpty()
                val json = JsonParser.parseString(bodyStr).asJsonObject

                val tagName = json.get("tag_name")?.asString.orEmpty()
                val releaseNotes = json.get("body")?.asString.orEmpty()
                val publishedAt = json.get("published_at")?.asString.orEmpty()

                var apkDownloadUrl = ""
                var sha256DownloadUrl = ""
                var apkSizeBytes = 0L

                val assetsArray = json.getAsJsonArray("assets")
                if (assetsArray != null) {
                    for (assetElement in assetsArray) {
                        val assetObj = assetElement.asJsonObject
                        val name = assetObj.get("name")?.asString.orEmpty()
                        if (name.equals("app-release.apk", ignoreCase = true)) {
                            apkDownloadUrl = assetObj.get("browser_download_url")?.asString.orEmpty()
                            apkSizeBytes = assetObj.get("size")?.asLong ?: 0L
                        } else if (name.equals("app-release.apk.sha256", ignoreCase = true)) {
                            sha256DownloadUrl = assetObj.get("browser_download_url")?.asString.orEmpty()
                        }
                    }
                }

                // Only signed production APKs are eligible for in-app updates. Debug APKs
                // must never be offered as production OTA packages.
                if (!isTrustedReleaseAsset(apkDownloadUrl, "app-release.apk") ||
                    !isTrustedReleaseAsset(sha256DownloadUrl, "app-release.apk.sha256")) {
                    withContext(Dispatchers.Main) { onResult(Result.success(null)) }
                    return@launch
                }
                val isNewer = isRemoteVersionNewer(tagName, BuildConfig.VERSION_NAME)

                val updateInfo = UpdateInfo(
                    tagName = tagName,
                    downloadUrl = apkDownloadUrl,
                    releaseNotes = releaseNotes,
                    sizeBytes = apkSizeBytes,
                    publishedAt = publishedAt,
                    sha256Url = sha256DownloadUrl,
                    isNewer = isNewer
                )

                withContext(Dispatchers.Main) {
                    onResult(Result.success(updateInfo))
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to check update: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    onResult(Result.failure(e))
                }
            }
        }
    }

    internal fun isTrustedReleaseAsset(url: String, expectedFileName: String): Boolean {
        return runCatching {
            val uri = Uri.parse(url)
            uri.scheme.equals("https", ignoreCase = true) &&
                uri.host.equals("github.com", ignoreCase = true) &&
                uri.path.orEmpty().startsWith("/$GITHUB_OWNER/$GITHUB_REPO/releases/download/") &&
                uri.lastPathSegment == expectedFileName
        }.getOrDefault(false)
    }

    internal fun isRemoteVersionNewer(remoteTag: String, installedVersion: String): Boolean {
        fun components(value: String): List<Int>? {
            val match = Regex("""(?:^|[^0-9])(\d+(?:\.\d+){1,3})(?:$|[^0-9])""").find(value) ?: return null
            return match.groupValues[1].split(".").mapNotNull { it.toIntOrNull() }
                .takeIf { it.isNotEmpty() }
        }
        val remote = components(remoteTag) ?: return false
        val installed = components(installedVersion) ?: return false
        for (index in 0 until maxOf(remote.size, installed.size)) {
            val left = remote.getOrElse(index) { 0 }
            val right = installed.getOrElse(index) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun requestInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    fun downloadAndInstall(
        context: Context,
        scope: CoroutineScope,
        downloadUrl: String,
        sha256Url: String,
        onProgress: (Int) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!isTrustedReleaseAsset(downloadUrl, "app-release.apk") ||
            !isTrustedReleaseAsset(sha256Url, "app-release.apk.sha256")) {
            onError("Update blocked: the APK or checksum URL is not an official JARVIS GitHub release asset.")
            return
        }
        if (!canRequestPackageInstalls(context)) {
            requestInstallPermission(context)
            onError("Please allow 'Install unknown apps' permission for JARVIS and tap Update again.")
            return
        }

        scope.launch(Dispatchers.IO) {
            try {
                val targetDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.cacheDir
                val targetFile = File(targetDir, "jarvis-update.apk")
                if (targetFile.exists()) {
                    targetFile.delete()
                }

                val checksumRequest = Request.Builder()
                    .url(sha256Url)
                    .header("User-Agent", "JARVIS-Assistant-Updater")
                    .build()
                val checksumResponse = httpClient.newCall(checksumRequest).execute()
                if (!checksumResponse.isSuccessful) throw IllegalStateException("Could not verify release checksum")
                val expectedSha256 = checksumResponse.body?.string()?.trim()?.substringBefore(" ")?.lowercase().orEmpty()
                if (!expectedSha256.matches(Regex("[a-f0-9]{64}"))) throw IllegalStateException("Release checksum is missing or invalid")

                val request = Request.Builder()
                    .url(downloadUrl)
                    .header("User-Agent", "JARVIS-Assistant-Updater")
                    .build()

                val response = httpClient.newCall(request).execute()
                if (!response.isSuccessful) {
                    throw IllegalStateException("Download failed with HTTP ${response.code}")
                }

                val responseBody = response.body ?: throw IllegalStateException("Empty response body")
                val totalBytes = responseBody.contentLength()

                val digest = java.security.MessageDigest.getInstance("SHA-256")
                responseBody.byteStream().use { inputStream ->
                    FileOutputStream(targetFile).use { outputStream ->
                        val buffer = ByteArray(16 * 1024)
                        var bytesRead: Int
                        var downloadedBytes: Long = 0
                        var lastProgress = 0

                        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                            digest.update(buffer, 0, bytesRead)
                            outputStream.write(buffer, 0, bytesRead)
                            downloadedBytes += bytesRead
                            if (totalBytes > 0) {
                                val progress = ((downloadedBytes * 100) / totalBytes).toInt()
                                if (progress != lastProgress) {
                                    lastProgress = progress
                                    withContext(Dispatchers.Main) {
                                        onProgress(progress)
                                    }
                                }
                            }
                        }
                        outputStream.flush()
                    }
                }

                val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                if (actualSha256 != expectedSha256) {
                    targetFile.delete()
                    throw SecurityException("Downloaded APK checksum verification failed. The file was deleted.")
                }

                withContext(Dispatchers.Main) {
                    onProgress(100)
                    launchPackageInstaller(context, targetFile)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Download error: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    onError(e.message ?: "Download failed")
                }
            }
        }
    }

    private fun launchPackageInstaller(context: Context, apkFile: File) {
        try {
            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            Log.i(TAG, "Launched package installer for: ${apkFile.absolutePath}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch package installer: ${e.message}", e)
        }
    }
}
