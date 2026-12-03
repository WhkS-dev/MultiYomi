package multiyomi.novel.source

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.nio.charset.Charset
import java.util.Base64

/** Request shape sent from bootstrap.js (see buildRequest there). */
@Serializable
internal data class HostRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val responseType: String = "text",
    val encoding: String? = null,
    val bodyType: String? = null,
    val body: String? = null,
    val form: List<List<String>>? = null,
)

@Serializable
internal data class HostResponse(
    val status: Int,
    val statusText: String,
    val url: String,
    val redirected: Boolean,
    val headers: Map<String, String>,
    val body: String,
    val base64: Boolean,
)

/**
 * Performs plugin HTTP requests with the app's OkHttp client, so novels get the
 * same cookies, DNS and Cloudflare handling as manga and anime sources.
 */
internal class HostFetch(
    private val client: OkHttpClient,
    private val userAgent: () -> String,
) {
    suspend fun execute(request: HostRequest): HostResponse = withContext(Dispatchers.IO) {
        client.newCall(request.toOkHttp()).execute().use { response ->
            val bytes = response.body.bytes()
            val base64 = request.responseType == "base64"
            val body = when {
                base64 -> Base64.getEncoder().encodeToString(bytes)
                request.encoding != null -> String(bytes, charsetOrUtf8(request.encoding))
                else -> String(bytes, response.body.contentType()?.charset() ?: Charsets.UTF_8)
            }
            HostResponse(
                status = response.code,
                statusText = response.message,
                url = response.request.url.toString(),
                redirected = response.priorResponse != null,
                headers = response.headers.toMultimap().mapValues { it.value.joinToString(", ") },
                body = body,
                base64 = base64,
            )
        }
    }

    private fun HostRequest.toOkHttp(): Request {
        val headerBuilder = Headers.Builder()
        headers.forEach { (name, value) ->
            // OkHttp negotiates compression itself and only decompresses
            // transparently when it added Accept-Encoding.
            if (name.lowercase() !in STRIPPED_HEADERS) headerBuilder.add(name, value)
        }
        if (headerBuilder["User-Agent"] == null) headerBuilder.add("User-Agent", userAgent())

        val upperMethod = method.uppercase()
        val requestBody = if (upperMethod == "GET" || upperMethod == "HEAD") null else buildBody(headerBuilder)

        return Request.Builder()
            .url(url)
            .headers(headerBuilder.build())
            .method(upperMethod, requestBody)
            .build()
    }

    private fun HostRequest.buildBody(headers: Headers.Builder): RequestBody {
        val contentType = headers["Content-Type"]?.toMediaTypeOrNull()
        return when (bodyType) {
            "multipart" -> {
                headers.removeAll("Content-Type") // OkHttp sets the boundary
                MultipartBody.Builder().setType(MultipartBody.FORM).apply {
                    form.orEmpty().forEach { if (it.size >= 2) addFormDataPart(it[0], it[1]) }
                }.build()
            }
            "base64" -> Base64.getDecoder().decode(body.orEmpty()).toRequestBody(contentType)
            else -> body.orEmpty().toRequestBody(contentType)
        }
    }

    private fun charsetOrUtf8(name: String): Charset =
        runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)

    private companion object {
        val STRIPPED_HEADERS = setOf("accept-encoding", "content-length", "host")
    }
}
