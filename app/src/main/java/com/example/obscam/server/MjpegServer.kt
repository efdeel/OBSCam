package com.example.obscam.server

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList

class MjpegServer(val port: Int = 8080) {

    private val TAG = "MjpegServer"

    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    private val activeClients = CopyOnWriteArrayList<OutputStream>()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _clientCount = MutableStateFlow(0)
    val clientCount: StateFlow<Int> = _clientCount.asStateFlow()

    private val _fps = MutableStateFlow(0)
    val fps: StateFlow<Int> = _fps.asStateFlow()

    private var frameCounter = 0
    private var lastFpsTimestamp = System.currentTimeMillis()

    @Synchronized
    fun start() {
        if (_isRunning.value) return

        try {
            serverSocket = ServerSocket(port).apply {
                reuseAddress = true
            }
            _isRunning.value = true
            Log.i(TAG, "MJPEG Server started on port $port")

            serverJob = scope.launch {
                while (_isRunning.value) {
                    try {
                        val socket = serverSocket?.accept() ?: break
                        launch { handleClientSocket(socket) }
                    } catch (e: SocketException) {
                        Log.d(TAG, "ServerSocket closed: ${e.message}")
                        break
                    } catch (e: Exception) {
                        Log.e(TAG, "Error accepting connection: ${e.message}", e)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start server on port $port: ${e.message}", e)
            _isRunning.value = false
        }
    }

    @Synchronized
    fun stop() {
        if (!_isRunning.value) return
        _isRunning.value = false

        for (client in activeClients) {
            try {
                client.close()
            } catch (_: Exception) {}
        }
        activeClients.clear()
        _clientCount.value = 0

        try {
            serverSocket?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing server socket: ${e.message}")
        }
        serverSocket = null

        serverJob?.cancel()
        serverJob = null
        Log.i(TAG, "MJPEG Server stopped")
    }

    private suspend fun handleClientSocket(socket: Socket) = withContext(Dispatchers.IO) {
        try {
            socket.soTimeout = 10000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
            val requestLine = reader.readLine() ?: return@withContext

            Log.d(TAG, "HTTP Request: $requestLine")

            val outputStream = socket.getOutputStream()

            when {
                requestLine.contains("/video") || requestLine.contains("/mjpeg") || requestLine.contains("/stream") -> {
                    // MJPEG Raw Stream for OBS / VLC / Direct Players
                    sendMjpegHeaders(outputStream)
                    activeClients.add(outputStream)
                    _clientCount.value = activeClients.size

                    while (_isRunning.value && !socket.isClosed && socket.isConnected) {
                        delay(1000)
                    }

                    activeClients.remove(outputStream)
                    _clientCount.value = activeClients.size
                }
                requestLine.contains("/help") || requestLine.contains("/guide") -> {
                    // Detailed Guide Web Page
                    val htmlContent = getWebGuideHtml()
                    sendHtmlResponse(outputStream, htmlContent)
                    socket.close()
                }
                else -> {
                    // Root path: Pure Fullscreen HTML Player for OBS Browser Source!
                    val htmlContent = getFullscreenPlayerHtml()
                    sendHtmlResponse(outputStream, htmlContent)
                    socket.close()
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Client socket finished or disconnected: ${e.message}")
        } finally {
            try {
                if (!socket.isClosed) socket.close()
            } catch (_: Exception) {}
        }
    }

    private fun sendMjpegHeaders(outputStream: OutputStream) {
        val headers = ("HTTP/1.1 200 OK\r\n" +
                "Connection: keep-alive\r\n" +
                "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                "Pragma: no-cache\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Content-Type: multipart/x-mixed-replace; boundary=--frame\r\n\r\n")
        outputStream.write(headers.toByteArray(Charsets.UTF_8))
        outputStream.flush()
    }

    private fun sendHtmlResponse(outputStream: OutputStream, htmlContent: String) {
        val bytes = htmlContent.toByteArray(Charsets.UTF_8)
        val httpResponse = ("HTTP/1.1 200 OK\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Connection: close\r\n\r\n")
        outputStream.write(httpResponse.toByteArray(Charsets.UTF_8))
        outputStream.write(bytes)
        outputStream.flush()
    }

    fun onNewFrame(jpegBytes: ByteArray) {
        if (!_isRunning.value || activeClients.isEmpty()) return

        // Calculate FPS
        frameCounter++
        val now = System.currentTimeMillis()
        if (now - lastFpsTimestamp >= 1000) {
            _fps.value = frameCounter
            frameCounter = 0
            lastFpsTimestamp = now
        }

        val header = ("--frame\r\n" +
                "Content-Type: image/jpeg\r\n" +
                "Content-Length: ${jpegBytes.size}\r\n\r\n").toByteArray(Charsets.UTF_8)

        val footer = "\r\n".toByteArray(Charsets.UTF_8)

        val toRemove = mutableListOf<OutputStream>()

        for (client in activeClients) {
            try {
                synchronized(client) {
                    client.write(header)
                    client.write(jpegBytes)
                    client.write(footer)
                    client.flush()
                }
            } catch (e: Exception) {
                // Client disconnected
                toRemove.add(client)
            }
        }

        if (toRemove.isNotEmpty()) {
            activeClients.removeAll(toRemove)
            _clientCount.value = activeClients.size
        }
    }

    private fun getFullscreenPlayerHtml(): String {
        return """
            <!DOCTYPE html>
            <html lang="id">
            <head>
                <meta charset="UTF-8">
                <style>
                    * { margin: 0; padding: 0; box-sizing: border-box; }
                    html, body {
                        width: 100vw;
                        height: 100vh;
                        background-color: #000000;
                        overflow: hidden;
                        display: flex;
                        justify-content: center;
                        align-items: center;
                    }
                    img {
                        width: 100%;
                        height: 100%;
                        object-fit: contain;
                    }
                </style>
            </head>
            <body>
                <img src="/video" alt="OBS Cam Feed" />
            </body>
            </html>
        """.trimIndent()
    }

    private fun getWebGuideHtml(): String {
        return """
            <!DOCTYPE html>
            <html lang="id">
            <head>
                <meta charset="UTF-8">
                <title>OBS Cam Guide</title>
                <style>
                    body { font-family: sans-serif; background: #121212; color: #fff; padding: 20px; text-align: center; }
                    h1 { color: #64B5F6; }
                    code { background: #333; padding: 4px 8px; border-radius: 4px; color: #03DAC6; }
                </style>
            </head>
            <body>
                <h1>📷 OBS Cam Status: Active</h1>
                <p>Stream URL: <code>/video</code></p>
            </body>
            </html>
        """.trimIndent()
    }
}
