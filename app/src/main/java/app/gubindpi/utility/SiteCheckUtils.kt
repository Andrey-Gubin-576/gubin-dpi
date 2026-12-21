package app.gubindpi.utility

import android.os.Build
import android.util.Log
import app.gubindpi.data.SiteResult
import app.gubindpi.data.median
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import kotlin.coroutines.coroutineContext

class SiteCheckUtils(
    private val proxyIp: String,
    private val proxyPort: Int,
) {
    companion object {
        private const val TAG = "SiteChecker"
        private const val MAX_RESPONSE_BYTES = 1024L * 1024
        private const val MAX_TIMEOUT_SECONDS = 120L

        internal fun responseReadLimit(declaredLength: Long): Long = when {
            declaredLength > MAX_RESPONSE_BYTES -> MAX_RESPONSE_BYTES + 1
            declaredLength > 0 -> declaredLength
            else -> MAX_RESPONSE_BYTES
        }

        /** Do not score a known-length body as healthy when the connection cut it short. */
        internal fun isResponseBodyComplete(
            declaredLength: Long,
            actualLength: Long,
            readFailed: Boolean,
        ): Boolean {
            if (readFailed) return false
            return when {
                declaredLength > 0 && declaredLength <= MAX_RESPONSE_BYTES -> actualLength >= declaredLength
                declaredLength > MAX_RESPONSE_BYTES -> actualLength > MAX_RESPONSE_BYTES
                else -> actualLength < MAX_RESPONSE_BYTES
            }
        }
    }

    suspend fun checkSitesAsync(
        sites: List<String>,
        requestsCount: Int,
        requestTimeout: Long,
        concurrentRequests: Int = 20,
        fullLog: Boolean,
        onSiteChecked: (suspend (SiteResult) -> Unit)? = null,
    ): List<SiteResult> {
        val semaphore = Semaphore(concurrentRequests.coerceAtLeast(1))
        return withContext(Dispatchers.IO) {
            val sslSocketFactory = SSLContext.getInstance("TLS").apply {
                init(null, null, null)
            }.socketFactory

            sites.map { site ->
                async {
                    semaphore.withPermit {
                        val result = checkSiteAccess(site, requestsCount, requestTimeout, sslSocketFactory)
                        coroutineContext.ensureActive()
                        if (fullLog) onSiteChecked?.invoke(result)
                        result
                    }
                }
            }.awaitAll()
        }
    }

    @OptIn(InternalCoroutinesApi::class)
    private suspend fun checkSiteAccess(
        site: String,
        requestsCount: Int,
        timeout: Long,
        sslSocketFactory: SSLSocketFactory,
    ): SiteResult = withContext(Dispatchers.IO) {
        var responseCount = 0
        val responseTimes = mutableListOf<Long>()
        val formattedUrl = if (site.startsWith("http://") || site.startsWith("https://")) site else "https://$site"
        val url = try {
            URL(formattedUrl)
        } catch (_: Exception) {
            Log.e(TAG, "Invalid URL: $formattedUrl")
            return@withContext SiteResult(site, 0, requestsCount)
        }
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(proxyIp, proxyPort))
        val timeoutMillis = (timeout.coerceIn(1L, MAX_TIMEOUT_SECONDS) * 1000L).toInt()

        repeat(requestsCount) { attempt ->
            coroutineContext.ensureActive()
            Log.i(TAG, "Attempt ${attempt + 1}/$requestsCount for $site")
            var connection: HttpURLConnection? = null
            var cancellationHandle: DisposableHandle? = null
            val startTime = System.nanoTime()
            try {
                val activeConnection = url.openConnection(proxy) as HttpURLConnection
                connection = activeConnection
                cancellationHandle = coroutineContext.job.invokeOnCompletion(
                    onCancelling = true,
                    invokeImmediately = true,
                ) { cause -> if (cause != null) activeConnection.disconnect() }
                if (activeConnection is HttpsURLConnection) activeConnection.sslSocketFactory = sslSocketFactory
                activeConnection.connectTimeout = timeoutMillis
                activeConnection.readTimeout = timeoutMillis
                activeConnection.instanceFollowRedirects = true
                activeConnection.setRequestProperty("Connection", "close")

                val responseCode = activeConnection.responseCode
                val declaredLength = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    activeConnection.contentLengthLong
                } else {
                    @Suppress("DEPRECATION")
                    activeConnection.contentLength.toLong()
                }
                var actualLength = 0L
                var readFailed = false
                val stream = if (responseCode in 200..299) activeConnection.inputStream else activeConnection.errorStream
                if (stream != null) {
                    try {
                        stream.use { input ->
                            val readLimit = responseReadLimit(declaredLength)
                            val buffer = ByteArray(8192)
                            while (actualLength < readLimit) {
                                coroutineContext.ensureActive()
                                val remaining = readLimit - actualLength
                                val bytesRead = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                if (bytesRead < 0) break
                                if (bytesRead == 0) continue
                                actualLength += bytesRead
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IOException) {
                        readFailed = true
                    }
                }

                val bodyComplete = isResponseBodyComplete(declaredLength, actualLength, readFailed)
                if (responseCode in 100..599 && bodyComplete) {
                    val responseTime = (System.nanoTime() - startTime) / 1_000_000
                    Log.i(TAG, "Complete HTTP response for $site: $responseCode, declared=$declaredLength, read=$actualLength, ${responseTime}ms")
                    responseTimes.add(responseTime)
                    responseCount++
                } else {
                    Log.w(TAG, "Incomplete or invalid HTTP response for $site: $responseCode, declared=$declaredLength, read=$actualLength, readFailed=$readFailed")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error accessing $site: ${e.message}")
            } finally {
                cancellationHandle?.dispose()
                connection?.disconnect()
            }
        }

        SiteResult(site, responseCount, requestsCount, responseTimes.median())
    }
}
