package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 나눠 받기(멀티스레드) 계산 검증 (v2.1.7, 요구사항 1).
 *
 * 실제 내려받기는 서버가 있어야 하므로, 조각 나누기와 `Content-Range` 해석처럼 순수한 계산만
 * 여기서 확인합니다.
 */
class RangeDownloaderTest {

    @Test
    fun splitsFileIntoFourPartsWithoutLosingAByte() {
        val total = 10_000_000L
        val ranges = RangeDownloader.split(total, 4)
        assertEquals(4, ranges.size)
        assertEquals(0L, ranges.first().first)
        assertEquals(total - 1, ranges.last().last)
        // 조각과 조각 사이에 빈틈도 겹침도 없어야 합니다.
        for (index in 1 until ranges.size) {
            assertEquals(ranges[index - 1].last + 1, ranges[index].first)
        }
        val covered = ranges.sumOf { it.last - it.first + 1 }
        assertEquals(total, covered)
    }

    @Test
    fun threadCountGrowsWithFileSize() {
        assertEquals(1, RangeDownloader.threadCountFor(500L * 1024))
        assertEquals(4, RangeDownloader.threadCountFor(2L * 1024 * 1024))
        assertEquals(6, RangeDownloader.threadCountFor(80L * 1024 * 1024))
        assertEquals(8, RangeDownloader.threadCountFor(300L * 1024 * 1024))
    }

    @Test
    fun smallFilesAndOddSizesStillSplitSafely() {
        // 아주 작은 파일도 나누라고 하면 정확히 나뉘고, 바이트가 사라지지 않습니다.
        val tiny = RangeDownloader.split(10L, 4)
        assertEquals(4, tiny.size)
        assertEquals(0L, tiny.first().first)
        assertEquals(9L, tiny.last().last)
        assertEquals(10L, tiny.sumOf { it.last - it.first + 1 })
        // 0바이트면 조각이 없습니다.
        assertTrue(RangeDownloader.split(0L, 4).isEmpty())
        // 홀수 바이트도 마지막 조각이 남는 만큼 가져갑니다.
        val odd = RangeDownloader.split(9L, 4)
        assertEquals(9L, odd.sumOf { it.last - it.first + 1 })
        assertEquals(8L, odd.last().last)
    }

    @Test
    fun readsTotalSizeFromContentRangeHeader() {
        assertEquals(1_234_567L, RangeDownloader.totalFromContentRange("bytes 0-0/1234567"))
        assertEquals(42L, RangeDownloader.totalFromContentRange("bytes 10-20/42"))
        // 서버가 전체 크기를 숨긴 경우
        assertEquals(-1L, RangeDownloader.totalFromContentRange("bytes 0-0/*"))
        assertEquals(-1L, RangeDownloader.totalFromContentRange(null))
        assertEquals(-1L, RangeDownloader.totalFromContentRange("bytes 0-0"))
    }

    @Test
    fun onlyFilesAboveOneMegabyteUseSeveralThreads() {
        assertTrue(RangeDownloader.MIN_PARALLEL_BYTES >= 1024L * 1024L)
        assertEquals(1, RangeDownloader.threadCountFor(RangeDownloader.MIN_PARALLEL_BYTES - 1))
        assertEquals(4, RangeDownloader.threadCountFor(RangeDownloader.MIN_PARALLEL_BYTES))
    }
}
