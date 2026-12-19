package tv.jellybeam.player

import okhttp3.OkHttpClient

internal const val SOURCE_HEADER = "X-JellyBeam-Local-Source"

// Carry the ticket's provider across redirects locally without touching signed requests.
internal fun OkHttpClient.withTicketSource(): OkHttpClient = newBuilder().addInterceptor { chain ->
    val request = chain.request()
    val url = request.url
    val lookup = request.method == "GET" && url.queryParameter("static") == "true" &&
        url.pathSegments.takeLast(3).let { it.size == 3 && it.first().equals("Videos", true) && it.last() == "stream" }
    var attempt = 0
    val response = run {
        while (lookup && attempt < 2) {
            val reply = try { chain.proceed(request) } catch (error: java.io.IOException) {
                if (chain.call().isCanceled()) throw error
                null
            }
            if (reply != null && !retryLookup(reply.code)) return@run reply
            reply?.close()
            attempt++
            android.util.Log.i("CloudRuntime", "Retrying static stream GET attempt=${attempt + 1}")
            repeat(4 * attempt) {
                if (chain.call().isCanceled()) throw java.io.InterruptedIOException("Cancelled")
                try { Thread.sleep(100) } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw java.io.InterruptedIOException("Interrupted")
                }
            }
        }
        chain.proceed(request)
    }
    val provider = generateSequence(response) { it.priorResponse }
        .map { it.request.url }
        .filter { it.encodedPath.startsWith("/original/") }
        .firstNotNullOfOrNull { it.queryParameter("jb_source") }
    if (lookup && provider == "quark" && response.isSuccessful) {
        android.util.Log.i("CloudRuntime", "Quark direct host=${response.request.url.host} status=${response.code}")
    }
    response.newBuilder().removeHeader(SOURCE_HEADER).apply {
        if (provider in setOf("mobile", "quark", "115")) header(SOURCE_HEADER, requireNotNull(provider))
    }.build()
}.build()

internal enum class CloudReadPolicy { QUARK, MOBILE, DIRECT }

internal fun cloudReadPolicy(provider: String?, host: String?): CloudReadPolicy = when {
    provider == "quark" -> CloudReadPolicy.QUARK
    provider == "mobile" -> CloudReadPolicy.MOBILE
    provider != null -> CloudReadPolicy.DIRECT
    host?.endsWith(".cmecloud.cn", true) == true -> CloudReadPolicy.MOBILE
    host?.endsWith(".drive.quark.cn", true) == true ||
        host?.endsWith(".pds.quark.cn", true) == true -> CloudReadPolicy.QUARK
    else -> CloudReadPolicy.DIRECT
}

internal fun validRange(code: Int, header: String?, start: Long, size: Long, total: Long) =
    code == 206 && header == "bytes $start-${start + size - 1}/$total"

internal fun retryLookup(code: Int) = code in setOf(403, 408, 429, 500, 502, 503, 504)
