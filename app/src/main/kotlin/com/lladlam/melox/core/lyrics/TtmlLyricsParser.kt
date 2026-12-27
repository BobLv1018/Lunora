package com.lladlam.melox.core.lyrics

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

/** Parses Apple Music/AMLL TTML including timed spans and iTunes extensions. */
object TtmlLyricsParser {
    fun parse(
        content: String,
        preference: MeloXLyricPreference = MeloXLyricPreference(null, MeloXLyricScript.Original),
    ): LyricsDocument {
        return parseInternal(content, preference)
    }

    /** 兼容旧调用：只指定中文字形，不指定其它语言偏好。 */
    fun parse(content: String, script: MeloXLyricScript): LyricsDocument =
        parseInternal(content, MeloXLyricPreference(null, script))

    private fun parseInternal(content: String, preference: MeloXLyricPreference): LyricsDocument {
        if (!content.contains("http://www.w3.org/ns/ttml")) return LyricsDocument(emptyList())
        val document = runCatching {
            DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                .newDocumentBuilder()
                .parse(InputSource(StringReader(preformat(content))))
        }.getOrNull() ?: return LyricsDocument(emptyList())
        val root = document.documentElement ?: return LyricsDocument(emptyList())
        val agents = parseAgents(root)
        val translations = parseTranslations(root, preference)
        val transliterations = parseTransliterations(root)
        val paragraphs = root.getElementsByTagNameNS("*", "p")
        val lines = mutableListOf<LyricLine>()
        val backing = mutableListOf<LyricLine>()
        for (index in 0 until paragraphs.length) {
            val p = paragraphs.item(index) as? Element ?: continue
            val parts = p.singerParts(agents)
            for ((singer, part) in parts) {
                val line = parseParagraph(part, agents, translations, transliterations, preference, singer) ?: continue
                if (p.hasRole("x-bg")) backing.add(line) else lines.add(line)
            }
        }
        // Standalone background paragraphs can precede the lead in document order.
        // Keep simultaneous leads independent and prefer a matching singer on ties.
        val standalone = mutableListOf<LyricLine>()
        for (voice in backing) {
            val end = voice.timeMs + (voice.durationMs ?: 1L)
            val parent = lines.indices.asSequence().filter { i ->
                val lead = lines[i]
                lead.timeMs < end && voice.timeMs < lead.timeMs + (lead.durationMs ?: 1L)
            }.minWithOrNull(compareBy<Int> { if (lines[it].agent == voice.agent) 0 else 1 }
                .thenBy { kotlin.math.abs(lines[it].timeMs - voice.timeMs) })
            if (parent == null) { standalone.add(voice); continue }
            val lead = lines[parent]
            val part = LyricAccompaniment(
                voice.timeMs, voice.durationMs, voice.text.withoutOuterBrackets(),
                voice.syllables.withoutOuterBrackets(), voice.translation, voice.romanization,
                voice.agent ?: lead.agent, voice.timingKind, voice.translationSyllables,
            )
            lines[parent] = lead.copy(accompaniment = lead.accompaniment + part + voice.accompaniment)
        }
        lines.addAll(standalone)
        lines.sortBy(LyricLine::timeMs)
        val quality = if (lines.any { it.syllables.isNotEmpty() || it.accompaniment.any { bg -> bg.syllables.isNotEmpty() } })
            LyricQuality.Authored else LyricQuality.LineSynchronized
        return LyricsDocument(lines, LyricSource.AmlL, quality, pseudoTimingAllowed = quality == LyricQuality.LineSynchronized)
    }

