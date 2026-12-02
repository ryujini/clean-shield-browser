package com.ryujini.cleanshieldbrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 유튜브 대기열의 주소 읽기와 순서표 동작 (v2.3.0, 요구사항 1·2).
 *
 * 대기열이 어긋나면 엉뚱한 영상이 재생되므로, 주소에서 영상 하나만 골라 내는 규칙과
 * 담기·꺼내기·순서 바꾸기를 한 칸씩 확인합니다.
 */
class YouTubeQueueTest {

    // ------------------------------------------------------------ 주소 읽기

    @Test
    fun allTheWaysToLinkOneVideoBecomeTheSameId() {
        val id = "dQw4w9WgXcQ"
        assertEquals(id, YouTubeQueue.videoIdOf("https://www.youtube.com/watch?v=$id"))
        assertEquals(id, YouTubeQueue.videoIdOf("https://m.youtube.com/watch?v=$id&t=42"))
        assertEquals(id, YouTubeQueue.videoIdOf("https://youtu.be/$id?si=abc"))
        assertEquals(id, YouTubeQueue.videoIdOf("https://www.youtube.com/shorts/$id"))
        assertEquals(id, YouTubeQueue.videoIdOf("https://m.youtube.com/live/$id?feature=share"))
        assertEquals(id, YouTubeQueue.videoIdOf("https://www.youtube.com/embed/$id"))
        assertEquals(id, YouTubeQueue.videoIdOf("https://www.youtube-nocookie.com/embed/$id"))
        assertEquals(id, YouTubeQueue.videoIdOf("http://youtube.com/watch?v=$id"))
        assertEquals(id, YouTubeQueue.videoIdOf("//youtu.be/$id"))
    }

    @Test
    fun aRelativeLinkUsesThePageItWasFoundOn() {
        val id = "abc123XYZ_-"
        assertEquals(
            id,
            YouTubeQueue.videoIdOf("/watch?v=$id", base = "https://m.youtube.com/feed/subscriptions")
        )
        assertEquals(
            id,
            YouTubeQueue.videoIdOf("/shorts/$id", base = "https://www.youtube.com/")
        )
        // 기준 주소가 없으면 유튜브 모바일 주소로 읽습니다.
        assertEquals(id, YouTubeQueue.videoIdOf("/watch?v=$id"))
    }

    @Test
    fun playlistAndStartTimeDoNotChangeTheVideo() {
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL123&index=4&t=90s"
        assertEquals("dQw4w9WgXcQ", YouTubeQueue.videoIdOf(url))
        // 대기열에는 재생목록 없이 그 영상 하나만 담습니다.
        assertEquals(
            "https://m.youtube.com/watch?v=dQw4w9WgXcQ",
            YouTubeQueue.entryFor(url, "노래")?.url
        )
    }

