package tv.jellybeam.player.iso

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.Call
import okhttp3.Request
import tv.jellybeam.player.CancelingDataSource
import tv.jellybeam.player.QuarkPrefetchRegistry
import tv.jellybeam.player.SOURCE_HEADER
import tv.jellybeam.player.QuarkRangeDataSource
import tv.jellybeam.player.TrackingCallFactory
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException

/** Virtual URI & response header returned in ISO mode so [AssExtractorsFactory] selects [createBlurayTsExtractor]. */
internal const val BLURAY_ISO_SCHEME = "bluray-iso"
internal const val BLURAY_ISO_VIRTUAL_URI = "bluray-iso://main.ts"
internal const val BLURAY_ISO_HEADER = "X-Jellybeam-Bluray-Iso"

private const val TAG = "BlurayIso"
private const val ISO_SYSTEM_AREA_PROBE_BYTES = 16
private const val ISO_SNIFF_MIN_BYTES = 100L * 1024L * 1024L
private const val UDF_VRS_OFFSET = 16L * 2048L
private const val UDF_VRS_LENGTH = 6 * 2048
private const val MPLS_MAX_FILE_BYTES = 4 * 1024 * 1024
private const val M2TS_SCRATCH_BYTES = 64 * 1024
private const val SESSION_CACHE_CAPACITY = 4

/** Resolved UDF + MPLS layout for one Blu-ray ISO stream. */
internal data class ResolvedBlurayIso(
    val sourceUrl: String,
    val resolvedCdnUri: Uri,
    val isoTotalLength: Long,
    val playlist: MplsPlaylist,
    val m2tsExtents: List<UdfExtent>,
    val totalM2tsBytes: Long,
    val totalTsBytes: Long,
    val ticketSource: String? = null,
) {
    /** PID -> ISO-639 language map built from the playlist's first play item's STN table. */
    fun streamLanguagesByPid(): Map<Int, String?> {
        val map = LinkedHashMap<Int, String?>()
        for (item in playlist.playItems) {
            for (stream in item.audioStreams) {
                if (stream.pid !in map && !stream.language.isNullOrBlank()) {
                    map[stream.pid] = stream.language
                }
            }
            for (stream in item.pgStreams) {
                if (stream.pid !in map && !stream.language.isNullOrBlank()) {
                    map[stream.pid] = stream.language
                }
            }
        }
        return map
    }
}

/**
 * Bounded LRU cache of resolved Blu-ray ISO layouts keyed by the original playback URL, so
 * Media3's repeated `open()` calls during sniffing, duration probing, and seeking never re-parse
 * UDF/MPLS or re-resolve server redirects.
 */
internal class BlurayIsoSessionCache(private val maxEntries: Int = SESSION_CACHE_CAPACITY) {
    private val entries = object : LinkedHashMap<String, ResolvedBlurayIso>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ResolvedBlurayIso>?): Boolean =
            size > maxEntries
    }

    @Volatile
    private var latestResolved: ResolvedBlurayIso? = null

    @Synchronized
    fun get(originalUrl: String): ResolvedBlurayIso? = entries[originalUrl]?.also { latestResolved = it }

    @Synchronized
    fun put(resolved: ResolvedBlurayIso) {
        entries[resolved.sourceUrl] = resolved
        latestResolved = resolved
    }

    @Synchronized
    fun updateResolvedUri(originalUrl: String, newCdnUri: Uri): ResolvedBlurayIso? {
        val existing = entries[originalUrl] ?: return null
        val updated = existing.copy(resolvedCdnUri = newCdnUri)
        entries[originalUrl] = updated
        if (latestResolved?.sourceUrl == originalUrl) {
            latestResolved = updated
        }
        return updated
    }

    /** Latest resolved playlist's PID -> language map for [BlurayTsPayloadReaderFactory]. */
    fun latestStreamLanguagesByPid(): Map<Int, String?> =
        latestResolved?.streamLanguagesByPid().orEmpty()

    /** Latest resolved playlist for duration & chapter fallback when server metadata is absent (STRM ISO). */
    fun latestPlaylist(): MplsPlaylist? = latestResolved?.playlist

    /** Clears the active-item pointer when a new non-ISO item starts loading. */
    @Synchronized
    fun clearLatest() {
        latestResolved = null
    }
}

