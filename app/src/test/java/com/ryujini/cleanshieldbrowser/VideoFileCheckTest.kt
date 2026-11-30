package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files

/**
 * 썸네일 안전 확인 (v2.2.0).
 * 화면 녹화가 도중에 끊겨 남은 MP4(꼬리 moov 없음)에서 첫 장면을 뽑으면 앱이 통째로
 * 꺼질 수 있어, 그런 파일은 목록에서 아이콘으로만 그리도록 막습니다.
 */
class VideoFileCheckTest {

    private fun tempDir(): File = Files.createTempDirectory("video-check").toFile()

    @Test
    fun smallerThanOneKilobyteIsNeverThumbnailed() {
        val dir = tempDir()
        val tiny = File(dir, "broken.mp4")
        tiny.writeBytes(ByteArray(10))
        assertFalse(VideoFileCheck.thumbSafe(tiny))
        dir.deleteRecursively()
    }

    @Test
    fun missingFileIsNotThumbnailed() {
        val dir = tempDir()
        assertFalse(VideoFileCheck.thumbSafe(File(dir, "gone.mp4")))
        dir.deleteRecursively()
    }

    @Test
    fun nullPathMeansLetTheRetrieverTry() {
        assertTrue(VideoFileCheck.thumbSafe(null))
    }

    @Test
    fun finishedMp4WithMoovIsSafe() {
        val dir = tempDir()
        val file = File(dir, "지니녹화_20261130_213700.mp4")
        val body = ByteArray(4096) { 0 }
        RandomAccessFile(file, "rw").use { raf ->
            raf.write(body)
            // MediaMuxer 가 녹화를 끝낼 때처럼 꼬리에 moov 상자를 씁니다.
            raf.seek(file.length())
            raf.write("moov".toByteArray(Charsets.US_ASCII))
            raf.write(ByteArray(64))
        }
        assertTrue(VideoFileCheck.thumbSafe(file))
        dir.deleteRecursively()
    }

    @Test
    fun unfinishedRecordingWithoutMoovIsBlocked() {
        val dir = tempDir()
        val file = File(dir, "recording.mp4")
        file.writeBytes(ByteArray(8 * 1024) { 1 })
        assertFalse(VideoFileCheck.thumbSafe(file))
        dir.deleteRecursively()
    }

    @Test
    fun otherVideoFormatsOnlyNeedEnoughBytes() {
        val dir = tempDir()
        val webm = File(dir, "clip.webm")
        webm.writeBytes(ByteArray(2048) { 2 })
        assertTrue(VideoFileCheck.thumbSafe(webm))

        val tinyMkv = File(dir, "clip.mkv")
        tinyMkv.writeBytes(ByteArray(12))
        assertFalse(VideoFileCheck.thumbSafe(tinyMkv))
        dir.deleteRecursively()
    }

    @Test
    fun mp4FamilyIsRecognised() {
        assertTrue(VideoFileCheck.isMp4Family("a.mp4"))
        assertTrue(VideoFileCheck.isMp4Family("A.MP4"))
        assertTrue(VideoFileCheck.isMp4Family("a.m4v"))
        assertTrue(VideoFileCheck.isMp4Family("a.mov"))
        assertFalse(VideoFileCheck.isMp4Family("a.webm"))
        assertFalse(VideoFileCheck.isMp4Family("noext"))
    }
}
