package tv.jellybeam.data

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import uniffi.jellybeam_core.ImageUrlPrefix
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/** One physical Jellyfin target. Playback always uses its own item id and session. */
data class MediaFileSource(val itemId: String, val label: String, val isCloud: Boolean = false)

internal data class SourceRow(
    val id: String,
    val type: String,
    val path: String,
    val providerKey: String?,
    val series: String?,
    val season: Int?,
    val number: Int?,
    val lastNumber: Int?,
)

private val compactJellyfinId = Regex("[a-fA-F0-9]{32}")

// Jellyfin serializes compact GUIDs; the Rust mirror indexes UUID::to_string() with hyphens.
internal fun mirrorItemId(raw: String): String {
    if (!compactJellyfinId.matches(raw)) return if (raw.length == 36) raw.lowercase() else raw
    val id = raw.lowercase()
    return "${id.substring(0, 8)}-${id.substring(8, 12)}-${id.substring(12, 16)}-${id.substring(16, 20)}-${id.substring(20)}"
}

class MediaSourceCatalog internal constructor(rows: List<SourceRow>) {
    private val groups: Map<String, List<MediaFileSource>>
    private val keys: Map<String, String>

    init {
        val seriesKeys = rows.filter { it.type == "Series" }.associate { it.id to (it.providerKey ?: it.id) }
        keys = rows.associate { row ->
            val key = when (row.type) {
                "Episode" -> {
                    val series = seriesKeys[row.series]
                    if (series != null && row.number != null && row.season != null) {
                        "episode/$series/${row.season}/${row.number}/${row.lastNumber ?: row.number}"
                    } else row.id
                }
                else -> row.providerKey?.let { "${row.type}/$it" } ?: row.id
            }
            row.id to key
        }
        groups = rows.distinctBy { it.id }.groupBy { keys.getValue(it.id) }.mapValues { (_, bucket) ->
            val labeled = bucket.sortedBy { it.id }.map { row ->
                val parts = row.path.replace('\\', '/').split('/').filter { it.isNotBlank() }
                val cloudComponent = parts.indexOf("网盘")
                val cloud = if (cloudComponent >= 0) parts.getOrNull(cloudComponent + 1) else null
                MediaFileSource(row.id, cloud ?: "NAS", cloud != null)
            }
            // More than one file can live on the same drive (e.g. two editions).
            val counts = labeled.groupingBy { it.label }.eachCount()
            val ordinals = mutableMapOf<String, Int>()
            labeled.map { source ->
                if (counts.getValue(source.label) == 1) source else {
                    val ordinal = (ordinals[source.label] ?: 0) + 1
                    ordinals[source.label] = ordinal
                    source.copy(label = "${source.label} · $ordinal")
                }
            }
        }
    }

    fun hasDuplicates(): Boolean = groups.values.any { it.size > 1 }
    fun groupKey(itemId: String): String = keys[mirrorItemId(itemId)] ?: mirrorItemId(itemId)
    fun sources(itemId: String): List<MediaFileSource> = groups[groupKey(itemId)].orEmpty()
    internal fun contains(itemId: String): Boolean = mirrorItemId(itemId) in keys
}

private fun JSONObject.stringOrNull(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }

private fun JSONObject.indexOrNull(name: String): Int? =
    if (isNull(name)) null else optInt(name, -1).takeIf { it >= 0 }

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun JSONObject.sourceRow(): SourceRow? {
    val type = stringOrNull("Type") ?: return null
    val path = stringOrNull("Path") ?: return null
    if (optString("LocationType") in setOf("Virtual", "Offline") || optBoolean("IsMissing")) return null
    if (type != "Series" && optString("MediaType") != "Video") return null
    val ids = optJSONObject("ProviderIds")
    val provider = listOf("Tmdb", "Imdb", "Tvdb").firstNotNullOfOrNull { name ->
        val id = ids?.stringOrNull(name)?.lowercase()
        id?.takeIf { if (name == "Imdb") IMDB.matches(it) else it.toLongOrNull()?.let { n -> n > 0 } == true }
            ?.let { "$name/$it" }
    }
    return SourceRow(mirrorItemId(getString("Id")), type, path, provider, stringOrNull("SeriesId")?.let(::mirrorItemId), indexOrNull("ParentIndexNumber"),
        indexOrNull("IndexNumber"), indexOrNull("IndexNumberEnd"))
}

private val IMDB = Regex("tt[0-9]+")

