package com.ryujini.cleanshieldbrowser

import android.util.Log
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection

/**
 * SNI 우회용 로컬 프록시 (v1.4.0).
 *
 * 한국 통신사는 HTTPS 접속에서 TLS ClientHello 안의 SNI(사이트 이름)를 보고 사이트를
 * 막습니다. 그 검사 장비는 패킷 하나 안에서 이름을 찾기 때문에, 이름이 두 패킷에
 * 나뉘어 있으면 그냥 통과합니다. 이 프록시는 WebView 의 모든 연결을 127.0.0.1 에서
 * 받아, 첫 TLS 기록(ClientHello)만 SNI 한가운데에서 끊어 두 조각으로 보낸 뒤 나머지는
 * 그대로 중계합니다. 암호화는 손대지 않으므로 인증서·보안 검사는 브라우저가 그대로 합니다.
 *
 * - 이름 풀이는 DoH(dns.google, cloudflare-dns.com)로 하고, 실패하면 InetAddress 로 넘어갑니다.
 *   (막히는 사이트는 통신사 DNS 에서도 지워져 있어서 일반 조회로는 IP 를 못 찾습니다.)
 * - CONNECT(HTTPS) 뿐 아니라 일반 http:// 요청도 그대로 중계합니다.
 */
class SniBypassProxy {

    companion object {
        private const val TAG = "CleanShieldSni"
        private const val DNS_TTL_MS = 10 * 60 * 1000L
        private const val DNS_FALLBACK_TTL_MS = 60 * 1000L
        private const val MAX_HEAD = 64 * 1024
        private const val RELAY_BUFFER = 32 * 1024
        private const val SPLIT_PAUSE_MS = 16L

        private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    }

    private data class DnsEntry(val ip: String, val until: Long)

    private val dnsCache = ConcurrentHashMap<String, DnsEntry>()

    @Volatile
    private var server: ServerSocket? = null

    @Volatile
    private var running = false

    /** 듣고 있는 포트. 아직 시작 전이면 0. */
    @Volatile
    var port: Int = 0
        private set

    /** 지금까지 연 터널 수(설정 화면 표시용). */
    @Volatile
    var tunnels: Int = 0
        private set

    @Synchronized
    fun start(): Int {
        if (running && port > 0) return port
        closeServer()
        return try {
            val socket = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
            server = socket
            port = socket.localPort
            running = true
            val thread = Thread({ acceptLoop(socket) }, "cs-sni-accept")
            thread.isDaemon = true
            thread.start()
            Log.i(TAG, "listening on 127.0.0.1:" + port)
            port
        } catch (t: Throwable) {
            Log.w(TAG, "start failed: " + t.message)
            port = 0
            0
        }
    }

    @Synchronized
    fun stop() {
        running = false
        closeServer()
        port = 0
    }

    private fun closeServer() {
        val socket = server
        server = null
        try {
            socket?.close()
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- server loop

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            val client = try {
                socket.accept()
            } catch (t: Throwable) {
                break
            }
            val thread = Thread({ handle(client) }, "cs-sni-conn")
            thread.isDaemon = true
            thread.start()
        }
    }

    private fun handle(client: Socket) {
        try {
            client.tcpNoDelay = true
            client.soTimeout = 20000
            val fromClient = client.getInputStream()
            val toClient = client.getOutputStream()

            val head = readHead(fromClient)
            if (head == null || head.isEmpty()) {
                closeQuietly(client)
                return
            }
            val firstLine = String(head, Charsets.ISO_8859_1).lineSequence().firstOrNull() ?: ""
            val parts = firstLine.trim().split(" ")
            if (parts.size < 2) {
                writeAscii(toClient, "HTTP/1.1 400 Bad Request\r\n\r\n")
                closeQuietly(client)
                return
            }
            val method = parts[0].uppercase()
            val target = parts[1]
            if (method == "CONNECT") {
                tunnel(client, target, fromClient, toClient)
            } else {
                plainHttp(client, method, target, head, fromClient, toClient)
            }
        } catch (t: Throwable) {
            Log.d(TAG, "connection ended: " + t.message)
            closeQuietly(client)
        }
    }

    // ---------------------------------------------------------------- CONNECT (https)

