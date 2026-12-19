package roundbook.visits

import java.net.HttpURLConnection
import java.net.URL

enum class Status { Pending, Synced, Rejected }

fun upload(server: String, id: String, json: String, response: (Int) -> Unit = {}): Status {
    val connection = URL("$server/visits/$id").openConnection() as HttpURLConnection
    return try {
        connection.apply {
            requestMethod = "PUT"
            instanceFollowRedirects = false
            connectTimeout = 10000
            readTimeout = 15000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Idempotency-Key", id)
        }
        connection.outputStream.use { it.write(json.toByteArray()) }
        when (connection.responseCode.also(response)) {
            200, 201, 204 -> Status.Synced
            408, 425, 429 -> Status.Pending
            in 400..499 -> Status.Rejected
            else -> Status.Pending
        }
    } finally {
        connection.disconnect()
    }
}
