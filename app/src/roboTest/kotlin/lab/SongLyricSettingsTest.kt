package lab

import android.os.SystemClock
import android.view.MotionEvent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.lladlam.melox.ui.player.LocalMeloXPlaybackState
import com.lladlam.melox.ui.player.MeloXPlaybackUiState
import com.lladlam.melox.ui.player.SongLyricChoices
import com.lladlam.melox.ui.player.SongLyricOptions
import com.lladlam.melox.ui.settings.SettingsGlassGroup
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Empty::class, qualifiers = "zh-rCN-w360dp-h780dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class SongLyricSettingsTest {
    @Test fun phone() = checkControls("songSettingsPhone")

    @Test @Config(qualifiers = "zh-rCN-w1050dp-h710dp-land-night-mdpi")
    fun tablet() = checkControls("songSettingsTablet")

    private fun checkControls(name: String) {
        val app = RuntimeEnvironment.getApplication()
        SongLyricChoices.initialize(app)
        val state = MeloXPlaybackUiState(app) // Never bind a media session.
        @Suppress("UNCHECKED_CAST")
        fun set(field: String, value: String) {
            val delegate = state.javaClass.getDeclaredField(field + "\$delegate").apply { isAccessible = true }
            (delegate.get(state) as MutableState<Any?>).value = value
        }
        val song = if (name.endsWith("Phone")) "821" else "831"
        val other = if (name.endsWith("Phone")) "822" else "832"
        fun select(id: String) {
            set("title", "测试歌曲 " + id)
            set("artist", "测试艺人")
            set("mediaId", id)
        }
        fun SemanticsNode.has(label: String) =
            config.getOrNull(SemanticsProperties.Text)?.any { it.text.contains(label) } == true

        val checks = Checks()
        checks.render(name + "Empty", after = { activity ->
            fun expect(label: String, hidden: String? = null) {
                checks.waitUntil(activity) { nodes ->
                    nodes.any { it.has(label) } && (hidden == null || nodes.none { it.has(hidden) })
                }
            }
            fun click(label: String) {
                var hit: SemanticsNode? = null
                checks.waitUntil(activity) { nodes ->
                    hit = nodes.firstOrNull { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
                    }
                    hit != null
                }
                val button = generateSequence(hit) { it.parent }
                    .first { it.config.contains(SemanticsActions.OnClick) }
                assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
                checks.waitFrame(550)
            }
            expect("选择歌曲后", "本曲词源")
            select(song)
            expect("测试歌曲 $song")
            click("本曲歌词")
            expect("本曲词源")
            var slider: SemanticsNode? = null
            checks.waitUntil(activity) { nodes ->
                slider = nodes.firstOrNull { node ->
                    node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("本曲歌词时间") == true
                }
                slider != null
            }
            val bounds = requireNotNull(slider).boundsInWindow
            assertTrue("Slider should fill the settings card", bounds.width >= activity.window.decorView.width * .8f)
            click("提前")
            expect("提前 100 ms")
            checks.capture(activity.window.decorView, name)
            select(other)
            expect("测试歌曲 $other", "本曲词源")
            click("本曲歌词")
            expect("同步", "提前 100 ms")
            select(song)
            expect("测试歌曲 $song", "本曲时间")
            click("本曲歌词")
            expect("提前 100 ms")
            click("归零")
            expect("同步", "提前 100 ms")
            // Hold a moved thumb through recomposition before releasing. The
            // stored value must survive closing and reopening the controls.
            val down = SystemClock.uptimeMillis()
            fun drag(action: Int, fraction: Float) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    bounds.left + bounds.width * fraction, bounds.center.y, 0)
                try { activity.dispatchTouchEvent(event) } finally { event.recycle() }
                checks.waitFrame(160)
            }
            drag(MotionEvent.ACTION_DOWN, .5f)
            drag(MotionEvent.ACTION_MOVE, .69f)
            drag(MotionEvent.ACTION_MOVE, .86f)
            drag(MotionEvent.ACTION_UP, .86f)
            click("本曲歌词")
            expect("展开", "本曲时间")
            click("本曲歌词")
            expect(" ms", "同步")
            click("归零")
            expect("同步", " ms")
        }) {
            CompositionLocalProvider(LocalMeloXPlaybackState provides state) {
                SettingsGlassGroup { SongLyricOptions() }
            }
        }
    }
}