    private fun tunnel(client: Socket, target: String, fromClient: InputStream, toClient: OutputStream) {
        val colon = target.lastIndexOf(':')
        val host = if (colon > 0) target.substring(0, colon) else target
        val port = if (colon > 0) (target.substring(colon + 1).toIntOrNull() ?: 443) else 443
        val address = resolveHost(host)
        if (address == null) {
            Log.w(TAG, "no address for " + host)
            writeAscii(toClient, "HTTP/1.1 502 Bad Gateway\r\n\r\n")
            closeQuietly(client)
            return
        }

        val upstream = Socket()
        try {
            upstream.tcpNoDelay = true
            upstream.connect(InetSocketAddress(address, port), 12000)
        } catch (t: Throwable) {
            Log.w(TAG, "connect failed " + host + " (" + address + "): " + t.message)
            writeAscii(toClient, "HTTP/1.1 502 Bad Gateway\r\n\r\n")
            closeQuietly(upstream)
            closeQuietly(client)
            return
        }
        tunnels += 1

        writeAscii(toClient, "HTTP/1.1 200 Connection Established\r\nProxy-Agent: CleanShield\r\n\r\n")
        toClient.flush()

        val toServer = upstream.getOutputStream()

        // 첫 조각(보통 TLS ClientHello)만 받아서 SNI 가 한 패킷에 담기지 않게 나눠 보냅니다.
        var first: ByteArray? = null
        try {
            client.soTimeout = 8000
            first = readSome(fromClient)
        } catch (t: Throwable) {
            Log.d(TAG, "first read: " + t.message)
        }
        if (first == null || first.isEmpty()) {
            closeQuietly(upstream)
            closeQuietly(client)
            return
        }
        try {
            sendSplit(toServer, first)
        } catch (t: Throwable) {
            closeQuietly(upstream)
            closeQuietly(client)
            return
        }

        try {
            client.soTimeout = 0
        } catch (t: Throwable) {
        }
        relay(client, upstream, fromClient, toClient)
    }

    // ---------------------------------------------------------------- plain http

    private fun plainHttp(
        client: Socket,
        method: String,
        target: String,
        head: ByteArray,
        fromClient: InputStream,
        toClient: OutputStream
    ) {
        var host: String
        var port = 80
        var path = "/"

        if (target.startsWith("http://", ignoreCase = true)) {
            val rest = target.substring(7)
            val slash = rest.indexOf('/')
            val authority = if (slash < 0) rest else rest.substring(0, slash)
            path = if (slash < 0) "/" else rest.substring(slash)
            val colon = authority.lastIndexOf(':')
            host = if (colon > 0) authority.substring(0, colon) else authority
            if (colon > 0) port = authority.substring(colon + 1).toIntOrNull() ?: 80
        } else {
            // 호스트 없는 경로 요청: Host 헤더로 찾습니다.
            host = ""
            for (line in String(head, Charsets.ISO_8859_1).split("\r\n")) {
                if (line.lowercase().startsWith("host:")) {
                    val value = line.substring(5).trim()
                    val colon = value.lastIndexOf(':')
                    host = if (colon > 0) value.substring(0, colon) else value
                    if (colon > 0) port = value.substring(colon + 1).toIntOrNull() ?: 80
                    break
                }
            }
            if (target.startsWith("/")) path = target
        }

        val address = resolveHost(host)
        if (address == null) {
            writeAscii(toClient, "HTTP/1.1 502 Bad Gateway\r\n\r\n")
            closeQuietly(client)
            return
        }

        val upstream = Socket()
        try {
            upstream.tcpNoDelay = true
            upstream.connect(InetSocketAddress(address, port), 12000)
        } catch (t: Throwable) {
            writeAscii(toClient, "HTTP/1.1 502 Bad Gateway\r\n\r\n")
            closeQuietly(upstream)
            closeQuietly(client)
            return
        }

        // 절대 주소(proxy 형식)를 일반 요청 형식으로 바꾸고, 연결은 한 번만 쓰도록 닫습니다.
        val builder = StringBuilder()
        builder.append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
        val lines = String(head, Charsets.ISO_8859_1).split("\r\n")
        for (i in 1 until lines.size) {
            val line = lines[i]
            if (line.isEmpty()) continue
            val lower = line.lowercase()
            if (lower.startsWith("proxy-connection:")) continue
            if (lower.startsWith("connection:")) continue
            builder.append(line).append("\r\n")
        }
        builder.append("Connection: close\r\n\r\n")

        try {
            upstream.getOutputStream().write(builder.toString().toByteArray(Charsets.ISO_8859_1))
            upstream.getOutputStream().flush()
        } catch (t: Throwable) {
            closeQuietly(upstream)
            closeQuietly(client)
            return
        }

        try {
            client.soTimeout = 0
        } catch (t: Throwable) {
        }
        relay(client, upstream, fromClient, toClient)
    }

