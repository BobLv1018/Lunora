package lab

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.lladlam.melox.R
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.MeloXBottomChrome
import com.lladlam.melox.ui.discovery.festivalOn
import com.lladlam.melox.ui.player.MeloXChromeOcclusionGate
import com.lladlam.melox.ui.player.MeloXPlaybackUiState
import com.lladlam.melox.ui.player.DockedChrome
import com.lladlam.melox.ui.search.SearchField
import com.lladlam.melox.ui.settings.BottomTabStyle
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Empty::class, qualifiers = "zh-rCN-w390dp-h490dp-port-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class NavigationTrimTest {
    @Test fun capsule() = exercise("capsule", true)

    @Test @Config(qualifiers = "zh-rCN-w360dp-h660dp-port-night-mdpi")
    fun cloud() = exercise("cloud", true, BottomTabStyle.Cloud)

    @Test @Config(qualifiers = "zh-rCN-w360dp-h480dp-port-mdpi")
    fun dock() = exercise("dock", true, BottomTabStyle.Docked)

    @Test @Config(qualifiers = "zh-rCN-w320dp-h480dp-port-mdpi")
    fun narrowSearch() = exercise("narrow", false)

    @OptIn(ExperimentalSharedTransitionApi::class)
    private fun exercise(name: String, navigation: Boolean, variant: BottomTabStyle = BottomTabStyle.Capsule) {
        val checks = Checks()
        val tabs = listOf(AppTab.Home, AppTab.Library, AppTab.History, AppTab.Settings)
        val gate = MeloXChromeOcclusionGate()
        val state = MeloXPlaybackUiState(RuntimeEnvironment.getApplication())
        val commits = mutableListOf<AppTab>()
        var active by mutableStateOf(tabs.first())
        var query by mutableStateOf("")
        val searches = mutableListOf<String>()
        val winter = festivalOn(LocalDate.of(2026, 12, 24))!!
        checks.render(name, after = { activity ->
            fun node(predicate: (SemanticsNode) -> Boolean): SemanticsNode {
                var found: SemanticsNode? = null
                checks.waitUntil(activity) { nodes ->
                    found = nodes.firstOrNull(predicate)
                    found != null
                }
                return checkNotNull(found)
            }
            var down = 0L
            fun send(action: Int, position: Offset, delay: Long = 64) {
                val now = SystemClock.uptimeMillis()
                if (action == MotionEvent.ACTION_DOWN) down = now
                val event = MotionEvent.obtain(down, now, action, position.x, position.y, 0)
                try { activity.dispatchTouchEvent(event) } finally { event.recycle() }
                checks.waitFrame(delay)
            }
            fun tap(position: Offset) {
                send(MotionEvent.ACTION_DOWN, position)
                send(MotionEvent.ACTION_UP, position, 500)
            }
            fun capture(tag: String) = checks.capture(activity.window.decorView, name + tag)
            if (navigation) {
                fun slot(index: Int) = node {
                    it.config.getOrNull(SemanticsProperties.Text)?.any { word ->
                        word.text == activity.getString(tabs[index].titleRes)
                    } == true
                }.boundsInWindow.center
                val first = slot(0)
                val third = slot(2)
                send(MotionEvent.ACTION_DOWN, first)
                send(MotionEvent.ACTION_MOVE, first + (third - first) * .32f, 142)
                capture("Moving")
                send(MotionEvent.ACTION_MOVE, third)
                assertTrue(commits.isEmpty())
                send(MotionEvent.ACTION_UP, third, 600)
                assertEquals(listOf(tabs[2]), commits)
                capture("Settled")
                send(MotionEvent.ACTION_DOWN, third)
                send(MotionEvent.ACTION_MOVE, first)
                send(MotionEvent.ACTION_CANCEL, first, 520)
                assertEquals(listOf(tabs[2]), commits)
                send(MotionEvent.ACTION_DOWN, third)
                send(MotionEvent.ACTION_MOVE, first)
                send(MotionEvent.ACTION_MOVE, slot(3))
                send(MotionEvent.ACTION_UP, slot(3), 520)
                tap(slot(0))
                assertEquals(listOf(tabs[2], tabs[3], tabs[0]), commits)
            }
            fun input() = node { it.config.contains(SemanticsActions.SetText) }
            fun button(label: String) = node {
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true
            }.boundsInWindow.center
            val frame = input().boundsInWindow
            tap(frame.center)
            assertTrue(input().config.getOrNull(SemanticsProperties.Focused) == true)
            capture("Focused")
            val value = "冬日夜晚的歌单 · winter collection 2026 · 长关键词"
            assertTrue(input().config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value)))
            checks.waitFrame(400)
            assertEquals(value, query)
            assertEquals(frame.height, input().boundsInWindow.height, 1f)
            capture("Typing")
            tap(button("搜索"))
            assertEquals(listOf(value), searches)
            capture("Result")
            tap(button(activity.getString(R.string.search_clear)))
            assertEquals("", query)
            assertEquals(frame.width, input().boundsInWindow.width, 1f)
        }) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.padding(top = 40.dp)) {
                    SearchField(query, { query = it }, { searches.add(query) }, MusicSource.Local, {}, {}, winter)
                }
                if (variant.isDock) {
                    val names = tabs.map { it.name } + listOf("Search", "Mine")
                    LaunchedEffect(Unit) {
                        MeloXSettingsRuntime.bottomTabStyle = variant
                        if (variant == BottomTabStyle.Cloud) MeloXSettingsRuntime.cloudTabs = names
                        else MeloXSettingsRuntime.dockTabs = names
                    }
                    SharedTransitionLayout {
                        DockedChrome(state, active, tabs, { commits.add(it); active = it },
                            dark = variant == BottomTabStyle.Cloud, hasMedia = false, fullPlayer = false,
                            openPlayer = {}, transition = updateTransition(false), shared = this,
                            playerProgress = remember { mutableFloatStateOf(0f) },
                            hitRect = remember { mutableStateOf(null) }, modifier = Modifier)
                    }
                } else if (navigation) MeloXBottomChrome(
                    active, MusicSource.Local, { commits.add(it); active = it }, hasMedia = false,
                    minimized = false, visibleRootTabs = tabs, chromeOcclusion = gate,
                    modifier = Modifier.align(Alignment.BottomCenter), miniPlayer = {},
                )
            }
        }
    }
}