    // Some files encode both singers in one paragraph. Split only unambiguous
    // agent-labelled spans; never duplicate unlabelled text across voices.
    private fun Element.singerParts(agents: Map<String, LyricAgent>): List<Pair<LyricAgent?, Element>> {
        val spans = directElements("span")
        if (spans.none { it.attr("ttm:agent", "agent") != null }) return listOf(null to this)
        val leads = spans.filterNot { it.isAnnotation() }
        val singers = leads.map { it.singer(agents) }.distinct()
        if (singers.size < 2 || null in singers ||
            (0 until childNodes.length).any {
                val child = childNodes.item(it)
                child !is Element && !child.nodeValue.isNullOrBlank()
            }) return listOf(null to this)

        val parts = singers.filterNotNull().associateWith { cloneNode(false) as Element }
        // An external translation references the paragraph only once.
        parts.values.drop(1).forEach { it.removeAttribute("itunes:key"); it.removeAttribute("key") }
        var current = parts.values.first()
        for (index in 0 until childNodes.length) {
            val node = childNodes.item(index)
            if (node is Element) {
                val target = node.singer(agents)?.let(parts::get)
                if (!node.isAnnotation() && target != null) current = target
                (target ?: current).appendChild(node.cloneNode(true))
            } else current.appendChild(node.cloneNode(true))
        }
        return parts.toList()
    }

    private fun parseParagraph(
        paragraph: Element,
        agents: Map<String, LyricAgent>,
        translations: Map<String, SelectedTranslation>,
        transliterations: Map<String, List<String>>,
        preference: MeloXLyricPreference,
        singer: LyricAgent?,
    ): LyricLine? {
        val syllables = parseSyllables(paragraph)
        val first = syllables.minOfOrNull { it.startTimeMs }
        val last = syllables.maxOfOrNull { it.endTimeMs }
        val start = if (singer != null && first != null) first else paragraph.beginMs() ?: first ?: return null
        val end = if (singer != null && last != null) last else paragraph.endMs(start) ?: last
        val key = paragraph.attr("itunes:key", "key")
        val directSpans = paragraph.directElements("span")
        val agent = singer ?: directSpans.filterNot { it.isAnnotation() }
            .mapNotNull { it.singer(agents) }.distinct().singleOrNull() ?: paragraph.singer(agents)
        val phonetics = transliterations[key]
        val romanizationSyllables = if (phonetics != null && phonetics.size == syllables.size) {
            syllables.zip(phonetics) { syllable, text ->
                LyricSyllable(text, syllable.startTimeMs, syllable.endTimeMs)
            }
        } else emptyList()
        val inlineRoman = directSpans.firstOrNull { it.hasRole("x-roman") }?.allText()?.trim()
        val romanization = inlineRoman ?: romanizationSyllables.joinToString(" ") { it.text }.takeIf(String::isNotBlank)
        val inlineTranslation = selectTranslation(
            directSpans.filter { it.hasRole("x-translation") && !it.hasRole("x-bg") },
            preference,
        )
        val translation = inlineTranslation?.text ?: translations[key]?.text?.splitTranslation()?.first
        val storedTranslation = translations[key]
        val adaptTranslation = when {
            inlineTranslation != null -> !inlineTranslation.exact
            storedTranslation != null -> !storedTranslation.exact
            else -> false
        }
        val accompaniment = paragraph.backingSpans().mapNotNull { background ->
            parseBackground(background, key, background.singer(agents, paragraph) ?: agent,
                translations, preference, start, end)
        }
        val plainText = paragraph.primaryText().trim()
        if (syllables.isEmpty() && plainText.isNotBlank()) {
            return LyricLine(
                timeMs = start,
                durationMs = end?.minus(start)?.coerceAtLeast(1L),
                text = plainText,
                translation = translation,
                adaptTranslation = adaptTranslation,
                romanization = romanization,
                agent = agent,
                timingKind = LyricTimingKind.LineSynchronized,
                accompaniment = accompaniment,
            )
        }
        val text = syllables.joinToString("") { it.text }.trim()
        if (text.isBlank() && accompaniment.isEmpty()) return null
        return LyricLine(
            timeMs = start,
            durationMs = end?.minus(start)?.coerceAtLeast(1L),
            text = text,
            syllables = syllables,
            translation = translation,
            adaptTranslation = adaptTranslation,
            romanization = romanization,
            romanizationSyllables = romanizationSyllables,
            agent = agent,
            timingKind = if (syllables.isEmpty()) LyricTimingKind.LineSynchronized else LyricTimingKind.Precise,
            accompaniment = accompaniment,
        )
    }