    // ---------------------------------------------------------------- relay

    /** 두 방향을 각각 스레드로 이어 줍니다. 한쪽이 끝나면 양쪽을 닫습니다. */
    private fun relay(client: Socket, upstream: Socket, fromClient: InputStream, toClient: OutputStream) {
        val upIn = try {
            upstream.getInputStream()
        } catch (t: Throwable) {
            closeQuietly(upstream)
            closeQuietly(client)
            return
        }
        val upOut = try {
            upstream.getOutputStream()
        } catch (t: Throwable) {
            closeQuietly(upstream)
            closeQuietly(client)
            return
        }

        val down = Thread({
            pump(upIn, toClient, client)
        }, "cs-sni-down")
        down.isDaemon = true
        down.start()

        pump(fromClient, upOut, upstream)

        closeQuietly(upstream)
        closeQuietly(client)
    }

    private fun pump(input: InputStream, output: OutputStream, owner: Socket) {
        val buffer = ByteArray(RELAY_BUFFER)
        try {
            while (true) {
                val read = try {
                    input.read(buffer)
                } catch (t: Throwable) {
                    -1
                }
                if (read < 0) break
                if (read == 0) continue
                output.write(buffer, 0, read)
                output.flush()
            }
        } catch (t: Throwable) {
        }
        try {
            output.flush()
        } catch (t: Throwable) {
        }
        try {
            owner.shutdownOutput()
        } catch (t: Throwable) {
        }
    }

    // ---------------------------------------------------------------- ClientHello split

    private fun sendSplit(out: OutputStream, data: ByteArray) {
        val cut = splitPoint(data)
        if (cut <= 0 || cut >= data.size) {
            out.write(data)
            out.flush()
            return
        }
        // 첫 바이트를 따로, 그다음 SNI 한가운데까지, 마지막으로 나머지.
        out.write(data, 0, 1)
        out.flush()
        pause()
        if (cut > 1) {
            out.write(data, 1, cut - 1)
            out.flush()
            pause()
        }
        out.write(data, cut, data.size - cut)
        out.flush()
    }

