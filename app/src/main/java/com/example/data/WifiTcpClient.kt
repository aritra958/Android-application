package com.example.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Wi-Fi TCP client for ESP32 telemetry stream (default 192.168.4.1:23).
 * Reads newline-delimited JSON and sends "Z\n" re-zero commands.
 */
class WifiTcpClient(
    private val scope: CoroutineScope,
    private val onLineReceived: (String) -> Unit,
    private val onConnected: (String, Int) -> Unit,
    private val onDisconnected: (String?) -> Unit,
    private val onError: (String) -> Unit
) {
    @Volatile
    private var socket: Socket? = null
    private var workerJob: Job? = null

    val isConnected: Boolean
        get() = socket != null && socket?.isClosed == false

    fun connect(rawIp: String, rawPort: String) {
        val ip = rawIp.trim()
        val port = rawPort.trim().toIntOrNull()
        if (ip.isEmpty()) {
            onError("Enter a valid Wi-Fi host or IP address.")
            return
        }
        if (port == null || port !in 1..65535) {
            onError("TCP port must be between 1 and 65535.")
            return
        }

        disconnectInternal(notify = false, reason = null)

        workerJob = scope.launch(Dispatchers.IO) {
            var activeSocket: Socket? = null
            var errorMessage: String? = null
            try {
                val created = Socket()
                activeSocket = created
                created.connect(InetSocketAddress(ip, port), 3000)
                created.soTimeout = 500
                socket = created
                onConnected(ip, port)

                val input = created.getInputStream()
                val buf = ByteArray(1024)
                val lineBuf = StringBuilder()

                while (isActive && socket === created && !created.isClosed) {
                    val read = try {
                        input.read(buf)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    if (read < 0) break
                    if (read > 0) {
                        lineBuf.append(String(buf, 0, read, Charsets.UTF_8))
                        while (true) {
                            val nlIndex = lineBuf.indexOf('\n')
                            if (nlIndex < 0) break
                            val line = lineBuf.substring(0, nlIndex).trim()
                            lineBuf.delete(0, nlIndex + 1)
                            if (line.startsWith("{")) {
                                onLineReceived(line)
                            }
                        }
                        if (lineBuf.length > 8192) {
                            lineBuf.clear()
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Clean cancellation
            } catch (io: IOException) {
                val msg = io.message ?: "connection closed"
                if (socket == null) {
                    onError("Wi-Fi TCP connect failed: $msg")
                } else {
                    errorMessage = "Wi-Fi TCP disconnected: $msg"
                }
            } catch (exc: Exception) {
                val msg = exc.message ?: "unexpected error"
                if (socket == null) {
                    onError("Wi-Fi error: $msg")
                } else {
                    errorMessage = "Wi-Fi error: $msg"
                }
            } finally {
                val wasConnected = socket != null && socket === activeSocket
                if (socket === activeSocket) {
                    socket = null
                }
                if (activeSocket != null) {
                    runCatching { activeSocket.close() }
                }
                if (wasConnected) {
                    onDisconnected(errorMessage)
                }
            }
        }
    }

    suspend fun writeZeroCommand(): Result<Unit> = withContext(Dispatchers.IO) {
        val active = socket
        if (active == null || active.isClosed) {
            return@withContext Result.failure(IllegalStateException("Wi-Fi TCP socket is not connected."))
        }
        runCatching {
            val out = active.getOutputStream()
            out.write("Z\n".toByteArray(Charsets.UTF_8))
            out.flush()
        }
    }

    fun disconnect(reason: String? = null) {
        disconnectInternal(notify = true, reason = reason)
    }

    private fun disconnectInternal(notify: Boolean, reason: String?) {
        val oldJob = workerJob
        workerJob = null
        val oldSock = socket
        socket = null

        if (oldSock != null) {
            runCatching { oldSock.close() }
        }
        oldJob?.cancel()
        if (notify && (oldSock != null || reason != null)) {
            onDisconnected(reason)
        }
    }

    fun release() {
        disconnectInternal(notify = false, reason = null)
    }
}