    private fun parseBackground(
        element: Element,
        parentKey: String?,
        parentAgent: LyricAgent?,
        translations: Map<String, SelectedTranslation>,
        preference: MeloXLyricPreference,
        leadStart: Long,
        leadEnd: Long?,
    ): LyricAccompaniment? {
        val syllables = parseSyllables(element)
        val key = element.attr("itunes:key", "key") ?: parentKey
        val selected = selectTranslation(
            element.directElements("span").filter { it.hasRole("x-translation") },
            preference,
        )
        val translation = selected?.text ?: translations[key]?.text?.splitTranslation()?.let {
            it.second ?: it.first.takeIf { key != parentKey }
        }
        val start = element.beginMs() ?: syllables.minOfOrNull { it.startTimeMs } ?: leadStart
        val end = element.endMs(start) ?: syllables.maxOfOrNull { it.endTimeMs }
            ?: leadEnd?.takeIf { it > start } ?: (start + 3000L)
        val strippedSyllables = syllables.withoutOuterBrackets()
        val text = if (syllables.isEmpty()) element.primaryText().trim().withoutOuterBrackets()
            else strippedSyllables.joinToString("") { it.text }.trim()
        if (text.isBlank()) return null
        return LyricAccompaniment(
            timeMs = start,
            durationMs = (end - start).coerceAtLeast(1L),
            text = text,
            syllables = strippedSyllables,
            timingKind = if (syllables.isEmpty()) LyricTimingKind.LineSynchronized else LyricTimingKind.Precise,
            translation = translation,
            agent = parentAgent,
        )
    }

    private fun Element.singer(agents: Map<String, LyricAgent>, stop: Element? = null) =
        generateSequence(this) { it.parentNode as? Element }.takeWhile { it !== stop }
            .firstNotNullOfOrNull { it.attr("ttm:agent", "agent") }?.let(agents::get)

    private fun Element.isAnnotation() = hasRole("x-translation") || hasRole("x-roman") || hasRole("x-bg")

    private fun Element.backingSpans(): List<Element> = buildList {
        fun collect(node: Element) {
            for (child in node.directElements("span")) {
                if (child.hasRole("x-translation") || child.hasRole("x-roman")) continue
                if (child.hasRole("x-bg")) add(child)
                collect(child)
            }
        }
        collect(this@backingSpans)
    }

    private fun Element.beginMs() = attr("begin")?.parseTime()
    private fun Element.endMs(start: Long) = attr("end")?.parseTime()
        ?: attr("dur")?.parseTime()?.takeIf { it > 0 && start <= Long.MAX_VALUE - it }?.plus(start)

    private fun parseSyllables(parent: Element): List<LyricSyllable> = buildList {
        // Prefer the innermost timed words. A styling span may wrap a whole voice.
        fun visit(node: Element) {
            val children = node.childNodes
            for (index in 0 until children.length) {
                val child = children.item(index) as? Element ?: continue
                if (child.localTag != "span" || child.isAnnotation()) continue
                val before = size
                visit(child)
                if (size == before) {
                    val start = child.beginMs() ?: continue
                    val end = child.endMs(start) ?: continue
                    val text = child.primaryText()
                    if (text.isEmpty()) continue
                    add(LyricSyllable(text, start, end.coerceAtLeast(start + 1L)))
                }
                val next = children.item(index + 1)
                if (next?.nodeType == Node.TEXT_NODE) {
                    val tail = next.nodeValue.orEmpty()
                    if (!tail.isBlank() || ('\n' !in tail && '\r' !in tail)) {
                        this[lastIndex] = last().copy(text = last().text + tail)
                    }
                }
            }
        }
        visit(parent)
        if (isNotEmpty()) this[lastIndex] = last().copy(text = last().text.trimEnd())
    }

