package com.ryujini.cleanshieldbrowser

import java.io.File
import java.io.RandomAccessFile

/**
 * 썸네일을 뽑아도 안전한 파일인지 가볍게 살펴보는 규칙 (v2.2.0).
 *
 * v2.1.8 에서 앱이 꺼지던 자리는 **다운로드 탐색기를 열어 목록의 첫 장면을 뽑는 순간**이었습니다.
 * `MediaMetadataRetriever` 는 안드로이드 안쪽의 네이티브 해독기를 부르는데, 화면 녹화가 도중에
 * 끝나(앱이 꺼지거나 저장이 중간에 끊겨) **MP4 의 꼬리(moov)가 없는 파일**을 넣으면
 * 그 해독기가 예외가 아니라 신호로 죽어, 앱 전체가 통째로 사라질 수 있습니다.
 *
 * 그래서 첫 장면을 뽑기 전에 파일 모양만 싸게 확인합니다.
 *  - 파일이 있는지
 *  - 너무 작지 않은지(1KB 미만이면 장면이 있을 수 없습니다)
 *  - mp4·m4v·mov 라면 꼬리에 `moov` 상자가 있는지 (MediaMuxer 가 녹화를 끝낼 때 씁니다)
 *
 * 확인이 안 되면 썸네일 없이 🎬 아이콘으로 그리고, 사용자가 눌러 재생을 시도할 때
 * 재생 창이 "열지 못했어요" 로 알려 줍니다. 목록 자체는 언제나 열립니다.
 */
object VideoFileCheck {

    /** 이보다 작은 파일에서는 첫 장면을 뽑지 않습니다. */
    const val MIN_BYTES = 1024L

    /** MP4 꼬리를 살펴볼 때 읽는 크기. moov 상자는 보통 파일 끝쪽에 있습니다. */
    private const val TAIL_BYTES = 64 * 1024L

    /** mp4 계열 확장자인지 (moov 확인이 필요한 형식). */
    fun isMp4Family(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext == "mp4" || ext == "m4v" || ext == "mov" || ext == "3gp"
    }

    /**
     * 이 파일에서 첫 장면을 뽑아 봐도 될까요.
     * null 이면(파일 경로를 모르는 content:// 등) 판단하지 않고 그냥 시도합니다.
     */
    fun thumbSafe(file: File?): Boolean {
        if (file == null) return true
        return try {
            if (!file.isFile) return false
            val size = file.length()
            if (size < MIN_BYTES) return false
            if (!isMp4Family(file.name)) return true
            hasMoov(file, size)
        } catch (t: Throwable) {
            // 확인하다 실패하면 첫 장면을 뽑지 않는 쪽이 안전합니다.
            false
        }
    }

    /** 파일 꼬리(최대 64KB)에 `moov` 상자가 있는지 봅니다. */
    private fun hasMoov(file: File, size: Long): Boolean {
        val from = (size - TAIL_BYTES).coerceAtLeast(0L)
        return try {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(from)
                val length = (size - from).toInt().coerceAtLeast(0)
                if (length <= 0) return false
                val buffer = ByteArray(length)
                raf.readFully(buffer)
                contains(buffer, "moov".toByteArray(Charsets.US_ASCII))
            }
        } catch (t: Throwable) {
            false
        }
    }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || haystack.size < needle.size) return false
        var i = 0
        while (i <= haystack.size - needle.size) {
            var j = 0
            while (j < needle.size && haystack[i + j] == needle[j]) j++
            if (j == needle.size) return true
            i++
        }
        return false
    }
}