    private fun pause() {
        try {
            Thread.sleep(SPLIT_PAUSE_MS)
        } catch (t: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    /** SNI 이름이 두 조각으로 갈라지는 위치. TLS 가 아니면 첫 바이트 뒤. */
    private fun splitPoint(data: ByteArray): Int {
        try {
            if (data.size < 6) return data.size / 2
            if ((data[0].toInt() and 0xFF) != 0x16) return 1
            val sni = serverNameOffset(data)
            if (sni != null) {
                val start = sni.first
                val length = sni.second
                if (length > 1 && start + length <= data.size) {
                    return start + maxOf(1, length / 2)
                }
                if (start + 1 <= data.size) return start + 1
            }
            return minOf(5, data.size - 1)
        } catch (t: Throwable) {
            return 1
        }
    }

    /** ClientHello 안 server_name(SNI) 의 시작 위치와 길이. 없으면 null. */
    private fun serverNameOffset(data: ByteArray): Pair<Int, Int>? {
        if (data.size < 44) return null
        var p = 9 + 2 + 32 // handshake header + client version + random
        if (p >= data.size) return null
        p += 1 + (data[p].toInt() and 0xFF) // session id
        if (p + 2 > data.size) return null
        val cipherLen = u16(data, p)
        p += 2 + cipherLen
        if (p >= data.size) return null
        p += 1 + (data[p].toInt() and 0xFF) // compression methods
        if (p + 2 > data.size) return null
        val extensionsEnd = minOf(data.size, p + 2 + u16(data, p))
        p += 2
        while (p + 4 <= extensionsEnd) {
            val type = u16(data, p)
            val len = u16(data, p + 2)
            val body = p + 4
            if (body + len > extensionsEnd) break
            if (type == 0x0000) {
                var q = body + 2 // server_name_list 길이
                while (q + 3 <= body + len) {
                    val nameType = data[q].toInt() and 0xFF
                    val nameLen = u16(data, q + 1)
                    val nameStart = q + 3
                    if (nameStart + nameLen > body + len) break
                    if (nameType == 0) return Pair(nameStart, nameLen)
                    q = nameStart + nameLen
                }
                return null
            }
            p = body + len
        }
        return null
    }

    private fun u16(data: ByteArray, at: Int): Int {
        if (at + 1 >= data.size) return 0
        return ((data[at].toInt() and 0xFF) shl 8) or (data[at + 1].toInt() and 0xFF)
    }

    // ---------------------------------------------------------------- dns

    private fun isIpLiteral(host: String): Boolean {
        if (IPV4.matches(host)) return true
        if (host.contains(':')) return true
        return false
    }

    private fun isLocalName(host: String): Boolean {
        val h = host.lowercase()
        return h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") ||
            h == "127.0.0.1" || h == "::1"
    }

    /** 이름을 IP 로. DoH 가 먼저, 실패하면 시스템 조회. */
    fun resolveHost(host: String): String? {
        if (host.isBlank()) return null
        if (isIpLiteral(host)) return host
        if (isLocalName(host)) {
            return try {
                InetAddress.getByName(host).hostAddress
            } catch (t: Throwable) {
                null
            }
        }
        val now = System.currentTimeMillis()
        dnsCache[host]?.let { entry ->
            if (entry.until > now) return entry.ip
        }
        val looked = dohLookup(host, "A") ?: dohLookup(host, "AAAA")
        if (looked != null) {
            dnsCache[host] = DnsEntry(looked, now + DNS_TTL_MS)
            return looked
        }
        val fallback = try {
            InetAddress.getAllByName(host).firstOrNull()?.hostAddress
        } catch (t: Throwable) {
            null
        }
        if (fallback != null) dnsCache[host] = DnsEntry(fallback, now + DNS_FALLBACK_TTL_MS)
        Log.d(TAG, "doh failed for " + host + ", system lookup: " + (fallback ?: "none"))
        return fallback
    }

    private fun dohLookup(host: String, type: String): String? {
        val encoded = try {
            URLEncoder.encode(host, "UTF-8")
        } catch (t: Throwable) {
            return null
        }
        val endpoints = arrayOf(
            "https://dns.google/resolve?name=" + encoded + "&type=" + type,
            "https://cloudflare-dns.com/dns-query?name=" + encoded + "&type=" + type
        )
        for (endpoint in endpoints) {
            var connection: HttpsURLConnection? = null
            try {
                connection = java.net.URL(endpoint).openConnection() as HttpsURLConnection
                connection.connectTimeout = 5000
                connection.readTimeout = 5000
                connection.setRequestProperty("Accept", "application/dns-json")
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val answer = JSONObject(body).optJSONArray("Answer") ?: continue
                for (i in 0 until answer.length()) {
                    val entry = answer.optJSONObject(i) ?: continue
                    // 1 = A, 28 = AAAA
                    if (entry.optInt("type") != 1 && entry.optInt("type") != 28) continue
                    val data = entry.optString("data")
                    if (data.isNotEmpty() && !data.contains(' ')) return data
                }
            } catch (t: Throwable) {
                Log.d(TAG, "doh " + endpoint.substringBefore("/resolve").substringBefore("/dns-query") + ": " + t.message)
            } finally {
                try {
                    connection?.disconnect()
                } catch (t: Throwable) {
                }
            }
        }
        return null
    }

    // ---------------------------------------------------------------- io helpers

    private fun readHead(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream(1024)
        var state = 0
        while (out.size() < MAX_HEAD) {
            val b = input.read()
            if (b < 0) return if (out.size() > 0) out.toByteArray() else null
            out.write(b)
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> return out.toByteArray()
                b == '\r'.code -> 1
                else -> 0
            }
        }
        return out.toByteArray()
    }

    private fun readSome(input: InputStream): ByteArray? {
        val buffer = ByteArray(RELAY_BUFFER)
        val read = input.read(buffer)
        if (read <= 0) return null
        return buffer.copyOf(read)
    }

    private fun writeAscii(out: OutputStream, text: String) {
        try {
            out.write(text.toByteArray(Charsets.ISO_8859_1))
            out.flush()
        } catch (t: Throwable) {
        }
    }

    private fun closeQuietly(socket: Socket?) {
        try {
            socket?.close()
        } catch (t: Throwable) {
        }
    }
}
