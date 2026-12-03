package com.example

import com.example.ota.OtaCheckResult
import com.example.ota.OtaUpdaterClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class OtaUpdaterClientTest {

    @Test
    fun `checkForUpdate returns UpdateAvailable when remote versionCode is newer`() = runBlocking {
        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()
        val json = """
            {
              "versionCode": 999,
              "versionName": "2.0.0",
              "sha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
              "sizeBytes": 54000000,
              "apkName": "MAXXENDATA-v2.0.0.apk",
              "releaseNotes": "OTA auto-update test",
              "downloadUrl": "http://127.0.0.1:$port/api/download?assetId=1"
            }
        """.trimIndent()

        val future = executor.submit {
            server.accept().use { sock ->
                val reader = sock.getInputStream().bufferedReader()
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val bodyBytes = json.toByteArray(StandardCharsets.UTF_8)
                val out = sock.getOutputStream()
                out.write(
                    (
                        "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: application/json\r\n" +
                            "Content-Length: ${bodyBytes.size}\r\n" +
                            "Connection: close\r\n\r\n"
                        ).toByteArray(StandardCharsets.US_ASCII)
                )
                out.write(bodyBytes)
                out.flush()
            }
        }

        try {
            val client = OtaUpdaterClient()
            val res = client.checkForUpdate("http://127.0.0.1:$port", "")
            assertTrue(res.isSuccess)
            val check = res.getOrThrow()
            assertTrue(check is OtaCheckResult.UpdateAvailable)
            val available = check as OtaCheckResult.UpdateAvailable
            assertEquals(999, available.release.versionCode)
            assertEquals("2.0.0", available.release.versionName)
        } finally {
            future.get()
            executor.shutdownNow()
            server.close()
        }
    }
}