    private fun parseAgents(root: Element): Map<String, LyricAgent> {
        val nodes = root.getElementsByTagNameNS("*", "agent")
        return buildMap {
            var soloists = 0
            fun register(id: String, name: String, group: Boolean) {
                if (id.isBlank() || containsKey(id)) return
                val side = when {
                    group || ' ' in id -> LyricAgentAlignment.Center
                    soloists++ % 2 == 0 -> LyricAgentAlignment.Normal
                    else -> LyricAgentAlignment.Flipped
                }
                put(id, LyricAgent(id, name.ifBlank { id }, side))
            }
            for (index in 0 until nodes.length) {
                val element = nodes.item(index) as? Element ?: continue
                val id = element.attr("xml:id", "id").orEmpty()
                val name = element.directElements("name").firstOrNull()?.allText()?.trim().orEmpty()
                register(id, name, element.attr("type") == "group")
            }
            // Some downloaded TTML tracks omit the metadata block.
            val all = root.getElementsByTagName("*")
            for (index in 0 until all.length) {
                val id = (all.item(index) as? Element)?.attr("ttm:agent", "agent") ?: continue
                register(id, id, false)
            }
        }
    }

    private data class SelectedTranslation(val text: String, val exact: Boolean)

    private fun parseTranslations(
        root: Element,
        preference: MeloXLyricPreference,
    ): Map<String, SelectedTranslation> {
        val grouped = linkedMapOf<String, MutableList<Element>>()
        val nodes = root.getElementsByTagNameNS("*", "translation")
        for (index in 0 until nodes.length) {
            val texts = (nodes.item(index) as? Element)?.getElementsByTagNameNS("*", "text") ?: continue
            for (textIndex in 0 until texts.length) {
                val text = texts.item(textIndex) as? Element ?: continue
                val key = text.attr("for") ?: continue
                // 不再只收中文：英文/土耳其语等语言轨也要能参与选择。
                grouped.getOrPut(key, ::mutableListOf).add(text)
            }
        }
        return grouped.mapNotNull { (key, candidates) ->
            selectTranslation(candidates, preference)?.let { key to it }
        }.toMap()
    }

    private fun parseTransliterations(root: Element): Map<String, List<String>> = buildMap {
        val nodes = root.getElementsByTagNameNS("*", "transliteration")
        for (index in 0 until nodes.length) {
            val texts = (nodes.item(index) as? Element)?.getElementsByTagNameNS("*", "text") ?: continue
            for (textIndex in 0 until texts.length) {
                val text = texts.item(textIndex) as? Element ?: continue
                val key = text.attr("for") ?: continue
                val spans = text.getElementsByTagNameNS("*", "span")
                val values = buildList {
                    for (spanIndex in 0 until spans.length) spans.item(spanIndex).textContent.trim().takeIf(String::isNotBlank)?.let(::add)
                }
                if (values.isNotEmpty()) put(key, values)
            }
        }
    }

    private fun Element.primaryText(): String = buildString {
        fun collect(node: Element) {
            val nodes = node.childNodes
            for (index in 0 until nodes.length) {
                val child = nodes.item(index)
                when {
                    child is Element && !child.isAnnotation() -> collect(child)
                    child.nodeType == Node.TEXT_NODE || child.nodeType == Node.CDATA_SECTION_NODE -> append(child.nodeValue)
                }
            }
        }
        collect(this@primaryText)
    }.decodeEntities()

    private fun Element.directElements(name: String): List<Element> = buildList {
        val nodes = childNodes
        for (index in 0 until nodes.length) (nodes.item(index) as? Element)?.takeIf { it.localTag == name }?.let(::add)
    }