/**
 * [DataSource] that transparently intercepts remote Blu-ray `.iso` streams, parses UDF 2.50/2.60
 * and BDMV MPLS playlists via lightweight HTTP Range reads, and serves the main feature's M2TS
 * extents as a seekable virtual 188-byte MPEG-TS stream backed by [QuarkRangeDataSource].
 * Non-ISO streams pass straight through to [upstreamFactory] with zero extra requests.
 */
@OptIn(UnstableApi::class)
internal class BlurayIsoDataSource(
    private val upstreamFactory: () -> DataSource,
    private val calls: Call.Factory,
    private val chunkSize: Long,
    private val prefetchCount: Int,
    private val registry: QuarkPrefetchRegistry,
    private val sessionCache: BlurayIsoSessionCache,
    private val adaptive: Boolean = false,
    private val hedge: Int = 0,
    private val earlyGet: Boolean = false,
    private val onPlaylistResolved: ((MplsPlaylist) -> Unit)? = null,
) : DataSource {
    private val listeners = mutableListOf<TransferListener>()

    // Pass-through mode state.
    private var passthrough: DataSource? = null
    private var passthroughPrefetch: ByteArray? = null
    private var passthroughPrefetchPos = 0
    private var passthroughPrefetchLen = 0

    // Virtual Blu-ray TS mode state.
    private var activeIso: ResolvedBlurayIso? = null
    private var extentReader: DataSource? = null
    private var currentExtentIndex = -1
    private var extentLogicalStarts: LongArray = LongArray(0)
    private var m2tsLogicalPos = 0L
    private var tsRemaining = 0L
    private var requestHeaders: Map<String, String> = emptyMap()
    private val scratch = ByteArray(M2TS_SCRATCH_BYTES)
    private var scratchPos = 0
    private var scratchLen = 0

    override fun addTransferListener(transferListener: TransferListener) {
        listeners.add(transferListener)
        passthrough?.addTransferListener(transferListener)
        extentReader?.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        closeInternal()
        requestHeaders = dataSpec.httpRequestHeaders
        val originalUrl = dataSpec.uri.toString()

        // Fast path: already resolved as a Blu-ray ISO in this session.
        val cached = sessionCache.get(originalUrl)
        if (cached != null) {
            return openVirtualTs(cached, dataSpec)
        }

        // Open normal upstream first so server 302 redirects resolve and non-ISO files pay zero extra RTTs.
        val upstream = createUpstream()
        val openedLength = upstream.open(dataSpec)
        val resolvedUri = upstream.uri ?: dataSpec.uri
        val headers = upstream.responseHeaders

        val isoByMetadata = isIsoUrlOrHeaders(resolvedUri, headers) ||
            isIsoUrlOrHeaders(dataSpec.uri, headers)
        var probeBytes: ByteArray? = null
        var probeCount = 0

        val shouldProbeUdf = if (isoByMetadata) {
            true
        } else if (dataSpec.position == 0L && openedLength >= ISO_SNIFF_MIN_BYTES) {
            // ISO9660/UDF system area (0x0000..0x7FFF) is 32 KiB of zeroes; peek 16 bytes cheaply.
            val buf = ByteArray(ISO_SYSTEM_AREA_PROBE_BYTES)
            var got = 0
            while (got < buf.size) {
                val n = upstream.read(buf, got, buf.size - got)
                if (n == C.RESULT_END_OF_INPUT) break
                got += n
            }
            probeBytes = buf
            probeCount = got
            got == buf.size && buf.all { it == 0.toByte() }
        } else {
            false
        }

        if (!shouldProbeUdf) {
            passthrough = upstream
            passthroughPrefetch = probeBytes
            passthroughPrefetchPos = 0
            passthroughPrefetchLen = probeCount
            return openedLength
        }

        val totalIsoLength = resolveTotalIsoLength(openedLength, dataSpec.position, headers)
        if (totalIsoLength <= UDF_VRS_OFFSET + UDF_VRS_LENGTH) {
            passthrough = upstream
            passthroughPrefetch = probeBytes
            passthroughPrefetchPos = 0
            passthroughPrefetchLen = probeCount
            return openedLength
        }

        // Close the initial upstream immediately so we don't keep a 2 MiB prefetch running during UDF parse.
        safeClose(upstream)

        val resolved = try {
            resolveBlurayIso(originalUrl, resolvedUri, totalIsoLength)?.copy(ticketSource = headers[SOURCE_HEADER]?.firstOrNull())
        } catch (e: InterruptedIOException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "UDF/MPLS resolve failed; falling back to pass-through: ${e.javaClass.simpleName}: ${e.message}")
            null
        }

        if (resolved == null) {
            // Not a valid Blu-ray UDF ISO; reopen upstream cleanly for normal container playback.
            val fallback = createUpstream()
            val fallbackLen = fallback.open(dataSpec)
            passthrough = fallback
            return fallbackLen
        }

        sessionCache.put(resolved)
        onPlaylistResolved?.invoke(resolved.playlist)
        return openVirtualTs(resolved, dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0

        val iso = activeIso
        if (iso != null) {
            return readVirtualTs(iso, buffer, offset, length)
        }

        val prefetched = passthroughPrefetch
        if (prefetched != null && passthroughPrefetchPos < passthroughPrefetchLen) {
            val avail = passthroughPrefetchLen - passthroughPrefetchPos
            val copy = minOf(length, avail)
            System.arraycopy(prefetched, passthroughPrefetchPos, buffer, offset, copy)
            passthroughPrefetchPos += copy
            if (passthroughPrefetchPos >= passthroughPrefetchLen) {
                passthroughPrefetch = null
                passthroughPrefetchPos = 0
                passthroughPrefetchLen = 0
            }
            return copy
        }

        val delegate = passthrough ?: return C.RESULT_END_OF_INPUT
        return delegate.read(buffer, offset, length)
    }

    override fun getUri(): Uri? {
        if (activeIso != null) return VIRTUAL_TS_URI
        return passthrough?.uri
    }

    override fun getResponseHeaders(): Map<String, List<String>> {
        if (activeIso != null) return VIRTUAL_TS_HEADERS
        return passthrough?.responseHeaders ?: emptyMap()
    }

    override fun close() {
        closeInternal()
    }

    private fun closeInternal() {
        safeClose(passthrough)
        passthrough = null
        passthroughPrefetch = null
        passthroughPrefetchPos = 0
        passthroughPrefetchLen = 0

        safeClose(extentReader)
        extentReader = null
        activeIso = null
        currentExtentIndex = -1
        extentLogicalStarts = LongArray(0)
        m2tsLogicalPos = 0L
        tsRemaining = 0L
        scratchPos = 0
        scratchLen = 0
    }

    private fun createUpstream(): DataSource = upstreamFactory().also { ds ->
        for (listener in listeners) ds.addTransferListener(listener)
    }

    private fun openVirtualTs(iso: ResolvedBlurayIso, dataSpec: DataSpec): Long {
        val tsPos = dataSpec.position
        if (tsPos < 0L || tsPos > iso.totalTsBytes) {
            throw EOFException("Virtual TS position $tsPos out of bounds ${iso.totalTsBytes}")
        }
        val available = iso.totalTsBytes - tsPos
        val requested = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
            available
        } else {
            minOf(dataSpec.length, available)
        }

        activeIso = iso
        extentLogicalStarts = computeExtentLogicalStarts(iso.m2tsExtents)
        m2tsLogicalPos = tsPositionToM2tsByteOffset(tsPos)
        tsRemaining = requested
        currentExtentIndex = -1
        scratchPos = 0
        scratchLen = 0
        return requested
    }

    private fun readVirtualTs(iso: ResolvedBlurayIso, out: ByteArray, outOffset: Int, length: Int): Int {
        if (tsRemaining <= 0L) return C.RESULT_END_OF_INPUT
        val maxOut = minOf(length.toLong(), tsRemaining).toInt()
        var writtenTotal = 0

        while (writtenTotal == 0 && tsRemaining > 0L) {
            if (scratchPos >= scratchLen) {
                if (!refillScratch(iso)) {
                    return if (writtenTotal > 0) writtenTotal else C.RESULT_END_OF_INPUT
                }
            }
            val avail = scratchLen - scratchPos
            val outLimit = maxOut - writtenTotal
            val produced = stripM2tsToTs(
                m2ts = scratch,
                m2tsOffset = scratchPos,
                m2tsLen = avail,
                startM2tsLogicalPos = m2tsLogicalPos,
                out = out,
                outOffset = outOffset + writtenTotal,
                maxOutLen = outLimit,
            )
            if (produced == 0) {
                // Scratch only held part of a 4-byte BDAV header; consume it and refill.
                m2tsLogicalPos += avail.toLong()
                scratchPos = 0
                scratchLen = 0
            } else {
                val consumed = m2tsBytesConsumedForTsOutput(m2tsLogicalPos, produced).toInt()
                scratchPos += consumed
                m2tsLogicalPos += consumed.toLong()
                tsRemaining -= produced.toLong()
                writtenTotal += produced
            }
        }
        return if (writtenTotal > 0) writtenTotal else C.RESULT_END_OF_INPUT
    }

    private fun refillScratch(iso: ResolvedBlurayIso): Boolean {
        val currentIso = activeIso ?: iso
        if (m2tsLogicalPos >= currentIso.totalM2tsBytes) return false

        val extentIdx = findExtentIndex(extentLogicalStarts, m2tsLogicalPos)
        if (extentIdx < 0 || extentIdx >= currentIso.m2tsExtents.size) return false

        val extent = currentIso.m2tsExtents[extentIdx]
        val extentStart = extentLogicalStarts[extentIdx]
        val offsetInExtent = m2tsLogicalPos - extentStart
        val remainingInExtent = extent.length - offsetInExtent
        if (remainingInExtent <= 0L) return false

        if (currentExtentIndex != extentIdx || extentReader == null) {
            openExtentAt(currentIso, extentIdx, extent.isoOffset + offsetInExtent)
        }

        val toRead = minOf(scratch.size.toLong(), remainingInExtent).toInt()
        val reader = extentReader ?: return false
        val got = try {
            reader.read(scratch, 0, toRead)
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            if (e.responseCode == 401 || e.responseCode == 403) {
                val refreshed = refreshExpiredCdnUri(currentIso)
                openExtentAt(refreshed, extentIdx, extent.isoOffset + offsetInExtent)
                extentReader?.read(scratch, 0, toRead) ?: C.RESULT_END_OF_INPUT
            } else {
                throw e
            }
        } catch (e: IOException) {
            val cause = e.cause
            if (cause is HttpDataSource.InvalidResponseCodeException &&
                (cause.responseCode == 401 || cause.responseCode == 403)
            ) {
                val refreshed = refreshExpiredCdnUri(currentIso)
                openExtentAt(refreshed, extentIdx, extent.isoOffset + offsetInExtent)
                extentReader?.read(scratch, 0, toRead) ?: C.RESULT_END_OF_INPUT
            } else {
                throw e
            }
        }

        if (got <= 0) {
            // Reached end of this extent; close so next iteration advances cleanly if more extents exist.
            safeClose(extentReader)
            extentReader = null
            currentExtentIndex = -1
            return false
        }
        scratchPos = 0
        scratchLen = got
        return true
    }

    private fun openExtentAt(iso: ResolvedBlurayIso, extentIndex: Int, isoOffset: Long) {
        safeClose(extentReader)
        extentReader = null
        currentExtentIndex = -1

        val reader = openPhysicalQuarkOrHttpReader(iso, isoOffset)
        extentReader = reader
        currentExtentIndex = extentIndex
    }

    private fun openPhysicalQuarkOrHttpReader(iso: ResolvedBlurayIso, isoOffset: Long): DataSource {
        var current = iso
        var retriedRefresh = false
        while (true) {
            val reader = createPhysicalExtentReader(current.ticketSource)
            // Pass LENGTH_UNSET so QuarkRangeDataSource activates its chunked prefetch loop on
            // cloud URLs while starting at the exact physical ISO byte offset.
            val spec = DataSpec.Builder()
                .setUri(current.resolvedCdnUri)
                .setPosition(isoOffset)
                .setLength(C.LENGTH_UNSET.toLong())
                .build()
            try {
                reader.open(spec)
                return reader
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                safeClose(reader)
                if (!retriedRefresh && (e.responseCode == 401 || e.responseCode == 403)) {
                    retriedRefresh = true
                    current = refreshExpiredCdnUri(current)
                } else {
                    throw e
                }
            } catch (e: IOException) {
                safeClose(reader)
                throw e
            }
        }
    }

    private fun createPhysicalExtentReader(ticketSource: String?): DataSource {
        val pending = ThreadLocal<Call?>()
        val httpFactory = OkHttpDataSource.Factory(TrackingCallFactory(calls, pending))
        val canceling = CancelingDataSource(httpFactory.createDataSource(), pending)
        val quark = QuarkRangeDataSource(
            upstream = canceling,
            chunkSize = chunkSize,
            prefetchCount = prefetchCount,
            calls = calls,
            registry = registry,
            inheritedSource = ticketSource,
            hedge = hedge,
            earlyGet = earlyGet,
            adaptive = adaptive,
        )
        for (listener in listeners) quark.addTransferListener(listener)
        return quark
    }

    private fun refreshExpiredCdnUri(iso: ResolvedBlurayIso): ResolvedBlurayIso {
        Log.i(TAG, "Refreshing expired CDN URI for Blu-ray ISO session")
        val builder = Request.Builder()
            .url(iso.sourceUrl)
            .header("Range", "bytes=0-0")
        for ((k, v) in requestHeaders) {
            if (!k.equals("Range", ignoreCase = true)) {
                builder.header(k, v)
            }
        }
        val call = calls.newCall(builder.build())
        val freshUri = call.execute().use { response ->
            if (!response.isSuccessful && response.code != 206) {
                throw IOException("CDN URI refresh failed with HTTP ${response.code}")
            }
            Uri.parse(response.request.url.toString())
        }
        val updated = sessionCache.updateResolvedUri(iso.sourceUrl, freshUri)
            ?: iso.copy(resolvedCdnUri = freshUri)
        activeIso = updated
        return updated
    }

    private fun resolveBlurayIso(
        originalUrl: String,
        resolvedCdnUri: Uri,
        totalIsoLength: Long,
    ): ResolvedBlurayIso? {
        val rangeBacking = HttpIsoRandomAccess(
            calls = calls,
            uri = resolvedCdnUri,
            totalLength = totalIsoLength,
            extraHeaders = if (resolvedCdnUri.toString() == originalUrl) requestHeaders else emptyMap(),
        )
        val paged = PagedIsoReader(rangeBacking)

        val vrs = paged.readFully(UDF_VRS_OFFSET, UDF_VRS_LENGTH)
        if (!isUdfVolume(vrs)) {
            Log.i(TAG, "Not a UDF volume (no BEA01+NSR02/03 signature)")
            return null
        }

        val udf = UdfVolume(paged)
        val streamEntries = udf.listDirectory("BDMV/STREAM")
            .filter { !it.isDirectory && it.name.endsWith(".m2ts", ignoreCase = true) }
        if (streamEntries.isEmpty()) {
            Log.i(TAG, "UDF volume has no BDMV/STREAM/*.m2ts entries")
            return null
        }

        val streamByFileName = LinkedHashMap<String, UdfEntry>(streamEntries.size)
        for (entry in streamEntries) {
            streamByFileName[entry.name] = entry
        }

        val playlistEntries = udf.listDirectory("BDMV/PLAYLIST")
            .filter { !it.isDirectory && it.name.endsWith(".mpls", ignoreCase = true) }
        if (playlistEntries.isEmpty()) {
            Log.i(TAG, "UDF volume has no BDMV/PLAYLIST/*.mpls entries")
            return null
        }

        val playlists = ArrayList<MplsPlaylist>(playlistEntries.size)
        for (entry in playlistEntries) {
            val bytes = try {
                udf.readFile(entry, maxBytes = MPLS_MAX_FILE_BYTES)
            } catch (e: IOException) {
                Log.w(TAG, "Skipping unreadable playlist ${entry.name}: ${e.message}")
                continue
            }
            val parsed = MplsParser.parse(entry.name, bytes)
            if (parsed != null) playlists.add(parsed)
        }

        val selected = MplsParser.selectMainPlaylist(playlists, streamByFileName.keys)
        if (selected == null) {
            Log.i(TAG, "No playable MPLS playlist among ${playlists.size} parsed")
            return null
        }

        // Log top 5 longest playlists (by duration) to aid diagnostics on multi-playlist discs.
        val topSummary = playlists
            .sortedByDescending { it.totalDurationMs }
            .take(6)
            .joinToString("; ") { pl ->
                val f = pl.playItems.firstOrNull()
                "${pl.name}(dur=${pl.totalDurationMs / 1000}s,clips=${pl.playItems.size},ch=${pl.chapters.size},aud=${f?.audioStreams?.size ?: 0},pg=${f?.pgStreams?.size ?: 0})"
            }
        Log.i(TAG, "Top playlists: $topSummary")

        val m2tsExtents = resolvePlaylistByteExtents(selected, streamByFileName)
        if (m2tsExtents.isEmpty()) {
            Log.i(TAG, "Selected playlist ${selected.name} resolved to 0 byte extents")
            return null
        }

        val totalM2tsBytes = m2tsExtents.sumOf { it.length }
        val totalTsBytes = totalVirtualTsBytes(totalM2tsBytes)
        if (totalTsBytes <= 0L) return null

        val firstItem = selected.playItems.firstOrNull()
        val audioCount = firstItem?.audioStreams?.size ?: 0
        val pgCount = firstItem?.pgStreams?.size ?: 0
        Log.i(
            TAG,
            "Resolved ISO: playlists=${playlists.size} selected=${selected.name} " +
                "durationMs=${selected.totalDurationMs} clips=${selected.playItems.size} " +
                "extents=${m2tsExtents.size} audio=$audioCount pgs=$pgCount tsBytes=$totalTsBytes",
        )

        return ResolvedBlurayIso(
            sourceUrl = originalUrl,
            resolvedCdnUri = resolvedCdnUri,
            isoTotalLength = totalIsoLength,
            playlist = selected,
            m2tsExtents = m2tsExtents,
            totalM2tsBytes = totalM2tsBytes,
            totalTsBytes = totalTsBytes,
        )
    }

    private fun resolveTotalIsoLength(
        openedLength: Long,
        position: Long,
        headers: Map<String, List<String>>,
    ): Long {
        if (openedLength > 0L) return position + openedLength
        val contentRange = headers.entries.firstOrNull {
            it.key.equals("Content-Range", ignoreCase = true)
        }?.value?.firstOrNull()
        if (contentRange != null) {
            val totalStr = contentRange.substringAfter('/', "").trim()
            totalStr.toLongOrNull()?.let { if (it > 0L) return it }
        }
        val contentLength = headers.entries.firstOrNull {
            it.key.equals("Content-Length", ignoreCase = true)
        }?.value?.firstOrNull()?.toLongOrNull()
        if (contentLength != null && contentLength > 0L) return position + contentLength
        return C.LENGTH_UNSET.toLong()
    }

    private fun safeClose(source: DataSource?) {
        if (source == null) return
        try {
            source.close()
        } catch (_: IOException) {
            // Closing an abandoned upstream or extent reader is best-effort.
        }
    }

    companion object {
        private val VIRTUAL_TS_URI: Uri = Uri.parse(BLURAY_ISO_VIRTUAL_URI)
        private val VIRTUAL_TS_HEADERS: Map<String, List<String>> = mapOf(
            "Content-Type" to listOf("video/mp2t"),
            BLURAY_ISO_HEADER to listOf("1"),
        )

        private fun computeExtentLogicalStarts(extents: List<UdfExtent>): LongArray {
            val starts = LongArray(extents.size)
            var acc = 0L
            for (i in extents.indices) {
                starts[i] = acc
                acc += extents[i].length.coerceAtLeast(0L)
            }
            return starts
        }

        private fun findExtentIndex(starts: LongArray, target: Long): Int {
            var lo = 0
            var hi = starts.size - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (starts[mid] <= target) {
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            return lo - 1
        }
    }
}

