package com.lladlam.melox.core.provider.qqmusic

import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class QQCommentsTest {
    private val fixture = """{
        "code":0,"topid":"42",
        "hot_comment":{"commentlist":[{"commentid":"hot/a","rootcommentnick":"作者","rootcommentcontent":"热门"}]},
        "comment":{"commenttotal":21,"commentlist":[
          {"commentid":"reply/a","rootcommentcontent":"原文","rootcommentnick":"甲",
            "middlecommentcontent":[{"subcommentid":"other","subcommentcontent":"其他"},
              {"subcommentid":"reply/a","replynick":"乙","subcommentcontent":"回复"}]},
          {"commentid":"reply/a","rootcommentcontent":"重复"},
          {"commentid":"empty","rootcommentcontent":""}
        ]}
    }"""

    @Test fun commentsKeepOpaqueIdsAndPairReplyWithItsAuthor() {
        val page = parseQQComments(JSONObject(fixture), 42, 0)
        assertEquals("hot/a", page.hot.single().id)
        assertEquals("reply/a", page.latest.single().id)
        assertEquals("乙", page.latest.single().author)
        assertEquals("回复", page.latest.single().content)
        assertTrue(page.hasMore)
        assertEquals(21, page.total)
    }

    @Test fun laterPagesDoNotRepeatHotComments() {
        val next = parseQQComments(JSONObject(fixture), 42, 1)
        assertTrue(next.hot.isEmpty())
        assertFalse(next.hasMore)
    }

    @Test(expected = IOException::class) fun rejectsOtherSongs() {
        parseQQComments(JSONObject(fixture), 45, 0)
    }

    @Test(expected = IOException::class) fun providerErrorDoesNotBecomeAnEmptyPage() {
        parseQQComments(JSONObject().put("code", 1), 42, 0)
    }
}
