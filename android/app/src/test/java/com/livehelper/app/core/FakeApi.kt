package com.livehelper.app.core

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * 测试用的本地假接口：记下收到的每个请求，按顺序回放预设的响应（用完后重复最后一个）。
 * 安卓工程的测试编译环境里没有 JDK 自带的 HTTP 服务器，所以直接在 socket 上读写。
 */
class FakeApi(vararg replies: Pair<Int, String>) : Closeable {

    class Request(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray) {
        val text: String get() = body.toString(Charsets.UTF_8)
    }

    val requests = CopyOnWriteArrayList<Request>()
    private val replies = replies.toList()
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))

    fun url(path: String) = "http://127.0.0.1:${server.localPort}$path"

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                runCatching { server.accept().use(::serve) }
            }
        }
    }

    private fun serve(socket: java.net.Socket) {
        val input = socket.getInputStream()
        val head = ByteArrayOutputStream()
        while (!head.toString(Charsets.ISO_8859_1.name()).endsWith("\r\n\r\n")) {
            val byte = input.read()
            if (byte < 0) return
            head.write(byte)
        }
        val lines = head.toString(Charsets.ISO_8859_1.name()).trim().split("\r\n")
        val headers = lines.drop(1).associate {
            it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim()
        }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0)
        var read = 0
        while (read < body.size) {
            val count = input.read(body, read, body.size - read)
            if (count < 0) break
            read += count
        }
        val (method, path) = lines.first().split(' ')
        val reply = replies[minOf(requests.size, replies.lastIndex)]
        requests += Request(method, path, headers, body.copyOf(read))

        val payload = reply.second.toByteArray(Charsets.UTF_8)
        val status = "HTTP/1.1 ${reply.first} X\r\nContent-Type: application/json\r\n" +
            "Content-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(status.toByteArray(Charsets.ISO_8859_1))
            write(payload)
            flush()
        }
    }

    override fun close() = server.close()
}
