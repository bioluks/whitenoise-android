package dev.ipf.whitenoise.android.updates

import dev.ipf.whitenoise.android.core.network.HostHttpClients
import dev.ipf.whitenoise.android.core.network.requirePublicHttps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

class AppSelfUpdateDownloader(
    private val httpClient: OkHttpClient? = null,
) {
    /** Streams and hashes the bounded asset, then announces the real comparison before publishing the final file. */
    suspend fun downloadVerifiedApk(
        asset: ZapstoreApkAsset,
        destination: File,
        onVerificationStarted: suspend () -> Unit = {},
        onProgress: suspend (bytesRead: Long, totalBytes: Long?) -> Unit,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            val partial = File(destination.parentFile, "${destination.name}.part")
            AppSelfUpdateStorage.deleteFile(destination)
            AppSelfUpdateStorage.deleteFile(partial)
            try {
                requireApkLengthWithinLimit(asset.sizeBytes, "published asset")
                val maximumDownloadBytes = asset.sizeBytes ?: MAX_APK_BYTES
                val request = Request.Builder().url(asset.downloadUrl).build()
                (httpClient ?: defaultHttpClient()).newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code}")
                    }
                    if (!response.request.url.isHttps) {
                        throw IOException("Non-HTTPS download URL")
                    }
                    val body = response.body ?: throw IOException("Empty response body")
                    val responseBytes = body.contentLength().takeIf { it >= 0L }
                    requireApkLengthWithinLimit(responseBytes, "HTTP response")
                    if (responseBytes != null && responseBytes > maximumDownloadBytes) {
                        throw ApkTooLargeException("HTTP response exceeds the signed asset length")
                    }
                    val totalBytes = asset.sizeBytes ?: responseBytes?.takeIf { it > 0L }
                    val digest = MessageDigest.getInstance("SHA-256")
                    body.byteStream().use { input ->
                        partial.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            var downloaded = 0L
                            while (true) {
                                coroutineContext.ensureActive()
                                val read = input.read(buffer)
                                if (read == -1) break
                                downloaded = checkedDownloadedApkBytes(downloaded, read.toLong(), maximumDownloadBytes)
                                digest.update(buffer, 0, read)
                                output.write(buffer, 0, read)
                                onProgress(downloaded, totalBytes)
                            }
                            if (asset.sizeBytes != null && downloaded != asset.sizeBytes) {
                                throw IOException("Downloaded size mismatch")
                            }
                        }
                    }
                    coroutineContext.ensureActive()
                    onVerificationStarted()
                    coroutineContext.ensureActive()
                    val computed = digest.digest()
                    if (!constantTimeEqualsHex(computed, asset.sha256Hex)) {
                        throw HashMismatchException()
                    }
                    coroutineContext.ensureActive()
                    if (!partial.renameTo(destination)) {
                        partial.copyTo(destination, overwrite = true)
                        AppSelfUpdateStorage.deleteFile(partial)
                    }
                }
                coroutineContext.ensureActive()
                Result.success(Unit)
            } catch (error: CancellationException) {
                AppSelfUpdateStorage.deleteFile(partial)
                AppSelfUpdateStorage.deleteFile(destination)
                throw error
            } catch (error: HashMismatchException) {
                AppSelfUpdateStorage.deleteFile(partial)
                AppSelfUpdateStorage.deleteFile(destination)
                Result.failure(error)
            } catch (error: Exception) {
                AppSelfUpdateStorage.deleteFile(partial)
                AppSelfUpdateStorage.deleteFile(destination)
                Result.failure(error)
            }
        }

    class HashMismatchException : IOException("APK hash mismatch")

    class ApkTooLargeException(
        detail: String = "APK exceeds the download size limit",
    ) : IOException(detail)

    companion object {
        internal const val MAX_APK_BYTES: Long = 256L * 1024L * 1024L
        internal const val CONNECT_TIMEOUT_SECONDS = 30L
        internal const val READ_TIMEOUT_SECONDS = 30L
        internal const val CALL_TIMEOUT_MINUTES = 30L

        /** Reject nonpositive or oversized signed/server lengths before writing the response. */
        internal fun requireApkLengthWithinLimit(
            bytes: Long?,
            source: String,
        ) {
            if (bytes != null && (bytes <= 0L || bytes > MAX_APK_BYTES)) {
                throw ApkTooLargeException("Invalid $source length: $bytes")
            }
        }

        /** Bound each byte-counter addition without overflow, including bodies with no declared length. */
        internal fun checkedDownloadedApkBytes(
            downloaded: Long,
            nextChunkBytes: Long,
            maximumBytes: Long = MAX_APK_BYTES,
        ): Long {
            if (
                maximumBytes <= 0L ||
                maximumBytes > MAX_APK_BYTES ||
                downloaded < 0L ||
                nextChunkBytes < 0L ||
                downloaded > maximumBytes ||
                nextChunkBytes > maximumBytes - downloaded
            ) {
                throw ApkTooLargeException()
            }
            return downloaded + nextChunkBytes
        }

        /** Follow only audited HTTPS redirects, with the same route pinned across every hop. */
        internal fun defaultHttpClient(): OkHttpClient = downloadClients.current()

        private val downloadClients =
            HostHttpClients {
                OkHttpClient
                    .Builder()
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .addInterceptor { chain -> followApkRedirects(chain.request(), chain::proceed) }
                    .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .callTimeout(CALL_TIMEOUT_MINUTES, TimeUnit.MINUTES)
            }

        private fun followApkRedirects(
            initial: Request,
            send: (Request) -> Response,
        ): Response {
            var request = initial
            var redirects = 0
            while (true) {
                requirePublicHttps(request.url)
                val response = send(request)
                if (!response.isRedirect) return response
                val target = response.header("Location")?.let(request.url::resolve)
                response.close()
                if (redirects++ >= MAX_REDIRECTS || target == null) throw IOException("Unsafe APK redirect")
                request = request.newBuilder().url(target).build()
            }
        }

        private const val MAX_REDIRECTS = 5
    }
}
