package tv.jellybeam.player

import okhttp3.OkHttpClient

internal const val SOURCE_HEADER = "X-JellyBeam-Local-Source"

// Carry the ticket's provider across redirects locally without touching signed requests.
internal fun OkHttpClient.withTicketSource(): OkHttpClient = newBuilder().addInterceptor { chain ->
    val response = chain.proceed(chain.request())
    val provider = generateSequence(response) { it.priorResponse }
        .map { it.request.url }
        .filter { it.encodedPath.startsWith("/original/") }
        .firstNotNullOfOrNull { it.queryParameter("jb_source") }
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
