package com.lladlam.melox.ui.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

class LunoraGuideTest {
    private fun loadGuide(dir: String): Map<String, GuideSection> {
        val xml = File(dir, "lunora_guide.xml")
        val groups = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml)
            .getElementsByTagName("string-array")
        return (0 until groups.length).associate { index ->
            val group = groups.item(index) as Element
            val key = group.getAttribute("name")
            val values = group.getElementsByTagName("item")
            val labels = Array(values.length) { values.item(it).textContent.trim() }
            assertTrue(key, labels.size >= 4 && labels.size % 2 == 0)
            assertFalse(key, labels.any { it.isBlank() })
            key to GuideSection.fromLabels(labels)
        }
    }

    private val chinese by lazy { loadGuide("i18n/values-zh-rCN") }

    @Test fun bothLanguagesHaveMatchingSectionsAndCompletePairs() {
        val english = loadGuide("src/main/res/values")
        assertEquals(english.mapValues { it.value.entries.size }, chinese.mapValues { it.value.entries.size })
        for (guide in listOf(chinese, english)) {
            assertEquals(guide.size, guide.values.map { it.title }.distinct().size)
            guide.forEach { (key, section) ->
                assertEquals(key, section.entries.size, section.entries.map { it.title }.distinct().size)
            }
        }
    }

    @Test fun searchKeepsOnlyTheRelevantEntriesAndDoesNotModifyTheGuide() {
        val section = chinese.getValue("guide_lyrics")
        val all = section.entries.size
        assertSame(section, section.matching("  "))
        assertEquals(listOf("对唱、合唱与和声", "手动编排声部"), section.matching("和声")!!.entries.map { it.title })
        assertEquals(all, section.matching("逐字歌词与多声部")!!.entries.size)
        assertEquals(all, section.entries.size)
        assertNull(section.matching("no such item"))
        assertNull(section.matching("…"))
    }

    @Test fun searchesIgnoreFormattingAndCanCombineHeadingAndBody() {
        assertNotNull(chinese.getValue("guide_services").matching("qq音乐"))
        assertNotNull(chinese.getValue("guide_library").matching("3d卡片"))
        assertNotNull(chinese.getValue("guide_devices").matching("耳机 降噪"))
        assertNotNull(chinese.getValue("guide_devices").matching("WiFi"))
        assertNotNull(chinese.getValue("guide_labs").matching("AUTO sync"))
        assertNotNull(loadGuide("src/main/res/values").getValue("guide_sound").matching("opensl es"))
    }

    @Test fun everyTopicAndEveryFeatureCanBeFoundByName() {
        for (section in chinese.values) {
            assertEquals(section, section.matching(section.title))
            for (entry in section.entries) {
                assertTrue(entry.title, entry in section.matching(entry.title)!!.entries)
            }
        }
    }
}
