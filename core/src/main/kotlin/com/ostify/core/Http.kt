package com.ostify.core

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class HttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: String? = null,
) {
    // Headers and bodies carry credentials, so they never reach a log.
    override fun toString() = "HttpRequest($method ${url.substringBefore('?')})"
}

data class HttpResponse(val status: Int, val body: String, val retryAfterSeconds: Long? = null) {
    override fun toString() = "HttpResponse($status)"
}

fun interface HttpTransport {
    suspend fun execute(request: HttpRequest): HttpResponse
}

class UrlConnectionTransport : HttpTransport {
    override suspend fun execute(request: HttpRequest): HttpResponse = withContext(Dispatchers.IO) {
        val connection = URL(request.url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = request.method
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            request.headers.forEach(connection::setRequestProperty)
            val body = request.body
            if (body != null || request.method == "PUT" || request.method == "POST") {
                val bytes = body.orEmpty().toByteArray()
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val stream = if (status < 400) connection.inputStream else connection.errorStream
            HttpResponse(
                status,
                stream?.bufferedReader()?.use { it.readText() }.orEmpty(),
                connection.getHeaderField("Retry-After")?.toLongOrNull(),
            )
        } catch (e: IOException) {
            throw SpotifyError.Network(e.javaClass.simpleName)
        } finally {
            connection.disconnect()
        }
    }
}
