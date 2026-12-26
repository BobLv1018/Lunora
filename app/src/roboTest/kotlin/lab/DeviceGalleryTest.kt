package lab

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.*
import com.lladlam.melox.ui.watch.*
import com.lladlam.melox.ui.glass.GlassAppearance
import com.lladlam.melox.ui.glass.GlassDial
import com.lladlam.melox.ui.glass.GlassStyle
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.library.CoverFlow
import com.lladlam.melox.ui.library.shelfEntry
import com.lladlam.melox.ui.MeloXMorphOriginRegistry
import com.lladlam.melox.core.model.SearchSong
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Empty::class, qualifiers = "zh-rCN-w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class DeviceGalleryTest {
    @Test fun glassThemePersistence() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val light = GlassAppearance.bank(false)
        val dark = GlassAppearance.bank(true)
        val dial = GlassDial.Clarity
        com.lladlam.melox.ui.settings.MeloXSettingsPreferences.setFloat(app, "glass_Soft_Clarity", 54f)
        light.select(app, GlassStyle.Soft)
        dark.select(app, GlassStyle.Soft)
        assertEquals(54f, light.current[dial], .01f)
        assertEquals(54f, dark.current[dial], .01f)
        light.update(app, dial, 39f)
        dark.update(app, dial, 82f)
        GlassAppearance.load(app)
        assertEquals(39f, light.current[dial], .01f)
        assertEquals(82f, dark.current[dial], .01f)
        light.reset(app)
        GlassAppearance.load(app)
        assertEquals(dial.default(GlassStyle.Soft), light.current[dial], .01f)
        assertEquals(82f, dark.current[dial], .01f)
        dark.select(app, GlassStyle.Liquid)
        GlassAppearance.load(app)
        assertTrue(light.current.soft)
        assertFalse(dark.current.soft)
    }

    @Test @Config(qualifiers="zh-rCN-w375dp-h814dp-port-night-mdpi")
    fun dockInterrupted() = Checks().dockSurvivesAnInterruptedOpenAndEmptyServiceSnapshot()

    @Test @Config(qualifiers="zh-rCN-w375dp-h814dp-port-notnight-mdpi")
    fun lightVinylDock() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        com.lladlam.melox.ui.settings.MeloXSettingsPreferences.setString(app, RECORD_STYLE, RecordStyle.Vinyl.name)
        GlassAppearance.bank(false).select(app, GlassStyle.Soft)
        Checks().dockSurvivesAnInterruptedOpenAndEmptyServiceSnapshot()
    }

    @Test @Config(qualifiers="zh-rCN-w375dp-h814dp-port-night-mdpi")
    fun dockClassic() = Checks().classicDockHandoff()

    @Test fun portrait() = with(Checks()) { render("portrait") { music(galleryPlayer()) } }
    @Test @Config(qualifiers="zh-rCN-w840dp-h365dp-land-night-mdpi")
    fun landscape() = Checks().wide()
    @Test @Config(qualifiers="zh-rCN-w1024dp-h680dp-land-mdpi")
    fun tablet() = with(Checks()) { render("tablet") { music(galleryPlayer()) } }
    @Test @Config(qualifiers="zh-rCN-w1140dp-h736dp-land-mdpi")
    fun fold() = Checks().librarySurvivesWindowCollapseHingeAndSettingsVisit()
    @Test @Config(qualifiers="zh-rCN-w1280dp-h720dp-land-television-night-mdpi")
    fun television() = Checks().studioLyricsKeepFocusAndPositionAcrossImmersion()
    @Test @Config(qualifiers="zh-rCN-w1080dp-h608dp-land-television-mdpi")
    fun queue() = Checks().tvRemoteQueueGallery()
    @Test fun reverse() = Checks().interruptedSongOriginKeepsOneInstance()

    @Test fun searchFollowsTappedCover() = with(Checks()) {
        val batch = mutableIntStateOf(0)
        var played = -1
        render("searchCards", after = { a ->
            fun title(expected: String) = waitUntil(a) { nodes ->
                nodes.any { it.config.getOrElseNullable(SemanticsProperties.Text) { null }?.any { t -> t.text == expected } == true }
            }
            title("曲目 0")
            waitUntil(a) { nodes ->
                val card = nodes.filter { it.config.contains(SemanticsActions.OnClick) &&
                    it.boundsInRoot.height > a.window.decorView.width * .2f &&
                    it.boundsInRoot.center.x > a.window.decorView.width * .6f }
                    .minByOrNull { kotlin.math.abs(it.boundsInRoot.center.x - a.window.decorView.width * .776f) }
                card?.config?.get(SemanticsActions.OnClick)?.action?.invoke() == true
            }
            assertEquals(1, played)
            waitFrame(700)
            title("曲目 1")
            batch.intValue = 10
            waitFrame(300)
            title("曲目 10")
        }) {
            val songs = List(5) { i ->
                val id = batch.intValue + i
                SearchSong(id + 1L, "曲目 $id", "歌手", "", artworkUrl = null).shelfEntry()
            }
            CoverFlow(songs, "search-netease") { index, _ -> played = index }
        }
    }

    @Test fun centeredOriginOnlyContainsTheCover() {
        val songs = List(5) { i -> SearchSong(i+1L, "曲目 $i", "歌手", "", artworkUrl = null).shelfEntry() }
        val lab = Checks()
        lab.render("originTest", after = {
            val rect = requireNotNull(MeloXMorphOriginRegistry.snapshot("test-3")).rectInRoot
            val art = requireNotNull(MeloXMorphOriginRegistry.snapshot(songArtworkKey("test-3"))).rectInRoot
            assertEquals(art, rect)
            assertEquals(rect.width, rect.height, 1f)
        }) {
            val origin = MeloXPlayerOriginState(rememberGraphicsLayer(), rememberGraphicsLayer())
            CompositionLocalProvider(LocalMeloXPlayerOrigin provides origin) {
                Box(Modifier.fillMaxWidth().padding(top = 80.dp)) {
                    CoverFlow(songs, "test") { _, _ -> }
                }
            }
        }
    }

    @Test @Config(qualifiers="zh-rCN-w192dp-h192dp-round-watch-xhdpi")
    fun round() = watch("watchFace", WatchPage.Player, "曲库")
    @Test @Config(qualifiers="zh-rCN-w180dp-h210dp-notround-watch-xhdpi")
    fun square() = watch("watchSquare", WatchPage.Player, "队列")
    @Test @Config(qualifiers="zh-rCN-w192dp-h192dp-round-watch-xhdpi")
    fun library() = watch("watchLibrary", WatchPage.Library, "搜索歌曲")
    @Test @Config(qualifiers="zh-rCN-w192dp-h192dp-round-watch-xhdpi")
    fun options() = watch("watchOptions", WatchPage.Options, "同步歌词")
    @Test @Config(qualifiers="zh-rCN-w192dp-h192dp-round-watch-xhdpi")
    fun lyrics() = watch("watchLyrics", WatchPage.Lyrics, "Sing softly as the day begins")
    @Test @Config(qualifiers="zh-rCN-w192dp-h192dp-round-watch-xhdpi")
    fun search() = watch("watchSearch", WatchPage.Search, "歌曲或歌手")

    @Test @Config(qualifiers="zh-rCN-w168dp-h168dp-round-watch-xhdpi")
    fun watchLogin() = with(Checks()) {
        render("watchStart", after = { a ->
            fun find(label: String): SemanticsNode {
                var match: SemanticsNode? = null
                waitUntil(a) { nodes ->
                    match = nodes.firstOrNull { node ->
                        node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                            ?.any { it.text.contains(label) } == true
                    }
                    match != null
                }
                waitFrame(280)
                return requireNotNull(match)
            }
            fun press(label: String) {
                val node = generateSequence(find(label)) { it.parent }
                    .first { it.config.contains(SemanticsActions.OnClick) }
                assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
            }
            find("音乐账号")
            capture(a.window.decorView, "watchEmpty")
            press("音乐账号")
            find("QQ")
            capture(a.window.decorView, "watchAccounts")
            press("QQ")
            find("微信扫码")
            capture(a.window.decorView, "watchQQ")
            a.onBackPressedDispatcher.onBackPressed()
            press("网易云")
            find("短信验证码")
            press("短信验证码")
            find("获取验证码")
        }) {
            val app = androidx.compose.ui.platform.LocalContext.current.applicationContext
            WatchScreen(remember { MeloXPlaybackUiState(app) }, 0)
        }
    }

    @Test @Config(qualifiers="zh-rCN-w168dp-h168dp-round-watch-xhdpi")
    fun watchCodeFits() = with(Checks()) {
        render("watchCode", after = { a ->
            val view = a.window.decorView
            waitUntil(a) { nodes ->
                val code = nodes.firstOrNull {
                    it.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }?.contains("登录二维码") == true
                } ?: return@waitUntil false
                val bounds = code.boundsInRoot
                val radius = minOf(view.width, view.height) / 2f
                val dx = maxOf(view.width / 2f - bounds.left, bounds.right - view.width / 2f)
                val dy = maxOf(view.height / 2f - bounds.top, bounds.bottom - view.height / 2f)
                assertTrue(bounds.width > radius && dx * dx + dy * dy < radius * radius)
                true
            }
        }) {
            val sample = remember { android.graphics.Bitmap.createBitmap(120, 120, android.graphics.Bitmap.Config.ARGB_8888) }
            WatchCode(sample, "网易云扫一扫", false, {}, {})
        }
    }

    private fun watch(name: String, page: WatchPage, text: String) {
        val lab = Checks()
        lab.render(name, after = { a ->
            lab.waitUntil(a) { nodes -> nodes.any { node ->
                node.config.getOrElseNullable(SemanticsProperties.Text) { null }?.any { it.text.contains(text) } == true
            } }
            lab.waitFrame(600)
            lab.capture(a.window.decorView, name)
        }) { WatchScreen(lab.galleryPlayer(), 0, page) }
    }
}