/**
 * Lightweight OkHttp Range-backed [IsoRandomAccess] used strictly for reading UDF descriptors and
 * small BDMV `.mpls` metadata files (64 KiB pages via [PagedIsoReader]).
 */
private class HttpIsoRandomAccess(
    private val calls: Call.Factory,
    private val uri: Uri,
    override val totalLength: Long,
    private val extraHeaders: Map<String, String> = emptyMap(),
) : IsoRandomAccess {
    @Throws(IOException::class)
    override fun readFully(offset: Long, length: Int): ByteArray {
        if (length == 0) return ByteArray(0)
        if (offset < 0L || length < 0 || offset + length.toLong() > totalLength) {
            throw EOFException("ISO range [$offset, ${offset + length.toLong()}) exceeds $totalLength")
        }
        val endInclusive = offset + length.toLong() - 1L
        val builder = Request.Builder()
            .url(uri.toString())
            .header("Range", "bytes=$offset-$endInclusive")
        for ((k, v) in extraHeaders) {
            if (!k.equals("Range", ignoreCase = true)) {
                builder.header(k, v)
            }
        }
        val call = calls.newCall(builder.build())
        return call.execute().use { response ->
            if (response.code != 206 && response.code != 200) {
                throw IOException("ISO metadata range HTTP ${response.code} at $offset+$length")
            }
            val body = response.body ?: throw EOFException("Empty ISO metadata response at $offset+$length")
            val stream = body.byteStream()
            val out = ByteArray(length)
            var filled = 0
            while (filled < length) {
                val n = stream.read(out, filled, length - filled)
                if (n < 0) break
                filled += n
            }
            if (filled < length) {
                throw EOFException("Short ISO metadata read at $offset: got $filled, expected $length")
            }
            out
        }
    }
}
