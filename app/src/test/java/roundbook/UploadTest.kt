package roundbook.visits

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class UploadTest {
    @Test
    fun retryPreservesRequestAndAcceptsReplay() {
        val id = UUID.randomUUID().toString()
        val body = """{"id":"$id","shop":"Market"}"""
        val requests = mutableListOf<List<String>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val codes = listOf(503, 429, 408, 204, 201, 409).iterator()
        server.createContext("/") { exchange ->
            exchange.use {
                requests.add(listOf(it.requestMethod, it.requestURI.path,
                    it.requestHeaders.getFirst("Idempotency-Key").orEmpty(),
                    it.requestBody.bufferedReader().readText()))
                it.sendResponseHeaders(codes.next(), -1)
            }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}"
            fun attempt() = upload(url, id, body)
            repeat(3) { assertEquals(Status.Pending, attempt()) }
            assertEquals(Status.Synced, attempt())
            assertEquals(Status.Synced, attempt())
            assertEquals(Status.Rejected, attempt())
        } finally {
            server.stop(0)
        }
        assertEquals(List(6) { listOf("PUT", "/visits/$id", id, body) }, requests)
    }
}
