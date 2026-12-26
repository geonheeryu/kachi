package me.rgunny.kachi.notification.worker.support

import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * 요청을 끝까지 읽은 뒤 응답 없이 연결을 닫는 로컬 HTTP 서버.
 *
 * 연결마다 처음 [answeredPerConnection]건에는 200으로 답하고 연결을 열어 둔다.
 */
class RequestDroppingServer(private val answeredPerConnection: Int = 0) : AutoCloseable {
    private val serverSocket = ServerSocket(0, BACKLOG, InetAddress.getByName(LOOPBACK_HOST))
    private val requestCount = AtomicInteger()
    private val acceptedSockets = CopyOnWriteArrayList<Socket>()
    private val acceptor = thread(isDaemon = true, name = "request-dropping-server") { acceptLoop() }

    val baseUrl: String = "http://$LOOPBACK_HOST:${serverSocket.localPort}"

    /** 지금까지 끝까지 읽은 요청 수. */
    val receivedRequests: Int
        get() = requestCount.get()

    override fun close() {
        serverSocket.close()
        acceptedSockets.forEach { runCatching { it.close() } }
        acceptor.join(CLOSE_WAIT_MILLIS)
    }

    private fun acceptLoop() {
        while (!serverSocket.isClosed) {
            val socket = try {
                serverSocket.accept()
            } catch (exception: SocketException) {
                return
            }
            acceptedSockets += socket
            thread(isDaemon = true, name = "request-dropping-connection") { socket.use(::serve) }
        }
    }

    private fun serve(socket: Socket) {
        var answered = 0
        try {
            while (readRequest(socket.getInputStream())) {
                requestCount.incrementAndGet()
                if (answered++ == answeredPerConnection) {
                    return
                }
                socket.getOutputStream().apply {
                    write(OK_RESPONSE)
                    flush()
                }
            }
        } catch (exception: IOException) {
            return
        }
    }

    private fun readRequest(input: InputStream): Boolean {
        val head = readUntil(input, HEAD_END) ?: return false
        val contentLength = CONTENT_LENGTH.find(head)?.groupValues?.get(1)?.toInt()
        if (contentLength != null) {
            return input.readNBytes(contentLength).size == contentLength
        }
        return readUntil(input, CHUNKED_BODY_END) != null
    }

    private fun readUntil(input: InputStream, end: String): String? {
        val text = StringBuilder()
        while (!text.endsWith(end)) {
            val byte = input.read()
            if (byte < 0) {
                return null
            }
            text.append(byte.toChar())
        }
        return text.toString()
    }

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
        const val BACKLOG = 50
        const val CLOSE_WAIT_MILLIS = 1_000L
        const val HEAD_END = "\r\n\r\n"
        const val CHUNKED_BODY_END = "0\r\n\r\n"
        const val OK_BODY = """{"ok":true,"result":{"message_id":1}}"""
        val CONTENT_LENGTH = Regex("(?i)\r\ncontent-length: *(\\d+)")
        val OK_RESPONSE = (
            "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${OK_BODY.length}\r\n\r\n$OK_BODY"
            ).toByteArray()
    }
}
