package app.gubindpi.update

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal data class GitHubRelease(
    val version: String,
    val pageUrl: String,
    val apkUrl: String,
    val sha256: String,
    val notes: String,
)

internal object GitHubReleaseUpdater {
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/Andrey-Gubin-576/gubin-dpi/releases/latest"
    private const val USER_AGENT = "gubin-dpi-android"
    private const val MAX_APK_BYTES = 100L * 1024L * 1024L

    suspend fun fetchLatestRelease(): GitHubRelease = withContext(Dispatchers.IO) {
        val json = requestJson(LATEST_RELEASE_API)
        val tag = json.optString("tag_name").removePrefix("v")
        if (!tag.matches(Regex("\\d+(?:\\.\\d+){1,3}"))) {
            throw IOException("GitHub returned an invalid release version")
        }

        val assets = json.optJSONArray("assets") ?: throw IOException("Release has no APK assets")
        val expectedName = "gubin-dpi-${tag}-universal.apk"
        var selected: JSONObject? = null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            if (asset.optString("name") == expectedName) {
                selected = asset
                break
            }
        }
        val apk = selected ?: throw IOException("Universal APK is missing from the latest release")
        val apkUrl = apk.optString("browser_download_url")
        if (!apkUrl.startsWith("https://github.com/Andrey-Gubin-576/gubin-dpi/releases/download/")) {
            throw IOException("Release APK URL is not an official GitHub release asset")
        }
        val digest = apk.optString("digest")
        if (!digest.startsWith("sha256:") || !digest.removePrefix("sha256:").matches(Regex("[0-9a-fA-F]{64}"))) {
            throw IOException("Release APK does not include a valid SHA-256 digest")
        }

        GitHubRelease(
            version = tag,
            pageUrl = json.optString("html_url"),
            apkUrl = apk.optString("browser_download_url"),
            sha256 = digest.removePrefix("sha256:").lowercase(),
            notes = json.optString("body").trim(),
        )
    }

    fun isNewerVersion(candidate: String, installed: String): Boolean {
        val candidateParts = Regex("\\d+").findAll(candidate).mapNotNull { it.value.toLongOrNull() }.toList()
        val installedParts = Regex("\\d+").findAll(installed).mapNotNull { it.value.toLongOrNull() }.toList()
        if (candidateParts.isEmpty() || installedParts.isEmpty()) return false
        val count = maxOf(candidateParts.size, installedParts.size)
        for (index in 0 until count) {
            val left = candidateParts.getOrElse(index) { 0L }
            val right = installedParts.getOrElse(index) { 0L }
            if (left != right) return left > right
        }
        return false
    }

    suspend fun downloadAndVerify(
        context: Context,
        release: GitHubRelease,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val directory = File(context.filesDir, "updates").apply {
            if (!exists() && !mkdirs()) throw IOException("Unable to create update directory")
        }
        val outputFile = File(directory, "gubin-dpi-${release.version}-universal.apk")
        if (outputFile.isFile && sha256(outputFile) == release.sha256) return@withContext outputFile
        outputFile.delete()

        val partialFile = File(directory, "${outputFile.name}.part")
        partialFile.delete()
        val connection = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 30_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.android.package-archive")
        }

        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("APK download failed (HTTP $status)")
            val totalBytes = connection.contentLength.toLong()
            if (totalBytes > MAX_APK_BYTES) throw IOException("APK is larger than the allowed limit")

            var received = 0L
            connection.inputStream.buffered().use { input ->
                FileOutputStream(partialFile).buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        received += count
                        if (received > MAX_APK_BYTES) throw IOException("APK is larger than the allowed limit")
                        output.write(buffer, 0, count)
                        if (totalBytes > 0) onProgress(((received * 100) / totalBytes).toInt().coerceIn(0, 100))
                    }
                }
            }
            if (totalBytes > 0 && received != totalBytes) throw IOException("APK download was incomplete")
            if (sha256(partialFile) != release.sha256) throw IOException("APK checksum verification failed")
            if (!partialFile.renameTo(outputFile)) throw IOException("Unable to save downloaded APK")
            onProgress(100)
            outputFile
        } catch (exception: Exception) {
            partialFile.delete()
            throw exception
        } finally {
            connection.disconnect()
        }
    }

    private fun requestJson(address: String): JSONObject {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 10_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw IOException("GitHub release check failed (HTTP $status)")
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            if (body.length > 2_000_000) throw IOException("GitHub release response is too large")
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