    private val Element.localTag: String get() = localName ?: tagName.substringAfter(':')
    private fun Element.hasRole(value: String): Boolean = attr("ttm:role", "role")?.split(roleSeparator)?.contains(value) == true
    private val roleSeparator = Regex("""\s+""")
    private fun Element.allText(): String = textContent.orEmpty().decodeEntities()
    private fun Element.attr(vararg names: String): String? {
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index)
            if (names.any { it == attribute.nodeName || it == attribute.localName }) return attribute.nodeValue
        }
        return null
    }

    private fun String.parseTime(): Long? {
        if (endsWith("ms")) return dropLast(2).toLongOrNull()
        if (endsWith("s")) return dropLast(1).toDoubleOrNull()?.takeIf { it.isFinite() }?.let { (it * 1000).toLong() }
        val parts = split(':')
        val seconds = parts.lastOrNull()?.replace(',', '.')?.toDoubleOrNull() ?: return null
        val minutes = parts.dropLast(1).lastOrNull()?.toLongOrNull() ?: 0L
        val hours = parts.dropLast(2).lastOrNull()?.toLongOrNull() ?: 0L
        return ((hours * 3_600L + minutes * 60L) * 1_000L + seconds * 1_000.0).toLong()
    }

    private fun String.splitTranslation(): Pair<String, String?> {
        if (!endsWith('）')) return trim() to null
        val start = lastIndexOf('（')
        if (start < 0) return trim() to null
        return substring(0, start).trim() to substring(start + 1, lastIndex).trim().takeIf(String::isNotBlank)
    }

    private fun selectTranslation(
        candidates: List<Element>,
        preference: MeloXLyricPreference,
    ): SelectedTranslation? {
        if (candidates.isEmpty()) return null
        val language = preference.languageTag
        if (language != null) {
            // Only a translation in the requested language is usable.
            candidates.firstOrNull { it.matchesLanguage(language) }?.let {
                return SelectedTranslation(it.allText().trim(), exact = true)
            }
            return null
        }
        if (preference.script == MeloXLyricScript.Original) {
            return SelectedTranslation(candidates.first().allText().trim(), exact = false)
        }
        val wanted = if (preference.script == MeloXLyricScript.Traditional) "hant" else "hans"
        val opposite = if (wanted == "hant") "hans" else "hant"
        val chinese = candidates.filter { it.isChineseTranslation() || it.languageTag().isBlank() }
        chinese.firstOrNull { it.languageTag().contains(wanted) }?.let {
            return SelectedTranslation(it.allText().trim(), exact = true)
        }
        val fallback = chinese.firstOrNull { !it.languageTag().contains(opposite) } ?: chinese.firstOrNull() ?: return null
        return SelectedTranslation(fallback.allText().trim(), exact = false)
    }

    /** AMLL publishes alternate translations together with an explicit TTML language tag. */
    private fun Element.isChineseTranslation(): Boolean {
        val language = attr("xml:lang", "lang")?.trim()?.lowercase() ?: return false
        return language == "zh" ||
            language == "cmn" ||
            language.startsWith("zh-") ||
            language == "cmn-hans" ||
            language == "cmn-hant"
    }

    private fun Element.languageTag(): String = attr("xml:lang", "lang").orEmpty().trim().lowercase()

    /** `en` 同时匹配 `en`、`en-US`、`en-GB`。 */
    private fun Element.matchesLanguage(language: String): Boolean {
        val tag = languageTag()
        return tag == language || tag.startsWith("$language-")
    }

    private fun String.decodeEntities(): String = replace("&amp;", "&").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&apos;", "'").replace("&quot;", "\"")

    private fun preformat(value: String): String = value.replace("  ", "")
        .replace(" </span><span", "</span> <span").replace(",</span><span", ",</span> <span")
}
