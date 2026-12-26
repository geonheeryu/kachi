package me.rgunny.kachi.notification.worker.support

import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.atomic.AtomicInteger

/**
 * 연결을 받자마자 닫는 로컬 TCP 서버.
 *
 * 받은 연결에서 아무것도 읽거나 쓰지 않는다.
 */
class ClosingSocketServer : AutoCloseable {
    private val serverSocket = ServerSocket(0, BACKLOG, InetAddress.getByName(LOOPBACK_HOST))
    private val acceptedCount = AtomicInteger()
    private val acceptor = Thread(::acceptLoop, "closing-socket-server").apply {
        isDaemon = true
        start()
    }

    /** 이 서버의 `https://` 주소. */
    val httpsBaseUrl: String = "https://$LOOPBACK_HOST:${serverSocket.localPort}"

    /** 지금까지 받은 연결 수. */
    val acceptedConnections: Int
        get() = acceptedCount.get()

    override fun close() {
        serverSocket.close()
        acceptor.join(CLOSE_WAIT_MILLIS)
    }

    private fun acceptLoop() {
        while (!serverSocket.isClosed) {
            val socket = try {
                serverSocket.accept()
            } catch (exception: SocketException) {
                return
            }
            acceptedCount.incrementAndGet()
            socket.close()
        }
    }

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
        const val BACKLOG = 50
        const val CLOSE_WAIT_MILLIS = 1_000L
    }
}