    @Test
    fun lookAlikeHostsAndPagesWithoutAVideoAreRejected() {
        assertNull(YouTubeQueue.videoIdOf("https://youtube.com.evil.example/watch?v=dQw4w9WgXcQ"))
        assertNull(YouTubeQueue.videoIdOf("https://notyoutube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(YouTubeQueue.videoIdOf("https://www.youtube.com/"))
        assertNull(YouTubeQueue.videoIdOf("https://www.youtube.com/@somechannel"))
        assertNull(YouTubeQueue.videoIdOf("https://www.youtube.com/playlist?list=PL123"))
        assertNull(YouTubeQueue.videoIdOf("https://www.youtube.com/watch?v=short"))
        assertNull(YouTubeQueue.videoIdOf("https://www.youtube.com/watch?v="))
        assertNull(YouTubeQueue.videoIdOf(""))
        assertNull(YouTubeQueue.videoIdOf(null))
        assertNull(YouTubeQueue.videoIdOf("javascript:alert(1)"))
        assertNull(YouTubeQueue.videoIdOf("https://www.google.com/search?q=youtube"))
    }

    @Test
    fun youtubeHostsAreRecognisedWithAnySubdomain() {
        assertTrue(YouTubeQueue.isYouTubeHost("youtube.com"))
        assertTrue(YouTubeQueue.isYouTubeHost("m.youtube.com"))
        assertTrue(YouTubeQueue.isYouTubeHost("music.youtube.com"))
        assertTrue(YouTubeQueue.isYouTubeHost("www.youtube.com"))
        assertTrue(YouTubeQueue.isYouTubeHost("youtu.be"))
        assertFalse(YouTubeQueue.isYouTubeHost("youtube.com.evil.example"))
        assertFalse(YouTubeQueue.isYouTubeHost(""))
    }

    @Test
    fun theTitleIsTidiedForTheList() {
        val entry = YouTubeQueue.entryFor(
            "https://youtu.be/dQw4w9WgXcQ",
            "  첫 줄\n둘째 줄\t제목  "
        )
        assertEquals("첫 줄 둘째 줄 제목", entry?.title)
        assertEquals("유튜브 영상", YouTubeQueue.entryFor("https://youtu.be/dQw4w9WgXcQ", " ")?.title)
        assertEquals("유튜브 영상", YouTubeQueue.entryFor("https://youtu.be/dQw4w9WgXcQ", null)?.title)
        val long = "가".repeat(300)
        assertEquals(200, YouTubeQueue.entryFor("https://youtu.be/dQw4w9WgXcQ", long)?.title?.length)
    }

    // ------------------------------------------------------------ 순서표

    private fun entry(id: String, title: String = "영상 $id") =
        YouTubeQueue.Entry(id, title, YouTubeQueue.watchUrl(id))

    @Test
    fun lastGoesToTheBackAndNextGoesToTheFront() {
        val q = YouTubeQueue()
        assertEquals(YouTubeQueue.AddResult.ADDED, q.addLast(entry("aaaaaaaaaaa")))
        assertEquals(YouTubeQueue.AddResult.ADDED, q.addLast(entry("bbbbbbbbbbb")))
        assertEquals(YouTubeQueue.AddResult.ADDED, q.addNext(entry("ccccccccccc")))
        assertEquals(
            listOf("ccccccccccc", "aaaaaaaaaaa", "bbbbbbbbbbb"),
            q.snapshot().map { it.videoId }
        )
    }

    @Test
    fun addingTheSameVideoAgainMovesItInsteadOfDuplicating() {
        val q = YouTubeQueue()
        val a = entry("aaaaaaaaaaa")
        q.addLast(a)
        q.addLast(entry("bbbbbbbbbbb"))
        assertEquals(YouTubeQueue.AddResult.MOVED, q.addNext(a))
        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), q.snapshot().map { it.videoId })
        // 제목이 새로 들어오면 새 제목으로 바뀝니다.
        assertEquals(YouTubeQueue.AddResult.MOVED, q.addLast(entry("aaaaaaaaaaa", "새 제목")))
        assertEquals("새 제목", q.snapshot().last().title)
        assertEquals(2, q.size())
    }

    @Test
    fun theQueueStopsAtFifty() {
        val q = YouTubeQueue()
        for (i in 0 until YouTubeQueue.MAX) {
            val id = "video" + i.toString().padStart(6, '0')
            assertEquals(YouTubeQueue.AddResult.ADDED, q.addLast(entry(id)))
        }
        assertEquals(YouTubeQueue.MAX, q.size())
        assertEquals(YouTubeQueue.AddResult.FULL, q.addLast(entry("zzzzzzzzzzz")))
        assertEquals(YouTubeQueue.MAX, q.size())
    }

    @Test
    fun pollTakesFromTheFront() {
        val q = YouTubeQueue()
        q.addLast(entry("aaaaaaaaaaa"))
        q.addLast(entry("bbbbbbbbbbb"))
        assertEquals("aaaaaaaaaaa", q.poll()?.videoId)
        assertEquals("bbbbbbbbbbb", q.peek()?.videoId)
        assertEquals("bbbbbbbbbbb", q.poll()?.videoId)
        assertNull(q.poll())
        assertTrue(q.isEmpty())
    }

    @Test
    fun theVideoThatJustEndedIsNotPlayedAgainFromTheQueue() {
        val q = YouTubeQueue()
        q.addLast(entry("aaaaaaaaaaa"))
        q.addLast(entry("aaaaaaaaaaa".replace("a", "b")))
        // 방금 끝난 영상이 맨 앞에 있으면 재생하지 않고 걸러 냅니다.
        assertEquals(1, q.skipEnded("aaaaaaaaaaa"))
        assertEquals("bbbbbbbbbbb", q.peek()?.videoId)
        assertEquals(0, q.skipEnded("ccccccccccc"))
    }

