package com.example.fitnesstracker.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.fitnesstracker.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val changelog: String,
    val downloadUrl: String,
    val apkSize: Long,
    /** SHA-256 (hex) APK из поля digest GitHub API, если сервер его отдал. */
    val apkDigest: String? = null
)

sealed interface UpdateUiState {
    object Idle : UpdateUiState
    object Checking : UpdateUiState
    data class UpToDate(val currentVersion: String) : UpdateUiState
    data class Available(val release: ReleaseInfo, val currentVersion: String) : UpdateUiState
    data class Downloading(val progressPercent: Int, val downloadedMb: Float, val totalMb: Float) : UpdateUiState
    data class ReadyToInstall(val release: ReleaseInfo, val apkFile: File) : UpdateUiState
    data class Error(val message: String, val release: ReleaseInfo? = null) : UpdateUiState
}

/**
 * Проверка обновлений на GitHub и загрузка APK.
 *
 * Гарантии:
 *  - временный файл свой у каждого релиза (нельзя дописать байты нового релиза к старому);
 *  - одновременно идёт только одна загрузка (Mutex);
 *  - при докачке проверяется Content-Range;
 *  - после загрузки проверяются размер, SHA-256 (если GitHub его отдал) и подпись APK
 *    тем же сертификатом, что и установленное приложение;
 *  - загрузку можно отменить, ретраятся только временные сетевые ошибки.
 */
class AppUpdateManager(context: Context) {

    private val context: Context = context.applicationContext

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private val downloadMutex = Mutex()
    private val cancelRequested = AtomicBoolean(false)

    @Volatile
    private var lastCurrentVersion: String? = null

    fun getCurrentVersionName(): String = BuildConfig.VERSION_NAME

