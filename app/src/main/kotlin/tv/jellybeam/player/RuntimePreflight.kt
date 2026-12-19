package tv.jellybeam.player

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import uniffi.jellybeam_core.Card
import uniffi.jellybeam_core.ImageUrlPrefix
import uniffi.jellybeam_core.PlayMethodFfi
import uniffi.jellybeam_core.PlaybackPlan
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Only check ownership here. The actual playback instance supplies the duration. */
internal class RuntimePreflight(media: OkHttpClient) {
    private val api = media.newBuilder().followRedirects(false).followSslRedirects(false)
        .callTimeout(3, TimeUnit.SECONDS).build()

    suspend fun directPlan(auth: ImageUrlPrefix, id: String, beginning: Boolean, knownCloud: suspend () -> Boolean, card: () -> Card?): PlaybackPlan? {
        val base = auth.baseUrl.trimEnd('/').toHttpUrl()
        val endpoint = base.newBuilder().addPathSegments("NetDiskDirect/Items").addPathSegment(id)
            .addPathSegment("MeasuredRuntime").build()
        val request = Request.Builder().url(endpoint).header("Authorization", "MediaBrowser Token=\"${auth.token}\"").build()
        val needed = try {
            api.newCall(request).execute().use {
                when (it.code) {
                    200 -> org.json.JSONObject(it.body!!.string()).getBoolean("needsRuntime")
                    204, 404, 405 -> false
                    else -> null
                }
            }
        } catch (_: IOException) { null } catch (_: org.json.JSONException) { null }
        if (needed == false || (needed == null && !knownCloud())) return null
        val row = card()
        if (needed == null && (row == null || row.itemType !in setOf("Movie", "Episode") ||
                (row.runtimeTicks ?: 0) > 0)) return null
        val stream = base.newBuilder().addPathSegment("Videos").addPathSegment(id).addPathSegment("stream")
            .addQueryParameter("static", "true").addQueryParameter("mediaSourceId", id)
            .addQueryParameter("ApiKey", auth.token).build()
        return PlaybackPlan(
            itemId = id, itemName = row?.name.orEmpty(), url = stream.toString(),
            mediaSourceId = id, playSessionId = java.util.UUID.randomUUID().toString(),
            startPositionTicks = if (beginning) 0L else row?.positionTicks ?: 0L,
            runtimeTicks = null, container = null, itemType = row?.itemType ?: "Movie",
            seriesId = row?.seriesId, seriesName = row?.seriesName,
            parentIndexNumber = row?.parentIndexNumber, indexNumber = row?.indexNumber,
            trackMemorySubject = row?.seriesId ?: id, externalSubtitles = emptyList(),
            embeddedSubtitles = emptyList(), burnedSubtitleIndex = null,
            playMethod = PlayMethodFfi.DIRECT_PLAY, transcodeReason = null,
            serverVerdict = null, transcodeFallbackAllowed = false,
        )
    }
}
