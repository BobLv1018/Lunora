package com.lladlam.melox.ui.player

import com.lladlam.melox.ui.onUiFailure

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.provider.local.LocalLibraryRevision
import com.lladlam.melox.playback.PlaybackTrackIdentity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.lladlam.melox.core.lyrics.LyricHighlightStrategy
import com.lladlam.melox.core.lyrics.LyricLine
import com.lladlam.melox.core.lyrics.LyricTimelineProcessor
import com.lladlam.melox.core.lyrics.LyricsDocument
import com.lladlam.melox.core.lyrics.withPseudoTiming
import com.lladlam.melox.core.lyrics.arrangeVocals
import com.lladlam.melox.core.lyrics.applyVoiceEdits
import com.lladlam.melox.core.lyrics.withEnglishDisplayTiming
import com.lladlam.melox.core.lyrics.withBackingDisplayTiming
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.collectLatest

internal data class AlternativeLyricsState(
    val lines: List<LyricLine>,
    val index: Int,
    val loading: Boolean,
    val error: String?,
    val isUnsynchronized: Boolean = false,
    val timed: Boolean = false,
    val advanceMs: Long = 0L,
    val activeRows: Set<Int> = emptySet(),
    val emptyMessage: String = "暂无歌词",
)

// An upgrade may arrive before the base response or after the loading
// coroutine finishes. A key string alone cannot distinguish A -> B -> A.
internal class LyricLoadOwner {
    private var latest: Any? = null
    private var upgraded = false

    fun begin(): Any = Any().also { latest = it; upgraded = false }
    fun owns(ticket: Any) = latest === ticket
    fun dispose() { latest = null; upgraded = false }

    fun markUpgrade(ticket: Any): Boolean {
        if (!owns(ticket)) return false
        upgraded = true
        return true
    }

    fun acceptBase(ticket: Any) = owns(ticket) && !upgraded

    fun acceptResult(ticket: Any, current: LyricsDocument?, base: LyricsDocument): Boolean =
        owns(ticket) && (!upgraded || (base.source == com.lladlam.melox.core.lyrics.LyricSource.Local &&
            base.quality == com.lladlam.melox.core.lyrics.LyricQuality.Authored && acceptLoadedLyrics(current, base)))
}

@Composable
internal fun rememberLyricLoadOwner(key: String): LyricLoadOwner {
    val owner = remember(key) { LyricLoadOwner() }
    DisposableEffect(owner) { onDispose { owner.dispose() } }
    return owner
}

/**
 * Shared loader for the three alt lyric stages (EVA / Text PV / Skyline).
 * Everything goes through [MeloXProviderLyricsLoader] so the same provider,
 * language, binding and auto-sync rules apply to every visual style.
 */
