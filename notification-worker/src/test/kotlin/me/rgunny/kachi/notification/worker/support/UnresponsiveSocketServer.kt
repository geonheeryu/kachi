package me.rgunny.kachi.notification.worker.support

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * 연결을 받기만 하고 응답하지 않는 로컬 TCP 서버.
 *
 * 받은 연결은 [close]까지 열어 둔다.
 */
class UnresponsiveSocketServer : AutoCloseable {
    private val serverSocket = ServerSocket(0, BACKLOG, InetAddress.getByName(LOOPBACK_HOST))
    private val acceptedCount = AtomicInteger()
    private val acceptedSockets = CopyOnWriteArrayList<Socket>()
    private val acceptor = Thread(::acceptLoop, "unresponsive-socket-server").apply {
        isDaemon = true
        start()
    }

    val baseUrl: String = "http://$LOOPBACK_HOST:${serverSocket.localPort}"

    /** 지금까지 받은 연결 수. */
    val acceptedConnections: Int
        get() = acceptedCount.get()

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
            acceptedCount.incrementAndGet()
        }
    }

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
        const val BACKLOG = 50
        const val CLOSE_WAIT_MILLIS = 1_000L
    }
}