    suspend fun checkForUpdates(): UpdateUiState = withContext(Dispatchers.IO) {
        _state.value = UpdateUiState.Checking
        var conn: HttpURLConnection? = null
        try {
            val url = URL(LATEST_RELEASE_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Accept", "application/vnd.github.v3+json")
                setRequestProperty("User-Agent", userAgent())
                setRequestProperty("Connection", "close")
            }
            if (conn.responseCode != 200) {
                val err = "Ошибка проверки обновлений (код ${conn.responseCode})"
                val newState = UpdateUiState.Error(err)
                _state.value = newState
                return@withContext newState
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tagName = json.getString("tag_name")
            val name = json.optString("name", tagName)
            val releaseNotes = json.optString("body", "")
            val assets = json.optJSONArray("assets")

            var downloadUrl: String? = null
            var apkSize = 0L
            var apkDigest: String? = null

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val assetName = asset.optString("name", "")
                    if (assetName.endsWith(".apk", ignoreCase = true)) {
                        downloadUrl = asset.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                        apkSize = asset.optLong("size", 0L)
                        apkDigest = asset.optString("digest", "")
                            .takeIf { it.startsWith("sha256:", ignoreCase = true) }
                            ?.substringAfter(':')
                            ?.trim()
                            ?.lowercase()
                            ?.takeIf { it.length == 64 }
                        break
                    }
                }
            }

            if (downloadUrl == null) {
                val newState = UpdateUiState.Error("В последнем релизе не найден файл APK")
                _state.value = newState
                return@withContext newState
            }

            val currentVer = getCurrentVersionName()
            lastCurrentVersion = currentVer
            val releaseInfo = ReleaseInfo(
                tagName = tagName,
                versionName = tagName.removePrefix("v").removePrefix("V").trim(),
                title = name,
                changelog = releaseNotes,
                downloadUrl = downloadUrl,
                apkSize = apkSize,
                apkDigest = apkDigest
            )

            val isNewer = isNewerVersion(releaseInfo.versionName, currentVer)
            val newState = if (isNewer) {
                val targetFile = apkFileFor(releaseInfo)
                if (isValidApk(targetFile, releaseInfo)) {
                    UpdateUiState.ReadyToInstall(releaseInfo, targetFile)
                } else {
                    if (targetFile.exists()) targetFile.delete()
                    UpdateUiState.Available(releaseInfo, currentVer)
                }
            } else {
                UpdateUiState.UpToDate(currentVer)
            }
            _state.value = newState
            newState
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = if (e is UnknownHostException) {
                "Нет подключения к интернету"
            } else {
                "Не удалось проверить обновления: ${e.message ?: "ошибка сети"}"
            }
            val newState = UpdateUiState.Error(msg)
            _state.value = newState
            newState
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {}
        }
    }

    /**
     * Загрузка APK обновления. Возвращает Result.success(apkFile) только после проверки
     * размера, контрольной суммы и подписи файла.
     */
    suspend fun downloadUpdate(release: ReleaseInfo): Result<File> = withContext(Dispatchers.IO) {
        if (!downloadMutex.tryLock()) {
            return@withContext Result.failure(IOException("Загрузка уже выполняется"))
        }
        cancelRequested.set(false)
        try {
            downloadUpdateLocked(release)
        } finally {
            cancelRequested.set(false)
            downloadMutex.unlock()
        }
    }

    /** Запросить отмену текущей загрузки (частично скачанный файл остаётся для докачки). */
    fun cancelDownload() {
        cancelRequested.set(true)
    }

    private suspend fun downloadUpdateLocked(release: ReleaseInfo): Result<File> {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetFile = apkFileFor(release)
        val totalMb = release.apkSize / (1024f * 1024f)
        // Сразу переводим UI в состояние загрузки, чтобы исключить повторные нажатия «Скачать».
        _state.value = UpdateUiState.Downloading(0, 0f, totalMb)

        if (isValidApk(targetFile, release)) {
            _state.value = UpdateUiState.ReadyToInstall(release, targetFile)
            return Result.success(targetFile)
        }
        if (targetFile.exists()) targetFile.delete()

        val tempFile = File(updatesDir, "download_${sanitizeTag(release.tagName)}.tmp")
        if (tempFile.exists() && release.apkSize > 0 && tempFile.length() > release.apkSize) {
            tempFile.delete()
        }

        val maxRetries = 5
        var lastError: Exception? = null

        for (attempt in 1..maxRetries) {
            if (cancelRequested.get()) return cancelled(release)
            var activeConn: HttpURLConnection? = null
            var retryable = true
            try {
                var currentUrl = release.downloadUrl
                val existingBytes = if (tempFile.exists()) tempFile.length() else 0L

                // Вручную проходим редиректы (GitHub -> Fastly/AWS/Azure CDN).
                var redirects = 0
                while (redirects < MAX_REDIRECTS) {
                    val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 20000
                        readTimeout = 30000
                        instanceFollowRedirects = false
                        setRequestProperty("User-Agent", userAgent())
                        setRequestProperty("Connection", "close")
                        setRequestProperty("Accept-Encoding", "identity")
                        if (existingBytes > 0) {
                            setRequestProperty("Range", "bytes=$existingBytes-")
                        }
                    }

                    val code = conn.responseCode
                    if (code in 300..399) {
                        val location = conn.getHeaderField("Location")
                        conn.disconnect()
                        if (location.isNullOrBlank()) {
                            throw IOException("Редирект без заголовка Location")
                        }
                        currentUrl = if (location.startsWith("http://") || location.startsWith("https://")) {
                            location
                        } else {
                            URL(URL(currentUrl), location).toString()
                        }
                        redirects++
                    } else {
                        activeConn = conn
                        break
                    }
                }

                val conn = activeConn ?: throw IOException("Не удалось установить соединение (слишком много редиректов)")
                val responseCode = conn.responseCode

                val isAppend: Boolean
                val expectedTotalBytes: Long
                when (responseCode) {
                    206 -> {
                        if (existingBytes <= 0L) {
                            conn.disconnect()
                            throw IOException("Сервер вернул 206 без запроса диапазона")
                        }
                        val range = parseContentRange(conn.getHeaderField("Content-Range"))
                        if (range == null || range.first != existingBytes) {
                            conn.disconnect()
                            tempFile.delete()
                            throw IOException("Сервер вернул неверный диапазон докачки")
                        }
                        val remaining = conn.contentLengthLong
                        expectedTotalBytes = when {
                            release.apkSize > 0 -> release.apkSize
                            range.third > 0 -> range.third
                            remaining > 0 -> existingBytes + remaining
                            else -> -1L
                        }
                        if (release.apkSize > 0 && range.third > 0 && range.third != release.apkSize) {
                            conn.disconnect()
                            tempFile.delete()
                            throw IOException("Размер файла на сервере не совпадает с ожидаемым")
                        }
                        isAppend = true
                    }
                    200 -> {
                        val length = conn.contentLengthLong
                        expectedTotalBytes = if (release.apkSize > 0) release.apkSize else length
                        isAppend = false
                    }
                    416 -> {
                        conn.disconnect()
                        if (release.apkSize > 0 && tempFile.length() == release.apkSize &&
                            verifyAndFinalize(tempFile, targetFile, release)
                        ) {
                            _state.value = UpdateUiState.ReadyToInstall(release, targetFile)
                            return Result.success(targetFile)
                        }
                        tempFile.delete()
                        throw IOException("Сервер сообщил о недопустимом диапазоне (416)")
                    }
                    else -> {
                        conn.disconnect()
                        if (responseCode in 400..499 && responseCode != 408 && responseCode != 429) {
                            retryable = false
                        }
                        throw IOException("Сервер вернул код $responseCode")
                    }
                }

                _state.value = UpdateUiState.Downloading(0, 0f, totalMb)
                var totalDownloaded = if (isAppend) existingBytes else 0L
                var lastReportPercent = -1
                val buffer = ByteArray(32 * 1024)

                FileOutputStream(tempFile, isAppend).use { output ->
                    conn.inputStream.use { input ->
                        while (true) {
                            if (cancelRequested.get()) throw CancellationException("Загрузка отменена")
                            val bytesRead = input.read(buffer)
                            if (bytesRead == -1) break
                            output.write(buffer, 0, bytesRead)
                            totalDownloaded += bytesRead
                            val percent = if (expectedTotalBytes > 0) {
                                ((totalDownloaded * 100) / expectedTotalBytes).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            if (percent != lastReportPercent) {
                                lastReportPercent = percent
                                _state.value = UpdateUiState.Downloading(
                                    progressPercent = percent,
                                    downloadedMb = totalDownloaded / (1024f * 1024f),
                                    totalMb = totalMb
                                )
                            }
                        }
                    }
                    output.flush()
                }
                conn.disconnect()
                activeConn = null

                if (expectedTotalBytes > 0 && totalDownloaded != expectedTotalBytes) {
                    tempFile.delete()
                    throw IOException("Загрузка прервана: скачано $totalDownloaded из $expectedTotalBytes байт")
                }
                if (!verifyAndFinalize(tempFile, targetFile, release)) {
                    tempFile.delete()
                    throw IOException("Скачанный файл повреждён или подписан другим ключом")
                }
                _state.value = UpdateUiState.ReadyToInstall(release, targetFile)
                return Result.success(targetFile)
            } catch (e: CancellationException) {
                try {
                    activeConn?.disconnect()
                } catch (_: Exception) {}
                return cancelled(release)
            } catch (e: Exception) {
                lastError = e
                try {
                    activeConn?.disconnect()
                } catch (_: Exception) {}
                if (!retryable) break
                if (attempt < maxRetries) {
                    if (cancelRequested.get()) return cancelled(release)
                    delay(1200L * attempt)
                }
            }
        }

        val friendlyMessage = when {
            lastError is SocketException && lastError.message?.contains("reset", ignoreCase = true) == true ->
                "Сбой сети (Connection reset). Можно повторить попытку или открыть прямую ссылку в браузере."
            lastError is UnknownHostException ->
                "Нет подключения к интернету."
            else ->
                "Сбой загрузки: ${lastError?.message ?: "ошибка соединения"}. Доступно скачивание через браузер."
        }

        val errState = UpdateUiState.Error(friendlyMessage, release)
        _state.value = errState
        return Result.failure(lastError ?: IOException(friendlyMessage))
    }

    private fun cancelled(release: ReleaseInfo): Result<File> {
        _state.value = UpdateUiState.Available(release, lastCurrentVersion ?: getCurrentVersionName())
        return Result.failure(CancellationException("Загрузка отменена"))
    }

    fun installUpdate(apkFile: File): Boolean {
        return try {
            if (!apkFile.exists() || !isApkSignedByInstalledApp(apkFile)) {
                _state.value = UpdateUiState.Error("Файл обновления повреждён или не подходит для установки")
                return false
            }
            if (!context.packageManager.canRequestPackageInstalls()) {
                val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return false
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
            true
        } catch (e: Exception) {
            _state.value = UpdateUiState.Error("Не удалось запустить установку: ${e.message}")
            false
        }
    }

    private fun apkFileFor(release: ReleaseInfo): File =
        File(File(context.cacheDir, "updates"), "FitTrack-${sanitizeTag(release.tagName)}.apk")

    private fun sanitizeTag(tag: String): String =
        tag.trim()
            .replace("..", "_")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifEmpty { "update" }

    /** Полная проверка APK: размер, SHA-256 (если известен) и подпись установленного приложения. */
    private fun isValidApk(file: File, release: ReleaseInfo): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        if (release.apkSize > 0 && file.length() != release.apkSize) return false
        val expectedDigest = release.apkDigest
        if (!expectedDigest.isNullOrBlank()) {
            val actual = sha256Hex(file) ?: return false
            if (!actual.equals(expectedDigest, ignoreCase = true)) return false
        }
        return isApkSignedByInstalledApp(file)
    }

    private fun verifyAndFinalize(tempFile: File, targetFile: File, release: ReleaseInfo): Boolean {
        return try {
            if (!isValidApk(tempFile, release)) return false
            if (targetFile.exists()) targetFile.delete()
            if (tempFile.renameTo(targetFile)) {
                true
            } else {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
                targetFile.exists() && targetFile.length() > 0
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun sha256Hex(file: File): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { byte -> byte.toInt().and(0xFF).toString(16).padStart(2, '0') }
    } catch (_: Exception) {
        null
    }

    private fun isApkSignedByInstalledApp(apkFile: File): Boolean {
        return try {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            @Suppress("DEPRECATION")
            val archive = pm.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
            if (archive.packageName != context.packageName) return false
            @Suppress("DEPRECATION")
            val installed = pm.getPackageInfo(context.packageName, flags)
            val archiveSigners = signerDigests(archive)
            val installedSigners = signerDigests(installed)
            archiveSigners.isNotEmpty() && archiveSigners.any { it in installedSigners }
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            when {
                signingInfo == null -> emptyArray()
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.signingCertificateHistory
            }
        } else {
            info.signatures ?: emptyArray()
        }
        return signatures.mapNotNull { signature ->
            runCatching {
                MessageDigest.getInstance("SHA-256")
                    .digest(signature.toByteArray())
                    .joinToString("") { byte -> byte.toInt().and(0xFF).toString(16).padStart(2, '0') }
            }.getOrNull()
        }.toSet()
    }

    /** Разбор Content-Range: "bytes start-end/total" -> Triple(start, end, total), total = -1 для "*". */
    private fun parseContentRange(header: String?): Triple<Long, Long, Long>? {
        if (header.isNullOrBlank()) return null
        val match = CONTENT_RANGE_REGEX.matchEntire(header.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val totalText = match.groupValues[3]
        val total = if (totalText == "*") -1L else totalText.toLongOrNull() ?: return null
        if (end < start || (total > 0 && end >= total)) return null
        return Triple(start, end, total)
    }

    private fun userAgent(): String = "$USER_AGENT/${BuildConfig.VERSION_NAME}"

    companion object {
        const val USER_AGENT = "FitTrack-Android"
        private const val LATEST_RELEASE_URL = "https://api.github.com/repos/Kakuzaaa/fit_track/releases/latest"
        private const val MAX_REDIRECTS = 7
        private val CONTENT_RANGE_REGEX = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)", RegexOption.IGNORE_CASE)

        fun isNewerVersion(latestVer: String, currentVer: String): Boolean {
            val v1 = versionParts(latestVer)
            val v2 = versionParts(currentVer)
            val maxLen = maxOf(v1.size, v2.size)
            for (i in 0 until maxLen) {
                val num1 = v1.getOrElse(i) { 0 }
                val num2 = v2.getOrElse(i) { 0 }
                if (num1 > num2) return true
                if (num1 < num2) return false
            }
            return false
        }

        private fun versionParts(version: String): List<Int> =
            version.trim()
                .removePrefix("v")
                .removePrefix("V")
                .split('.')
                .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
    }
}