internal class MediaSourceRepository {
    // Never forward Jellyfin credentials on a redirect, including a cloud playback redirect.
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(4, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()
    private val lock = Mutex()
    private var cachedEpoch: ULong? = null
    private var viewExpiry = 0L
    private var views = emptySet<String>()
    private val catalogs = mutableMapOf<String, Pair<Long, MediaSourceCatalog>>()

    private fun request(auth: ImageUrlPrefix, segments: List<String>, query: Map<String, String>): Request {
        val base = auth.baseUrl.trimEnd('/').toHttpUrl().newBuilder()
        for (part in segments) base.addPathSegment(part)
        for ((key, value) in query) base.addQueryParameter(key, value)
        return Request.Builder().url(base.build()).header("Authorization", "MediaBrowser Token=\"${auth.token}\"").build()
    }

    suspend fun liveUrl(auth: ImageUrlPrefix, id: String, failed: String?): String? = withContext(Dispatchers.IO) {
        val req = request(auth, listOf("Items", id, "PlaybackInfo"), mapOf("AutoOpenLiveStream" to "false")).newBuilder()
            .header("X-RangeTV-Live", "1").header("X-Emby-Token", auth.token)
        if (failed != null) {
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(failed.toByteArray())
            req.header("X-RangeTV-Failed", digest.joinToString("") { "%02x".format(it) })
        }
        client.newCall(req.build()).execute().use { response ->
            if (!response.isSuccessful || response.header("X-RangeTV-Direct") != "1") return@use null
            val src = JSONObject(response.body?.string() ?: return@use null).getJSONArray("MediaSources").getJSONObject(0)
            src.getString("Path").takeIf { src.optBoolean("SupportsDirectPlay") && !src.optBoolean("SupportsTranscoding") }
        }
    }

    private fun json(auth: ImageUrlPrefix, segments: List<String>, query: Map<String, String> = emptyMap()): String =
        client.newCall(request(auth, segments, query)).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Library response ${response.code}")
            response.body?.string() ?: throw IOException("Missing library response body")
        }