@Composable
internal fun rememberAlternativeLyrics(
    state: MeloXPlaybackUiState,
    active: Boolean,
): AlternativeLyricsState {
    val context = LocalContext.current.applicationContext
    val mediaId = state.mediaId
    val automaticLyricSelectionEnabled = MeloXSettingsRuntime.automaticLyricSelectionEnabled
    val source = rememberSongSource(mediaId)
    var document by remember(mediaId, automaticLyricSelectionEnabled, source) { mutableStateOf<LyricsDocument?>(null) }
    var loading by remember(mediaId, automaticLyricSelectionEnabled) { mutableStateOf(false) }
    var error by remember(mediaId, automaticLyricSelectionEnabled) { mutableStateOf<String?>(null) }
    val requestKey = lyricUiRequestKey(state, automaticLyricSelectionEnabled)
    val owner = rememberLyricLoadOwner(requestKey)
    var loaded by remember(owner) { mutableStateOf(false) }
    LaunchedEffect(active, requestKey) {
        if (!active || mediaId.isNullOrBlank() || loaded) return@LaunchedEffect
        val ticket = owner.begin()
        loading = true
        error = null
        val result = runCatching {
            MeloXProviderLyricsLoader.load(context, state) { upgraded ->
                // AutoSync/AMLL may finish after the fast line-timed path; only
                // accept it while this panel still shows the same track.
                if (state.mediaId == mediaId && owner.markUpgrade(ticket)) {
                    document = upgraded
                    error = null
                    loading = false
                }
            }
        }
        if (!isActive || state.mediaId != mediaId || !owner.owns(ticket)) return@LaunchedEffect
        result
            .onSuccess {
                if (owner.acceptResult(ticket, document, it)) document = it
                loaded = true
            }
            .onUiFailure { if (owner.acceptBase(ticket)) error = it.message ?: "歌词加载失败" }
        loading = false
    }
    val vocalLayout = MeloXSettingsRuntime.lyricVocalLayout
    val estimate = MeloXSettingsRuntime.estimateVocalSides
    val brackets = MeloXSettingsRuntime.qqBracketBackingVocals
    val mid = state.qqMetadata?.songMid
    val arranged = remember(document, mediaId, state.title, state.artist, mid, vocalLayout, estimate, brackets) {
        if (!vocalLayout || mediaId.isNullOrBlank()) document else {
            val edits = context.getSharedPreferences("lyric_voice_parts", android.content.Context.MODE_PRIVATE)
                .getStringSet(mediaId, emptySet()).orEmpty().toSet()
            document?.arrangeVocals(state.title, state.artist, mid, brackets, estimate)?.applyVoiceEdits(edits)
        }
    }
    val rendered = remember(arranged, MeloXSettingsRuntime.lyricPseudoTimingEnabled, MeloXSettingsRuntime.lyricWordByWordEnabled) {
        val timed = if (MeloXSettingsRuntime.lyricPseudoTimingEnabled) arranged?.withPseudoTiming() else arranged
        if (MeloXSettingsRuntime.lyricWordByWordEnabled) timed?.withBackingDisplayTiming()?.withEnglishDisplayTiming() else timed
    }
    val lines = rendered?.lines.orEmpty()
    val trackOffsetMs = rememberTrackLyricOffset(mediaId)
    val precise = MeloXSettingsRuntime.lyricWordByWordEnabled && remember(rendered) {
        lines.any { it.syllables.isNotEmpty() || it.accompaniment.any { voice -> voice.syllables.isNotEmpty() } }
    }
    val bilibili = remember(mediaId) { isBilibiliMediaId(mediaId) }
    val advanceMs = playbackLyricAdvanceMs(
        MeloXSettingsRuntime.lyricAdvanceMs, trackOffsetMs, precise,
        MeloXSettingsRuntime.lyricAdvanceAppliesToWordByWord, bilibili,
    )
    var index by remember(mediaId, rendered, advanceMs) {
        mutableIntStateOf(rendered?.highlightedIndex(state.presentationPositionMs() + advanceMs,
            LyricHighlightStrategy.FirstSyllableOrLineStart) ?: -1)
    }
    var concurrent by remember(rendered, precise, advanceMs) {
        mutableStateOf(if (rendered == null || !precise) emptySet()
            else LyricTimelineProcessor.activeTimedLineIndexes(rendered, state.presentationPositionMs() + advanceMs))
    }
    val visible = active && com.lladlam.melox.MeloXAppVisibility.isForeground
    LaunchedEffect(visible, mediaId, rendered, state.isAdvancing, state.isInTransition, state.clockSpeed, advanceMs, precise) {
        val activeDocument = rendered ?: return@LaunchedEffect
        if (!visible || activeDocument.isUnsynchronized || lines.isEmpty()) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow { state.positionMs }.collectLatest {
            while (isActive) {
                val position = state.presentationPositionMs()
                val next = activeDocument.highlightedIndex(position + advanceMs,
                    LyricHighlightStrategy.FirstSyllableOrLineStart) ?: -1
                if (next != index) index = next
                if (precise) {
                    val activeRows = LyricTimelineProcessor.activeTimedLineIndexes(activeDocument, position + advanceMs)
                    if (concurrent != activeRows) concurrent = activeRows
                }
                if (!state.isAdvancing && !state.isInTransition) return@collectLatest
                val nextEvent = LyricTimelineProcessor.nextVocalBoundary(activeDocument, position + advanceMs)
                val waitMs = (nextEvent?.let { ((it - position - advanceMs) / state.clockSpeed.coerceAtLeast(.1f)).toLong() }
                    ?: 250L).coerceIn(16L, 500L)
                kotlinx.coroutines.delay(waitMs)
            }
        }
    }
    return AlternativeLyricsState(lines, index, loading, error, rendered?.isUnsynchronized == true, precise, advanceMs, concurrent,
        document?.emptyMessage ?: "暂无歌词")
}

@Composable
internal fun lyricUiRequestKey(state: MeloXPlaybackUiState, automaticSelection: Boolean): String {
    val local = remember(state.mediaId) {
        state.mediaId?.let(PlaybackTrackIdentity::decode)?.sourceId?.builtIn == MusicSource.Local
    }
    val revision = if (local) LocalLibraryRevision.revision.collectAsState().value else null
    return buildString {
        append(state.mediaId)
        if (revision != null) append(':').append(revision)
        append(':').append(state.qqMetadata?.numericSongId)
        append(':').append(normalizeLyricMatchText(state.title))
        append(':').append(normalizeLyricMatchText(state.artist))
        append(':').append(normalizeLyricMatchText(state.album))
        append(':').append(state.durationMs.takeIf { it > 0L }?.let { ((it + 500L) / 1_000L) * 1_000L } ?: 0L)
        append(':').append(automaticSelection)
        append(':').append(MeloXSettingsRuntime.lyricLookup)
        append(':').append(SongLyricChoices.revision)
        append(':').append(requestedLyricPreference().cacheKey())
    }
}

@Composable
internal fun AlternativeLoading(state: AlternativeLyricsState) {
    when {
        state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
        state.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(state.error, color = MaterialTheme.colorScheme.error)
        }
        !state.loading && state.index < 0 && state.lines.isNotEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("♪   · · ·", color = Color.White.copy(alpha = .6f))
        }
        !state.loading && state.lines.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(state.emptyMessage, color = Color.White.copy(alpha = .56f))
        }
    }
}
