package tv.jellybeam.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.Timeline
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import tv.jellybeam.player.iso.BlurayIsoDataSource
import tv.jellybeam.player.iso.BlurayIsoSessionCache
import uniffi.jellybeam_core.ImageUrlPrefix
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Resolve missing metadata before native prepare creates its reporting session. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class RuntimePreflight(private val context: Context, private val media: OkHttpClient) {
    private val api = media.newBuilder().followRedirects(false).followSslRedirects(false).build()

    suspend fun prepare(auth: ImageUrlPrefix, id: String) {
        val base = auth.baseUrl.trimEnd('/').toHttpUrl().newBuilder()
        val endpoint = base.build().newBuilder().addPathSegments("NetDiskDirect/Items").addPathSegment(id)
            .addPathSegment("MeasuredRuntime").build()
        val request = Request.Builder().url(endpoint).header("Authorization", "MediaBrowser Token=\"${auth.token}\"")
        val needed = api.newCall(request.build()).execute().use {
            when (it.code) {
                200 -> org.json.JSONObject(it.body!!.string()).getBoolean("needsRuntime")
                204, 404, 405 -> false
                else -> throw IOException("Runtime lookup failed (HTTP ${it.code})")
            }
        }
        if (!needed) return
        val stream = base.addPathSegment("Videos").addPathSegment(id).addPathSegment("stream")
            .addQueryParameter("static", "true").addQueryParameter("mediaSourceId", id)
            .addQueryParameter("ApiKey", auth.token).build()
        val duration = withTimeoutOrNull(45_000L) { measure(stream.toString()) }
            ?: throw IOException("Cannot determine media duration before reporting playback")
        currentCoroutineContext().ensureActive()
        val target = endpoint.newBuilder().addQueryParameter("source", id)
            .addQueryParameter("ticks", (duration * 10_000L).toString()).build()
        api.newCall(request.url(target).post(ByteArray(0).toRequestBody()).build()).execute().use {
            if (!it.isSuccessful) throw IOException("Runtime update failed (HTTP ${it.code})")
        }
    }

    private suspend fun measure(url: String): Long = withContext(Dispatchers.Main.immediate) {
        val registry = QuarkPrefetchRegistry()
        val chunk = QuarkRangeDataSource.size(context) * 1024L * 1024L
        val cache = BlurayIsoSessionCache()
        val factory = OkHttpDataSource.Factory(media.withTicketSource())
        val source = ProgressiveMediaSource.Factory {
            BlurayIsoDataSource(
                { QuarkRangeDataSource(factory.createDataSource(), chunk, 0, media, registry) },
                media, chunk, 0, registry, cache,
            )
        }.createMediaSource(MediaItem.fromUri(url))
        val player = ExoPlayer.Builder(context).build()
        try {
            suspendCancellableCoroutine { result ->
                player.addListener(object : Player.Listener {
                    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                        val ms = cache.latestPlaylist()?.totalDurationMs ?: player.duration
                        if (ms in 1000L..604800000L && result.isActive) result.resume(ms)
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        if (result.isActive) result.resumeWithException(IOException("Duration probe failed", error))
                    }
                })
                player.setMediaSource(source)
                player.prepare()
            }
        } finally {
            registry.invalidate(retire = true)
            player.release()
        }
    }
}
