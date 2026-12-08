package xin.coren.studymate.core

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.alibaba.fastjson2.JSON
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import xin.coren.studymate.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class GithubReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val changelog: String,
    val htmlUrl: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String?
)

object GithubReleaseUpdater {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun checkLatestRelease(): GithubReleaseInfo? = withContext(Dispatchers.IO) {
        val apiUrl = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest"
        val request = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "StudyMate-Android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()
        val result = runCatching {
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@use null
                }
                val body = resp.body.string()
                val json = JSON.parseObject(body) ?: return@use null
                val tagName = json.getString("tag_name").orEmpty().trim()
                if (tagName.isBlank()) return@use null
                val versionName = tagName.removePrefix("v").removePrefix("V").trim()
                if (!isNewerVersion(versionName, BuildConfig.VERSION_NAME)) {
                    return@use null
                }
                val assets = json.getJSONArray("assets") ?: return@use null
                var apkUrl = ""
                var apkSize = 0L
                var sha256: String? = null
                for (i in 0 until assets.size) {
                    val asset = assets.getJSONObject(i) ?: continue
                    val name = asset.getString("name").orEmpty()
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkUrl = asset.getString("browser_download_url").orEmpty()
                        apkSize = asset.getLongValue("size")
                        val digest = asset.getString("digest").orEmpty()
                        if (digest.startsWith("sha256:", ignoreCase = true)) {
                            sha256 = digest.substringAfter(":").trim().lowercase()
                        }
                        break
                    }
                }
                if (apkUrl.isBlank()) return@use null
                GithubReleaseInfo(
                    tagName = tagName,
                    versionName = versionName,
                    title = json.getString("name").orEmpty().ifBlank { tagName },
                    changelog = json.getString("body").orEmpty().ifBlank { "包含功能优化与稳定性改进。" },
                    htmlUrl = json.getString("html_url").orEmpty(),
                    apkDownloadUrl = apkUrl,
                    apkSizeBytes = apkSize,
                    expectedSha256 = sha256
                )
            }
        }
        val err = result.exceptionOrNull()
        if (err is CancellationException) throw err
        result.getOrNull()
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        release: GithubReleaseInfo,
        onProgress: (Float) -> Unit
    ) {
        val apkFile = withContext(Dispatchers.IO) {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old ->
                if (old.isFile && old.name.endsWith(".apk")) {
                    old.delete()
                }
            }
            val targetFile = File(updatesDir, "StudyMate-${release.versionName}.apk")
            val request = Request.Builder()
                .url(release.apkDownloadUrl)
                .header("User-Agent", "StudyMate-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()
            val downloadResult = runCatching {
                httpClient.newCall(request).execute().use { resp ->
                    requirePredictable(resp.isSuccessful) { "下载安装包失败 (${resp.code})" }
                    val body = resp.body
                    val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                    val digest = MessageDigest.getInstance("SHA-256")
                    body.byteStream().use { input ->
                        FileOutputStream(targetFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var downloaded = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                downloaded += read
                                if (totalBytes > 0L) {
                                    onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                                }
                            }
                            output.flush()
                        }
                    }
                    val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                    val expected = release.expectedSha256
                    if (!expected.isNullOrBlank()) {
                        requirePredictable(actualSha256.equals(expected, ignoreCase = true)) {
                            "安装包 SHA-256 校验失败，请重试"
                        }
                    }
                    targetFile
                }
            }
            val err = downloadResult.exceptionOrNull()
            if (err is CancellationException) throw err
            downloadResult.getOrThrow()
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }

    fun isNewerVersion(remote: String, current: String): Boolean {
        val remoteParts = parseVersionParts(remote)
        val currentParts = parseVersionParts(current)
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseVersionParts(version: String): List<Int> {
        return version
            .substringBefore("-")
            .split(".")
            .map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }
}
