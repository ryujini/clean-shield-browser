package com.ryujini.cleanshieldbrowser

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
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
import java.util.concurrent.TimeUnit

/**
 * SNI 우회용 로컬 프록시 (v1.4.0 → v2.1.3).
 *
 * 한국 통신사는 HTTPS 접속에서 TLS ClientHello 안의 SNI(사이트 이름)를 보고 사이트를
 * 막습니다. 그 검사 장비는 패킷 하나 안에서 이름을 찾기 때문에, 이름이 두 패킷에
 * 나뉘어 있으면 그냥 통과합니다.
 *
 * v2.1.3: SKT 망·와이파이 공유기에서도 막히지 않도록 두 가지를 함께 합니다.
 *  1) WebView(Chromium)의 ClientHello 는 TLS 1.3 + Post-Quantum(X25519MLKEM768) 때문에
 *     1,700바이트가 넘기도 합니다. 한 번의 read() 로는 다 안 와서 SNI 가 반쯤만 담긴 채
 *     잘리던 것을, **첫 TLS 레코드를 5바이트 헤더 + 본문 길이만큼 끝까지 읽도록** 고쳤습니다.
 *  2) TCP 조각으로만 나누던 것을, **TLS 레코드 자체를 두 개의 유효한 Handshake 레코드**
 *     (`0x16 0x03 0x01 <len> ...`)로 나눠 SNI 호스트명 한가운데를 가르는 방식
 *     (ByeDPI·유니콘 계열)으로 강화했습니다. 두 레코드의 본문을 이어 붙이면 원래 ClientHello
 *     한 개와 똑같으므로 서버는 정상으로 받아들입니다.
 * 암호화는 손대지 않으므로 인증서·보안 검사는 브라우저가 그대로 합니다.
 *
 * - 이름 풀이는 DoH(dns.google, cloudflare-dns.com)로 하고, 도메인 DoH 가 실패하면
 *   IP 로 직접 묻는 DoH(https://1.1.1.1/dns-query, https://8.8.8.8/resolve)를 거친 뒤
 *   마지막에 InetAddress 로 넘어갑니다. (막히는 사이트는 통신사 DNS 에서도 지워져 있어서
 *   일반 조회로는 IP 를 못 찾습니다.)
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

        /** TLS 레코드 하나의 본문 최대 길이 (TLS 규격). 이보다 크면 나누지 않고 그대로 보냅니다. */
        private const val MAX_TLS_RECORD = 16384

        private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    }

    private data class DnsEntry(val ip: String, val until: Long)

    private val dnsCache = ConcurrentHashMap<String, DnsEntry>()

    /** DoH 질의용. 프록시를 거치지 않고 앱에서 곧바로 나갑니다. */
    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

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

        // 첫 TLS 레코드(보통 ClientHello)를 끝까지 받아, SNI 가 한 레코드·한 패킷에 담기지 않게 나눠 보냅니다.
        var first: FirstRecord? = null
        try {
            client.soTimeout = 8000
            first = readFirstRecord(fromClient)
        } catch (t: Throwable) {
            Log.d(TAG, "first read: " + t.message)
        }
        if (first == null || first.data.isEmpty()) {
            closeQuietly(upstream)
            closeQuietly(client)
            return
        }
        try {
            sendSplit(toServer, first.data, first.complete)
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

    /** 첫 레코드와, 그 레코드를 끝까지 다 읽었는지(잘리지 않았는지). */
    private class FirstRecord(val data: ByteArray, val complete: Boolean)

    /**
     * 연결 직후의 첫 TLS 레코드를 **끝까지** 읽습니다 (v2.1.3).
     *
     * Chromium 의 ClientHello 는 양자내성 키교환(X25519MLKEM768)이 들어가면 1,700바이트를
     * 넘습니다. read() 한 번은 그보다 적게 돌아오는 경우가 많아, 5바이트 헤더를 먼저 받고
     * 헤더가 알려 준 본문 길이만큼 반복해서 읽어 모읍니다.
     */
    private fun readFirstRecord(input: InputStream): FirstRecord? {
        val header = ByteArray(5)
        var got = 0
        while (got < 5) {
            val read = try {
                input.read(header, got, 5 - got)
            } catch (t: Throwable) {
                -1
            }
            if (read < 0) {
                return if (got > 0) FirstRecord(header.copyOf(got), false) else null
            }
            got += read
        }
        // TLS Handshake 레코드(0x16)가 아니면 헤더만 그대로 넘깁니다(예: 평문).
        if ((header[0].toInt() and 0xFF) != 0x16) return FirstRecord(header, true)
        val length = u16(header, 3)
        if (length <= 0 || length > MAX_TLS_RECORD) return FirstRecord(header, true)
        val body = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = try {
                input.read(body, offset, length - offset)
            } catch (t: Throwable) {
                -1
            }
            if (read <= 0) break
            offset += read
        }
        if (offset < length) {
            // 끝까지 못 받았으면 자른 채로 나누지 않습니다(레코드 경계가 어긋나기 때문).
            return FirstRecord(header + body.copyOf(offset), false)
        }
        return FirstRecord(header + body, true)
    }

    /**
     * 첫 레코드를 보냅니다 (v2.1.3).
     *
     * 완전히 읽은 TLS Handshake 레코드라면 SNI 한가운데를 기준으로 **두 개의 유효한
     * Handshake 레코드**로 다시 포장해 보냅니다. 첫 레코드는 1바이트 + 나머지로 한 번 더
     * TCP 조각을 나눠, 패킷 하나에 SNI 가 담기는 경우를 없앱니다.
     */
    private fun sendSplit(out: OutputStream, data: ByteArray, complete: Boolean) {
        val records = if (complete) splitTlsRecords(data) else null
        if (records == null || records.size < 2) {
            // 나눌 수 없으면 예전처럼 첫 바이트만 떼어 보냅니다.
            out.write(data, 0, 1)
            out.flush()
            pause()
            if (data.size > 1) {
                out.write(data, 1, data.size - 1)
                out.flush()
            }
            return
        }
        // 두 레코드 모두 TCP 조각으로 한 번 더 나눠 보냅니다.
        for ((index, record) in records.withIndex()) {
            out.write(record, 0, 1)
            out.flush()
            pause()
            if (record.size > 1) {
                out.write(record, 1, record.size - 1)
                out.flush()
                pause()
            }
            if (index == 0 && records.size > 1) pause()
        }
    }

    /**
     * TLS Handshake 레코드 하나를 SNI 한가운데에서 끊어 두 레코드로 다시 만듭니다.
     * 나눌 수 없으면 null (그대로 보냅니다).
     */
    private fun splitTlsRecords(record: ByteArray): List<ByteArray>? {
        if (record.size < 8) return null
        if ((record[0].toInt() and 0xFF) != 0x16) return null
        val bodyLength = record.size - 5
        val cut = splitPoint(record)
        if (cut <= 5 || cut >= record.size) return null
        val firstBody = bodyLength - (record.size - cut)
        val secondBody = record.size - cut
        if (firstBody <= 0 || secondBody <= 0) return null
        if (firstBody > MAX_TLS_RECORD || secondBody > MAX_TLS_RECORD) return null
        val major = record[1]
        val minor = record[2]
        val first = ByteArray(5 + firstBody)
        first[0] = 0x16
        first[1] = major
        first[2] = minor
        first[3] = ((firstBody shr 8) and 0xFF).toByte()
        first[4] = (firstBody and 0xFF).toByte()
        System.arraycopy(record, 5, first, 5, firstBody)
        val second = ByteArray(5 + secondBody)
        second[0] = 0x16
        second[1] = major
        second[2] = minor
        second[3] = ((secondBody shr 8) and 0xFF).toByte()
        second[4] = (secondBody and 0xFF).toByte()
        System.arraycopy(record, cut, second, 5, secondBody)
        return listOf(first, second)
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

    /**
     * DoH 로 이름을 찾습니다 (v2.1.3).
     *
     * 도메인 주소(dns.google, cloudflare-dns.com)가 막혔거나 느릴 때를 대비해, **IP 로 직접
     * 묻는 DoH**(https://1.1.1.1/dns-query, https://8.8.8.8/resolve)를 뒤에 붙였습니다.
     * IP 로 접속해도 두 서버의 인증서에 IP 가 들어 있어 정상 검증됩니다.
     */
    private fun dohLookup(host: String, type: String): String? {
        val encoded = try {
            URLEncoder.encode(host, "UTF-8")
        } catch (t: Throwable) {
            return null
        }
        val endpoints = arrayOf(
            "https://dns.google/resolve?name=" + encoded + "&type=" + type,
            "https://cloudflare-dns.com/dns-query?name=" + encoded + "&type=" + type,
            "https://1.1.1.1/dns-query?name=" + encoded + "&type=" + type,
            "https://8.8.8.8/resolve?name=" + encoded + "&type=" + type
        )
        for (endpoint in endpoints) {
            try {
                val request = Request.Builder()
                    .url(endpoint)
                    .header("Accept", "application/dns-json")
                    .get()
                    .build()
                dohClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body?.string() ?: return@use
                    val answer = JSONObject(body).optJSONArray("Answer") ?: return@use
                    for (i in 0 until answer.length()) {
                        val entry = answer.optJSONObject(i) ?: continue
                        // 1 = A, 28 = AAAA
                        if (entry.optInt("type") != 1 && entry.optInt("type") != 28) continue
                        val data = entry.optString("data")
                        if (data.isNotEmpty() && !data.contains(' ')) return data
                    }
                }
            } catch (t: Throwable) {
                Log.d(TAG, "doh " + endpoint.substringBefore("?") + ": " + t.message)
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
