package lab

import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.SourceId
import com.lladlam.melox.ui.AppTab
import com.lladlam.melox.ui.MeloXVerticalNavigation
import com.lladlam.melox.ui.tv.TelevisionHome
import com.lladlam.melox.ui.tv.TvSection
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Empty::class, qualifiers = "zh-rCN-w976dp-h549dp-land-television-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ScreenParityTest {
    @Test fun tvLanReceiverIsOptInAndCanBeDisabledWithTheRemote() {
        val lab = Checks()
        val focus = androidx.compose.ui.focus.FocusRequester()
        lab.render("tvLan", after = { activity ->
            val prefs = com.lladlam.melox.lan.MeloXLanPreferences(activity)
            assertFalse(prefs.enabled)
            val confirm = android.view.KeyEvent.KEYCODE_DPAD_CENTER
            assertTrue(focus.requestFocus())
            lab.waitFrame(120)
            lab.key(activity, confirm)
            assertTrue(prefs.enabled)
            lab.key(activity, confirm)
            assertFalse(prefs.enabled)
            assertFalse(com.lladlam.melox.lan.MeloXLanRuntime.receiving())
        }) {
            // Standalone row needs the same D-pad input mode as TelevisionHome.
            val input = androidx.compose.ui.platform.LocalInputModeManager.current
            LaunchedEffect(input) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
            Box(Modifier.fillMaxSize().focusRequester(focus), contentAlignment = Alignment.Center) {
                com.lladlam.melox.ui.tv.TvLanReceiver()
            }
        }
    }

    @Test fun tvSearchAndBack() = Checks().livingRoomSearchAndCursorEscape()
    @Test fun tvFocusStorm() = Checks().livingRoomKeyStorm()
    @Test fun tvPlayerOptions() = Checks().shortTelevisionPlayerSettings()
    @Test fun tvBackDuringFlight() = Checks().livingRoomReversal()

    @Test fun tvHistoryAndSearch() {
        val lab = Checks()
        lab.render("remote", after = { a ->
            fun key(code: Int) = lab.key(a, code)
            fun node(predicate: (SemanticsNode) -> Boolean): SemanticsNode {
                var match: SemanticsNode? = null
                lab.waitUntil(a) { all -> match = all.firstOrNull(predicate); match != null }
                return checkNotNull(match)
            }
            fun text(value: String) = node { n ->
                n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == value } == true
            }
            fun click(value: String) {
                val button = generateSequence(text(value)) { it.parent }
                    .first { it.config.contains(SemanticsActions.OnClick) }
                assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
                lab.waitFrame(380)
            }
            repeat(TvSection.History.ordinal) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            text("本机")
            text("暂无本机记录，登录音乐服务后也可查看云端")
            lab.capture(a.window.decorView, "tvHistory")
            key(KeyEvent.KEYCODE_DPAD_LEFT)
            repeat(TvSection.History.ordinal - TvSection.Search.ordinal) { key(KeyEvent.KEYCODE_DPAD_UP) }
            key(KeyEvent.KEYCODE_DPAD_CENTER)
            key(KeyEvent.KEYCODE_DPAD_DOWN)
            fun editor() = node { it.config.contains(SemanticsActions.SetText) }
            fun type(value: String) {
                assertTrue(editor().config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value)))
                lab.waitFrame()
            }
            type("未提交")
            click("清空")
            assertEquals("", editor().config[SemanticsProperties.EditableText].text)
            type("山海")
            click("查找")
            click("歌曲 ›")
            text("专辑 ›")
            lab.capture(a.window.decorView, "tvAlbumSearch")
            click("专辑 ›")
            click("歌单 ›")
            text("艺人 ›")
            click("艺人 ›")
            text("歌曲 ›")
            assertEquals("山海", editor().config[SemanticsProperties.EditableText].text)
        }) { TelevisionHome(lab.player(), SourceId.fromBuiltIn(MusicSource.Local), null, 0) {} }
    }

    @Test @Config(qualifiers = "zh-rCN-w920dp-h720dp-land-mdpi")
    fun tabletRail() {
        val lab = Checks()
        val choices = listOf(AppTab.Home, AppTab.Library, AppTab.History, AppTab.Settings)
        val changes = mutableListOf<AppTab>()
        var selected by mutableStateOf(choices.first())
        var height by mutableStateOf(420.dp)
        lab.render("rail", after = { a ->
            fun center(tab: AppTab): Offset {
                var point: Offset? = null
                lab.waitUntil(a) { nodes ->
                    point = nodes.firstOrNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.any {
                        it.text == a.getString(tab.titleRes)
                    } == true }?.boundsInWindow?.center
                    point != null
                }
                return point!!
            }
            val from = center(AppTab.Home)
            val to = center(AppTab.History)
            var down = 0L
            fun touch(action: Int, at: Offset) {
                val now = SystemClock.uptimeMillis()
                if (action == MotionEvent.ACTION_DOWN) down = now
                val e = MotionEvent.obtain(down, now, action, at.x, at.y, 0)
                try { a.dispatchTouchEvent(e) } finally { e.recycle() }
                lab.waitFrame(110)
            }
            touch(MotionEvent.ACTION_DOWN, from)
            touch(MotionEvent.ACTION_MOVE, to)
            touch(MotionEvent.ACTION_CANCEL, to)
            assertTrue(changes.isEmpty())
            touch(MotionEvent.ACTION_DOWN, from)
            touch(MotionEvent.ACTION_MOVE, from + (to - from) * .66f)
            lab.capture(a.window.decorView, "railMoving")
            touch(MotionEvent.ACTION_MOVE, to)
            assertTrue(changes.isEmpty())
            touch(MotionEvent.ACTION_UP, to)
            lab.waitFrame(460)
            assertEquals(listOf(AppTab.History), changes)
            lab.capture(a.window.decorView, "railArrived")
            height = 150.dp
            lab.waitFrame(1100)
            val bottom = center(AppTab.Library)
            touch(MotionEvent.ACTION_DOWN, bottom)
            touch(MotionEvent.ACTION_MOVE, bottom - Offset(0f, 55f))
            touch(MotionEvent.ACTION_UP, bottom - Offset(0f, 66f))
            lab.waitFrame(500)
            assertEquals(listOf(AppTab.History), changes)
            lab.waitUntil(a) { nodes -> nodes.any { n ->
                (n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.value?.invoke() ?: 0f) > 0f
            } }
        }) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                MeloXVerticalNavigation(selected, MusicSource.Local, choices, { changes.add(it); selected = it },
                    Modifier.width(88.dp).heightIn(max = height))
            }
        }
    }
}
