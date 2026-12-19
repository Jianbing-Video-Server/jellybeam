package tv.jellybeam.player

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudReadPolicyTest {
    @Test fun lookupRetriesTransientFailureButStopsAtThreeAndNeverRetriesCdnRanges() {
        fun attempts(path: String, codes: List<Int>): Int {
            var calls = 0
            val client = OkHttpClient().withTicketSource().newBuilder().addInterceptor { chain ->
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(codes[calls++]).message("Test").body("".toResponseBody()).build()
            }.build()
            val request = Request.Builder().url("https://server.example/$path").build()
            client.newCall(request).execute().use { assertEquals(codes.last(), it.code) }
            return calls
        }
        val path = "Videos/id/stream?static=true"
        assertEquals(2, attempts(path, listOf(500, 206)))
        assertEquals(3, attempts(path, listOf(502, 503, 504)))
        assertEquals(1, attempts(path, listOf(404)))
        assertEquals(1, attempts("file", listOf(500)))
    }

    @Test fun onlyTransientLookupFailuresRetry() {
        listOf(403, 408, 429, 500, 502, 503, 504).forEach { assertTrue(retryLookup(it)) }
        listOf(200, 206, 302, 400, 401, 404, 416).forEach { assertFalse(retryLookup(it)) }
    }

    @Test fun staticRedirectCarriesProviderWithoutModifyingSignedUrl() {
        val client = OkHttpClient().withTicketSource().newBuilder().addInterceptor { chain ->
            val ticket = Request.Builder().url("http://local.example/original/key.mkv?jb_source=mobile").build()
            val redirect = Response.Builder().request(ticket).protocol(Protocol.HTTP_1_1)
                .code(302).message("Found").build()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("".toResponseBody()).priorResponse(redirect)
                .header(SOURCE_HEADER, "quark").build()
        }.build()
        val request = Request.Builder().url("https://cdn.example/file?signature=sample").build()
        client.newCall(request).execute().use {
            assertEquals("mobile", it.header(SOURCE_HEADER))
            assertEquals(request.url, it.request.url)
        }
    }

    @Test fun ticketOverridesCdnHeuristics() {
        assertEquals(CloudReadPolicy.QUARK, cloudReadPolicy("quark", "new.example"))
        assertEquals(CloudReadPolicy.MOBILE, cloudReadPolicy("mobile", "new.example"))
        assertEquals(CloudReadPolicy.DIRECT, cloudReadPolicy("115", "cdn.drive.quark.cn"))
    }

    @Test fun legacyLinksOnlyRecognizeKnownHosts() {
        assertEquals(CloudReadPolicy.QUARK, cloudReadPolicy(null, "cdn.pds.quark.cn"))
        assertEquals(CloudReadPolicy.QUARK, cloudReadPolicy(null, "cdn.drive.quark.cn"))
        assertEquals(CloudReadPolicy.MOBILE, cloudReadPolicy(null, "cdn.cmecloud.cn"))
        assertEquals(CloudReadPolicy.DIRECT, cloudReadPolicy(null, "cdn.drive.quark.cn.example"))
        assertEquals(CloudReadPolicy.DIRECT, cloudReadPolicy(null, null))
    }

    @Test fun onlyExactPartialResponsesCanFillBlocks() {
        assertTrue(validRange(206, "bytes 4-7/10", 4, 4, 10))
        assertFalse(validRange(200, "bytes 4-7/10", 4, 4, 10))
        assertFalse(validRange(206, "bytes 4-8/10", 4, 4, 10))
        assertFalse(validRange(206, null, 4, 4, 10))
    }
}
