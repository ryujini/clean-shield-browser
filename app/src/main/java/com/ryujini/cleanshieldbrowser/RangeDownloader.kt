package com.ryujini.cleanshieldbrowser

import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * 나눠 받기(멀티스레드) 다운로드 엔진 (v2.1.7, 요구사항 1).
 *
 * 서버가 `Accept-Ranges: bytes` 를 알려 주고 파일이 충분히 크면(1MB 이상), 파일을 4~8조각으로
 * 나눠 **여러 스레드가 동시에** 내려받아 한 파일로 채웁니다. 조각마다 따로 받은 뒤 이어 붙이는
 * 대신, 미리 크기를 잡아 둔 파일의 제자리에 각 스레드가 써서 병합 복사가 필요 없습니다.
 *
 *  - 나눠 받기를 지원하지 않는 서버, 크기를 알 수 없는 스트림, 1MB 미만 파일은 그대로
 *    **한 줄기(single stream)** 로 내려받습니다. 부르는 쪽은 [download] 하나만 쓰면 됩니다.
 *  - 진행률은 (받은 바이트, 전체 바이트)로 알려 주며, 전체를 모를 때는 -1 입니다.
 *
 * 이 파일은 Android 클래스에 기대지 않아 단위 테스트에서 그대로 확인할 수 있습니다.
 */
object RangeDownloader {

    /** 이보다 작으면 나눠 받아도 빨라지지 않습니다. */
    const val MIN_PARALLEL_BYTES = 1L * 1024 * 1024

    const val MAX_THREADS = 8
    const val MIN_THREADS = 4

    /** 파일 크기에 따라 몇 조각으로 나눌지 (4~8). */
    fun threadCountFor(totalBytes: Long): Int = when {
        totalBytes >= 256L * 1024 * 1024 -> 8
        totalBytes >= 64L * 1024 * 1024 -> 6
        totalBytes >= MIN_PARALLEL_BYTES -> MIN_THREADS
        else -> 1
    }

    /** 나눠 받을 조각들. 마지막 조각이 남는 바이트를 모두 가져갑니다. */
    fun split(totalBytes: Long, threads: Int): List<LongRange> {
        val pieces = threads.coerceIn(1, MAX_THREADS)
        if (totalBytes <= 0L) return emptyList()
        if (pieces <= 1) return listOf(0L..(totalBytes - 1))
        val base = totalBytes / pieces
        if (base <= 0L) return listOf(0L..(totalBytes - 1))
        val ranges = ArrayList<LongRange>(pieces)
        var start = 0L
        for (index in 0 until pieces) {
            val end = if (index == pieces - 1) totalBytes - 1 else start + base - 1
            if (end >= start) ranges.add(start..end)
            start = end + 1
        }
        return ranges
    }

    /** `Content-Range: bytes 0-0/1234567` 의 전체 크기. */
    fun totalFromContentRange(value: String?): Long {
        val text = value ?: return -1L
        val slash = text.lastIndexOf('/')
        if (slash < 0 || slash == text.length - 1) return -1L
        val tail = text.substring(slash + 1).trim()
        if (tail == "*") return -1L
        return tail.toLongOrNull() ?: -1L
    }