    suspend fun catalog(auth: ImageUrlPrefix, userId: String, rawItemId: String): MediaSourceCatalog? =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val itemOrLibraryId = mirrorItemId(rawItemId)
                val now = SystemClock.elapsedRealtime()
                if (cachedEpoch != auth.epoch) {
                    catalogs.clear()
                    views = emptySet()
                    viewExpiry = 0L
                    cachedEpoch = auth.epoch
                }
                try {
                    if (now >= viewExpiry) {
                        val result = JSONObject(json(auth, listOf("Users", userId, "Views")))
                        views = result.getJSONArray("Items").objects()
                            .filter { it.optString("CollectionType") in setOf("movies", "tvshows", "mixed") }
                            .mapTo(mutableSetOf()) { mirrorItemId(it.getString("Id")) }
                        viewExpiry = now + 30_000
                    }
                    val cached = catalogs.entries.firstOrNull { (id, entry) ->
                        id in views && (id == itemOrLibraryId || entry.second.contains(itemOrLibraryId))
                    }
                    if (cached != null && now < cached.value.first) return@withLock cached.value.second
                    val library = when {
                        cached != null -> cached.key
                        itemOrLibraryId in views -> itemOrLibraryId
                        else -> JSONArray(json(auth, listOf("Items", itemOrLibraryId, "Ancestors"), mapOf("UserId" to userId)))
                            .objects().map { mirrorItemId(it.getString("Id")) }.firstOrNull { it in views }
                    } ?: return@withLock null
                    val rows = mutableListOf<SourceRow>()
                    var offset = 0
                    do {
                        val page = JSONObject(json(auth, listOf("Users", userId, "Items"), mapOf(
                            "ParentId" to library, "Recursive" to "true", "IncludeItemTypes" to "Series,Episode,Movie",
                            "Fields" to "Path,ProviderIds", "EnableImages" to "false", "EnableUserData" to "false",
                            "StartIndex" to offset.toString(), "Limit" to "250",
                        )))
                        val items = page.getJSONArray("Items")
                        if (items.length() == 0) break
                        rows += items.objects().mapNotNull { it.sourceRow() }
                        offset += items.length()
                    } while (offset < page.getInt("TotalRecordCount"))
                    MediaSourceCatalog(rows).also { catalogs[library] = (SystemClock.elapsedRealtime() + 30_000) to it }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    null
                } catch (_: org.json.JSONException) {
                    null
                }
            }
        }

    // A STRM contains a path, not stream metadata. Read only small, complete pointers without following redirects.
    private fun pointerFilename(auth: ImageUrlPrefix, itemId: String): String? {
        val max = 4096L
        val req = request(auth, listOf("Items", itemId, "Download"), emptyMap()).newBuilder()
            .header("Range", "bytes=0-${max - 1}").header("Accept-Encoding", "identity").build()
        return client.newCall(req).execute().use { response ->
            val body = response.body ?: return@use null
            val size = body.contentLength()
            if (size !in 1..max || response.code !in setOf(200, 206)) return@use null
            if (response.code == 206 && response.header("Content-Range") != "bytes 0-${size - 1}/$size") return@use null
            val text = body.source().readUtf8(size).trim()
            if (text.startsWith("/mnt/openlist/")) originalBasename(text) else null
        }
    }

    suspend fun details(auth: ImageUrlPrefix, user: String, ids: List<String>): Map<String, SourceDetails> =
        withContext(Dispatchers.IO) {
            val result = mutableMapOf<String, SourceDetails>()
            for (batch in ids.distinct().chunked(40)) {
                val raw = json(auth, listOf("Users", user, "Items"), mapOf(
                    "Ids" to batch.joinToString(","), "Fields" to "Path,MediaSources,MediaStreams",
                    "EnableImages" to "false", "EnableUserData" to "false",
                ))
                for (item in JSONObject(raw).getJSONArray("Items").objects()) {
                    val id = mirrorItemId(item.getString("Id"))
                    if (id !in batch) continue
                    val sources = item.optJSONArray("MediaSources")?.objects().orEmpty()
                    val source = sources.firstOrNull { mirrorItemId(it.optString("Id")) == id } ?: sources.singleOrNull()
                    val streams = source?.optJSONArray("MediaStreams")?.objects()?.takeIf { it.isNotEmpty() }
                        ?: item.optJSONArray("MediaStreams")?.objects().orEmpty().takeIf { sources.size <= 1 }.orEmpty()
                    val path = item.stringOrNull("Path")
                    val pointer = path?.endsWith(".strm", true) == true
                    val filename = if (pointer) try { pointerFilename(auth, id) } catch (_: IOException) { null }
                        else originalBasename(source?.stringOrNull("Path") ?: path)
                    val specs = buildList {
                        val container = source?.stringOrNull("Container") ?: item.stringOrNull("Container")
                        container?.takeUnless { it.equals("strm", true) }?.uppercase(Locale.ROOT)?.let(::add)
                        for (stream in streams) {
                            if (stream.optString("Type") == "Video") {
                                val w = stream.optInt("Width")
                                val h = stream.optInt("Height")
                                if (w > 0 && h > 0) add("${w}×${h}")
                                stream.stringOrNull("Codec")?.uppercase(Locale.ROOT)?.let(::add)
                                val hdr = stream.stringOrNull("VideoRangeType")?.takeUnless { it.equals("unknown", true) }
                                    ?: stream.stringOrNull("VideoRange")?.takeUnless { it.equals("unknown", true) }
                                hdr?.let(::add)
                            } else if (stream.optString("Type") == "Audio") {
                                val audio = stream.stringOrNull("DisplayTitle") ?: listOfNotNull(
                                    stream.stringOrNull("Profile"), stream.stringOrNull("Codec")?.uppercase(Locale.ROOT),
                                    stream.optInt("Channels").takeIf { it > 0 }?.let { "${it}ch" }, stream.stringOrNull("Language")
                                ).joinToString(" ")
                                if (audio.isNotBlank()) add(audio)
                            }
                        }
                    }.distinct()
                    result[id] = SourceDetails(specs, filename, filenameTags(filename))
                }
            }
            result
        }

    suspend fun knownCloud(epoch: ULong, id: String): Boolean = lock.withLock {
        cachedEpoch == epoch && catalogs.values.any { (_, catalog) ->
            catalog.sources(id).any { it.isCloud && mirrorItemId(it.itemId) == mirrorItemId(id) }
        }
    }

    suspend fun unavailable(auth: ImageUrlPrefix, sources: List<MediaFileSource>): Set<String> = coroutineScope {
        if (sources.size < 2) return@coroutineScope emptySet()
        sources.filter { it.isCloud }.distinctBy { it.itemId }.map { source ->
            async(Dispatchers.IO) {
                val id = source.itemId
                val req = request(auth, listOf("Videos", id, "stream"), mapOf(
                    "static" to "true", "mediaSourceId" to id, "ApiKey" to auth.token,
                )).newBuilder().head().build()
                for (attempt in 0..2) {
                    val code = try {
                        client.newCall(req).execute().use { it.code }
                    } catch (_: IOException) { null }
                    if (code == 404 || code == 410) return@async id
                    if (code != null && !tv.jellybeam.player.retryLookup(code)) return@async null
                    if (attempt < 2) kotlinx.coroutines.delay(400L * (attempt + 1))
                    else if (code != null && code >= 500) return@async id
                }
                null
            }
        }.awaitAll().filterNotNull().toSet()
    }
}
