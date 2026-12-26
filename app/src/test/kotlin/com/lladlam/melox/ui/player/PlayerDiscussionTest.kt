package com.lladlam.melox.ui.player

import com.lladlam.melox.core.network.isNonIdempotentNeteaseApi
import com.lladlam.melox.core.provider.qqmusic.parseQQDiscussion
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class PlayerDiscussionTest {
    @Test fun onlyLinkMomentsInCurrentTrack() {
        val text = "前奏 0:00，主歌 01：12，结尾 03:00，错字 2:77 和 1:70:23"
        val moments = commentMoments(text, 180000)
        assertEquals(listOf(0L, 72000L), moments.map { it.millis })
        assertEquals(listOf("0:00", "01：12"), moments.map { text.substring(it.start, it.end) })
        assertTrue(commentMoments(text, 0).isEmpty())
        assertEquals(3723000L, commentMoments("1:02:03", 4000000).single().millis)
    }

    @Test fun keepsOpaqueIdsAndSeparatesSongAndThreadCounts() {
        val data = JSONObject("""{"TotalCmNum":63195,"CommentList":{"HasMore":1,"Total":111,"Comments":[
          {"CmId":"abc/=:5","Nick":"甲","Content":"01:20","PubTime":1727672766,"ReplyCnt":3,
           "Avatar":"http://example.org/a","PraiseNum":78,"SeqNo":"1422570201022490880"},
          {"CmId":"abc/=:5","Content":"dup","SeqNo":"1422570201022490879"}
        ]}}""")
        val hot = parseQQDiscussion(data, 17, false)
        assertEquals(63195, hot.total)
        assertEquals("1422570201022490879", hot.nextSequence)
        val row = hot.items.single()
        assertEquals("abc/=:5", row.id)
        assertEquals("https://example.org/a", row.avatar)
        assertEquals(3, row.replies)
        assertEquals(78L, row.likes)
        assertEquals(111, parseQQDiscussion(data, 17, true).total)
    }

    @Test fun stopOnEmptyOrErrorRatherThanRetryForever() {
        val empty = parseQQDiscussion(JSONObject("""{"CommentList":{"HasMore":1,"Total":0}}"""), 1, false)
        assertNull(empty.nextSequence)
        assertTrue(empty.items.isEmpty())
        assertThrows(IOException::class.java) { parseQQDiscussion(JSONObject("""{"SubCode":2}"""), 1, false) }
    }

    @Test fun neverAutoRetryPostsOrReplies() {
        assertTrue(isNonIdempotentNeteaseApi("/api/v1/resource/comments/add"))
        assertTrue(isNonIdempotentNeteaseApi("/api/v1/resource/comments/reply"))
        assertFalse(isNonIdempotentNeteaseApi("/api/v1/resource/comments/R_SO_4_5"))
    }

    @Test fun audioModelFamilies() {
        mapOf(
            "AirPods Max" to OutputIcon.Headphones, "AirPods Pro 2" to OutputIcon.Stems,
            "RSR DS540" to OutputIcon.Stems, "小米 Buds 5" to OutputIcon.Stems,
            "WH-1000XM5" to OutputIcon.Headphones, "WF-1000XM5" to OutputIcon.Buds,
            "HUAWEI FreeClip" to OutputIcon.Open, "Galaxy Buds2 Pro" to OutputIcon.Buds,
            "JBL Flip 6" to OutputIcon.Speaker, "BMW 320" to OutputIcon.Car,
            "未知设备" to OutputIcon.Headphones,
        ).forEach { (name, expected) -> assertEquals(name, expected, bluetoothIcon(name)) }
        assertEquals(OutputIcon.Speaker, bluetoothIcon("unknown", speaker = true))
    }
}