    /** 서버가 나눠 받기를 허용하는지, 파일 크기가 얼마인지 확인합니다. */
    fun probe(client: OkHttpClient, url: String, headers: Headers): Result {
        val request = Request.Builder()
            .url(url)
            .headers(headers)
            .header("Range", "bytes=0-0")
            .get()
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val total = totalFromContentRange(response.header("Content-Range"))
                    .let { if (it > 0) it else response.header("Content-Length")?.toLongOrNull() ?: -1L }
                val acceptsHeader = response.header("Accept-Ranges")?.contains("bytes", true) == true
                val partial = response.code == 206
                Result(
                    ok = response.isSuccessful,
                    supportsRange = partial && total > 0,
                    totalBytes = total,
                    acceptsRangesHeader = acceptsHeader
                )
            }
        } catch (t: Throwable) {
            Result(false, false, -1L, false)
        }
    }

    data class Result(
        val ok: Boolean,
        val supportsRange: Boolean,
        val totalBytes: Long,
        val acceptsRangesHeader: Boolean
    )

    /**
     * 파일 하나를 받습니다. 나눠 받기가 되면 여러 스레드로, 안 되면 한 줄기로 받습니다.
     *
     * @param threads 원하는 스레드 수(보통 [threadCountFor]). 서버가 못 하면 1로 내려갑니다.
     * @param multiThread 꺼져 있으면 곧바로 한 줄기로 받습니다(🛡 설정의 ⚡ 스위치).
     * @return 받은 바이트 수(전체를 모르면 -1). 실패하면 예외를 던집니다.
     */
    fun download(
        client: OkHttpClient,
        url: String,
        headers: Headers,
        target: File,
        multiThread: Boolean,
        threads: Int,
        progress: (Long, Long) -> Unit
    ): Long {
        val wanted = if (multiThread) threads.coerceIn(1, MAX_THREADS) else 1
        if (wanted > 1) {
            val info = probe(client, url, headers)
            if (info.ok && info.supportsRange && info.totalBytes >= MIN_PARALLEL_BYTES) {
                val ranges = split(info.totalBytes, minOf(wanted, threadCountFor(info.totalBytes)))
                if (ranges.size > 1) {
                    val done = downloadParts(client, url, headers, target, info.totalBytes, ranges, progress)
                    if (done) return info.totalBytes
                    // 조각 받기가 도중에 실패하면 한 줄기로 처음부터 다시 받습니다.
                    target.delete()
                }
            }
        }
        return stream(client, url, headers, target, progress)
    }

    /** 한 줄기로 받습니다. 나눠 받기 실패 뒤의 대비책이기도 합니다. */
    fun stream(
        client: OkHttpClient,
        url: String,
        headers: Headers,
        target: File,
        progress: (Long, Long) -> Unit
    ): Long {
        // 앞서 조각으로 받다 만 파일이 남아 있으면 지우고 처음부터 씁니다.
        try {
            if (target.exists() && target.length() > 0L) {
                RandomAccessFile(target, "rw").use { it.setLength(0) }
            }
        } catch (t: Throwable) {
        }
        val request = Request.Builder().url(url).headers(headers).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP " + response.code + " · " + shorten(url))
            }
            val body = response.body ?: throw IOException("빈 응답 · " + shorten(url))
            val total = body.contentLength()
            val source = body.source()
            var received = 0L
            FileOutputStream(target).use { out ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val read = source.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    received += read
                    progress(received, total)
                }
                out.flush()
            }
            return received
        }
    }

    /**
     * 조각들을 여러 스레드로 동시에 받아 [target] 의 제자리에 씁니다.
     * 모든 조각이 끝까지 채워졌을 때만 true 입니다.
     */
    private fun downloadParts(
        client: OkHttpClient,
        url: String,
        headers: Headers,
        target: File,
        total: Long,
        ranges: List<LongRange>,
        progress: (Long, Long) -> Unit
    ): Boolean {
        try {
            RandomAccessFile(target, "rw").use { it.setLength(total) }
        } catch (t: Throwable) {
            return false
        }
        val done = AtomicLong(0L)
        val lastReport = AtomicLong(0L)
        val pool = Executors.newFixedThreadPool(ranges.size)
        val futures = ranges.map { range ->
            pool.submit(Callable {
                val file = RandomAccessFile(target, "rw")
                try {
                    val request = Request.Builder()
                        .url(url)
                        .headers(headers)
                        .header("Range", "bytes=" + range.first + "-" + range.last)
                        .get()
                        .build()
                    client.newCall(request).execute().use { response ->
                        if (response.code != 206 && response.code != 200) {
                            throw IOException("HTTP " + response.code)
                        }
                        val body = response.body ?: throw IOException("빈 조각")
                        val source = body.source()
                        file.seek(range.first)
                        var position = range.first
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            val read = source.read(buffer)
                            if (read <= 0) break
                            if (position + read > range.last + 1) {
                                // 서버가 더 보내면 조각 밖으로는 쓰지 않습니다.
                                val allowed = (range.last + 1 - position).toInt()
                                if (allowed > 0) {
                                    file.write(buffer, 0, allowed)
                                    position += allowed
                                    val now = done.addAndGet(allowed.toLong())
                                    report(now, total, done, lastReport, progress)
                                }
                                break
                            }
                            file.write(buffer, 0, read)
                            position += read
                            val now = done.addAndGet(read.toLong())
                            report(now, total, done, lastReport, progress)
                        }
                        position > range.last
                    }
                } catch (t: Throwable) {
                    false
                } finally {
                    try {
                        file.close()
                    } catch (t: Throwable) {
                    }
                }
            })
        }
        var ok = true
        for (future in futures) {
            val part = try {
                future.get()
            } catch (t: Throwable) {
                false
            }
            if (!part) ok = false
        }
        pool.shutdown()
        if (ok) progress(total, total)
        return ok
    }

    /** 진행률을 200ms 에 한 번만 알립니다(화면·알림이 너무 자주 깜박이지 않게). */
    private fun report(
        now: Long,
        total: Long,
        done: AtomicLong,
        lastReport: AtomicLong,
        progress: (Long, Long) -> Unit
    ) {
        val stamp = System.currentTimeMillis()
        val previous = lastReport.get()
        if (now < total && stamp - previous < 200L) return
        if (lastReport.compareAndSet(previous, stamp)) {
            try {
                progress(done.get(), total)
            } catch (t: Throwable) {
            }
        }
    }

    private fun shorten(url: String): String {
        return if (url.length <= 90) url else url.take(90) + "…"
    }
}