    @Test
    fun removeAndReorder() {
        val q = YouTubeQueue()
        q.addLast(entry("aaaaaaaaaaa"))
        q.addLast(entry("bbbbbbbbbbb"))
        q.addLast(entry("ccccccccccc"))
        assertTrue(q.moveUp(2))
        assertEquals(listOf("aaaaaaaaaaa", "ccccccccccc", "bbbbbbbbbbb"), q.snapshot().map { it.videoId })
        assertTrue(q.moveDown(0))
        assertEquals(listOf("ccccccccccc", "aaaaaaaaaaa", "bbbbbbbbbbb"), q.snapshot().map { it.videoId })
        assertFalse("첫 칸을 더 올릴 수 없습니다", q.moveUp(0))
        assertFalse("마지막 칸을 더 내릴 수 없습니다", q.moveDown(2))
        assertTrue(q.move(2, 0))
        assertEquals(listOf("bbbbbbbbbbb", "ccccccccccc", "aaaaaaaaaaa"), q.snapshot().map { it.videoId })
        assertEquals("ccccccccccc", q.removeAt(1)?.videoId)
        assertEquals(2, q.size())
        assertNull(q.removeAt(9))
        assertTrue(q.removeVideoId("aaaaaaaaaaa"))
        assertEquals(listOf("bbbbbbbbbbb"), q.snapshot().map { it.videoId })
        q.clear()
        assertTrue(q.isEmpty())
    }

    // ------------------------------------------------------------ 저장·되살리기

    @Test
    fun theQueueIsWrittenDownAndComesBackTheSame() {
        val q = YouTubeQueue()
        // 제목은 담을 때 한 줄로 다듬어지므로, 저장·되살리기도 같은 모습으로 돌아옵니다.
        q.addLast(
            YouTubeQueue.Entry(
                "aaaaaaaaaaa",
                YouTubeQueue.cleanTitle("탭\t과 \\역슬래시\n줄바꿈"),
                YouTubeQueue.watchUrl("aaaaaaaaaaa")
            )
        )
        q.addNext(YouTubeQueue.Entry("bbbbbbbbbbb", "한글 제목 😀", YouTubeQueue.watchUrl("bbbbbbbbbbb")))
        val text = q.encode()
        val back = YouTubeQueue.decode(text)
        assertEquals(q.snapshot(), back)
    }

    @Test
    fun tabsAndNewlinesInATitleDoNotBreakTheSavedLines() {
        val text = YouTubeQueue.encode(
            listOf(
                YouTubeQueue.Entry("aaaaaaaaaaa", "a\tb", YouTubeQueue.watchUrl("aaaaaaaaaaa")),
                YouTubeQueue.Entry("bbbbbbbbbbb", "c\nd", YouTubeQueue.watchUrl("bbbbbbbbbbb"))
            )
        )
        // 한 칸은 한 줄이어야 하므로 탭·줄바꿈은 글자로 바뀝니다.
        assertTrue(text.contains("\\t"))
        assertTrue(text.contains("\\n"))
        assertEquals("칸 두 개면 줄도 두 개", 2, text.split('\n').size)
    }

    @Test
    fun brokenSavedTextIsIgnoredInsteadOfCrashing() {
        assertTrue(YouTubeQueue.decode(null).isEmpty())
        assertTrue(YouTubeQueue.decode("").isEmpty())
        assertTrue(YouTubeQueue.decode("garbage").isEmpty())
        assertTrue(YouTubeQueue.decode("bad\tonly-two").isEmpty())
        assertTrue(YouTubeQueue.decode("short\t제목\thttps://m.youtube.com/watch?v=short").isEmpty())
        val one = YouTubeQueue.decode("dQw4w9WgXcQ\t제목\t")
        assertEquals(1, one.size)
        // 주소가 비어 있으면 표준 재생 주소로 채웁니다.
        assertEquals("https://m.youtube.com/watch?v=dQw4w9WgXcQ", one[0].url)
    }
}
