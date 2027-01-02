@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
package lab

import android.view.ViewGroup
import com.lladlam.melox.core.provider.spotify.SpotifyApiClient
import com.lladlam.melox.core.provider.spotify.SpotifyProvider
import com.lladlam.melox.core.provider.spotify.SpotifySessionStore
import com.lladlam.melox.core.provider.spotify.SpotifySession
import okhttp3.ResponseBody.Companion.toResponseBody
import coil3.imageDecoderEnabled
import coil3.request.allowHardware
import androidx.compose.ui.graphics.rememberGraphicsLayer
import com.lladlam.melox.ui.MeloXSongOriginPlayerHost
import com.lladlam.melox.ui.MeloXMorphOriginRegistry
import com.lladlam.melox.core.lyrics.editedLyrics
import com.lladlam.melox.core.audio.AnalysisAudioFiles
import com.lladlam.melox.core.autosync.*
import android.net.Uri
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.*
import com.lladlam.melox.lan.*
import com.lladlam.melox.playback.MeloXPersistedQueue
import com.lladlam.melox.playback.MeloXPlaybackQueueStore
import androidx.media3.common.*
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.lang.reflect.Proxy
import kotlinx.coroutines.*

import androidx.compose.animation.*
import androidx.compose.ui.platform.LocalContext
import com.lladlam.melox.ui.player.*
import com.lladlam.melox.ui.tv.*
import com.lladlam.melox.ui.onboarding.LanyinMotionTier
import com.lladlam.melox.ui.onboarding.LanyinPerformance
import com.lladlam.melox.ui.layout.*
import com.lladlam.melox.core.provider.local.*
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.*
import com.lladlam.melox.core.weather.*
import com.lladlam.melox.playback.PlaybackTrackIdentity
import com.lladlam.melox.playback.HyperOsSessionPlayer
import com.lladlam.melox.playback.withSystemLyric
import com.lladlam.melox.playback.withoutSystemLyrics
import com.lladlam.melox.playback.restoreLyricOverlay
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import android.view.KeyEvent


import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.lladlam.melox.R
import com.lladlam.melox.ui.theme.MeloXTheme
import com.lladlam.melox.ui.settings.*
import org.robolectric.*
import org.robolectric.annotation.*
import java.time.Duration
import java.io.File
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

class MetadataProbeService : androidx.media3.session.MediaSessionService() {
    override fun onGetSession(controllerInfo: androidx.media3.session.MediaSession.ControllerInfo) = sessions.firstOrNull()

    override fun onUpdateNotification(session: androidx.media3.session.MediaSession, startInForegroundRequired: Boolean) = Unit
}

@Implements(android.media.session.MediaSession::class)
class CapturingSession : org.robolectric.shadows.ShadowMediaSession() {
    companion object {
        var last: android.media.MediaMetadata? = null
        var state: android.media.session.PlaybackState? = null
    }

    @Implementation
    protected fun setMetadata(metadata: android.media.MediaMetadata?) {
        last = metadata
    }

    @Implementation
    protected fun setPlaybackState(newState: android.media.session.PlaybackState?) {
        state = newState
    }
}

class Empty: Application() {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(com.lladlam.melox.MeloXAppVisibility)
        // Robolectric on Windows cannot natively decode a Java file descriptor
        // with ImageDecoder. Exercise Coil's real BitmapFactory decoder instead.
        coil3.SingletonImageLoader.setSafe { app ->
            coil3.ImageLoader.Builder(app).imageDecoderEnabled(false).allowHardware(false).build()
        }
    }
}
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35], application=Empty::class, qualifiers="zh-rCN-w390dp-h848dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class Checks {
    // Only synthetic repositories, generated bitmaps, PCM buffers and unbound players.
    // Enabled by -PlunoraUiChecks=true so offline unit tests remain independent.
    private val root=File(System.getProperty("layout.lunora.dir") ?: "build/reports/lunora").apply { mkdirs() }
    fun waitUntil(a:ComponentActivity,ready:(List<SemanticsNode>)->Boolean) {
        val deadline=System.nanoTime()+14_000_000_000L
        val view=a.window.decorView
        val buffer=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(buffer)
        try {
            do {
                view.draw(canvas)
                waitFrame(96)
                if (ready(roots(view).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) })) break
                if (System.nanoTime() > deadline) {
                    capture(view,"timeout")
                    fail("Timed out waiting for a visible content pane")
                }
                Thread.yield()
            } while(true)
            view.draw(canvas)
            waitFrame(360)
            view.draw(canvas)
            waitFrame(360)
        } finally { buffer.recycle() }
    }
    // Each Robolectric application gets a new looper. A process-wide AndroidUiDispatcher
    // can retain a callback scheduled on the previous test's discarded Choreographer.
    // Drive the Compose frame clock and Android's UI queue from the same virtual time.
    private var frames: BroadcastFrameClock? = null

    fun waitFrame(ms: Long = 240) {
        val shadow = Shadows.shadowOf(Looper.getMainLooper())
        repeat((ms / 16).toInt().coerceAtLeast(1)) {
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            shadow.idleFor(Duration.ofMillis(16))
            frames?.sendFrame(android.os.SystemClock.uptimeMillis() * 1_000_000L)
            shadow.idle()
        }
    }
    fun capture(view:View, name:String, viewport: IntSize = IntSize(view.width,view.height)) {
        val bmp = Bitmap.createBitmap(viewport.width, viewport.height, Bitmap.Config.ARGB_8888)
        repeat(3) {view.draw(Canvas(bmp));waitFrame(256)}
        view.draw(Canvas(bmp))
        File(root, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (name in setOf("tablet","fold","testLyrics","tvFull")) {
            // Verify drawn glyphs. A measured list hidden behind a stuck alpha still has nodes.
            val start = if (name == "testLyrics") 0 else bmp.width / 2
            var lit = 0
            for (y in bmp.height/6 .. bmp.height*5/6) {
                for (x in start until bmp.width) {
                    val color = bmp.getPixel(x,y)
                    if (android.graphics.Color.red(color) > 212 && android.graphics.Color.green(color) > 212) lit++
                    if (lit > 55) break
                }
                if (lit > 55) break
            }
            assertTrue("No focused lyric in $name", lit > 55)
        }
        if (name == "systemPreferences") {
            // At the standard 390 x 848 dp test viewport, the text below
            // the first pair of icons must not show through the software layer.
            var ink = 0
            for (y in bmp.height - 104 until bmp.height - 68) {
                for (x in 155 until 190) {
                    if (android.graphics.Color.green(bmp.getPixel(x, y)) < 195) ink++
                }
            }
            assertTrue("Software navigation leaked $ink background text pixels", ink < 10)
        }
        bmp.recycle()
    }
    fun render(name:String, after:(ComponentActivity)->Unit={}, content:@Composable () -> Unit) {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val controller=Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val a=controller.get()
        val clock = BroadcastFrameClock().also { frames = it }
        val ui = Dispatchers.Main.immediate + clock
        val recomposer = Recomposer(ui)
        val job = CoroutineScope(ui).launch { recomposer.runRecomposeAndApplyChanges() }
        try {
            assertEquals("Lunora",a.getString(R.string.app_name))
            MeloXSettingsRuntime.initialize(a, force = true)
            a.setContent(parent = recomposer) { MeloXTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    content()
                }
            } }
            waitFrame(80)
            controller.windowFocusChanged(true)
            waitFrame(720)
            a.window.decorView.invalidate()
            waitFrame(1500)
            if (name in setOf("testLyrics","tablet","fold")) {
                waitUntil(a) { nodes -> nodes.any { n->n.config.contains(SemanticsProperties.VerticalScrollAxisRange) && n.size.width>120 } }
                waitFrame(800)
            }
            capture(a.window.decorView,name)
            after(a)
        } finally {
            controller.pause().stop().destroy()
            recomposer.cancel()
            job.cancel()
            frames = null
            waitFrame()
        }
    }
    @Test fun notificationCardAccessHonorsPermissionChannelAndFirmware() {
        val app = RuntimeEnvironment.getApplication()
        val platform = Shadows.shadowOf(app)
        val manager = app.getSystemService(android.app.NotificationManager::class.java)
        val bridge = com.lladlam.melox.platform.xiaomi.HyperOsFocusBridge
        val access = com.lladlam.melox.playback.LyricNotificationAccess
        val normal = com.lladlam.melox.playback.MeloXPlaybackService.LYRICS_NOTIFICATION_CHANNEL
        val island = bridge.SUPER_ISLAND_CHANNEL
        org.robolectric.shadows.ShadowBuild.setManufacturer("Xiaomi")
        android.provider.Settings.System.putInt(app.contentResolver, "notification_focus_protocol", 0)
        assertFalse(bridge.supportsSuperIsland(app))
        android.provider.Settings.System.putInt(app.contentResolver, "notification_focus_protocol", 3)
        assertEquals(android.os.Build.VERSION.SDK_INT >= 27, bridge.supportsSuperIsland(app))
        org.robolectric.shadows.ShadowBuild.setManufacturer("AOSP")
        assertFalse(bridge.supportsSuperIsland(app))
        Shadows.shadowOf(manager).setNotificationsEnabled(true)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            platform.denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            assertFalse(access.canPost(app, normal))
            platform.grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        assertTrue(access.canPost(app, island))
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(android.app.NotificationChannel(island, "test", android.app.NotificationManager.IMPORTANCE_NONE))
            assertFalse(access.canPost(app, island))
        }
        assertTrue(access.canPost(app, normal))
        Shadows.shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(access.canPost(app, normal))
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test fun islandSettingsExplainUnavailableTemplateAndBlockedChannel() {
        val app = RuntimeEnvironment.getApplication()
        val bridge = com.lladlam.melox.platform.xiaomi.HyperOsFocusBridge
        org.robolectric.shadows.ShadowBuild.setManufacturer("Redmi")
        if (android.os.Build.VERSION.SDK_INT >= 33) Shadows.shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).setNotificationsEnabled(false)
        android.provider.Settings.System.putInt(app.contentResolver, "notification_focus_protocol", 3)
        MeloXSettingsPreferences.setBoolean(app, "hyperos_super_island_enabled", true)
        render("islandPermission", after = { activity ->
            fun List<SemanticsNode>.containsLabel(value: Int) = any { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == activity.getString(value) }
            }
            waitUntil(activity) { it.containsLabel(R.string.settings_lyrics_channels) }
            val tree = roots(activity.window.decorView).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
            assertTrue(tree.containsLabel(R.string.settings_hyperos_island))
            assertFalse(tree.containsLabel(R.string.settings_hyperos_island_note))
            assertFalse(tree.containsLabel(R.string.settings_lyric_notification_note))
            assertTrue(tree.containsLabel(R.string.settings_lyrics_blocked))
            assertFalse(tree.containsLabel(R.string.settings_island_unavailable))
            assertTrue(Shadows.shadowOf(activity.application).boundServiceConnections.isEmpty())
        }) {
            androidx.compose.foundation.layout.Column {
                com.lladlam.melox.ui.settings.LyricsNotificationToggles(LocalContext.current)
            }
        }
        android.provider.Settings.System.putInt(app.contentResolver, "notification_focus_protocol", 2)
        assertFalse(bridge.supportsSuperIsland(app))
        render("islandUnsupported", after = { activity ->
            val tree = roots(activity.window.decorView).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
            val texts = tree.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
            assertTrue(texts.contains(activity.getString(R.string.settings_island_unavailable)))
            assertFalse(texts.contains(activity.getString(R.string.settings_hyperos_island_note)))
        }) {
            androidx.compose.foundation.layout.Column {
                com.lladlam.melox.ui.settings.LyricsNotificationToggles(LocalContext.current)
            }
        }
    }

    @Test fun onboardingPermissionBadgesSurviveTransitionsAndRefreshOnResume() {
        val app = RuntimeEnvironment.getApplication()
        val grants = Shadows.shadowOf(app)
        val audio = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
            else android.Manifest.permission.READ_EXTERNAL_STORAGE
        grants.denyPermissions(audio)
        val manager = Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        manager.setNotificationsEnabled(false)
        var interactive by mutableStateOf(false)
        render("permissionTransition", after = { activity ->
            fun count(text: String) = roots(activity.window.decorView)
                .flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
                .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
                .count { it.text == text }
            assertEquals(2, count("去授予"))
            interactive = true
            waitFrame(200)
            assertEquals(2, count("去授予"))
            val registry = activity.lifecycle as androidx.lifecycle.LifecycleRegistry
            registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_PAUSE)
            grants.grantPermissions(audio, android.Manifest.permission.POST_NOTIFICATIONS)
            manager.setNotificationsEnabled(true)
            registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_RESUME)
            waitFrame(300)
            assertEquals(2, count("已授予"))
            registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_PAUSE)
            manager.setNotificationsEnabled(false)
            registry.handleLifecycleEvent(androidx.lifecycle.Lifecycle.Event.ON_RESUME)
            waitFrame(300)
            assertEquals(1, count("已授予"))
            assertEquals(1, count("去授予"))
        }) {
            com.lladlam.melox.ui.onboarding.OnboardingPermissionsPage(
                LanyinMotionTier.Low, {}, {}, {}, interactive,
            )
        }
    }

    @Test fun recognitionWithoutAudioPermissionDoesNotStartProjectionService() {
        val app: Application = RuntimeEnvironment.getApplication()
        val env = Shadows.shadowOf(app)
        env.denyPermissions(android.Manifest.permission.RECORD_AUDIO)
        val failure = runCatching {
            runBlocking {
                com.lladlam.melox.core.recognition.PlaybackAudioCapture.capture(
                    app, android.app.Activity.RESULT_OK, android.content.Intent(), 4,
                )
            }
        }.exceptionOrNull()
        assertTrue(failure.toString(), failure is java.io.IOException)
        val unavailable = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q
        assertTrue(failure?.message.orEmpty().contains(if (unavailable) "Android 10" else "权限"))
        assertNull(env.nextStartedService)
    }

    @Test fun autoSyncDoesNotFetchAudioForMissingModelsAndReleasesChangedTrack() = runBlocking<Unit> {
        val context = RuntimeEnvironment.getApplication()
        val table = AutoSyncPlaybackBridge
        val enabled = MeloXSettingsRuntime.autoSyncWordLyricsEnabled
        val previousCheck = table.isCurrentTrack
        val previousResolver = table.audioResolver
        val dir = context.filesDir.resolve("autosync/en")
        val temp = context.cacheDir.resolve("automix_analysis")
        val lyrics = com.lladlam.melox.core.lyrics.LyricsDocument(listOf(
            com.lladlam.melox.core.lyrics.LyricLine(1600, 1200, "A clear horizon"),
        ))
        var active = true
        var calls = 0
        try {
            MeloXSettingsRuntime.autoSyncWordLyricsEnabled = true
            table.isCurrentTrack = { active }
            table.audioResolver = {
                calls++
                active = false
                AnalysisAudioFiles.acquire(temp, it) { f -> f.writeText("simulated-data") }
            }
            assertNull(AutoSyncCoordinator.generate(context, lyrics, "demo:A"))
            assertEquals(0, calls)
            dir.mkdirs()
            dir.resolve("manifest.json").writeText("""{"language":"en","tokens":["x","a"]}""")
            dir.resolve("model-int8.onnx").writeText("fixture")
            assertNull(AutoSyncCoordinator.generate(context, lyrics.copy(isUnsynchronized = true), "demo:A"))
            assertEquals(0, calls)
            assertNull(AutoSyncCoordinator.generate(context, lyrics, "demo:A"))
            assertEquals(1, calls)
            assertTrue(temp.listFiles().isNullOrEmpty())
            active = true
            table.audioResolver = { throw kotlinx.coroutines.CancellationException("skip song") }
            val failure = runCatching { AutoSyncCoordinator.generate(context, lyrics, "demo:A") }.exceptionOrNull()
            assertTrue(failure is kotlinx.coroutines.CancellationException)
            assertNull(AutoSyncTimelineStore.load(context, "demo:A"))
        } finally {
            table.isCurrentTrack = previousCheck
            table.audioResolver = previousResolver
            MeloXSettingsRuntime.autoSyncWordLyricsEnabled = enabled
            dir.resolve("model-int8.onnx").delete()
            dir.resolve("manifest.json").delete()
        }
    }

    @Test fun autoSyncKeepsOtherLanguagesWhenClearingAMixedTimeline() {
        val context = RuntimeEnvironment.getApplication()
        fun put(track: String, languages: String) {
            AutoSyncTimelineStore.save(context, AutoSyncTimeline(track, "sample", languages, "fixture",
                listOf(AutoSyncLineTiming(1, listOf(AutoSyncUnit("demo", 100L, 490L)), 0.0)), 1L))
        }
        put("mix", "en+ja+zh")
        put("chinese", "zh")
        put("english", "en")
        assertNotNull(AutoSyncTimelineStore.load(context, "mix"))
        AutoSyncTimelineStore.clearLanguage(context, "en")
        assertNull(AutoSyncTimelineStore.load(context, "mix"))
        assertNull(AutoSyncTimelineStore.load(context, "english"))
        assertEquals("zh", AutoSyncTimelineStore.load(context, "chinese")?.language)
    }

    @Test fun highlightSurvivesZeroRadiusAndInterruptedPress() {
        lateinit var highlight: com.lladlam.melox.ui.sonify.artist.liquid.InteractiveHighlight
        lateinit var glows: List<com.lladlam.melox.ui.glass.publicdemo.PublicInteractiveHighlight>
        val radius = mutableFloatStateOf(1f)
        render("pressRest", after = { activity ->
            val decor = activity.window.decorView
            val surface = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(surface)
                repeat(9) { step ->
                    radius.floatValue = if (step % 3 == 0) 0f else 1f
                    highlight.externalDragStart(androidx.compose.ui.geometry.Offset(30f, 42f))
                    glows.forEach { it.beginAt(androidx.compose.ui.geometry.Offset(30f, 42f)) }
                    waitFrame(96)
                    highlight.externalDragMove(androidx.compose.ui.geometry.Offset(-20f, 182f))
                    glows.forEach { it.moveTo(androidx.compose.ui.geometry.Offset(-20f, 182f)) }
                    waitFrame(48)
                    decor.draw(canvas)
                    assertTrue(highlight.pressProgress > .1f)
                    highlight.externalDragEnd()
                    glows.forEach { it.finish() }
                    waitFrame(48)
                }
                waitFrame(1300)
                decor.draw(canvas)
                assertEquals(0f, highlight.pressProgress, .001f)
                glows.forEach { assertEquals(0f, it.pressProgress, .001f) }
            } finally {
                surface.recycle()
            }
        }) {
            val scope = rememberCoroutineScope()
            highlight = remember(scope) {
                com.lladlam.melox.ui.sonify.artist.liquid.InteractiveHighlight(
                    scope, radiusScale = { radius.floatValue }
                )
            }
            glows = remember(scope) {
                listOf(false, true).map {
                    com.lladlam.melox.ui.glass.publicdemo.PublicInteractiveHighlight(
                        scope, allowPointerGlowOverflow = it, softwareFocusGlow = true,
                    )
                }
            }
            Column {
                Box(Modifier.size(54.dp).background(androidx.compose.ui.graphics.Color.Black).then(highlight.modifier))
                glows.forEach { Box(Modifier.size(54.dp).background(androidx.compose.ui.graphics.Color.Black).then(it.modifier)) }
            }
        }
    }
    @Test fun floatingClockUsesVocalStartsLocalCorrectionAndPlaybackRate() {
        val doc = com.lladlam.melox.core.lyrics.LyricsDocument(listOf(
            com.lladlam.melox.core.lyrics.LyricLine(1000L, 2000L, "alpha",
                listOf(com.lladlam.melox.core.lyrics.LyricSyllable("alpha", 1400L, 2700L))),
            com.lladlam.melox.core.lyrics.LyricLine(3200L, 1800L, "beta"),
        ))
        fun at(ms: Long, playing: Boolean = true) =
            com.lladlam.melox.platform.floating.floatingCue(doc, ms, playing, 2f)
        assertEquals(-1, at(1100L).index)
        assertEquals(150L, at(1100L).waitMs)
        assertEquals(0, at(1400L).index)
        assertEquals(1, at(3200L).index)
        assertEquals(-1, at(-300L).index)
        assertNull(at(1401L, false).waitMs)
        assertNull(at(6200L).waitMs)
        assertEquals(-240L, playbackLyricAdvanceMs(500, -240, true, false, false))
        assertEquals(260L, playbackLyricAdvanceMs(500, -240, true, true, false))
        assertEquals(260L, playbackLyricAdvanceMs(500, -240, false, false, false))
        assertEquals(260L, playbackLyricAdvanceMs(500, -240, true, false, true))
        assertTrue(shouldAutoEnterLyrics(true, true, false, true, true, true))
        assertFalse(shouldAutoEnterLyrics(true, true, true, true, true, true))
        assertFalse(shouldAutoEnterLyrics(true, true, false, true, false, true))
        assertFalse(shouldAutoEnterLyrics(false, true, false, true, true, true))
        assertFalse(shouldAutoEnterLyrics(true, true, false, false, true, true))
    }

    @Test fun pipKeepsTheCurrentLineOnResizeAndUpdatesItsAction() {
        val compact = mutableStateOf(false)
        render("pipLarge", after = { activity ->
            fun captions() = roots(activity.window.decorView).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
                .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
            assertTrue(captions().containsAll(listOf("Turning tide", "潮起", "Next phrase")))
            val playing = MeloXFloatingLyricsPip.params(activity, true, autoEnter = true)
            val paused = MeloXFloatingLyricsPip.params(activity, false)
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                assertEquals(activity.getString(R.string.action_pause), playing.actions[1].title.toString())
                assertEquals(activity.getString(R.string.action_play), paused.actions[1].title.toString())
                assertEquals(3, paused.actions.size)
                // A repeated press on an older pause card must never turn into a play request.
                val pauseAction = playing.actions[1].actionIntent
                val playAction = paused.actions[1].actionIntent
                assertNotEquals(pauseAction, playAction)
                val requests = com.lladlam.melox.playback.PlaybackUiCommand
                val pause = Shadows.shadowOf(pauseAction).savedIntent
                val play = Shadows.shadowOf(playAction).savedIntent
                assertTrue(requests.fromUi(pause))
                assertTrue(requests.fromUi(play))
                assertEquals(false, requests.desiredPlayback(pause))
                assertEquals(true, requests.desiredPlayback(play))
                assertFalse(requests.fromUi(android.content.Intent(pause.action)))
                assertTrue(playing.isAutoEnterEnabled)
                assertFalse(paused.isAutoEnterEnabled)
            }
            compact.value = true
            capture(activity.window.decorView, "pipSmall")
            val labels = captions()
            assertTrue(labels.toString(), "Turning tide" in labels && "潮起" !in labels && "Next phrase" !in labels)
            compact.value = false
            capture(activity.window.decorView, "pipRestored")
            assertTrue(captions().containsAll(listOf("Turning tide", "潮起", "Next phrase")))
        }) {
            val size = if (compact.value) Modifier.size(118.dp, 46.dp) else Modifier.size(256.dp, 144.dp)
            Box(size.background(androidx.compose.ui.graphics.Color.Black)) {
                FloatingLyricsLines("Turning tide", "潮起", "Next phrase")
            }
        }
    }

    @Test @Config(qualifiers="zh-rCN-w880dp-h332dp-land-mdpi")
    fun serviceDialogKeepsCredentialsPrivateAndReachableOnShortScreens() {
        render("serviceLandscape", after = { activity ->
            val catalog = roots(activity.window.decorView).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
            val hint = activity.getString(R.string.provider_jellyfin_connect_hint)
            val item = catalog.firstOrNull { node ->
                node.config.contains(SemanticsActions.OnClick) &&
                    nodes(node).any { child ->
                        child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == hint }
                    }
            }
            assertNotNull("Missing Jellyfin settings item", item)
            fun open(): View {
                assertTrue(checkNotNull(item).config[SemanticsActions.OnClick].action!!.invoke())
                waitFrame(820)
                val dialog = checkNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog())
                assertTrue(dialog.isShowing)
                val view = checkNotNull(dialog.window).decorView
                waitFrame(240)
                capture(view, "serviceLogin")
                return view
            }
            fun visible(view: View) = roots(view).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
            fun fields(view: View) = visible(view).filter { it.config.contains(SemanticsActions.SetText) }
            fun setText(node: SemanticsNode, value: String) {
                assertTrue(node.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString(value)))
                waitFrame(450)
            }
            val first = open()
            assertEquals(3, fields(first).size)
            setText(fields(first).first(), "https://example.invalid")
            capture(first, "serviceTrust")
            val password = fields(first).last()
            assertTrue(password.config.contains(SemanticsProperties.Password))
            setText(password, "synthetic-test")
            val body = visible(first).first { it.config.contains(SemanticsActions.ScrollBy) }
            val scroll = body.config[SemanticsProperties.VerticalScrollAxisRange]
            assertTrue(scroll.maxValue() > 0f)
            assertTrue(body.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 1200f))
            waitFrame(1000)
            capture(first, "serviceConfirm")
            val cancelLabel = activity.getString(R.string.action_cancel)
            val cancel = visible(first).first { e ->
                e.config.contains(SemanticsActions.OnClick) &&
                    e.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == cancelLabel }
            }
            assertFalse(cancel.boundsInRoot.isEmpty)
            assertTrue(cancel.boundsInRoot.bottom <= first.height && body.size.width <= 420)
            assertTrue(cancel.config[SemanticsActions.OnClick].action!!.invoke())
            waitFrame(800)
            val second = open()
            val cleared = fields(second).last().config.getOrNull(SemanticsProperties.EditableText)
            assertTrue(cleared?.text.isNullOrEmpty())
        }) {
            com.lladlam.melox.ui.provider.ProviderServicesScreen(
                currentSource = MusicSource.Netease,
                onSourceSelected = { error("Do not switch services in the settings test") },
                neteaseSession = com.lladlam.melox.core.account.rememberNeteaseSessionStore(),
                onNeteaseLogin = { error("No real login") },
                onBack = {},
            )
        }
    }

    @Test fun restoredDownloadsExcludeInterruptedOrMissingAudioAndRecoverTheIndex() {
        val app = RuntimeEnvironment.getApplication()
        val downloads = java.io.File(app.filesDir, "melox_provider_downloads").apply { mkdirs() }
        val partial = java.io.File(downloads, "7".repeat(64) + ".mp3.transfer")
        val unrelated = java.io.File(downloads, "user.txt.transfer")
        partial.writeText("interrupted")
        unrelated.writeText("unrelated")
        val records = org.json.JSONArray()
        fun add(id: String, data: String?, expected: Int) {
            val name = id.repeat(64) + ".mp3"
            if (data != null) java.io.File(downloads, name).writeText(data)
            records.put(org.json.JSONObject()
                .put("source", MusicSource.QQMusic.storageValue).put("id", id)
                .put("fileName", name).put("title", id).put("byteCount", expected))
        }
        add("1", "complete", 8)
        add("2", "", 0)
        add("3", "short", 999)
        add("4", null, 16)
        add("5", "legacy", 0)
        java.io.File(downloads, "index.json").writeText(records.toString())
        val store = com.lladlam.melox.core.download.MeloXProviderDownloadStore.get(app)
        for (i in 0..300) {
            waitFrame(32L)
            if (store.downloads.size >= 2) break
            Thread.sleep(5L)
        }
        assertEquals(setOf("1", "5"), store.downloads.map { it.track.id.value }.toSet())
        val ready = MusicResourceId(MusicSource.QQMusic, "1")
        assertTrue(store.isDownloaded(ready))
        assertNotNull(store.localPlaybackUri(ready))
        assertFalse(store.isDownloaded(MusicResourceId(MusicSource.QQMusic, "3")))
        assertFalse(partial.exists())
        assertTrue(unrelated.exists())
        assertEquals("short", java.io.File(downloads, "3".repeat(64) + ".mp3").readText())
    }

    @Test fun staleLoginDialogCannotClearANewerSession() {
        val context = RuntimeEnvironment.getApplication()
        val pref = context.getSharedPreferences("melox_jellyfin_session", 0)
        pref.edit().putString("encrypted_session", "new-session-fixture").apply()
        val store = com.lladlam.melox.core.provider.jellyfin.JellyfinSessionStore
        assertFalse(store.clearIfCurrent(context, null))
        assertFalse(store.clearIfCurrent(context, "old-session-fixture"))
        assertEquals("new-session-fixture", store.snapshot(context))
        assertTrue(store.clearIfCurrent(context, "new-session-fixture"))
        assertNull(store.snapshot(context))
    }

    @Test @Config(qualifiers="zh-rCN-w960dp-h540dp-land-television-night-mdpi")
    fun immersiveRemoteCanReadPlainLyricsWithoutOpeningControls() {
        val plain = com.lladlam.melox.core.lyrics.LyricsDocument(
            List(48) { i -> com.lladlam.melox.core.lyrics.LyricLine(0, null, "测试行 $i · 静静的海岸") },
            isUnsynchronized = true,
        )
        render("tvPlain", after = { a ->
            key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
            key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue(focusedName(a).contains("全屏歌词"))
            key(a,KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil(a) { hasText(it, "测试行 0 · 静静的海岸") }
            waitFrame(400)
            key(a, KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals("沉浸歌词", focusedName(a))
            key(a, KeyEvent.KEYCODE_DPAD_CENTER)
            assertNotNull(findTag(a, "tv-immersive"))
            fun location() = requireNotNull(findTag(a, "tv-lyrics")).config[SemanticsProperties.VerticalScrollAxisRange].value()
            val initial = location()
            repeat(6) {
                a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
                waitFrame(75)
            }
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN))
            waitFrame(600)
            val advanced = location()
            assertTrue("远程滚动 $initial -> $advanced", advanced > initial)
            assertNotNull(findTag(a, "tv-immersive"))
            key(a, KeyEvent.KEYCODE_DPAD_UP)
            assertTrue(location() < advanced)
            assertNull(findTag(a, "tv-rail"))
            assertTrue(focusedName(a).contains("沉浸歌词"))
            capture(a.window.decorView, "tvPlainScroll")
            key(a, KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals("播放", focusedName(a))
            assertNull(findTag(a, "tv-immersive"))
        }) {
            TelevisionHome(player(listOf(sample.copy(cachedLyrics = plain))), SourceId.fromBuiltIn(MusicSource.Local), null, 0) {}
        }
    }

    @Test fun inputChangesDoNotSwapTheShellUnderATouchscreenOrSleepingRemote() {
        val pm = Shadows.shadowOf(RuntimeEnvironment.getApplication().packageManager)
        pm.setSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK, false)
        pm.setSystemFeature(android.content.pm.PackageManager.FEATURE_TELEVISION, false)
        pm.setSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN, false)
        val dpad = mutableStateOf(false)
        val finger = mutableStateOf(true)
        val wide = mutableStateOf(true)
        var tv = true
        render("shellDecision", after = {
            assertFalse(tv)
            dpad.value = true
            waitFrame()
            assertFalse(tv)
            finger.value = false
            waitFrame()
            assertTrue(tv)
            dpad.value = false
            wide.value = false
            waitFrame()
            assertTrue(tv)
            finger.value = true
            waitFrame()
            assertFalse(tv)
        }) {
            val config = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current)
            config.uiMode = android.content.res.Configuration.UI_MODE_TYPE_NORMAL
            config.touchscreen = if (finger.value) android.content.res.Configuration.TOUCHSCREEN_FINGER
                else android.content.res.Configuration.TOUCHSCREEN_NOTOUCH
            config.navigation = if (dpad.value) android.content.res.Configuration.NAVIGATION_DPAD
                else android.content.res.Configuration.NAVIGATION_NONAV
            val viewport = LunoraViewport(if (wide.value) IntSize(960,540) else IntSize(480,480), 1f, false)
            CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides config) {
                val active = rememberTelevisionShell(viewport)
                SideEffect { tv = active }
            }
        }
    }

    @Test fun lyricImagesWrapLongMultilingualLinesAndRetainEveryCharacter() {
        val lines = List(91) { i ->
            val phrase = listOf("Across the sky 👩🏽‍🚀 ", "晨光浮在海面上", "朝の空に星が", "يمر نسيم الصباح ")[i % 4]
            com.lladlam.melox.core.lyrics.LyricLine(i * 2000L, 1900L, phrase.repeat(6))
        }
        val layout = LyricShareLayout(lines)
        assertTrue(layout.pages.size > 2)
        assertEquals(lines.joinToString("\n") { it.text }, layout.pages.joinToString("") { layout.textOn(it) })
        for ((index, page) in layout.pages.withIndex()) {
            assertTrue(page.height in 400..4096)
            val surface = Bitmap.createBitmap(layout.width, page.height, Bitmap.Config.ARGB_8888)
            try {
                layout.draw(Canvas(surface), page, "山海之间".repeat(20), "伴奏乐队", index)
                var pixels = 0
                for (y in 341 until page.height - 100 step 5)
                    for (x in 80..998 step 7)
                        if (android.graphics.Color.alpha(surface.getPixel(x, y)) > 120) pixels++
                assertTrue("No lyrics on page $index", pixels > 50)
            } finally { surface.recycle() }
        }
        assertTrue(runCatching { LyricShareLayout(List(2200) { lines.first() }) }.isFailure)
    }

    @Suppress("DEPRECATION")
    @Test fun lyricImageChooserUsesTransientReadGrantsForAllPages() {
        for (count in listOf(1, 3)) {
            val pages = List(count) { Uri.parse("content://test/$it") }
            val chooser = lyricImageChooser(pages, "山海", "艺术家")
            val send = requireNotNull(chooser.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT))
            assertEquals(if (count == 1) android.content.Intent.ACTION_SEND else android.content.Intent.ACTION_SEND_MULTIPLE,
                send.action)
            assertEquals("image/png", send.type)
            assertNull(send.component)
            for (intent in listOf(send, chooser)) {
                assertEquals(0, intent.flags and android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                assertEquals(0, intent.flags and android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                assertTrue(intent.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                val clips = requireNotNull(intent.clipData)
                assertEquals(count, clips.itemCount)
                pages.forEachIndexed { i, uri -> assertEquals(uri, clips.getItemAt(i).uri) }
            }
        }
    }

    @Test fun tallWallpaperSamplingIsBoundedInBothDimensions() {
        val app = RuntimeEnvironment.getApplication()
        val file = File(app.cacheDir, "tall.png")
        val src = Bitmap.createBitmap(16, 8192, Bitmap.Config.ARGB_8888)
        src.eraseColor(android.graphics.Color.MAGENTA)
        file.outputStream().use { src.compress(Bitmap.CompressFormat.PNG, 100, it) }
        src.recycle()
        val small = requireNotNull(MeloXCustomBackgroundStore.decodeSampled(file.absolutePath, 512))
        try {
            assertTrue(small.width in 1..512)
            assertTrue(small.height in 1..512)
            assertEquals(android.graphics.Color.MAGENTA, small.getPixel(0, 0))
        } finally { small.recycle() }
    }

    // A local image goes through the same Coil/Skia path as a user-selected cover.
    private fun localSleeve(ctx: android.content.Context): String {
        val image = Bitmap.createBitmap(680,680,Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val canvas = Canvas(image)
        paint.shader = android.graphics.LinearGradient(0f,0f,0f,680f,
            intArrayOf(0xff043244.toInt(), 0xff00797e.toInt(), 0xff65c1b6.toInt()),
            null, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
        paint.color = 0xffffde9f.toInt()
        canvas.drawCircle(390f,260f,104f,paint)
        for (i in 0..6) {
            paint.color = 0x3600263c
            val y = 336 + i * 40f
            val path = android.graphics.Path().apply {
                moveTo(0f,y)
                cubicTo(180f, y - 216f + i * 60f,430f, y + 188f - i * 39f,680f, y + 10f)
                lineTo(680f,680f)
                lineTo(0f,680f)
                close()
            }
            canvas.drawPath(path,paint)
        }
        return provideSleeve(ctx, image, "dusk.png")
    }

    private fun provideSleeve(ctx: android.content.Context, image: Bitmap, name: String): String {
        val art = File(ctx.cacheDir, name)
        try { art.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) } }
        finally { image.recycle() }
        // A real content stream exercises the same Coil fetcher as MediaStore and
        // avoids host-dependent drive letters in the Android 9 Uri implementation.
        val uri = Uri.parse("content://lab.covers/art/$name")
        val provider = object : android.content.ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "image/png"
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = error("read only")
            override fun insert(uri: Uri, values: android.content.ContentValues?) = error("read only")
            override fun update(uri: Uri, values: android.content.ContentValues?, selection: String?,
                selectionArgs: Array<out String>?) = error("read only")
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                selectionArgs: Array<out String>?, sortOrder: String?) = null
            override fun openFile(uri: Uri, mode: String): android.os.ParcelFileDescriptor {
                check(mode == "r" && uri.lastPathSegment == art.name)
                return android.os.ParcelFileDescriptor.open(art, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
        provider.attachInfo(ctx,android.content.pm.ProviderInfo().apply { authority = "lab.covers" })
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("lab.covers",provider)
        return uri.toString()
    }

    // A red stage and a distinct ivory instrument let the test tell an actual
    // cover apart from a solid backdrop or a palette-only fallback.
    private fun studioSleeve(ctx: android.content.Context): String {
        val image = Bitmap.createBitmap(960, 960, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        fun ink(argb: Long): android.graphics.Paint = p.apply { color = argb.toInt() }
        p.shader = android.graphics.RadialGradient(422f, 646f, 830f,
            intArrayOf(0xffff795b.toInt(), 0xffcf2f42.toInt(), 0xff590c28.toInt()),
            floatArrayOf(0f, .45f, 1f), android.graphics.Shader.TileMode.CLAMP)
        canvas.drawPaint(p)
        p.shader = null
        canvas.drawCircle(422f, 418f, 335f, ink(0x15ffded0))
        canvas.drawOval(160f, 815f, 778f, 862f, ink(0x5025041a))
        canvas.rotate(17f, 440f, 530f)
        canvas.drawRect(391f, 173f, 455f, 558f, ink(0xff3a1423))
        canvas.drawRoundRect(378f, 60f, 468f, 207f, 15f, 15f, ink(0xff290f1d))
        for (i in 0..2) {
            val y = 83f + i * 38
            canvas.drawRoundRect(364f, y, 383f, y + 18, 6f, 6f, ink(0xffffca8e))
            canvas.drawRoundRect(463f, y, 482f, y + 18, 6f, 6f, p)
        }
        val body = android.graphics.Path().apply {
            moveTo(423f, 431f)
            cubicTo(304f, 374f, 216f, 448f, 275f, 538f)
            cubicTo(309f, 594f, 209f, 600f, 206f, 710f)
            cubicTo(203f, 917f, 643f, 917f, 640f, 710f)
            cubicTo(637f, 600f, 537f, 594f, 571f, 538f)
            cubicTo(630f, 448f, 542f, 374f, 423f, 431f)
            close()
        }
        canvas.save()
        canvas.translate(17f, 10f)
        canvas.drawPath(body, ink(0xff461326))
        canvas.restore()
        canvas.drawPath(body, ink(0xffffe5b0))
        canvas.drawCircle(423f, 602f, 99f, ink(0xffd56941))
        canvas.drawCircle(423f, 602f, 91f, ink(0xfffff3d1))
        canvas.drawCircle(423f, 602f, 81f, ink(0xff301221))
        canvas.drawRect(389f, 197f, 457f, 520f, p)
        canvas.drawRoundRect(342f, 732f, 504f, 766f, 9f, 9f, p)
        for (i in 0..14) {
            val y = 221f + i * 20
            canvas.drawRect(390f, y, 456f, y + 2, ink(0xff986657))
        }
        p.strokeWidth = 2f
        for (i in 0..5) canvas.drawLine(400f + i * 9, 193f, 390f + i * 13, 752f, ink(0xfff1c493))
        return provideSleeve(ctx, image, "studio.png")
    }

    @Test @Config(qualifiers="zh-rCN-w1160dp-h652dp-land-television-night-mdpi")
    fun mixedHomeCanBrowsePlaylistsAndReturnToTheSameSleeve() = render("tvMixed", after={ a ->
        waitUntil(a) { hasText(it,"我的歌单") && hasText(it,sample.title) }
        key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("本地歌曲", focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("我的歌单",focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil(a) { hasText(it, "夏日潮汐") && hasText(it, "星月相伴") }
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        capture(a.window.decorView, "tvPosters")
        val focusBefore = focusedName(a)
        assertTrue(focusBefore.contains("首"))
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil(a) { !hasText(it,"本地歌曲") && hasText(it, "刷新") }
        capture(a.window.decorView, "tvInsidePlaylist")
        a.onBackPressedDispatcher.onBackPressed()
        waitUntil(a) { hasText(it, "星月相伴") }
        assertEquals(focusBefore, focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_UP)
        key(a,KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("本地歌曲", focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil(a) { hasText(it,sample.title) }
        waitFrame(550)
        capture(a.window.decorView, "tvHomeSongs")
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(focusedName(a), focusedName(a).contains(sample.title))
        key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
        key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(focusedName(a), focusedName(a).contains("初夏微风"))
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(focusedName(a), focusedName(a).contains("极光"))
        key(a,KeyEvent.KEYCODE_DPAD_LEFT)
        key(a,KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(focusedName(a), focusedName(a).contains(sample.title))
        key(a,KeyEvent.KEYCODE_DPAD_UP)
        key(a,KeyEvent.KEYCODE_DPAD_LEFT)
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil(a) { hasText(it, "艺人") }
        waitFrame(450)
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        if (focusedName(a) == "索引") key(a,KeyEvent.KEYCODE_DPAD_LEFT)
        if (focusedName(a) == "艺人") key(a,KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("歌单", focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil(a) { hasText(it, "夏日潮汐") }
        capture(a.window.decorView, "tvLibraryPlaylists")
        key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitFrame(720)
        capture(a.window.decorView, "tvArtists")
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitFrame(720)
        capture(a.window.decorView, "tvArtistSongs")
        assertTrue(Shadows.shadowOf(a.application).boundServiceConnections.isEmpty())
    }) {
        val app = LocalContext.current.applicationContext
        val local = remember(app) {
            val store = LocalMusicRepository(app)
            val rows = listOf(sample.copy(artworkUri = localSleeve(app)), sample.copy(fileKey = "other",
                contentUri = "content://lab/other", title = "星海与灯塔"),
                sample.copy(fileKey = "field", contentUri = "content://lab/field", title = "初夏微风"),
                sample.copy(fileKey = "aurora", contentUri = "content://lab/aurora", title = "极光"),
                sample.copy(fileKey = "sunset", contentUri = "content://lab/sunset", title = "夏日落幕"))
            store.replaceTracks(rows)
            listOf("夏日潮汐","星月相伴","羽毛和云","海边散步","留一盏灯").forEachIndexed { i,title ->
                val ids = if (i == 1) listOf("check") else listOf("other")
                store.savePlaylist(LocalPlaylist("list_$i",title,ids))
            }
            rows
        }
        TelevisionHome(player(local), SourceId.fromBuiltIn(MusicSource.Local), null, 0) {}
    }

    @Test @Config(qualifiers="zh-rCN-w1120dp-h630dp-land-television-night-mdpi")
    fun realArtworkPaletteAndTvPlayerShareOneSample() {
        var url = ""
        render("tvPalette", after = { a ->
            val worker = CoroutineScope(Dispatchers.IO)
            try {
                val app = a.applicationContext
                val batch = worker.async {
                    List(6) { async { ArtworkDynamicPaletteProvider.paletteFor(app,url) } }.awaitAll() to
                        ArtworkDynamicPaletteProvider.forShare(app,url)
                }
                waitUntil(a) { batch.isCompleted }
                val (results, share) = runBlocking { batch.await() }
                val colors = results.first()
                assertNotSame(ArtworkDynamicPalette.Fallback, colors)
                assertTrue(colors.average.green > colors.average.red)
                assertTrue(results.all { it === colors })
                assertSame(colors,share.second)
                assertSame(colors, ArtworkDynamicPaletteProvider.peek(url))
                val cover = requireNotNull(share.first)
                assertTrue(cover.width in 1..480 && cover.height in 1..480)
                key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
                key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
                assertTrue(focusedName(a).contains("全屏歌词"))
                key(a,KeyEvent.KEYCODE_DPAD_CENTER)
                waitUntil(a) { hasText(it, "Sing softly as the day begins") }
                waitUntil(a) { hasText(it, "晨光初起，轻轻唱") }
                waitFrame(400)
                capture(a.window.decorView, "tvCover")
                assertNull(findTag(a,"tv-rail"))
                assertEquals("播放",focusedName(a))
                key(a,KeyEvent.KEYCODE_DPAD_DOWN)
                key(a,KeyEvent.KEYCODE_DPAD_CENTER)
                waitFrame(360)
                capture(a.window.decorView, "tvBilingual")
                assertTrue(focusedName(a).contains("沉浸歌词"))
            } finally { worker.cancel() }
        }) {
            val app = LocalContext.current.applicationContext
            val art = remember(app) { localSleeve(app).also { url = it } }
            val subtitles = remember {
                val lyrics = requireNotNull(sample.cachedLyrics)
                val translations = listOf("Along a quiet path", "Wind comes from afar", "Wait in silence",
                    "晨光初起，轻轻唱", "A boat at sea", "晨曦将至", "Waiting for light", "An evening breeze", "Four seasons")
                lyrics.copy(lines = lyrics.lines.mapIndexed { i, line ->
                    val syllables = if (i == 3) {
                        val words = listOf("Sing ", "softly ", "as ", "the ", "day ", "begins")
                        words.mapIndexed { j, word ->
                            com.lladlam.melox.core.lyrics.LyricSyllable(word, 31500L + j * 570L, 31500L + (j + 1) * 570L)
                        }
                    } else emptyList()
                    line.copy(translation = translations[i], syllables = syllables)
                })
            }
            TelevisionHome(player(listOf(sample.copy(artworkUri=art, cachedLyrics = subtitles))), SourceId.fromBuiltIn(MusicSource.Local), null, 0) {}
        }
    }

    @Test @Config(qualifiers="zh-rCN-w1280dp-h720dp-land-television-night-mdpi")
    fun studioLyricsKeepFocusAndPositionAcrossImmersion() {
        val verses = listOf(
            "We left our shoes beside the pier" to "把鞋子留在了码头",
            "All the windows turned to gold" to "远处的窗都染成金色",
            "There is a lighthouse beyond the rain" to "雨的尽头有一座灯塔",
            "Meet me where the ocean catches the light" to "在海面捧起微光的地方等我",
            "Over the water our voices will carry" to "我们的歌声会越过海面",
            "A distant train is calling out" to "远处有火车鸣笛",
            "Tomorrow waits behind the hills" to "明天在山那边等候",
        )
        val (verse, translation) = verses[3]
        val lyrics = com.lladlam.melox.core.lyrics.LyricsDocument(verses.mapIndexed { i, (text, translated) ->
            val start = 17_000L + i * 4_500L
            val words = text.split(' ')
            val syllables = words.mapIndexed { j, word ->
                com.lladlam.melox.core.lyrics.LyricSyllable(
                    if (j == words.lastIndex) word else "$word ",
                    start + 450L * j, start + 450L * (j + 1),
                )
            }
            com.lladlam.melox.core.lyrics.LyricLine(start, 4_500L, text, syllables, translated)
        })
        lateinit var state: MeloXPlaybackUiState
        render("tvStudioPreview", after = { a ->
            val view = a.window.decorView
            val frame = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(frame)
            fun ready(): Boolean {
                // A stretched backdrop alone must not satisfy this check. Look
                // for both the red stage and ivory body in the artwork column.
                view.draw(canvas)
                var red = 0
                var ivory = 0
                for (y in 0 until frame.height step 6) for (x in 0 until frame.width * 2 / 5 step 6) {
                    val pixel = frame.getPixel(x, y)
                    val r = android.graphics.Color.red(pixel)
                    val g = android.graphics.Color.green(pixel)
                    val b = android.graphics.Color.blue(pixel)
                    if (r > 110 && r - g > 68 && r - b > 54) red++
                    if (r > 166 && g > 138 && g - b > 18) ivory++
                }
                return red > 280 && ivory > 75
            }
            fun checkScene(immersive: Boolean) {
                waitFrame(720)
                waitUntil(a) { hasText(it, verse) && hasText(it, translation) && ready() }
                val merged = roots(view).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
                assertEquals(!immersive, hasText(merged, sample.title))
                assertEquals(!immersive, hasText(merged, "0:32"))
                assertEquals(immersive, findTag(a, "tv-immersive") != null)
                assertNull(findTag(a, "tv-rail"))
                val bounds = requireNotNull(findTag(a, "tv-lyrics")).boundsInRoot
                assertTrue("Lyrics must stay to the right of the cover: $bounds",
                    bounds.left > view.width * .33f && bounds.width > view.width * .4f)
                assertEquals(32_000L, state.positionMs)
                assertFalse(state.isPlaying)
                if (immersive) assertTrue(focusedName(a).contains("沉浸歌词"))
                else assertEquals("播放", focusedName(a))
            }
            try {
                key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
                key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
                assertTrue(focusedName(a).contains("全屏歌词"))
                key(a, KeyEvent.KEYCODE_DPAD_CENTER)
                checkScene(false)
                capture(view, "tvStudioNormal")
                key(a, KeyEvent.KEYCODE_DPAD_DOWN)
                assertEquals("沉浸歌词", focusedName(a))
                key(a, KeyEvent.KEYCODE_DPAD_CENTER)
                checkScene(true)
                capture(view, "tvStudioImmersive")
                a.onBackPressedDispatcher.onBackPressed()
                checkScene(false)
                assertTrue(Shadows.shadowOf(a.application).boundServiceConnections.isEmpty())
            } finally { frame.recycle() }
        }) {
            val app = LocalContext.current.applicationContext
            val track = remember(app) { sample.copy(artworkUri = studioSleeve(app), cachedLyrics = lyrics) }
            state = player(listOf(track))
            TelevisionHome(state, SourceId.fromBuiltIn(MusicSource.Local), null, 0) {}
        }
    }

    @Test @Config(qualifiers="zh-rCN-w1140dp-h736dp-land-mdpi")
    fun librarySurvivesWindowCollapseHingeAndSettingsVisit() {
        val width = mutableIntStateOf(1140)
        val gap = mutableStateOf<PaneGap?>(null)
        render("tabletRoot", after={ a ->
            fun tabs() = roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
                .filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
            fun SemanticsNode.labels() = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            val library = a.getString(R.string.tab_library)
            val settings = a.getString(R.string.tab_settings)
            fun assertTab(name: String) {
                val selected = tabs().filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
                assertTrue(selected.map { it.labels() }.toString(), selected.any { name in it.labels() })
            }
            fun switchTo(name: String) {
                val tab = tabs().single { name in it.labels() }
                assertTrue(tab.config[SemanticsActions.OnClick].action!!.invoke())
                waitFrame(800)
                assertTab(name)
            }
            assertTab(library)
            assertNotNull(findTag(a,"tablet-listening"))
            width.intValue = 418
            capture(a.window.decorView,"phoneRoot")
            assertTab(library)
            assertNull(findTag(a,"tablet-listening"))
            width.intValue = 1140
            gap.value = PaneGap(442,482)
            capture(a.window.decorView,"tabletRootHinge")
            width.intValue = 1000
            waitFrame(500)
            assertTab(library)
            val pane = checkNotNull(findTag(a, "tablet-listening"))
            assertTrue(pane.boundsInRoot.left >= 482f)
            switchTo(settings)
            switchTo(library)
            // Capsule and edge modes have different hidden destinations. Shrinking
            // and re-opening a foldable must keep the active dock route.
            MeloXSettingsPreferences.setString(a, DOCK_TABS_KEY, "Home,Library,History,Mine")
            MeloXSettingsPreferences.setString(a, BottomTabStyle.KEY, BottomTabStyle.Docked.name)
            MeloXSettingsPreferences.setBoolean(a,"tab_library",false)
            gap.value = null
            width.intValue = 414
            capture(a.window.decorView, "foldedDock")
            assertTab(library)
            width.intValue = 1032
            capture(a.window.decorView, "unfoldedRail")
            assertTab(library)
            assertNotNull(findTag(a,"tablet-listening"))
            assertEquals(10, LocalMusicRepository(a).tracks().size)
            assertTrue(Shadows.shadowOf(a.application).boundServiceConnections.isEmpty())
        }) {
            val app = LocalContext.current.applicationContext
            remember(app) {
                prepareLocal(app)
                MeloXSettingsPreferences.setString(app, "general_default_tab","Library")
                MeloXSettingsPreferences.setBoolean(app, "general_remember_tab", false)
                val art = localSleeve(app)
                LocalMusicRepository(app).replaceTracks(List(10) { i ->
                    sample.copy(fileKey="id$i", contentUri="content://lab/song$i", title="晨光 $i",album="晚钟 $i",
                        artworkUri = art.takeIf { i == 2 || i == 0 })
                })
                Unit
            }
            val viewport = LunoraViewport(IntSize(width.intValue,736),1f,true,gap.value)
            CompositionLocalProvider(LocalLunoraViewport provides viewport) {
                Box(Modifier.width(width.intValue.dp).fillMaxHeight()) {
                    com.lladlam.melox.ui.MeloXApp(playbackConnectionEnabled=false)
                }
            }
        }
    }

    @Test fun manualChoiceDuringStartupSurvivesPerformanceSampling() {
        val app = RuntimeEnvironment.getApplication()
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        var result: LanyinMotionTier? = null
        val task = CoroutineScope(Dispatchers.Main.immediate).launch {
            result = LanyinPerformance.detectOnce(app)
        }
        assertFalse(task.isCompleted)
        LanyinPerformance.store(app, LanyinMotionTier.High, manual = true)
        waitFrame(1800)
        assertTrue(task.isCompleted)
        assertEquals(LanyinMotionTier.High, result)
        assertTrue(LanyinPerformance.isManual(app))
        assertEquals(result, LanyinPerformance.storedTier(app))
    }

    @Test fun performanceSamplingCanBeCancelledFromAWorker() {
        val app = RuntimeEnvironment.getApplication()
        val task = CoroutineScope(Dispatchers.Main.immediate).launch {
            LanyinPerformance.detectOnce(app)
        }
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val worker = Thread { runCatching { task.cancel() }.onFailure(failure::set) }
        worker.start()
        worker.join(4000)
        assertFalse(worker.isAlive)
        waitFrame()
        assertNull(failure.get())
        assertTrue(task.isCancelled)
        assertNull(LanyinPerformance.storedTier(app))
    }

    @Test fun bannerAndRecognitionShortcutUseTheInstalledAppId() {
        val app = RuntimeEnvironment.getApplication()
        val icon = requireNotNull(app.getDrawable(R.drawable.lunora_tv_banner))
        val banner = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        try {
            icon.setBounds(0,0,320,180)
            icon.draw(Canvas(banner))
            var visible = 0
            var light = 0
            for (y in 0 until banner.height) for (x in 0 until banner.width) {
                val color = banner.getPixel(x, y)
                if (color ushr 24 > 250) visible++
                if (android.graphics.Color.green(color) > 180) light++
            }
            assertTrue(visible > 55_000 && light > 240)
            File(root, "tvBanner.png").outputStream().use { banner.compress(Bitmap.CompressFormat.PNG,100,it) }
        } finally { banner.recycle() }
        var linked = false
        app.resources.getXml(R.xml.shortcuts).use { xml ->
            val ns = "http://schemas.android.com/apk/res/android"
            while (xml.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != org.xmlpull.v1.XmlPullParser.START_TAG || xml.name != "intent") continue
                assertEquals(com.lladlam.melox.BuildConfig.APPLICATION_ID, xml.getAttributeValue(ns,"targetPackage"))
                assertEquals(com.lladlam.melox.MainActivity::class.java.name, xml.getAttributeValue(ns,"targetClass"))
                assertEquals(com.lladlam.melox.MainActivity.ACTION_OPEN_RECOGNITION, xml.getAttributeValue(ns,"action"))
                linked = true
            }
        }
        assertTrue(linked)
    }

    @Test @Config(qualifiers="zh-rCN-w976dp-h549dp-land-television-night-mdpi")
    fun livingRoomSearchAndCursorEscape() = render("tvSearchStart", after = { a ->
        repeat(2) { key(a, KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("搜索",focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(focusedName(a) in setOf("刷新","加载中"))
        fun editor() = roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
            .single { it.config.contains(SemanticsActions.SetText) }
        fun editing() = editor().config.getOrNull(SemanticsProperties.Focused) == true
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("Down from the toolbar must reach the editor",editing())
        capture(a.window.decorView,"tvSearchEditor")
        assertTrue(hasText(roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }, "探索音乐"))
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(focusedName(a) in listOf("华语流行","轻音乐","电影原声"))
        key(a, KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(editing())
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("查找",focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_LEFT)
        assertTrue(editing())
        key(a, KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("搜索",focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(editing())
        val text = androidx.compose.ui.text.AnnotatedString("山海")
        assertTrue(editor().config[SemanticsActions.SetText].action!!.invoke(text))
        waitFrame()
        assertEquals("山海",editor().config[SemanticsProperties.EditableText].text)
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("查找", focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil(a) { all -> all.any { n -> n.config.getOrNull(SemanticsProperties.Text)
            ?.any { it.text == sample.title } == true && n.boundsInRoot.left < a.window.decorView.width / 2f } }
        capture(a.window.decorView,"tvSearchResults")
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(focusedName(a).contains("山海"))
        key(a, KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("搜索", focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(focusedName(a).contains("山海"))
    }) {
        TelevisionHome(player(),SourceId.fromBuiltIn(MusicSource.Local),null,0) {}
    }

    private fun prepareLocal(context: android.content.Context) {
        MeloXSettingsPreferences.setBoolean(context, "onboarding_completed", true)
        MeloXSettingsPreferences.setBoolean(context, "appearance_picker_completed", true)
        MeloXSettingsPreferences.setBoolean(context, "update_auto_check", false)
        MeloXSettingsPreferences.setBoolean(context, "playback_auto_local_scan", false)
        com.lladlam.melox.core.remoteconfig.MeloXRemoteConfigConsent.reject(context)
        MusicProviderSelectionStore.setSelectedSource(context, MusicSource.Local)
    }

    @Test fun openSystemPreferencesWithoutStartingPlayback() = render("systemPreferences", after={ a ->
        assertNull(findTag(a,"tv-rail"))
        val texts = roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
        assertTrue(texts.any { it.contains("设置") || it.contains("音乐服务") })
        assertTrue(Shadows.shadowOf(a.application).boundServiceConnections.isEmpty())
        assertTrue(LocalMusicRepository(a).tracks().isEmpty())
        val all=roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
        val tabs = all.filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
        val selected = tabs.single { it.config.getOrNull(SemanticsProperties.Selected) == true }
        assertTrue(selected.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("设置"))
        a.onBackPressedDispatcher.onBackPressed()
        waitFrame(420)
        assertTrue(a.isFinishing)
        assertTrue(Shadows.shadowOf(a.application).boundServiceConnections.isEmpty())
    }) {
        val app = LocalContext.current.applicationContext
        remember(app) { prepareLocal(app) }
        com.lladlam.melox.ui.MeloXApp(openPreferencesRequest=1)
    }

    @Test @Config(qualifiers="zh-rCN-w984dp-h554dp-land-television-mdpi")
    fun chooseTelevisionInSharedRoot() = render("tvRealRoot", after={ a ->
        assertNotNull(findTag(a,"tv-rail"))
        assertEquals("推荐",focusedName(a))
        waitUntil(a) { nodes -> nodes.any { n ->
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "打开音乐服务" }
        } }
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        if (!focusedName(a).contains("打开音乐服务")) key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(focusedName(a).contains("打开音乐服务"))
        key(a, KeyEvent.KEYCODE_DPAD_CENTER)
        // Requesting a lazy group's focus may precompose only its first item.
        // Let the first measure/draw traversal place the destination rows.
        waitUntil(a) { hasText(it, "扫描本地音乐") }
        capture(a.window.decorView, "tvServices")
        assertEquals("管理账户与音源", focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(focusedName(a).contains("扫描本地音乐"))
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(MusicSource.Netease.displayName, focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_UP)
        key(a, KeyEvent.KEYCODE_DPAD_UP)
        key(a, KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("管理账户与音源", focusedName(a))
        assertTrue(LocalMusicRepository(a).tracks().isEmpty())
        assertTrue(Shadows.shadowOf(a.application).boundServiceConnections.isEmpty())
    }) {
        val app = LocalContext.current.applicationContext
        remember(app) { prepareLocal(app) }
        com.lladlam.melox.ui.MeloXApp(playbackConnectionEnabled=false)
    }

    @Test fun standaloneLyrics() = render("testLyrics") {
        Box(Modifier.background(androidx.compose.ui.graphics.Color.Black)) {
            MeloXIOSLyricsPanel(player(),Modifier.fillMaxSize())
        }
    }
    @Test fun theme() = render("appearanceDefault", after={ a ->
        val app = a.applicationContext
        val home = SceneSlot(BackgroundScene.Home, false)
        val dark = SceneSlot(BackgroundScene.Home, true)
        val source = Uri.parse(localSleeve(app))
        runBlocking { SceneGallery.replace(app, home, source) }
        waitUntil(a) { hasText(it,"更换图片") && hasText(it,"遮罩强度") }
        assertEquals("",MeloXSettingsPreferences.string(app,dark.key))
        capture(a.window.decorView,"appearance")
        runBlocking { SceneGallery.replace(app, home, null) }
        waitUntil(a) { hasText(it,"选择背景图片") && !hasText(it,"遮罩强度") }
    }) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            RecordPreferences()
            ScenePreferences()
        }
    }

    private val sample = LocalTrackRecord("check","content://lab/song","a.flac","山海之间 · 海风与晨光 (Live)","幻音 / 夏日乐团","澄澈的梦",162000L,"audio/flac",20000000L,42L,lyricsEdited=true,
        cachedLyrics = com.lladlam.melox.core.lyrics.editedLyrics("""
            [00:20.000]沿着山径
            [00:24.000]风从远处吹来
            [00:28.000]静静等待
            [00:31.500]Sing softly as the day begins
            [00:36.400]海上的船
            [00:41.200]夜明けが近い
            [00:44.500]等一个晴天
            [00:50.300]听晚风起
            [00:54.800]经过了四季
        """.trimIndent(), null))
    @Composable fun galleryPlayer(): MeloXPlaybackUiState {
        val context = LocalContext.current.applicationContext
        val cover = remember(context) { localSleeve(context) }
        return player(listOf(sample.copy(artworkUri = cover)))
    }
    @Composable fun player(rows: List<LocalTrackRecord> = listOf(sample)):MeloXPlaybackUiState {
        val c = LocalContext.current.applicationContext
        val s = remember {
            LocalMusicRepository(c).replaceTracks(rows)
            val st=MeloXPlaybackUiState(c)
            @Suppress("UNCHECKED_CAST")
            fun fake(name:String, value:Any) {
                val f=st.javaClass.getDeclaredField(name+"\$delegate").apply { isAccessible=true }
                (f.get(st) as MutableState<Any?>).value=value
            }
            fake("mediaId",PlaybackTrackIdentity.encode(MusicResourceId(MusicSource.Local,"check")))
            rows.firstOrNull()?.artworkUri?.let { fake("artworkUrl", it) }
            fake("title",sample.title)
            fake("artist",sample.artist)
            fake("album",sample.album)
            fake("durationMs",sample.durationMs)
            fake("positionMs",32000L)
            st
        }
        DisposableEffect(s) { onDispose { s.unbind() } }
        return s
    }
    @Test @Config(qualifiers="zh-rCN-w320dp-h640dp-port-night-mdpi")
    fun longCityLeavesTemperatureAndForecastVisibleAtLargeFontScale() {
        val app = RuntimeEnvironment.getApplication()
        val city = WeatherCity("德宏傣族景颇族自治州", "云南", 24.44, 98.58)
        WeatherRepository.choose(app,city)
        val now = Conditions(city.coordinates,Sky.Shower,false,-12,System.currentTimeMillis())
        app.getSharedPreferences("lunora_weather_cache",0).edit().putString("last", now.encode()).apply()
        try {
            render("weather", after = { a ->
                waitUntil(a) { hasText(it, "-12°  阵雨") }
                val all = roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
                val names = all.filter { hasText(listOf(it), city.name) }
                val values = all.filter { hasText(listOf(it), "-12°  阵雨") }
                assertEquals(3,names.size)
                assertEquals(3,values.size)
                names.zip(values).forEach { (place, condition) ->
                    val area=condition.boundsInRoot
                    val actual = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                    assertTrue(condition.config[SemanticsActions.GetTextLayoutResult].action?.invoke(actual) == true)
                    val layout = actual.single()
                    val last = layout.lineCount-1
                    val text = layout.layoutInput.text.text
                    val bounds = (text + " " + area + " line " + layout.getLineRight(last) + "," +
                        layout.getLineBottom(last) + " in " + layout.size)
                    assertEquals(bounds, text.length, layout.getLineEnd(last, visibleEnd = true))
                    assertFalse(bounds,layout.isLineEllipsized(last))
                    assertTrue(bounds, layout.getLineBottom(last) <= area.height+1f &&
                        layout.getLineRight(last) <= area.width+1f)
                    assertTrue(area.width > 0 && area.right <= a.window.decorView.width)
                    assertTrue(area.left > place.boundsInRoot.right)
                    assertEquals(area.top, place.boundsInRoot.top, 2f)
                }
                capture(a.window.decorView,"weatherLarge")
            }) {
                val density = androidx.compose.ui.platform.LocalDensity.current
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit.Density(density.density, 1.35f)) {
                    Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(30.dp)) {
                        com.lladlam.melox.ui.discovery.WeatherGreeting()
                        com.lladlam.melox.ui.discovery.WeatherGreeting(Modifier.width(240.dp),showGreeting=false)
                        com.lladlam.melox.ui.discovery.WeatherGreeting(inSettings=true)
                    }
                }
            }
        } finally { WeatherRepository.forget(app) }
    }

    @Test @Config(qualifiers="zh-rCN-w400dp-h856dp-port-night-mdpi")
    fun sleevePersistsThroughAllRecordModesInAFullPlayer() {
        val viewState = java.util.concurrent.atomic.AtomicReference<MeloXPlaybackUiState>()
        render("sleeve", after = { a ->
            val uri = viewState.get().artworkUrl
            val before = viewState.get().mediaId
            val view = a.window.decorView
            val frame = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            try {
                val painter = Canvas(frame)
                val prints = mutableSetOf<Int>()
                for(style in RecordStyle.entries + RecordStyle.Cover) {
                    MeloXSettingsPreferences.setString(a, RECORD_STYLE, style.name)
                    waitFrame(620)
                    assertEquals(before, viewState.get().mediaId)
                    assertEquals(uri, viewState.get().artworkUrl)
                    assertEquals(32_000L, viewState.get().positionMs)
                    capture(view,"record"+style.name)
                    view.draw(painter)
                    var gold = 0
                    var fingerprint = 17
                    for (y in 88..405 step 2) for (x in 50..350 step 2) {
                        val pixel = frame.getPixel(x,y)
                        if (android.graphics.Color.red(pixel) > 220 &&
                            android.graphics.Color.green(pixel) > 175 && android.graphics.Color.blue(pixel) < 186) gold++
                        fingerprint = 31 * fingerprint + pixel
                    }
                    assertTrue("Artwork lost in "+style+" ("+gold+")",gold>45)
                    prints.add(fingerprint)
                }
                assertTrue("Artwork styles did not change",prints.size>=4)
            } finally { frame.recycle() }
        }) {
            val app = LocalContext.current.applicationContext
            val art = remember(app) { localSleeve(app) }
            val s = player(listOf(sample.copy(artworkUri=art)))
            SideEffect { viewState.set(s) }
            music(s)
        }
    }

    @Composable fun music(s: MeloXPlaybackUiState = player()) {
        LunoraPlayerFrame {
            val bg=rememberLayerBackdrop()
            SharedTransitionLayout(modifier=Modifier.fillMaxSize()){
                val sc=this
                androidx.compose.animation.AnimatedVisibility(visible=true) {
                    MeloXIOSNowPlayingSharedHost(state=s,onDismiss={},onOpenPlaybackSettings={},onSeekCollapse={},onSettleCollapse={},sharedTransitionScope=sc,animatedVisibilityScope=this,playerControlBackdrop=bg)
                }
            }
        }
    }
    @Test fun branding()=render("icons", after = { a ->
        val all = roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
        fun row(text: String) = all.first { n ->
            n.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith(text) } == true
        }.boundsInRoot
        assertTrue(row("应用图标").bottom < row("方形").top)
        assertTrue(row("方形").bottom < row("添加原色图标").top)
        assertTrue(row("添加原色图标").bottom < row("选择应用内标志").top)
    }) {
        Column(Modifier.fillMaxSize().padding(16.dp)) { IconPreferences() }
    }

    @Test fun colorIconMasks() {
        val ctx=RuntimeEnvironment.getApplication()
        com.lladlam.melox.ui.theme.BrandIcon.entries.forEach { style ->
            if (style != com.lladlam.melox.ui.theme.BrandIcon.System) {
                val icon=originalIcon(ctx,style,144)
                assertEquals(255,icon.getPixel(72,72) ushr 24)
                assertEquals(if (style == com.lladlam.melox.ui.theme.BrandIcon.Square) 255 else 0,
                    icon.getPixel(0,0) ushr 24)
                icon.recycle()
            }
        }
    }

    @Test @Config(qualifiers="zh-rCN-w1120dp-h872dp-land-night-mdpi")
    fun resizingTheVisibleLyricsKeepsClockQueueAndCueThroughInterruptedTransitions() {
        val app = RuntimeEnvironment.getApplication()
        MeloXSettingsPreferences.setBoolean(app, "playback_remember_page", true)
        MeloXSettingsPreferences.setString(app, "playback_last_page", "Lyrics")
        // A new player would open on artwork in a wide window. A resized one must retain the live page.
        MeloXSettingsPreferences.setString(app, "playback_last_wide_page", "Artwork")
        val port = LunoraViewport(IntSize(402,840),1f,false)
        val land = LunoraViewport(IntSize(840,402),1f,false)
        val small = LunoraViewport(IntSize(325,449),1f,true)
        val book = LunoraViewport(IntSize(1100,752),1f,true,PaneGap(445,479))
        val resize = mutableStateOf(port)
        val art = localSleeve(app)
        val rows = listOf(sample.copy(artworkUri=art),
            sample.copy(fileKey="next", contentUri="content://lab/next",title="山海的回声", artworkUri=art))
        val queue = rows.mapIndexed { i, track ->
            MeloXQueueEntry(i, "track-$i", PlaybackTrackIdentity.encode(MusicResourceId(MusicSource.Local, track.fileKey)),
                track.title, track.artist, art, track.durationMs)
        }
        var seen: MeloXPlaybackUiState? = null
        render("resizeStart", after={ a ->
            fun cue(n: SemanticsNode) = n.config.getOrNull(SemanticsProperties.Text)
                ?.any { line -> line.text.contains("Sing softly") } == true
            fun verify(frame: LunoraViewport) {
                resize.value = frame
                waitFrame(840)
                waitUntil(a) { all -> all.any { cue(it) && it.size.height > 1 } }
                val visible = roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
                    .filter(::cue).map { it.boundsInRoot }.filterNot { it.isEmpty }
                val gap = frame.paneGap
                assertTrue("$frame visible cue $visible", visible.any { rect ->
                    rect.center.x > 0f && rect.center.x < frame.pixels.width &&
                        rect.center.y > 0f && rect.center.y < frame.pixels.height &&
                        (gap == null || rect.left >= gap.rightStart - 1f)
                })
                val state = checkNotNull(seen)
                assertEquals(32_000L, state.positionMs)
                assertEquals(queue, state.queue)
                assertEquals(0, state.currentIndex)
                assertEquals(queue.first().mediaId, state.mediaId)
                assertEquals(art, state.artworkUrl)
            }
            verify(port)
            verify(land)
            verify(book)
            capture(a.window.decorView, "resizeBook", book.pixels)
            verify(small)
            repeat(4) {
                for (target in listOf(land, book, small, port)) {
                    resize.value = target
                    waitFrame(48)
                }
            }
            verify(land)
            verify(port)
            capture(a.window.decorView, "resizeEnd", port.pixels)
        }) {
            val s = player(rows)
            LaunchedEffect(s) {
                @Suppress("UNCHECKED_CAST")
                fun seed(name:String,value:Any) {
                    val field = s.javaClass.getDeclaredField(name+"\$delegate").apply { isAccessible=true }
                    (field.get(s) as MutableState<Any?>).value=value
                }
                seed("queue",queue)
                seed("currentIndex",0)
            }
            SideEffect {
                seen?.let { assertSame(it,s) }
                seen = s
            }
            val size = resize.value
            Box(Modifier.size(size.pixels.width.dp,size.pixels.height.dp)) {
                CompositionLocalProvider(LocalLunoraViewport provides size) { music(s) }
            }
        }
    }

    @Test @Config(qualifiers="zh-rCN-w402dp-h860dp-port-night-mdpi")
    fun classicRecordPages() {
        val app = RuntimeEnvironment.getApplication()
        MeloXSettingsPreferences.setString(app, "player_shell", "Classic")
        val playback = java.util.concurrent.atomic.AtomicReference<MeloXPlaybackUiState>()
        render("classicCover", after = { a ->
            val view = a.window.decorView
            fun click(label: String) {
                val all = roots(view).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
                val n = all.firstOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(label) == true &&
                    it.config.contains(SemanticsActions.OnClick) }
                assertNotNull("Missing $label", n)
                assertTrue(n!!.config[SemanticsActions.OnClick].action!!.invoke())
                waitFrame(780)
            }
            for (style in RecordStyle.entries) {
                MeloXSettingsPreferences.setString(app, RECORD_STYLE, style.name)
                waitFrame(620)
                capture(view,"classic"+style.name)
            }
            click("歌词")
            waitUntil(a) { hasText(it, "Sing softly as the day begins") }
            capture(view, "classicWords")
            click("返回唱片")
            capture(view, "classicBack")
            waitUntil(a) { all -> all.any { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("播放队列") == true } }
            click("播放队列")
            capture(view, "classicQueue")
            a.onBackPressedDispatcher.onBackPressed()
            waitFrame(1100)
            capture(view, "classicReturn")
            val down = android.os.SystemClock.uptimeMillis()
            fun finger(action: Int, y: Float) {
                val ev = android.view.MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(),
                    action, view.width * .5f, view.height * y, 0)
                ev.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                try { view.dispatchTouchEvent(ev) } finally { ev.recycle() }
                waitFrame(32)
            }
            finger(android.view.MotionEvent.ACTION_DOWN, .40f)
            for (i in 1..7) finger(android.view.MotionEvent.ACTION_MOVE, .40f - .03f * i)
            finger(android.view.MotionEvent.ACTION_UP, .19f)
            waitFrame(900)
            capture(view, "classicSwipe")
            assertEquals("Queue", MeloXSettingsPreferences.string(app, "playback_last_classic_page"))
            a.onBackPressedDispatcher.onBackPressed()
            waitFrame(1000)
            capture(view, "classicAfterSwipe")
            click("更多播放操作")
            waitUntil(a) { hasText(it, "播放设备") }
            capture(view, "classicActions")
            a.onBackPressedDispatcher.onBackPressed()
            waitFrame(620)
            assertEquals(32_000L, playback.get().positionMs)
            assertTrue(MeloXSettingsPreferences.string(app, "playback_last_page").isBlank())
            assertEquals("Artwork", MeloXSettingsPreferences.string(app, "playback_last_classic_page"))
        }) {
            val art = remember(app) { localSleeve(app) }
            val s = player(listOf(sample.copy(artworkUri=art)))
            SideEffect { playback.set(s) }
            music(s)
        }
    }

    @Test @Config(qualifiers="zh-rCN-w318dp-h548dp-port-mdpi")
    fun classicSmallLight()=render("classicLight") {
        val app = LocalContext.current.applicationContext
        val art = remember(app) { localSleeve(app) }
        val s = player(listOf(sample.copy(artworkUri=art)))
        LunoraPlayerFrame { MeloXClassicNowPlayingScene(s,MeloXNowPlayingPage.Artwork,{},{},{},{}) }
    }

    @Test @Config(qualifiers="zh-rCN-w390dp-h844dp-port-mdpi")
    fun introPhone() = introFrame("introPhone", "Portrait")
    @Test @Config(qualifiers="zh-rCN-w920dp-h710dp-land-night-mdpi")
    fun introTablet() = introFrame("introTablet", "Large")
    @Test @Config(qualifiers="zh-rCN-w960dp-h540dp-land-television-night-mdpi")
    fun introTV() = introFrame("introTV", "Television")

    private fun introFrame(name: String, expected: String) {
        var finished = 0
        render(name, after = { a ->
            assertNotNull(findTag(a, "launch-$expected"))
            assertEquals(0, finished)
            waitFrame(3000)
            assertEquals(1, finished)
        }) {
            val mode = com.lladlam.melox.ui.layout.launchPresentation()
            com.lladlam.melox.ui.discovery.DeviceIntro(mode, 5) { finished++ }
        }
    }

    @Test fun normal()=render("portrait") { music() }
    @Test @Config(qualifiers="zh-rCN-w324dp-h440dp-port-night-mdpi")
    fun compact()=render("small") { music() }
    @Test @Config(qualifiers="zh-rCN-w840dp-h365dp-land-night-mdpi")
    fun wide()=render("wide") {
        val app = LocalContext.current.applicationContext
        val art = remember(app) { localSleeve(app) }
        music(player(listOf(sample.copy(artworkUri=art))))
    }
    @Test @Config(qualifiers="zh-rCN-w1024dp-h680dp-land-mdpi")
    fun tablet()=render("tablet") { music() }

    @Test @Config(qualifiers="zh-rCN-w840dp-h365dp-land-mdpi")
    fun phoneWideLyrics() = checkWideDeck("phoneWideLyrics")

    @Test @Config(qualifiers="zh-rCN-w640dp-h320dp-land-night-mdpi")
    fun phoneWideShort() = checkWideDeck("phoneWideShort")

    private fun checkWideDeck(name: String) {
        val selected = mutableStateOf(MeloXNowPlayingPage.Lyrics)
        render(name, after = { a ->
            fun bounds(tag: String) = requireNotNull(findTag(a, tag)) { "Missing $tag" }.boundsInRoot
            fun checkDetails() {
                val cover = bounds("wide-cover")
                val controls = bounds("wide-transport")
                val content = bounds("wide-content")
                val selector = bounds("wide-selector")
                assertTrue("Seek and playback must both fit: $controls", controls.height >= 121f)
                assertTrue("Cover blocked the progress bar", cover.bottom <= controls.top + 1f)
                assertTrue("Transport crossed the lyric column", controls.right <= content.left + 1f)
                assertTrue("Footer blocked the content", content.bottom <= selector.top + 1f)
                assertTrue(selector.bottom <= a.window.decorView.height && content.height > 96f)
            }
            checkDetails()
            selected.value = MeloXNowPlayingPage.Queue
            capture(a.window.decorView, "${name}Queue")
            checkDetails()
            selected.value = MeloXNowPlayingPage.Artwork
            waitUntil(a) { findTag(a, "wide-content") == null }
            capture(a.window.decorView, "${name}Artwork")
            val art = bounds("wide-cover")
            val transport = bounds("wide-transport")
            assertTrue("Artwork overlaps controls: $art, $transport", art.right <= transport.left)
            assertTrue(bounds("wide-transport").bottom <= bounds("wide-selector").top + 1f)
            selected.value = MeloXNowPlayingPage.Lyrics
            waitUntil(a) { findTag(a, "wide-content") != null }
            capture(a.window.decorView, "${name}Restored")
            checkDetails()
        }) {
            val app = LocalContext.current.applicationContext
            val art = remember(app) { localSleeve(app) }
            val s = player(listOf(sample.copy(artworkUri = art)))
            LunoraPlayerFrame { MeloXClassicNowPlayingScene(s, selected.value, { selected.value = it }, {}, {}, {}) }
        }
    }

    @Test @Config(qualifiers="zh-rCN-w840dp-h365dp-land-night-mdpi")
    fun classic()=render("classic", after = { a ->
        val all = roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
        val title = all.first { hasText(listOf(it), sample.title) }
        assertTrue("Landscape control column must stay to the right of the cover", title.boundsInRoot.left > 320f)
    }) {
        val app = LocalContext.current.applicationContext
        val art = remember(app) { localSleeve(app) }
        val s=player(listOf(sample.copy(artworkUri=art)))
        LunoraPlayerFrame { MeloXClassicNowPlayingScene(s,MeloXNowPlayingPage.Artwork,{},{},{},{}) }
    }
    @Test fun editor()=render("editor") {
        val app = LocalContext.current.applicationContext
        val art = remember(app) { localSleeve(app) }
        player(listOf(sample.copy(artworkUri=art)))
        LocalMetadataEditScreen("check", {})
    }
    fun key(a:ComponentActivity,code:Int) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code))
        waitFrame(50)
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code))
        waitFrame()
    }
    @Test @Config(qualifiers="zh-rCN-w960dp-h540dp-land-television-night-mdpi")
    fun television()=render("tv", after={ a->
        assertEquals("推荐",focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("音乐库",focusedName(a))
        capture(a.window.decorView,"tv1")
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitFrame(600)
        capture(a.window.decorView,"tvAfter")
        assertTrue(focusedName(a) in listOf("刷新","加载中","本地音乐文件夹"))
        key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
        capture(a.window.decorView,"tv2")
        assertTrue(focusedName(a).contains("全屏歌词"))
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil(a) { nodes -> nodes.any { n->n.config.contains(SemanticsProperties.VerticalScrollAxisRange) && n.size.width>170 } }
        waitFrame(1200)
        capture(a.window.decorView,"tvFull")
        assertNull(findTag(a, "tv-rail"))
        assertEquals("播放",focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_UP)
        assertTrue(focusedName(a).contains("10 秒"))
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT))
        waitFrame(160)
        capture(a.window.decorView,"tvSeeking")
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_RIGHT))
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("播放",focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("沉浸歌词", focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        capture(a.window.decorView, "tvImmersive")
        assertNotNull(findTag(a, "tv-immersive"))
        assertNull(findTag(a, "tv-rail"))
        assertTrue(focusedName(a).contains("沉浸歌词"))
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        capture(a.window.decorView, "tvAfterImmersion")
        assertEquals("播放",focusedName(a))
        assertNull(findTag(a, "tv-immersive"))
        key(a,KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("上一首",focusedName(a))
        a.onBackPressedDispatcher.onBackPressed()
        waitFrame()
        capture(a.window.decorView,"tvReturn")
        assertEquals("全屏歌词",focusedName(a))
    }) {
        TelevisionHome(player(),SourceId.fromBuiltIn(MusicSource.Local),null,0) {}
    }

    private fun roots(view:View):List<RootForTest> {
        if (view is RootForTest) return listOf(view)
        if (view !is ViewGroup) return emptyList()
        return (0 until view.childCount).flatMap { roots(view.getChildAt(it)) }
    }

    private fun nodes(node:SemanticsNode):List<SemanticsNode> =
        listOf(node)+node.children.flatMap(::nodes)

    private fun focusedName(activity:ComponentActivity):String {
        val all=roots(activity.window.decorView).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
        val focused=all.filter{ it.config.getOrNull(SemanticsProperties.Focused)==true }
        val description=focused.flatMap { nodes(it) }.flatMap {
            it.config.getOrNull(SemanticsProperties.Text)?.map { s->s.text }
                ?: it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        }.joinToString(",")
        assertEquals("Window focused=${activity.hasWindowFocus()}, visible targets=${all.count { it.config.contains(SemanticsProperties.Focused) }}", 1, focused.size)
        return description
    }

    @Test @Config(qualifiers="zh-rCN-w920dp-h780dp-land-mdpi")
    fun folding()=render("fold") {
        val v=LunoraViewport(IntSize(920,780),1f,false,PaneGap(378,420))
        CompositionLocalProvider(LocalLunoraViewport provides v) { music() }
    }

    @Test @Config(qualifiers="zh-rCN-w920dp-h780dp-land-night-mdpi")
    fun foldingClassic()=render("foldClassic") {
        val v=LunoraViewport(IntSize(920,780),1f,false,PaneGap(378,420))
        CompositionLocalProvider(LocalLunoraViewport provides v) {
            val s=player()
            LunoraPlayerFrame { MeloXClassicNowPlayingScene(s,MeloXNowPlayingPage.Lyrics,{},{},{},{}) }
        }
    }
    

    @Test @Config(qualifiers="zh-rCN-w1100dp-h720dp-land-night-mdpi")
    fun tabletDetailRetainsTheSamePlayerAcrossSplitAndFoldResize() {
        val size = mutableIntStateOf(1100)
        val text = mutableStateOf(true)
        val detail = mutableStateOf(false)
        val hinge = mutableStateOf<PaneGap?>(null)
        lateinit var original: MeloXPlaybackUiState
        render("tabletLibrary", after={ a ->
            fun primaryWidth() = checkNotNull(findTag(a,"primary")).size.width
            assertEquals(470,primaryWidth())
            waitUntil(a) { hasText(it, "Sing softly as the day begins") }
            capture(a.window.decorView,"tabletLyric")
            assertNotNull(findTag(a, "tablet-lyrics"))
            text.value = false
            capture(a.window.decorView,"tabletQueue")
            assertNotNull(findTag(a,"tablet-queue"))
            assertNull(findTag(a,"tablet-lyrics"))
            detail.value = true
            capture(a.window.decorView,"tabletDetail")
            assertNull(findTag(a, "tablet-listening"))
            assertNotNull(findTag(a, "details"))
            size.intValue = 452
            capture(a.window.decorView,"tabletNarrow")
            assertEquals(452,primaryWidth())
            assertNotNull(findTag(a, "details"))
            assertNull(findTag(a,"tablet-listening"))
            detail.value = false
            size.intValue = 942
            hinge.value = PaneGap(370,404)
            capture(a.window.decorView,"tabletHinge")
            assertEquals(370,primaryWidth())
            assertEquals(942 - 404 - 80,checkNotNull(findTag(a,"tablet-listening")).size.width)
            assertNotNull(findTag(a, "tablet-queue"))
            assertEquals(32000L,original.positionMs)
            assertEquals(sample.title,original.title)
        }) {
            val state = player()
            val expected = remember { state }
            assertSame(expected, state)
            original = state
            val viewport = LunoraViewport(IntSize(size.intValue,720),1f,true,hinge.value)
            val windows = remember { MeloXDetailPaneState() }
            val session = com.lladlam.melox.core.account.rememberNeteaseSessionStore()
            CompositionLocalProvider(LocalLunoraViewport provides viewport) {
                Box(Modifier.width(size.intValue.dp).fillMaxHeight()) {
                    MeloXListDetailLayout(state=windows, session=session, hasMiniPlayer = true,
                        listeningPane = {
                            com.lladlam.melox.ui.tablet.TabletListeningPane(state, true, text.value) { text.value = it }
                        }) {
                        Box(Modifier.fillMaxSize().testTag("primary")) {
                            androidx.compose.material3.Text("曲库", Modifier.padding(26.dp))
                        }
                        MeloXAdaptiveDetail(detail.value) { visible ->
                            if (visible) Box(Modifier.fillMaxSize().testTag("details")) {
                                androidx.compose.material3.Text("专辑详情", Modifier.padding(30.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    @Test fun realPcmAndStandby() {
        var primary=true
        val p = MeloXCastAudioProcessor { primary }
        var captured=0
        val listener:(ByteArray)->Unit={ captured+=it.size }
        MeloXCastAudioTap.attach(listener)
        try {
            val format=AudioProcessor.AudioFormat(44100,2,C.ENCODING_PCM_16BIT)
            assertEquals(format,p.configure(format))
            p.flush()
            assertTrue(p.isActive)
            fun feed(size:Int,quiet:Boolean) {
                val payload=ByteArray(size) { (it*31+1).toByte() }
                val input=ByteBuffer.allocateDirect(size+8).order(ByteOrder.nativeOrder())
                input.position(8);input.put(payload);input.position(8)
                val initial=captured
                p.queueInput(input)
                assertEquals(0,input.remaining())
                val out=p.output
                assertEquals(size,out.remaining())
                val read=ByteArray(out.remaining())
                out.get(read)
                assertArrayEquals(if(quiet) ByteArray(size) else payload, read)
                assertEquals(initial+if(primary) size else 0,captured)
            }
            feed(8192,false)
            MeloXCastAudioTap.muteLocalOutput=true
            feed(60,true)
            feed(4200,true)
            MeloXCastAudioTap.muteLocalOutput=false
            primary=false
            feed(48,false)
            primary=true
            feed(252,false)
        } finally {
            p.reset()
            MeloXCastAudioTap.muteLocalOutput=false
            MeloXCastAudioTap.detach(listener)
        }
    }

    @Test fun queueSnapshotUsesTheImmutableTimelineAndRejectsAStaleSeek() {
        val ctx = RuntimeEnvironment.getApplication()
        val deck = SilentSessionDeck("snapshot-A")
        val store = MeloXPlaybackQueueStore
        // A real timeline with just one item is enough to guarantee the caller need
        // never walk the entire queue or touch the player from a background thread.
        val noIndexedReads = object : ForwardingPlayer(deck) {
            override fun getMediaItemAt(index: Int): MediaItem = error("walked the player directly")
        }
        val prefs = ctx.getSharedPreferences("melox_playback_queue", android.content.Context.MODE_PRIVATE)
        try {
            store.save(ctx, noIndexedReads)
            store.savePosition(ctx, 0, 994L, "snapshot-A")
            deck.track("snapshot-B")
            val save = CoroutineScope(Dispatchers.Main.immediate).async { store.read(ctx) }
            val limit = System.nanoTime() + 12_000_000_000L
            while (!save.isCompleted && System.nanoTime() < limit) {
                waitFrame(16)
                Thread.yield()
            }
            assertTrue(save.isCompleted)
            val restored = checkNotNull(runBlocking { save.await() })
            assertEquals("snapshot-A", restored.items.single().mediaId)
            assertEquals(994L, restored.positionMs)
            val changed = listOf(checkNotNull(deck.currentMediaItem))
            prefs.edit().putString("queue", store.encode(changed)).apply()
            val moved = checkNotNull(runBlocking { store.read(ctx) })
            assertEquals("snapshot-B", moved.items.single().mediaId)
            assertEquals(0L, moved.positionMs)
        } finally {
            store.clear(ctx)
        }
    }

    @Test fun streamingQueuePreservesOrderEscapesAndRejectsTruncation() = runBlocking<Unit> {
        val store = MeloXPlaybackQueueStore
        val n = 12000
        val rows = object : AbstractList<MediaItem>() {
            override val size: Int get() = n
            override fun get(index: Int): MediaItem = MediaItem.Builder()
                .setMediaId("source:$index")
                .setUri("content://example/$index")
                .setMediaMetadata(MediaMetadata.Builder()
                    .setTitle("🎧 \n\"$index,]\\[")
                    .setArtist("测试")
                    .build())
                .build()
        }
        val encoded = store.encode(rows)
        val decoded = checkNotNull(store.decode(encoded))
        assertEquals(n, decoded.size)
        for (index in listOf(0, 501, n - 1)) {
            assertEquals(rows[index].mediaId, decoded[index].mediaId)
            assertEquals(rows[index].mediaMetadata.title, decoded[index].mediaMetadata.title)
            assertEquals(rows[index].localConfiguration?.uri, decoded[index].localConfiguration?.uri)
        }
        assertNull(store.decode(encoded.take(375)))
        assertNull(store.decode("[] trailing"))
        assertTrue(store.decode("[]")!!.isEmpty())
        assertEquals("B", store.decode("""[null,{"id":null},{"id":"B"}]""")!!.single().mediaId)
    }

    @Test fun concurrentQueueEdits() {
        val ctx=RuntimeEnvironment.getApplication()
        fun track(i:Int)=MediaItem.Builder().setMediaId("fake"+i)
            .setUri("content://lab/"+i)
            .setMediaMetadata(MediaMetadata.Builder().setTitle("Title "+i).build()).build()
        fun player(count:Int):Player {
            val items=List(count,::track)
            return Proxy.newProxyInstance(Player::class.java.classLoader,arrayOf(Player::class.java)) { _,method,args ->
                when(method.name) {
                    "getMediaItemCount" -> count
                    "getCurrentTimeline" -> Timeline.EMPTY
                    "getMediaItemAt" -> items[args!![0] as Int]
                    "getCurrentMediaItemIndex" -> 0
                    "getCurrentPosition" -> 123L
                    else -> error(method.name)
                }
            } as Player
        }
        fun load():MeloXPersistedQueue? {
            val job=CoroutineScope(Dispatchers.Main.immediate).async { MeloXPlaybackQueueStore.read(ctx) }
            val limit=System.nanoTime()+20_000_000_000L
            while(!job.isCompleted && System.nanoTime()<limit) {
                waitFrame(16)
                Thread.yield()
            }
            assertTrue(job.isCompleted)
            return runBlocking { job.await() }
        }
        val store=MeloXPlaybackQueueStore
        store.save(ctx,player(1000))
        store.save(ctx,player(6))
        store.savePosition(ctx,4,555L,"fake4")
        val latest=checkNotNull(load())
        assertEquals(6,latest.items.size)
        assertEquals(4,latest.index)
        assertEquals(555L,latest.positionMs)
        assertEquals("Title 4",latest.items[4].mediaMetadata.title.toString())
        store.savePosition(ctx,4,875L,"fake4")
        assertEquals(875L,load()?.positionMs)
        store.save(ctx,player(400))
        store.clear(ctx)
        waitFrame()
        assertNull(load())
    }


    @Test fun restoredSongOriginMatchesOnlyTheSameProviderAndRecording() {
        render("restoredSelection") {
            val src = rememberGraphicsLayer()
            val cover = rememberGraphicsLayer()
            remember {
                val track = MusicResourceId(MusicSource.QQMusic, "1337")
                val first = MeloXPlayerOriginState(src,cover)
                first.beginFromSong("coverflow-1337", track)
                val restored = MeloXPlayerOriginState(src,cover)
                restored.restoreSelection(first.savedSelection())
                assertTrue(restored.matches(PlaybackTrackIdentity.encode(track)))
                assertFalse(restored.matches(PlaybackTrackIdentity.encode(MusicResourceId(MusicSource.Netease, "1337"))))
                assertFalse(restored.canCollapseToOrigin(PlaybackTrackIdentity.encode(track)))
                assertEquals("coverflow-1337", restored.activeOriginId)
                restored.clear()
                assertTrue(restored.savedSelection().isEmpty())
            }
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary))
        }
    }

    @Test fun interruptedSongOriginKeepsOneInstance() {
        var starts=0
        var stops=0
        val id="lab-origin"
        var origin by mutableStateOf<String?>(id)
        var progress by mutableFloatStateOf(.42f)
        var closing by mutableStateOf(false)
        MeloXMorphOriginRegistry.recordBounds(id,Rect(50f,340f,670f,438f),18f)
        render("origin",after={ a ->
            assertTrue(MeloXMorphOriginRegistry.isInFlight(id))
            for (p in listOf(.78f,.58f,.62f,1f)) {
                closing = p < progress
                progress=p
                waitFrame(64)
            }
            assertFalse(MeloXMorphOriginRegistry.isInFlight(id))
            closing=true
            progress=.6f
            waitFrame()
            assertTrue(MeloXMorphOriginRegistry.isInFlight(id))
            origin=null
            waitFrame()
            capture(a.window.decorView,"originLost")
            assertFalse(MeloXMorphOriginRegistry.isInFlight(id))
            assertEquals(1,starts)
            assertEquals(0,stops)
        }) {
            val src=rememberGraphicsLayer()
            val cover=rememberGraphicsLayer()
            val holder=remember { MeloXPlayerOriginState(src,cover) }
            CompositionLocalProvider(LocalMeloXPlayerOrigin provides holder) {
                MeloXSongOriginPlayerHost(origin,{progress},{progress<1f},{closing}) {
                    DisposableEffect(Unit) { starts++; onDispose { stops++ } }
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary))
                }
            }
        }
        assertEquals(1,stops)
    }

    @Test fun themeSlotsSurviveBadInputAndRetainOtherScenes() = runBlocking {
        val ctx=RuntimeEnvironment.getApplication()
        val sampleFile=File(ctx.cacheDir,"test-color.png")
        val image=Bitmap.createBitmap(480,320,Bitmap.Config.ARGB_8888)
        image.eraseColor(android.graphics.Color.RED)
        sampleFile.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it)) }
        image.recycle()
        val slots=BackgroundScene.entries.flatMap { listOf(SceneSlot(it,true),SceneSlot(it,false)) }
        fun path(slot:SceneSlot)=SceneGallery.file(ctx,MeloXSettingsPreferences.string(ctx,slot.key))
        for(slot in slots) SceneGallery.replace(ctx,slot,Uri.fromFile(sampleFile))
        val paths=slots.map { requireNotNull(path(it)) }
        assertEquals(4,paths.toSet().size)
        assertTrue(paths.all { it.length()>0 })
        assertNull(SceneGallery.file(ctx,"../private.png"))
        sampleFile.writeBytes(byteArrayOf(0,1,2,3))
        assertTrue(runCatching { SceneGallery.replace(ctx,slots.first(),Uri.fromFile(sampleFile)) }.isFailure)
        assertEquals(paths.first(),path(slots.first()))
        assertTrue(paths.first().exists())
        SceneGallery.replace(ctx,slots.first(),null)
        assertFalse(paths.first().exists())
        assertTrue(paths.drop(1).all { it.isFile })
        MeloXSettingsRuntime.initialize(ctx,force=true)
        assertEquals(paths.drop(1),slots.drop(1).map { path(it) })
    }

    @Test fun largeLegacyIndexUpgradesOnSaveAndReloadsWithoutLosingLyricsOrPlaylists() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("melox_local_music", 0)
        val original = List(830) { index ->
            sample.copy(fileKey = "db-$index", contentUri = "content://demo/$index",
                title = "歌 $index - 🎹 \n é \" ～ ", cachedLyrics = null, lyricsEdited = false)
        }
        // Produce the pre-upgrade JSON representation, then evict the shared in-memory index.
        LocalMusicRepository(prefs).replaceTracks(original)
        val legacy = prefs.getString("tracks", null)
        assertTrue(legacy!!.startsWith("["))
        val appDb = LocalMusicRepository(app)
        fun reload(): List<LocalTrackRecord> {
            LocalMusicRepository(app.getSharedPreferences("evict", 0)).tracks()
            return LocalMusicRepository(app).tracks()
        }
        assertEquals(original, reload())
        assertEquals(legacy, prefs.getString("tracks", null))
        appDb.savePlaylist(LocalPlaylist("my", "Music", listOf("db-5", "db-828")))
        appDb.setFavorite("db-4",true)
        val token = prefs.getString("tracks", null)
        assertTrue(token!!.startsWith("lunora-db-"))
        val text = "春天 🎶あa".repeat(29_000)
        val doc = com.lladlam.melox.core.lyrics.LyricsDocument(
            listOf(com.lladlam.melox.core.lyrics.LyricLine(1200, 3200, text)))
        assertTrue(appDb.updateLyrics(original[18], doc))
        appDb.setFavorite("db-6",true)
        assertEquals(token,prefs.getString("tracks",null))
        val all = reload()
        assertEquals(original.size, all.size)
        assertEquals(text, all[18].cachedLyrics!!.lines.single().text)
        assertTrue(all[4].isFavorite && all[6].isFavorite)
        assertEquals(original.last(), all.last())
        assertEquals(listOf("db-5","db-828"), appDb.playlistRecords("my").map { it.fileKey })
        appDb.replaceTracks(original.take(30).reversed())
        val moved = reload()
        assertEquals(30, moved.size)
        assertEquals(text, moved[11].cachedLyrics!!.lines.single().text)
        assertTrue(moved[25].isFavorite)
        appDb.replaceTracks(emptyList())
        assertTrue(reload().isEmpty())
    }

    @Test fun sqliteThirtyThousandTrackReloadsWithOnlyRequestedFavorites() {
        val ctx = RuntimeEnvironment.getApplication()
        val repo = LocalMusicRepository(ctx)
        val other = LocalMusicRepository(ctx.getSharedPreferences("evict-raw", 0))
        val prefs = ctx.getSharedPreferences("melox_local_music", 0)
        val runtime = Runtime.getRuntime()
        println("Robolectric isolated heap MiB="+runtime.maxMemory()/1048576)
        val n=30_000
        fun measure(label:String, block:()->Unit) {
            val start=System.nanoTime()
            block()
            println(label+" elapsed ms="+(System.nanoTime()-start)/1e6+" heap used KiB="+(runtime.totalMemory()-runtime.freeMemory())/1024)
        }
        val tracks=List(n) { i ->
            LocalTrackRecord(localFileKey("test"+i),"content://test/"+i, "wave"+i+".mp3", "晨光 Dawn — " + i, "Test 乐队 "+(i/12%500),
                    "唱片 " + (i/12), 185000L,"audio/mpeg",9204306L,1217789362000L,
                    folderKey="day"+(i/100), folderName="Day "+(i/100))
        }
        measure("30k write") { repo.replaceTracks(tracks) }
        val token = requireNotNull(prefs.getString("tracks",null))
        assertTrue(token.startsWith("lunora-db-"))
        val positions = List(16){it*1733}
        measure("change single favorite") {repo.setFavorite(tracks[n/2].fileKey,true)}
        measure("change 16") {positions.forEach { repo.setFavorite(tracks[it].fileKey,true) }}
        other.tracks()
        measure("reconstruct") {assertEquals(n,repo.tracks().size)}
        assertTrue(repo.tracks()[n/2].isFavorite)
        positions.forEach {assertTrue(repo.tracks()[it].isFavorite)}
        assertEquals(17, repo.tracks().count{it.isFavorite})
        assertEquals(tracks.last(),repo.tracks().last())
        println("SQLite file KiB="+ctx.getDatabasePath("lunora_catalog.db").length()/1024)
    }

    @Test fun sqliteInterruptedChangeRollsBackAndCursorReadsChunkBoundaries() {
        val table = LocalTrackDatabase(RuntimeEnvironment.getApplication())
        val sizes = listOf(131071, 131072, 131073, 262144, 450001, 19)
        val blocks = sizes.map { size -> ByteArray(size) { (it * 121).toByte() } }
        table.update("lab", null, blocks.size) { put -> blocks.forEachIndexed(put) }
        fun verifyOriginal() {
            var n = 0
            table.read("lab") { assertArrayEquals(blocks[n++], it) }
            assertEquals(blocks.size, n)
        }
        verifyOriginal()
        assertThrows(java.io.IOException::class.java) {
            table.update("lab", blocks.size, 3) { put ->
                put(1, byteArrayOf(123))
                throw java.io.IOException("stopped")
            }
        }
        verifyOriginal()
        assertThrows(IllegalStateException::class.java) { table.update("stale", blocks.size, 1) { } }
        verifyOriginal()
    }

    @Test fun libraryOnlyEditsCanBeTransferredLaterWithoutFollowingForeignCovers() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = LocalMusicRepository(app)
        val record = sample.copy(lyricsEdited=false, cachedLyrics=null)
        db.replaceTracks(listOf(record))
        val picture = Bitmap.createBitmap(190,250,Bitmap.Config.ARGB_8888)
        picture.eraseColor(android.graphics.Color.CYAN)
        val original = java.io.ByteArrayOutputStream().also {
            picture.compress(Bitmap.CompressFormat.JPEG,91,it)
        }.toByteArray()
        picture.recycle()
        val path = LocalArtworkStore.persist(app,original)
        val lyric = editedLyrics("[00:05.470]等待\n[00:08.120]晨光", null)
        val titleOnly = LocalMetadataPayload("晨光","和声测试","清晨")
        LocalAudioTagWriter.save(app,record,titleOnly.copy(artworkBytes=original, width=190, height=250),
            path,lyric,true,null,false)
        val saved = requireNotNull(LocalMusicRepository(app).track(record.fileKey))
        val exported = LocalArtworkStore.forAudioFile(app,saved,titleOnly)
        assertEquals("[00:05.470]等待\n[00:08.120]晨光",exported.lyrics)
        assertTrue(saved.artworkEdited)
        assertArrayEquals(saved.artworkUri,original, exported.artworkBytes)
        assertNull(LocalArtworkStore.forAudioFile(app,saved.copy(artworkEdited=false),titleOnly).artworkBytes)
        assertEquals(190, exported.width)
        assertEquals(250, exported.height)
        val replacement = titleOnly.copy(artworkBytes=byteArrayOf(1,2),lyrics="")
        assertSame(replacement, LocalArtworkStore.forAudioFile(app,saved,replacement))
        assertSame(titleOnly,LocalArtworkStore.forAudioFile(app,record,titleOnly))
        assertEquals("", LocalArtworkStore.forAudioFile(app,saved.copy(cachedLyrics=null),titleOnly).lyrics)
        val managed = requireNotNull(app.filesDir.listFiles()).single { Uri.fromFile(it).toString() == path }
        val foreign=saved.copy(artworkUri=Uri.fromFile(File(app.cacheDir,managed.name)).toString())
        assertNull(LocalArtworkStore.forAudioFile(app,foreign,titleOnly).artworkBytes)
        managed.writeBytes(byteArrayOf(1,2,3))
        assertTrue(runCatching { LocalArtworkStore.forAudioFile(app,saved,titleOnly) }.isFailure)
        assertEquals(path, LocalArtworkStore.persist(app,original))
        assertArrayEquals(original,LocalArtworkStore.forAudioFile(app,saved,titleOnly).artworkBytes)
    }

    @Test fun metadataSavesAndRejectsStaleDrafts() = runBlocking {
        val ctx=RuntimeEnvironment.getApplication()
        val db=LocalMusicRepository(ctx)
        db.replaceTracks(listOf(sample))
        val before=LocalLibraryRevision.revision.value
        val draft=LocalMetadataPayload("朝露","A & B","I","B","Neo","2025")
        val lyric=editedLyrics("[00:02.312]Hello\n[00:15.200]再见",null)
        LocalAudioTagWriter.save(ctx,sample,draft,"file:///lab/cover.jpg",lyric,true,null,false)
        val check=LocalMusicRepository(ctx).track("check")!!
        assertEquals("朝露",check.title)
        assertEquals("Neo",check.genre)
        assertEquals("2025",check.year)
        assertEquals("file:///lab/cover.jpg",check.artworkUri)
        assertEquals(2312L,check.cachedLyrics!!.lines.first().timeMs)
        assertTrue(LocalLibraryRevision.revision.value>before)
        val stale=runCatching { LocalAudioTagWriter.save(ctx,sample,draft,null,null,true,null,false) }
        assertTrue(stale.isFailure)
        assertEquals(check,db.track("check"))
        LocalAudioTagWriter.save(ctx,check,draft,null,null,true,null,false)
        assertNull(db.track("check")!!.cachedLyrics)
        assertTrue(db.track("check")!!.lyricsEdited)
    }

    @Test fun syntheticMediaStoreRetainsFoldersAcrossVolumesAndSupportsOlderStores() {
        val app = RuntimeEnvironment.getApplication()
        var rejectExtras = false
        var fallback = false
        val provider = object : android.content.ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = "audio/flac"
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = error("read only")
            override fun insert(uri: Uri, values: android.content.ContentValues?) = error("read only")
            override fun update(uri: Uri, values: android.content.ContentValues?, selection: String?,
                                selectionArgs: Array<out String>?) = error("read only")
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                               selectionArgs: Array<out String>?, sortOrder: String?): android.database.Cursor {
                val columns = requireNotNull(projection)
                if (rejectExtras) {
                    require("year" !in columns) { "unsupported projection" }
                    fallback = true
                }
                val cursor = android.database.MatrixCursor(columns.toList().toTypedArray())
                repeat(3) { i ->
                    val row = cursor.newRow()
                    columns.forEach { key -> row.add(when (key) {
                        "_id" -> 3 + i
                        "title" -> "合辑"
                        "artist" -> "歌手 $i"
                        "album" -> "夜间电台"
                        "year" -> "2018"
                        "genre" -> "Acoustic"
                        "album_artist" -> "群星"
                        "_display_name" -> "曲目 $i.flac"
                        "relative_path" -> "Music/Live/"
                        "volume_name" -> if (i == 0) "sdcard" else "internal"
                        "_data" -> if (i == 0) "/card/Live/$i.flac" else "/music/Live/$i.flac"
                        "duration" -> 162000L
                        else -> null
                    }) }
                }
                return cursor
            }
        }
        provider.attachInfo(app, android.content.pm.ProviderInfo().apply { authority = "media" })
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("media",provider)
        val scanner = LocalMediaScanner(app)
        val input = sample.copy(title = "合辑",contentUri="content://media/external/audio/media/3")
        val tracks = scanner.otherEncodingsOf(input)
        assertEquals(3, tracks.size)
        assertEquals(2, tracks.map { it.folderKey }.distinct().size)
        assertTrue(tracks.all { it.folderName == "Live" && it.year == "2018" })
        assertTrue(tracks.none { it.folderKey.orEmpty().contains("Live") })
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            assertTrue(tracks.all { it.albumArtist == "群星" && it.genre == "Acoustic" })
            assertEquals(1,localAlbumGroups(tracks).size)
        }
        rejectExtras = true
        val compatible = scanner.otherEncodingsOf(input)
        assertTrue(fallback)
        assertEquals(tracks.map { it.fileKey }, compatible.map { it.fileKey })
    }

    @Test fun libraryFoldersAreReadOnlyAndDoNotBecomeRealPlaylists() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val store = LocalMusicRepository(app)
        val track = sample.copy(folderKey="id1",folderName="Live", recognizedArtist="Guest")
        val other = sample.copy(fileKey="other",contentUri="content://lab/b",
            folderKey="id2",folderName="Live", recognizedTitle="New Morning")
        store.replaceTracks(listOf(track, other))
        store.savePlaylist(LocalPlaylist("editable","本地精选",listOf("other")))
        val provider = LocalProvider(app)
        val all = provider.userPlaylists(1, 20)
        assertEquals(3,all.items.size)
        val folder = all.items.first { it.isEditable == false }
        assertEquals(listOf("editable"),provider.writablePlaylists(1,20).items.map { it.id.value })
        val content = provider.playlistDetail(folder,1,20).tracks
        assertEquals(listOf("check"),content.map { it.id.value })
        assertTrue(runCatching { provider.addTrackToPlaylist(content.single(),folder) }.isFailure)
        assertTrue(runCatching { provider.deletePlaylist(folder) }.isFailure)
        val writable = all.items.first { it.id.value == "editable" }
        provider.reorderPlaylistTrack(writable,content.single(),0)
        assertEquals(listOf("other"), store.playlists().single().trackKeys)
        assertEquals("other",provider.searchSongs("morning",1,50).items.single().id.value)
        assertEquals("check",provider.searchSongs("guest",1,50).items.single().id.value)
        assertEquals(1,provider.userPlaylists(3,1).items.size)
        assertFalse(provider.userPlaylists(3,1).hasMore)
        store.savePlaylist(LocalPlaylist("editable","本地精选",listOf("missing","other","check")))
        val group = LibraryFolder.Playlist(writable)
        val first = readLibrarySlice(app,provider,LibraryKind.Playlists,group,1,1)
        val next = readLibrarySlice(app,provider,LibraryKind.Playlists,group,2,1)
        assertTrue(first.more)
        assertFalse(next.more)
        assertEquals(listOf("other","check"), first.append(next).tracks.map { it.id.value })
        assertEquals(2, provider.playlistDetail(writable,1,1).tracks.size)
    }

    @Test fun selectionMigrationAndRapidRoundTrip() {
        val ctx = RuntimeEnvironment.getApplication()
        val prefs = ctx.getSharedPreferences("melox_music_providers", 0)
        prefs.edit().putString("selected_source_id", "kugou")
            .putString("selected_source", "netease").apply()
        val store = MusicProviderSelectionStore
        assertEquals(MusicSource.KugouLite, store.selectedSourceId(ctx).builtIn)
        assertEquals(MusicSource.KugouLite, store.selectedSource(ctx))
        assertEquals("kugou_lite", prefs.getString("selected_source", ""))
        assertEquals("kugou_lite", prefs.getString("selected_source_id", ""))
        val before = store.changes.value
        val services = store.visibleSources()
        repeat(120) { index ->
            val next = services[index % services.size]
            store.setSelectedSource(ctx, next)
            assertEquals(next, store.selectedSourceId(ctx).builtIn)
            assertEquals(next, store.selectedSource(ctx))
        }
        assertEquals(before + 120, store.changes.value)
    }

    @Test fun twoIndependentHomeCachesAndPlaybackAccount() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        val store = com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
        val source = MusicSource.QQMusic
        val cache = com.lladlam.melox.core.library.NeteaseLibraryCache(File(ctx.cacheDir, "catalog-test"))
        fun key() = MeloXMusicProviders.catalogScope(ctx, source)
        fun song(title: String) = MusicTrack(MusicResourceId(source, "same-id"), title, emptyList())
        val first = "uin=10000001; qm_keyst=sampleA"
        val second = "uin=10000002; qm_keyst=sampleB"
        val initial = ProviderAccountChanges.current(source)
        store.write(ctx, first)
        val a = key()
        cache.saveQQNewSongs(a, listOf(song("Test A")))
        store.write(ctx, second, playback = true)
        assertEquals(a, key())
        assertEquals(initial + 1, ProviderAccountChanges.current(source))
        store.write(ctx, second)
        val b = key()
        assertNotEquals(a, b)
        assertTrue(cache.qqNewSongs(b).isEmpty())
        cache.saveQQNewSongs(b, listOf(song("Test B")))
        cache.saveQQNewSongs(a, listOf(song("Late reply A")))
        assertEquals("Test B", cache.qqNewSongs(b).single().title)
        assertEquals("Late reply A", cache.qqNewSongs(a).single().title)
        assertTrue(cache.cacheDir.listFiles()!!.none { "sample" in it.name || "100000" in it.name })
        store.clear(ctx, clearWebCookies = false)
        assertTrue(cache.qqNewSongs(key()).isEmpty())
        assertEquals(initial + 3, ProviderAccountChanges.current(source))
    }

    @Test fun spotifyAccountReadChecksUriAndRejectsStaleOrThrottledResults() = runBlocking<Unit> {
        val ctx = RuntimeEnvironment.getApplication()
        val id = "0bcDeF1234GH56789iJkLm"
        val track = MusicTrack(MusicResourceId(MusicSource.Spotify, id), "Test", emptyList())
        Shadows.shadowOf(ctx.getSystemService(android.os.UserManager::class.java)).setUserUnlocked(true)
        val sample = SpotifySession(accessToken = "synthetic", expiresAtEpochMs = Long.MAX_VALUE, accountId = "a")
        SpotifySessionStore.write(ctx, sample)
        // The interceptor always terminates locally. No client may reach an external service.
        val replies = java.util.concurrent.atomic.AtomicInteger()
        val http = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("api.spotify.com", request.url.host)
            assertEquals("/v1/me/library/contains", request.url.encodedPath)
            assertEquals("spotify:track:$id", request.url.queryParameter("uris"))
            assertEquals("GET", request.method)
            val count = replies.incrementAndGet()
            if (count == 3) SpotifySessionStore.write(ctx, sample.copy(accountId = "b"))
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(if (count == 4) 429 else 200).message("mock")
                .body((if (count == 2) "[false]" else "[true]").toResponseBody()).build()
        }.build()
        try {
            val api = SpotifyApiClient(ctx, "", http)
            val provider: FavoriteStateCapability = SpotifyProvider(ctx, "", http) { emptyList() }
            assertTrue(provider.isFavorite(track))
            assertFalse(api.isFavorite(track))
            assertTrue(runCatching { provider.isFavorite(track) }.exceptionOrNull() is java.io.IOException)
            assertTrue(runCatching { provider.isFavorite(track) }.exceptionOrNull() is java.io.IOException)
            val invalid = track.copy(id = MusicResourceId(MusicSource.Spotify, "$id,bad"))
            assertTrue(runCatching { api.isFavorite(invalid) }.exceptionOrNull() is IllegalArgumentException)
            SpotifySessionStore.clear(ctx)
            assertTrue(runCatching { provider.isFavorite(track) }.exceptionOrNull() is java.io.IOException)
            assertEquals(4, replies.get())
        } finally {
            SpotifySessionStore.clear(ctx)
            http.connectionPool.evictAll()
            http.dispatcher.executorService.shutdown()
        }
    }

    @Test fun concurrentFavoriteSurfacesShareOneReadAndRespectInterveningWrites() = runBlocking<Unit> {
        val ctx = RuntimeEnvironment.getApplication()
        val favorites = com.lladlam.melox.playback.PlaybackFavorites
        val source = MusicSource.Spotify
        val entered = CompletableDeferred<Unit>()
        val respond = CompletableDeferred<Boolean>()
        val count = java.util.concurrent.atomic.AtomicInteger()
        val api = object : FavoriteStateCapability {
            override suspend fun isFavorite(track: MusicTrack): Boolean {
                count.incrementAndGet()
                entered.complete(Unit)
                return respond.await()
            }
            override suspend fun setFavorite(track: MusicTrack, favorite: Boolean) = error("unexpected write")
        }
        withTimeout(5_000) {
            val song = MusicTrack(MusicResourceId(source,"offline-a"), "Sample", emptyList())
            val owner = favorites.owner(ctx, song.id)
            val surfaces = List(4) { async(start = CoroutineStart.UNDISPATCHED) { favorites.resolve(ctx, song, api) } }
            entered.await()
            favorites.confirm(song.id, true, owner)
            respond.complete(false)
            assertTrue(surfaces.awaitAll().all { it })
            assertTrue(favorites.resolve(ctx, song, api))
            assertEquals(1, count.get())
            ProviderAccountChanges.changed(source)
            assertNull(favorites.cached(ctx, song))
            assertFalse(favorites.resolve(ctx, song, api))
            assertEquals(2, count.get())
            assertTrue(runCatching { favorites.resolve(ctx, song, api, owner) }.isFailure)
        }
    }

    @Test fun lateFavoriteLookupCannotUndoActionOrLeakToAnotherAccount() {
        val ctx = RuntimeEnvironment.getApplication()
        val source = MusicSource.Jellyfin
        val track = MusicTrack(MusicResourceId(source,"id"),"Offline",emptyList())
        val cache = com.lladlam.melox.playback.PlaybackFavorites
        // Simulated replies only. Never send a remote favorite or touch real media.
        val epoch = cache.owner(ctx, track.id)
        assertNull(cache.cached(ctx,track))
        cache.confirm(track.id,true,epoch)
        cache.confirm(track.id,false,epoch,onlyIfMissing=true)
        assertEquals(true,cache.cached(ctx,track))
        ProviderAccountChanges.changed(source)
        assertNull(cache.cached(ctx,track))
        cache.confirm(track.id,false,epoch)
        assertNull(cache.cached(ctx,track))
        cache.confirm(track.id,true,cache.owner(ctx,track.id))
        assertEquals(true,cache.cached(ctx,track))
    }

    @Test fun weatherOffAndStaleRequestsNeverRestoreClearedCity() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        val city = WeatherCity("杭州","浙江",30.27,120.15)
        val other = WeatherCity("南京","江苏",32.06,118.80)
        val response = """{"current":{"temperature_2m":-3.6,"weather_code":71,"is_day":0}}"""
        val repository = WeatherRepository
        repository.forget(ctx)
        val fetches = java.util.concurrent.atomic.AtomicInteger()
        val fetch:suspend (okhttp3.HttpUrl) -> String = { url ->
            fetches.incrementAndGet()
            assertEquals("api.open-meteo.com",url.host)
            assertEquals("30.27",url.queryParameter("latitude"))
            response
        }
        assertNull(repository.refresh(ctx,city,false,fetch))
        assertEquals(0,fetches.get())
        repository.choose(ctx,city)
        val results = List(20) { async { repository.refresh(ctx, city, false, fetch) } }.awaitAll()
        assertEquals(1, fetches.get())
        assertTrue(results.all { it?.celsius == -4 && it.sky == Sky.Snow && !it.day })
        repository.choose(ctx,other)
        assertNull(repository.cached(ctx,city))
        val begin = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val pending = async { repository.refresh(ctx, other, false) {
            begin.complete(Unit)
            release.await()
            response
        } }
        withTimeout(3_000) { begin.await() }
        repository.forget(ctx)
        release.complete(Unit)
        assertNull(pending.await())
        assertNull(repository.cached(ctx,other))
    }

    @Test fun weatherNetworkFailureUsesLimitedOfflineCache() = runBlocking {
        val ctx=RuntimeEnvironment.getApplication()
        val city=WeatherCity("杭州","浙江",30.27,120.15)
        WeatherRepository.choose(ctx,city)
        val stale=Conditions(city.coordinates,Sky.Cloud,true,24,System.currentTimeMillis()-60*60_000L)
        val prefs=ctx.getSharedPreferences("lunora_weather_cache",0)
        prefs.edit().putString("last",stale.encode()).apply()
        var requests=0
        repeat(5) {
            val old=WeatherRepository.refresh(ctx,city,false) { requests++; throw java.io.IOException("offline") }
            assertEquals(stale,old)
        }
        assertEquals(1,requests)
        prefs.edit().putString("last",stale.copy(fetched=stale.fetched-4*60*60_000L).encode()).apply()
        assertNull(WeatherRepository.cached(ctx,city))
        assertNull(WeatherRepository.refresh(ctx,city,false) { error("cooldown") })
        WeatherRepository.forget(ctx)
    }
    @Test @Config(qualifiers="zh-rCN-w960dp-h540dp-land-television-mdpi")
    fun livingRoomFirstRun() {
        var accepted = false
        var remote: Boolean? = null
        var selected: MusicSource? = null
        render("tvWelcome", after = { a ->
            assertTrue(focusedName(a).isNotEmpty())
            key(a,KeyEvent.KEYCODE_DPAD_DOWN)
            key(a,KeyEvent.KEYCODE_DPAD_DOWN)
            assertFalse(accepted)
            assertNull(remote)
            key(a,KeyEvent.KEYCODE_DPAD_CENTER)
            capture(a.window.decorView,"tvConsent")
            assertTrue(accepted)
            assertNull(remote)
            assertTrue(focusedName(a).contains("云控隐私"))
            key(a,KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals("暂不启用",focusedName(a))
            key(a,KeyEvent.KEYCODE_DPAD_CENTER)
            capture(a.window.decorView,"tvAppearanceChoice")
            assertTrue(focusedName(a), focusedName(a).contains("Lunora"))
            key(a,KeyEvent.KEYCODE_DPAD_CENTER)
            capture(a.window.decorView,"tvChoose")
            assertEquals(false,remote)
            assertNull(selected)
            assertEquals("本地音乐",focusedName(a))
            key(a,KeyEvent.KEYCODE_DPAD_CENTER)
            capture(a.window.decorView,"tvAccess")
            assertEquals("继续",focusedName(a))
            a.onBackPressedDispatcher.onBackPressed()
            waitFrame(500)
            assertEquals("本地音乐",focusedName(a))
            key(a,KeyEvent.KEYCODE_DPAD_CENTER)
            key(a,KeyEvent.KEYCODE_DPAD_CENTER)
            capture(a.window.decorView,"tvReady")
            assertNull(selected)
            assertEquals("开始使用",focusedName(a))
            key(a,KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(MusicSource.Local,selected)
        }) {
            var askCloud by remember { mutableStateOf(true) }
            TvSetup(true,askCloud,{ accepted = true },{ remote = it; askCloud = false },
                { selected=it }, { fail("Unexpected exit") })
        }
    }

    @Test @Config(qualifiers="zh-rCN-w960dp-h540dp-land-television-night-mdpi")
    fun televisionSetupHandsFocusToTheHomeRail() = render("tvWelcomeDark", after = { a ->
        fun enter() = key(a, KeyEvent.KEYCODE_DPAD_CENTER)
        fun down() = key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        down()
        down()
        enter()
        assertTrue(focusedName(a), focusedName(a).contains("云控隐私"))
        down()
        enter()
        assertEquals("Lunora 外观", focusedName(a))
        enter()
        assertEquals("本地音乐", focusedName(a))
        repeat(8) { down() }
        assertTrue(focusedName(a), focusedName(a).contains("汽水"))
        capture(a.window.decorView,"tvChooseMore")
        fun focusedBounds() = roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
            .single { it.config.getOrNull(SemanticsProperties.Focused) == true }.boundsInRoot
        val last = focusedBounds()
        assertTrue("Last service off-screen: $last", last.height >= 46f && last.bottom <= 482f)
        repeat(8) { key(a, KeyEvent.KEYCODE_DPAD_UP) }
        assertEquals("本地音乐", focusedName(a))
        // Like the lower endpoint, allow the window to run layout after animated scrolling.
        capture(a.window.decorView, "tvChooseReturn")
        val first = focusedBounds()
        assertTrue("First service off-screen: $first", first.height >= 46f && first.top >= 92f)
        enter()
        enter()
        assertEquals("开始使用", focusedName(a))
        enter()
        assertNotNull(findTag(a, "setup-preparing"))
        a.onBackPressedDispatcher.onBackPressed()
        waitFrame(1200)
        waitUntil(a) { findTag(a, "tv-rail") != null && findTag(a, "setup-preparing") == null }
        assertTrue(MeloXSettingsPreferences.boolean(a, "onboarding_completed", false))
        assertEquals("推荐",focusedName(a))
        assertTrue(Shadows.shadowOf(a.application).boundServiceConnections.isEmpty())
    }) {
        val app = LocalContext.current.applicationContext
        remember(app) {
            MeloXSettingsPreferences.setBoolean(app, "onboarding_completed", false)
            MeloXSettingsPreferences.setBoolean(app, "playback_auto_local_scan", false)
            MeloXSettingsPreferences.setBoolean(app, "update_auto_check", false)
        }
        com.lladlam.melox.ui.MeloXApp(playbackConnectionEnabled=false)
    }

    @Test @Config(qualifiers="zh-rCN-w920dp-h780dp-land-mdpi")
    fun setupStartClearsTheFoldAndStaysInItsPane() {
        val hinge = mutableStateOf<PaneGap?>(PaneGap(378,420))
        render("setupBook", after = { a ->
            fun checkButton(edge: Int) {
                val b = checkNotNull(findTag(a, "setup-start")).boundsInRoot
                assertTrue("Start bounds $b", b.left >= edge && b.right <= 920 && b.bottom <= 780 && b.height >= 48f)
            }
            checkButton(420)
            hinge.value = PaneGap(480,518)
            waitFrame(500)
            capture(a.window.decorView, "setupBookShifted")
            checkButton(518)
        }) {
            val viewport = LunoraViewport(IntSize(920,780),1f,true,hinge.value)
            CompositionLocalProvider(LocalLunoraViewport provides viewport) {
                com.lladlam.melox.ui.SetupSurface(com.lladlam.melox.ui.SetupStep.Ready, "从这一首开始",
                    "开始使用", null, {}, {}) { androidx.compose.material3.Text("首页将使用 本地音乐") }
            }
        }
    }

    @Test fun setupReentryIsConsumedOnceAcrossWindowChanges() {
        val bus = com.lladlam.melox.ui.onboarding.OnboardingReentryBus
        bus.request()
        val first = bus.revisions.value
        bus.request()
        assertFalse(bus.consume(first))
        val last = bus.revisions.value
        assertTrue(bus.consume(last))
        assertFalse(bus.consume(last))
        assertFalse(bus.consume(0))
    }

    @Test @Config(qualifiers="zh-rCN-w390dp-h844dp-port-notnight-mdpi")
    fun phoneFirstRun() = touchFirstRun("phone", false)

    @Test @Config(qualifiers="zh-rCN-w1100dp-h720dp-land-night-mdpi")
    fun tabletFirstRun() = touchFirstRun("tablet", true)

    private fun touchFirstRun(surface: String, tablet: Boolean) {
        render(surface + "Welcome", after = { a ->
            fun click(label: String) {
                waitUntil(a) { hasText(it, label) }
                val hits = roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.rootSemanticsNode) }
                val target = hits.firstOrNull { it.config.contains(SemanticsActions.OnClick) && hasText(listOf(it), label) }
                assertNotNull("missing action $label", target)
                assertTrue(target!!.config[SemanticsActions.OnClick].action!!.invoke())
                waitFrame(100)
            }
            fun stage(name: String) {
                waitFrame(540)
                capture(a.window.decorView, surface + name)
            }
            assertNotNull(findTag(a, "setup-$surface"))
            click(a.getString(R.string.onboarding_continue))
            stage("Appearance")
            click("使用 Lunora 外观")
            stage("Account")
            click("先听本地音乐")
            stage("Legal")
            click(a.getString(R.string.legal_agree_continue))
            stage("Cloud")
            click("暂不启用")
            stage("Ready")
            val button = checkNotNull(findTag(a, "setup-start"))
            assertTrue(button.size.width > 0 && button.size.height > 0)
            assertFalse(MeloXSettingsPreferences.boolean(a, "onboarding_completed", false))
            click("开始使用")
            assertNotNull(findTag(a, "setup-preparing"))
            val view = a.window.decorView
            val frame = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            fun saveStage(name: String) {
                view.draw(Canvas(frame))
                File(root, "$surface$name.png").outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            saveStage("Preparing")
            waitFrame(420)
            saveStage("Reveal")
            frame.recycle()
            waitFrame(1300)
            waitUntil(a) { findTag(a,"setup-$surface") == null }
            assertTrue(MeloXSettingsPreferences.boolean(a, "onboarding_completed", false))
            assertTrue(Shadows.shadowOf(a.application).boundServiceConnections.isEmpty())
        }) {
            val app = LocalContext.current.applicationContext
            remember(app) {
                MeloXSettingsPreferences.setBoolean(app, "onboarding_completed", false)
                MeloXSettingsPreferences.setBoolean(app, "playback_auto_local_scan", false)
                MeloXSettingsPreferences.setBoolean(app, "update_auto_check", false)
            }
            val viewport = LunoraViewport(if (tablet) IntSize(1100, 720) else IntSize(390,844), 1f,tablet)
            CompositionLocalProvider(LocalLunoraViewport provides viewport) {
                com.lladlam.melox.ui.discovery.WelcomeHost(enabled = true) {
                    check(com.lladlam.melox.ui.discovery.LocalWelcomeAvatar.current?.visible == false)
                    com.lladlam.melox.ui.MeloXApp(playbackConnectionEnabled=false)
                }
            }
        }
    }

    @Test @Config(qualifiers="zh-rCN-w1280dp-h720dp-land-television-night-mdpi")
    fun televisionPlayerSettings() = checkPlayerSettings("")

    @Test @Config(qualifiers="zh-rCN-w800dp-h450dp-land-television-notnight-mdpi")
    fun shortTelevisionPlayerSettings() = checkPlayerSettings("Small")

    private fun checkPlayerSettings(suffix: String) = render("tvSetupSettings$suffix", after = { a ->
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(focusedName(a), focusedName(a).contains("播放器设置"))
        key(a, KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil(a) { findTag(a, "tv-player-settings") != null }
        waitFrame(650)
        assertEquals("唱片", focusedName(a))
        capture(a.window.decorView, "tvPlayerRecord$suffix")
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        val old = focusedName(a)
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertNotEquals(old, focusedName(a))
        assertEquals(RecordStyle.Vinyl.name, MeloXSettingsPreferences.string(a, RECORD_STYLE))
        waitFrame(400)
        capture(a.window.decorView, "tvVinyl$suffix")
        key(a, KeyEvent.KEYCODE_DPAD_UP)
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFrame(400)
        assertEquals("歌词", focusedName(a))
        capture(a.window.decorView, "tvPlayerLyrics$suffix")
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        val size = focusedName(a)
        assertTrue(size, size.contains("歌词大小"))
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertNotEquals(size, focusedName(a))
        assertTrue(focusedName(a), focusedName(a).contains("105%"))
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        val blur = focusedName(a)
        assertTrue(blur, blur.contains("非当前行模糊"))
        key(a, KeyEvent.KEYCODE_DPAD_CENTER)
        assertNotEquals(blur, focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_UP)
        key(a, KeyEvent.KEYCODE_DPAD_UP)
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFrame(400)
        assertEquals("背景", focusedName(a))
        capture(a.window.decorView, "tvPlayerBackground$suffix")
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        val scene = focusedName(a)
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertNotEquals(scene, focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_UP)
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFrame(400)
        assertEquals("玻璃", focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_DOWN)
        val clarity = focusedName(a)
        assertTrue(clarity, clarity.contains("通透度"))
        key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertNotEquals(clarity, focusedName(a))
        capture(a.window.decorView, "tvGlass$suffix")
        a.onBackPressedDispatcher.onBackPressed()
        // Drive a full layout traversal after re-attaching the lazy settings list.
        waitUntil(a) { findTag(a, "tv-rail") != null && findTag(a, "tv-player-settings") == null }
        capture(a.window.decorView, "tvSettingsReturn$suffix")
        assertTrue(focusedName(a), focusedName(a).contains("播放器设置"))
    }) {
        TelevisionHome(player(),SourceId.fromBuiltIn(MusicSource.Local),null,0,1) {}
    }

    @Test @Config(qualifiers="zh-rCN-w1280dp-h720dp-land-television-night-mdpi")
    fun livingRoomSettings() = render("tvSettings", after = { a ->
        assertTrue(focusedName(a).contains("明暗模式"))
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        val changed = focusedName(a)
        assertTrue(changed.contains("播放器设置"))
        capture(a.window.decorView,"tvSettingsMore")
        repeat(2) { key(a,KeyEvent.KEYCODE_DPAD_DOWN) }
        assertTrue(focusedName(a).contains("隐私政策"))
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitFrame(550)
        val policy = requireNotNull(org.robolectric.shadows.ShadowDialog.getLatestDialog())
        capture(requireNotNull(policy.window).decorView, "tvPrivacy")
        policy.onBackPressed()
        waitFrame(400)
        repeat(2) { key(a,KeyEvent.KEYCODE_DPAD_UP) }
        key(a,KeyEvent.KEYCODE_DPAD_LEFT)
        assertEquals("设置", focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_UP)
        key(a,KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil(a) { hasText(it, "扫描本地音乐") }
        capture(a.window.decorView,"tvServicesNight")
        assertEquals("管理账户与音源", focusedName(a))
        key(a,KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(focusedName(a).contains("扫描本地音乐"))
        repeat(3) {
            key(a,KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals("音乐服务", focusedName(a))
            key(a,KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals("设置", focusedName(a))
            key(a,KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil(a) { hasText(it, "播放器设置") }
            assertEquals(changed, focusedName(a))
            key(a,KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals("设置", focusedName(a))
            key(a,KeyEvent.KEYCODE_DPAD_UP)
            assertEquals("音乐服务", focusedName(a))
            key(a,KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil(a) { hasText(it, "扫描本地音乐") }
            focusedName(a).let { name -> assertTrue(name, name.contains("扫描本地音乐")) }
        }
    }) {
        TelevisionHome(player(),SourceId.fromBuiltIn(MusicSource.Local),null,0,1) {}
    }

    @Test @Config(qualifiers="zh-rCN-w800dp-h450dp-land-television-night-mdpi")
    fun livingRoomReversal() = render("tvQuick", after = { a ->
        key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
        key(a,KeyEvent.KEYCODE_DPAD_RIGHT)
        capture(a.window.decorView,"tvMini")
        assertEquals("全屏歌词",focusedName(a))
        repeat(4) { i ->
            val code=KeyEvent.KEYCODE_DPAD_CENTER
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,code))
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,code))
            waitFrame(32L + 36L*i)
            a.onBackPressedDispatcher.onBackPressed()
            waitFrame(600)
            capture(a.window.decorView,"tvQuickBack"+i)
            assertEquals("全屏歌词",focusedName(a))
        }
    }) {
        TelevisionHome(player(),SourceId.fromBuiltIn(MusicSource.Local),null,0) {}
    }

    private fun findTag(a: ComponentActivity, tag: String): SemanticsNode? =
        roots(a.window.decorView).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
            .firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }

    private fun hasText(nodes: List<SemanticsNode>, s: String) =
        nodes.any { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == s } == true }

    @Test @Config(qualifiers="zh-rCN-w1080dp-h608dp-land-television-night-mdpi")
    fun livingRoomLibrary() {
        val rows = List(30) { i -> sample.copy(fileKey = "file$i", contentUri = "content://lab/s$i",
            title = (if (i < 26) ('A'.code + i).toChar().toString() else "云") + " · $i",
            album = "Album ${i/3}", artist = "Artist ${i%4}") }
        render("tvBrowse", after = { a ->
            fun rail() = checkNotNull(findTag(a, "tv-rail")).size.width
            val full = rail()
            assertTrue(full > 180)
            key(a, KeyEvent.KEYCODE_DPAD_DOWN)
            key(a, KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil(a) { hasText(it, "索引") }
            capture(a.window.decorView, "tvLibrary")
            val folded = rail()
            assertTrue(folded * 2 < full)
            assertEquals("刷新", focusedName(a))
            key(a, KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals("索引", focusedName(a))
            key(a, KeyEvent.KEYCODE_DPAD_CENTER)
            capture(a.window.decorView, "tvIndex")
            assertEquals("全部", focusedName(a))
            key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
            key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals("B", focusedName(a))
            key(a, KeyEvent.KEYCODE_DPAD_CENTER)
            capture(a.window.decorView,"tvFiltered")
            assertEquals("B", focusedName(a))
            key(a, KeyEvent.KEYCODE_DPAD_DOWN)
            assertTrue(focusedName(a).contains("B · 1"))
            key(a, KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals("音乐库", focusedName(a))
            capture(a.window.decorView, "tvRailReturn")
            assertEquals(full, rail())
            key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
            assertTrue(focusedName(a).contains("B · 1"))
            key(a, KeyEvent.KEYCODE_DPAD_UP)
            // Walk left to the first tab and open the album next to it.
            var presses = 0
            while (focusedName(a) != "歌曲" && presses++ < 5) key(a, KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals("歌曲", focusedName(a))
            key(a, KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals("专辑", focusedName(a))
            key(a, KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil(a) { hasText(it, "Album 0") }
            capture(a.window.decorView, "tvAlbums")
            key(a, KeyEvent.KEYCODE_DPAD_DOWN)
            assertTrue(focusedName(a).contains("Album"))
            val lastAlbum = focusedName(a)
            key(a, KeyEvent.KEYCODE_DPAD_CENTER)
            waitUntil(a) { list -> list.any { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.contains(" · ") } == true
            } }
            capture(a.window.decorView, "tvAlbum")
            a.onBackPressedDispatcher.onBackPressed()
            // Pump real draws so LazyColumn can place the grid after the detail view detaches.
        waitUntil(a) { hasText(it, "专辑") && hasText(it, "Album 0") }
        capture(a.window.decorView, "tvAlbumReturn")
        assertEquals(lastAlbum, focusedName(a))
            assertEquals(folded, rail())
        }) {
            check(isLunoraTelevision())
            TelevisionHome(player(rows), SourceId.fromBuiltIn(MusicSource.Local), null, 0) {}
        }
    }

    @Test @Config(qualifiers="zh-rCN-w1080dp-h608dp-land-television-mdpi")
    fun tvRemoteQueueGallery() = render("tvQueueHome", after = { a ->
        repeat(3) { key(a, KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals("播放队列", focusedName(a))
        key(a, KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil(a) { hasText(it, "远方的海") }
        waitFrame(650)
        capture(a.window.decorView, "tvQueue")
    }) {
        val app = LocalContext.current.applicationContext
        val art = remember(app) { studioSleeve(app) }
        val deck = player(listOf(sample.copy(artworkUri = art)))
        remember(deck) {
            val queue = listOf(sample.title,"远方的海","星月相伴","晴空之下","向北","海边散步").mapIndexed { i, song ->
                com.lladlam.melox.ui.player.MeloXQueueEntry(i, "entry$i", "media$i", song, sample.artist, if (i == 0) art else null)
            }
            val field = deck.javaClass.getDeclaredField("queue\$delegate").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            (field.get(deck) as MutableState<List<com.lladlam.melox.ui.player.MeloXQueueEntry>>).value = queue
        }
        TelevisionHome(deck, SourceId.fromBuiltIn(MusicSource.Local), null, 0) {}
    }

    @Test @Config(qualifiers="zh-rCN-w1140dp-h640dp-land-television-mdpi")
    fun livingRoomKeyStorm() = render("tvLight", after = { a ->
        val originalWidth = checkNotNull(findTag(a, "tv-content")).size.width
        fun press(code: Int) {
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            waitFrame(32)
        }
        repeat(18) {
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            assertEquals(originalWidth, findTag(a, "tv-content")!!.size.width)
            assertTrue(focusedName(a).isNotEmpty())
            press(KeyEvent.KEYCODE_DPAD_LEFT)
            assertEquals("推荐", focusedName(a))
        }
        waitFrame(600)
        capture(a.window.decorView, "tvRestored")
        assertEquals("推荐", focusedName(a))
    }) { TelevisionHome(player(), SourceId.fromBuiltIn(MusicSource.Local), null, 0) {} }

    // No ExoPlayer, AudioTrack or network. The fake deck only holds media metadata.
    private class SilentSessionDeck(id: String) : SimpleBasePlayer(Looper.getMainLooper()) {
        private var song = id
        private var now = 321L
        private var large = false
        fun track(next: String, art: Boolean = false) {
            song = next
            large = art
            invalidateState()
        }
        override fun getState(): State {
            val extras = android.os.Bundle().apply { putString("source", "fixture") }
            val tags = MediaMetadata.Builder().setExtras(extras).setTitle("Title " + song)
                .setSupportedCommands(listOf("existing"))
                .apply { if (large) setArtworkData(ByteArray(540_000), MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
                .build()
            val item = MediaItem.Builder().setMediaId(song).setMediaMetadata(tags).build()
            return State.Builder().setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
                .setPlaylist(listOf(MediaItemData.Builder(song).setMediaItem(item).setDurationUs(90_000_000).build()))
                .setCurrentMediaItemIndex(0).setContentPositionMs(now)
                .setPlaybackState(Player.STATE_READY).build()
        }
    }

    @Test fun mediaSessionLyricsDoNotChangeThePlaylistOrEscapeTheCurrentTrack() {
        val a = SilentSessionDeck("A")
        val b = SilentSessionDeck("B")
        val bridge = com.lladlam.melox.playback.SessionLyricsPublisher(a)
        val seen = mutableListOf<String?>()
        bridge.addListener(object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                seen += mediaMetadata.extras?.getString("lyricInfo")
            }
        })
        val item = bridge.currentMediaItem
        assertEquals("Title A", bridge.mediaMetadata.title)
        bridge.setLyrics("A", "first", true)
        assertEquals("first", bridge.currentLyrics())
        assertEquals(listOf<String?>("first"), seen)
        assertEquals("fixture", bridge.mediaMetadata.extras!!.getString("source"))
        assertTrue(bridge.mediaMetadata.supportedCommands.contains("existing"))
        assertTrue(bridge.translationAvailable())
        assertEquals(item, a.currentMediaItem)
        assertNull(a.mediaMetadata.extras?.getString("lyricInfo"))
        bridge.setLyrics("A", "first", true)
        bridge.setLyrics("old", "ignored")
        assertEquals(1, seen.size)
        bridge.setLyrics("A", "second", true)
        assertEquals("second", seen.last())
        assertEquals("second", bridge.currentLyrics())
        assertEquals(321L, bridge.currentPosition)
        bridge.attach(b)
        assertEquals("B", bridge.currentMediaItem?.mediaId)
        assertNull(bridge.currentLyrics())
        assertFalse(bridge.translationAvailable())
        bridge.setLyrics("B", "other")
        assertEquals("other", seen.last())
        assertFalse(bridge.translationAvailable())
        a.track("C")
        waitFrame(50)
        assertEquals("other", bridge.currentLyrics())
        b.track("D", art = true)
        waitFrame(50)
        assertNull(bridge.currentLyrics())
        bridge.setLyrics("D", "size guard")
        assertNull(bridge.currentLyrics())
        b.track("E")
        waitFrame(50)
        bridge.setLyrics("E", "ok")
        assertEquals("ok", bridge.currentLyrics())
        bridge.setLyrics(null, null)
        assertNull(bridge.currentLyrics())
        assertNull(bridge.mediaMetadata.extras?.getString("lyricInfo"))
        assertEquals(listOf("existing"), bridge.mediaMetadata.supportedCommands)
        assertEquals(321L, bridge.currentPosition)
    }

    @Test @Config(shadows = [CapturingSession::class]) fun mediaSessionLyricsArePublishedByTheExistingLegacySession() {
        val context = RuntimeEnvironment.getApplication()
        val bridge = com.lladlam.melox.playback.SessionLyricsPublisher(SilentSessionDeck("demo"))
        val service = Robolectric.buildService(MetadataProbeService::class.java).create()
        val command = androidx.media3.session.SessionCommand(
            com.lladlam.melox.playback.COLOR_OS_TRANSLATION_ACTION, android.os.Bundle.EMPTY,
        )
        val session = androidx.media3.session.MediaSession.Builder(context, bridge)
            .setCallback(object : androidx.media3.session.MediaSession.Callback {
                override fun onConnect(
                    session: androidx.media3.session.MediaSession,
                    controller: androidx.media3.session.MediaSession.ControllerInfo,
                ): androidx.media3.session.MediaSession.ConnectionResult {
                    val result = androidx.media3.session.MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    val available = result.build().availableSessionCommands.buildUpon().add(command).build()
                    return result.setAvailableSessionCommands(available).build()
                }
            })
            .setId("fixture-metadata").build()
        try {
            service.get().addSession(session)
            repeat(15) { waitFrame(45); Thread.yield() }

            waitFrame(250)
            assertEquals("Title demo", CapturingSession.last?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE))
            bridge.setLyrics("demo", "test-1", true)
            waitFrame(250)
            assertEquals("test-1", CapturingSession.last?.getString("lyricInfo"))
            val button = com.lladlam.melox.playback.colorOsTranslationButton(
                "双语歌词", android.R.drawable.ic_menu_manage,
            )
            session.setMediaButtonPreferences(listOf(button))
            waitFrame(250)
            assertEquals(1, CapturingSession.state?.customActions?.count { it.action == com.lladlam.melox.playback.COLOR_OS_TRANSLATION_ACTION })
            session.setMediaButtonPreferences(emptyList())
            waitFrame(250)
            assertTrue(CapturingSession.state?.customActions.orEmpty().none { it.action == com.lladlam.melox.playback.COLOR_OS_TRANSLATION_ACTION })
            bridge.setLyrics("demo", "test-2", true)
            waitFrame(250)
            assertEquals("test-2", CapturingSession.last?.getString("lyricInfo"))
            bridge.setLyrics(null, null)
            waitFrame(250)
            assertNull(CapturingSession.last?.getString("lyricInfo"))
        } finally {
            service.get().removeSession(session)
            session.release()
            service.destroy()
        }
    }

    @Test fun rearLyricsRequireBothTheTargetBuildAndTheXiaomiComponent() {
        val app = RuntimeEnvironment.getApplication()
        org.robolectric.shadows.ShadowBuild.setManufacturer("Xiaomi")
        assertFalse(com.lladlam.melox.playback.supportsXiaomiRearLyrics(app))
        val component = "com.xiaomi.subscreencenter"
        Shadows.shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply {
            packageName = component
            applicationInfo = android.content.pm.ApplicationInfo().apply {
                packageName = component
                enabled = true
            }
        })
        assertEquals(com.lladlam.melox.BuildConfig.APPLICATION_ID == "com.kugou.android",
            com.lladlam.melox.playback.supportsXiaomiRearLyrics(app))
        org.robolectric.shadows.ShadowBuild.setManufacturer("Other")
        assertFalse(com.lladlam.melox.playback.supportsXiaomiRearLyrics(app))
    }

    @Test @Config(shadows = [CapturingSession::class])
    fun xiaomiRearLyricsFollowSessionAndNeverRewriteTheQueue() {
        val key = com.lladlam.melox.playback.XIAOMI_LYRIC_KEY
        val deck = SilentSessionDeck("first")
        val bridge = com.lladlam.melox.playback.SessionLyricsPublisher(deck, key)
        val player = com.lladlam.melox.playback.HyperOsSessionPlayer(bridge)
        val service = Robolectric.buildService(MetadataProbeService::class.java).create()
        val session = androidx.media3.session.MediaSession.Builder(RuntimeEnvironment.getApplication(), player)
            .setId("fixture-xiaomi").build()
        val first = (1..5).joinToString("\n") { "[00:0$it.200]第${it}行" }
        val second = first.replace("行", "句")
        try {
            service.get().addSession(session)
            repeat(15) { waitFrame(45); Thread.yield() }
            bridge.setLyrics("first", first)
            waitFrame(250)
            assertEquals(first, CapturingSession.last?.getString(key))
            assertEquals("Title first", CapturingSession.last?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE))
            assertEquals("Title first", CapturingSession.last?.getString("android.media.metadata.CUSTOM_FIELD_TITLE"))
            assertTrue(CapturingSession.last?.getString(android.media.MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION).isNullOrEmpty())
            assertNull(deck.currentMediaItem?.mediaMetadata?.extras?.getString(key))
            assertEquals(321L, player.currentPosition)
            bridge.setLyrics("first", second)
            waitFrame(250)
            assertEquals(second, CapturingSession.last?.getString(key))
            bridge.attach(SilentSessionDeck("next"))
            bridge.setLyrics("first", first)
            waitFrame(250)
            assertNull(CapturingSession.last?.getString(key))
            assertEquals("Title next", CapturingSession.last?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE))
            bridge.setLyrics("next", first)
            waitFrame(250)
            assertEquals(first, CapturingSession.last?.getString(key))
            bridge.setLyrics(null, null)
            waitFrame(250)
            assertNull(CapturingSession.last?.getString(key))
        } finally {
            service.get().removeSession(session)
            session.release()
            service.destroy()
        }
    }

    @Test fun controllerActionsFollowRealCommandsAndWrapOnlyManualNext() {
        var index = 1
        var canSeek = true
        var forward = false
        val actions = mutableListOf<String>()
        val delegate = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
            when (method.name) {
                "getMediaItemCount" -> 2
                "getCurrentMediaItemIndex" -> index
                "hasNextMediaItem" -> forward
                "getNextMediaItemIndex" -> if (forward) 1 else C.INDEX_UNSET
                "isCommandAvailable" -> canSeek && args!![0] == Player.COMMAND_SEEK_TO_MEDIA_ITEM
                "getAvailableCommands" -> Player.Commands.Builder()
                    .addIf(Player.COMMAND_SEEK_TO_MEDIA_ITEM, canSeek).build()
                "seekToDefaultPosition" -> { actions.add("jump:" + args!![0]); null }
                "seekToNext", "seekToNextMediaItem", "seekToPrevious", "pause", "play" -> {
                    actions.add(method.name); null
                }
                else -> error("Unexpected call " + method.name)
            }
        } as Player
        val wrapper = HyperOsSessionPlayer(delegate)
        assertTrue(wrapper.availableCommands.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertTrue(wrapper.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertTrue(wrapper.hasNextMediaItem())
        assertEquals(0, wrapper.nextMediaItemIndex)
        wrapper.seekToNext()
        wrapper.seekToNextMediaItem()
        canSeek = false
        assertFalse(wrapper.hasNextMediaItem())
        assertFalse(wrapper.availableCommands.contains(Player.COMMAND_SEEK_TO_NEXT))
        assertFalse(wrapper.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        forward = true
        canSeek = true
        index = 0
        assertEquals(1, wrapper.nextMediaItemIndex)
        wrapper.seekToNext()
        wrapper.seekToPrevious()
        wrapper.pause()
        wrapper.play()
        assertEquals(listOf("jump:0", "jump:0", "seekToNext", "seekToPrevious", "pause", "play"), actions)
    }

    @Test fun systemLyricsRestoreOnlyTheirOwnSongAfterReorderWithoutRollingBackArtworkOrRating() {
        val title = MediaMetadata.Builder().setTitle("原曲").setArtist("乐队").setAlbumTitle("专辑")
            .setExtras(android.os.Bundle().apply { putString("queue", "manual") }).build()
        assertSame(title, title.withoutSystemLyrics())
        val art = android.net.Uri.parse("content://lab/art")
        val overlay = title.withSystemLyric("第一句", true).buildUpon().setUserRating(HeartRating(true))
            .setArtworkUri(art).build().withSystemLyric("第二句", false)
        assertEquals("原曲", overlay.title)
        assertEquals("第二句", overlay.artist)
        val next = MediaMetadata.Builder().setTitle("另一曲").build().withSystemLyric("另一句", true)
        assertNull(next.withoutSystemLyrics().artist)
        val items = mutableListOf(
            MediaItem.Builder().setMediaId("b").setMediaMetadata(next).build(),
            MediaItem.Builder().setMediaId("a").setMediaMetadata(overlay).build(),
        )
        var replacements = 0
        val deck = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
            when (method.name) {
                "getMediaItemCount" -> items.size
                "getCurrentMediaItemIndex" -> 0
                "getMediaItemAt" -> items[args!![0] as Int]
                "replaceMediaItem" -> {
                    items[args!![0] as Int] = args[1] as MediaItem
                    replacements++
                    null
                }
                else -> error(method.name)
            }
        } as Player
        deck.restoreLyricOverlay("a", 0)
        deck.restoreLyricOverlay("a", 1)
        deck.restoreLyricOverlay("removed", 5)
        assertEquals(1, replacements)
        assertEquals("另一句", items[0].mediaMetadata.title)
        val restored = items[1].mediaMetadata
        assertEquals("原曲", restored.title)
        assertEquals("乐队", restored.artist)
        assertEquals("专辑", restored.albumTitle)
        assertEquals("manual", restored.extras?.getString("queue"))
        assertEquals(HeartRating(true), restored.userRating)
        assertEquals(art, restored.artworkUri)
        assertSame(restored, restored.withoutSystemLyrics())
    }

    @Test fun manualQueueKeepsCurrentSongAndNeverRequestsPlay() {
        val commands = com.lladlam.melox.playback.PlaybackCommands
        fun track(id: String, manual: Boolean = false) = MediaItem.Builder().setMediaId(id)
            .setUri("content://lab/" + id).setMediaMetadata(
                MediaMetadata.Builder().setExtras(android.os.Bundle().apply {
                    if (manual) putString(commands.QUEUE_ORIGIN_KEY, commands.QUEUE_ORIGIN_MANUAL)
                }).build()
            ).build()
        val items = mutableListOf<MediaItem>()
        var ready = true
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, args ->
            when (method.name) {
                "getMediaItemCount" -> items.size
                "getMediaItemAt" -> items[args!![0] as Int]
                "getCurrentMediaItemIndex" -> 0
                "getPlayWhenReady" -> ready
                "pause" -> { ready = false; null }
                "addMediaItem" -> { items.add(args!![0] as Int, args[1] as MediaItem); null }
                "replaceMediaItems" -> {
                    assertTrue((args!![0] as Int) > 0)
                    items.subList(args[0] as Int, args[1] as Int).clear()
                    items.addAll(args[0] as Int, (args[2] as List<*>).filterIsInstance<MediaItem>())
                    null
                }
                else -> error("Unexpected player call " + method.name)
            }
        } as Player
        commands.insertManual(player, track("cold", true), false)
        assertEquals(listOf("cold"), items.map { it.mediaId })
        assertFalse(ready)
        val current = items[0]
        ready = true
        items += listOf(track("auto1"), track("earlier", true), track("auto2"))
        commands.insertManual(player, track("manual", true), false)
        commands.insertManual(player, track("next", true), true)
        commands.insertManual(player, track("last", true), false)
        assertSame(current, items.first())
        assertTrue(ready)
        assertEquals(listOf("cold","next","earlier","manual","last","auto1","auto2"), items.map { it.mediaId })
    }

    @Test fun liquidShaderRecordsOnApi35() {
        val shader = android.graphics.RuntimeShader(com.lladlam.melox.ui.glass.LiquidOpticsShader)
        shader.setFloatUniform("sun", 0f, -1f)
        shader.setFloatUniform("lighting", 1.2f, .38f, 4f, 1.04f)
        shader.setFloatUniform("geometry", 2f, 0f)
        shader.setFloatUniform("touch", .5f, 1f)
        shader.setFloatUniform("surface", .36f, .22f, .38f, -.55f)
        val node = android.graphics.RenderNode("LunoraLensTest")
        try {
            for (width in listOf(120, 200, 768)) {
                node.setPosition(0, 0, width, 120)
                shader.setFloatUniform("halfSize", width / 2f, 60f)
                shader.setFloatUniform("corners", 60f, 60f, 60f, 60f)
                shader.setFloatUniform("lensParams", 19f, .6f, .48f, 1f)
                node.setRenderEffect(android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content"))
                val canvas = node.beginRecording()
                try {
                    assertTrue(canvas.isHardwareAccelerated)
                    canvas.drawColor(android.graphics.Color.BLUE)
                } finally { node.endRecording() }
                assertTrue(node.hasDisplayList())
            }
        } finally { node.discardDisplayList() }
    }

    @Test fun editorRetainsOneCompleteDraftAcrossReattachment() {
        val selected = mutableStateOf(true)
        var displayed: LocalEditorDraft? = null
        render("retention", after = { a ->
            val first = checkNotNull(displayed)
            first.title.value = "未保存的标题"
            first.lyrics.text = "[00:09.200]草稿"
            first.writeFile.value = true
            selected.value = false
            waitFrame(250)
            assertNull(displayed)
            selected.value = true
            waitFrame(250)
            assertTrue(a.window.decorView.isAttachedToWindow)
            assertSame(first, displayed)
            assertTrue(first.changed(sample))
            assertEquals("[00:09.200]草稿", first.lyrics.text)
            assertTrue(first.writeFile.value)
        }) {
            val state = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            if (selected.value) state.SaveableStateProvider("editing") {
                val editor = rememberEditorDraft(androidx.compose.ui.platform.LocalContext.current, sample)
                DisposableEffect(editor) {
                    displayed = editor
                    onDispose { displayed = null }
                }
            }
        }
    }

    @Test @Config(qualifiers="zh-rCN-w375dp-h814dp-port-night-mdpi")
    fun dockSurvivesAnInterruptedOpenAndEmptyServiceSnapshot() = interruptedMiniPlayer(BottomTabStyle.Docked, false)

    @Test @Config(qualifiers="zh-rCN-w375dp-h814dp-port-night-mdpi")
    fun classicCapsuleHandoff() = interruptedMiniPlayer(BottomTabStyle.Capsule, true)

    @Test @Config(qualifiers="zh-rCN-w375dp-h814dp-port-night-mdpi")
    fun classicDockHandoff() = interruptedMiniPlayer(BottomTabStyle.Cloud, true)

    private fun interruptedMiniPlayer(style: BottomTabStyle, classic: Boolean) {
        val request = mutableIntStateOf(0)
        render("phoneInitial", after = { a ->
            val view = a.window.decorView
            val ui = roots(view).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
                .firstNotNullOfOrNull { n ->
                    val layout = n.layoutInfo
                    val getter = layout.javaClass.methods.firstOrNull { it.name.startsWith("getCompositionLocalMap") && it.parameterCount == 0 }
                    val locals = getter?.invoke(layout) as? androidx.compose.runtime.CompositionLocalMap
                    locals?.get(LocalMeloXPlaybackState)
                } ?: error("No active playback state in phone tree")
            @Suppress("UNCHECKED_CAST")
            fun snapshot(name: String, value: Any?) {
                val field = ui.javaClass.getDeclaredField(name + "\$delegate").apply { isAccessible = true }
                (field.get(ui) as MutableState<Any?>).value = value
            }
            val localArt = if (classic) localSleeve(a.applicationContext) else null
            fun showDock() {
                snapshot("mediaId", PlaybackTrackIdentity.encode(MusicResourceId(MusicSource.Local, "check")))
                if (localArt != null) snapshot("artworkUrl", localArt)
                snapshot("title", sample.title)
                snapshot("artist", sample.artist)
                snapshot("durationMs", sample.durationMs)
            }
            fun assertDashboard(name: String) {
                val frame = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(frame)
                    repeat(5) { view.draw(canvas); waitFrame(160) }
                    capture(view, name)
                    var ink = 0
                    for (y in view.height / 12 until view.height * 4 / 5 step 2) {
                        for (x in 0 until view.width step 2) {
                            val px = frame.getPixel(x,y)
                            if (android.graphics.Color.red(px) > 100 && android.graphics.Color.green(px) > 100) ink++
                        }
                    }
                    assertTrue("Underlying dashboard was blank at $name ($ink)", ink > 60)
                    assertFalse(ui.playerVisible)
                } finally { frame.recycle() }
            }
            showDock()
            waitFrame(1500)
            assertDashboard(if (classic) "mini${style}Start" else "phoneDockStart")
            if (classic) {
                val stamp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                try {
                    val versions = mutableSetOf<Int>()
                    for (surface in RecordStyle.entries + RecordStyle.Vinyl) {
                        MeloXSettingsPreferences.setString(a, RECORD_STYLE, surface.name)
                        waitFrame(680)
                        capture(view, "mini${style}${surface}")
                        view.draw(Canvas(stamp))
                        var hash = 17
                        for (y in view.height - 146 until view.height - 39) {
                            for (x in 8..92) hash = 31 * hash + stamp.getPixel(x, y)
                        }
                        versions.add(hash)
                    }
                    assertTrue("Miniature failed to update $style", versions.size >= 4)
                } finally { stamp.recycle() }
            }
            request.intValue++
            waitFrame(120)
            assertTrue(ui.playerVisible)
            snapshot("mediaId", null)
            waitFrame(550)
            assertDashboard("phoneNoMedia")
            showDock()
            waitFrame(260)
            capture(view, "mini${style}Before")
            request.intValue++
            // The normal capture helper waits 768 ms for static screens, which
            // misses the shared transition entirely. Draw each sample exactly once.
            fun sampleFlight(direction: String) {
                val frame = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                try {
                    for (ms in 16..192 step 16) {
                        waitFrame(16)
                        frame.eraseColor(android.graphics.Color.TRANSPARENT)
                        view.draw(Canvas(frame))
                        if (ms !in listOf(64, 112, 192)) continue
                        File(root, "mini$style$direction$ms.png").outputStream().use {
                            frame.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                    }
                } finally { frame.recycle() }
            }
            sampleFlight("Opening")
            waitFrame(1288)
            assertTrue(ui.playerVisible)
            capture(view, if (classic) "phone${style}Classic" else "phoneDockOpen")
            a.onBackPressedDispatcher.onBackPressed()
            sampleFlight("Closing")
            waitFrame(958)
            assertDashboard(if (classic) "mini${style}Returned" else "phoneDockClosed")
            val locals = roots(view).flatMap { nodes(it.semanticsOwner.unmergedRootSemanticsNode) }
                .firstNotNullOfOrNull { n ->
                    val layout = n.layoutInfo
                    val getter = layout.javaClass.methods.firstOrNull { it.name.startsWith("getCompositionLocalMap") && it.parameterCount == 0 }
                    (getter?.invoke(layout) as? androidx.compose.runtime.CompositionLocalMap)
                        ?.takeIf { it[LocalMeloXOpenPlayerFromSong] != null }
                } ?: error("Missing card playback handler")
            val id = "test-shelf-1337"
            val holder = requireNotNull(locals[LocalMeloXPlayerOrigin])
            MeloXMorphOriginRegistry.recordBounds(id, Rect(60f,180f,310f,430f),18f)
            requireNotNull(locals[LocalMeloXOpenPlayerFromSong])(id, MusicResourceId(MusicSource.Local,"check"))
            waitFrame(120)
            request.intValue++
            waitFrame(1400)
            assertTrue(ui.playerVisible)
            assertEquals(id, holder.activeOriginId)
            a.onBackPressedDispatcher.onBackPressed()
            waitFrame(112)
            assertTrue(MeloXMorphOriginRegistry.isInFlight(id))
            request.intValue++
            waitFrame(1300)
            assertEquals(id, holder.activeOriginId)
            a.onBackPressedDispatcher.onBackPressed()
            waitFrame(1260)
            assertDashboard("phoneSongReturned")
            assertTrue(Shadows.shadowOf(a.application).boundServiceConnections.isEmpty())
        }) {
            val app = LocalContext.current.applicationContext
            remember(app) {
                prepareLocal(app)
                MeloXSettingsPreferences.setString(app, BottomTabStyle.KEY, style.name)
                if (classic) {
                    MeloXSettingsPreferences.setString(app, "player_shell", "Classic")
                    MeloXSettingsPreferences.setString(app, RECORD_STYLE, RecordStyle.Vinyl.name)
                }
            }
            com.lladlam.melox.ui.MeloXApp(openNowPlayingRequest = request.intValue, playbackConnectionEnabled = false)
        }
    }

    @Test fun playerPullUsesWindowDistanceAcrossScaleAndHandlesReversal() {
        val progress = mutableFloatStateOf(0f)
        val samples = mutableListOf<Float>()
        val settles = mutableListOf<Boolean>()
        render("dragStart", after = { a ->
            val view = a.window.decorView
            val buffer = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(buffer)
            fun drag(cancel: Boolean, moves: List<Float>) {
                val start = android.os.SystemClock.uptimeMillis()
                fun event(action: Int, value: Float) {
                    val motion = android.view.MotionEvent.obtain(
                        start, android.os.SystemClock.uptimeMillis(), action,
                        view.width * .5f, view.height * value, 0
                    )
                    motion.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                    try { view.dispatchTouchEvent(motion) } finally { motion.recycle() }
                    waitFrame(32)
                    view.draw(canvas)
                }
                event(android.view.MotionEvent.ACTION_DOWN, .24f)
                for (y in moves) event(android.view.MotionEvent.ACTION_MOVE, y)
                event(if (cancel) android.view.MotionEvent.ACTION_CANCEL else android.view.MotionEvent.ACTION_UP, moves.last())
                waitFrame(320)
                view.draw(canvas)
            }
            try {
                val down = (1..14).map { .24f + .025f * it }
                drag(false, down + down.asReversed() + .24f)
                assertEquals(listOf(false), settles)
                val expected = (.35f - android.view.ViewConfiguration.get(a).scaledTouchSlop.toFloat() / view.height) / .86f
                assertEquals("sampled " + samples, expected, samples.max(), .012f)
                assertTrue(samples.last() < .012f)
                drag(true, down + .68f)
                assertEquals(listOf(false, false), settles)
                drag(false, down + .68f)
                assertEquals(listOf(false, false, true), settles)
            } finally { buffer.recycle() }
        }) {
            val state = player()
            val backdrop = rememberLayerBackdrop()
            Box(Modifier.fillMaxSize().graphicsLayer {
                val p = progress.floatValue
                scaleX = 1f - p * .52f
                scaleY = 1f - p * .52f
                translationY = p * size.height * .22f
            }) {
                SharedTransitionLayout(Modifier.fillMaxSize()) {
                    val sc = this
                    androidx.compose.animation.AnimatedVisibility(visible = true) {
                        MeloXIOSNowPlayingSharedHost(
                            state = state, onDismiss = {}, onOpenPlaybackSettings = {},
                            onSeekCollapse = { progress.floatValue = it; samples += it },
                            onSettleCollapse = { settles += it; progress.floatValue = 0f },
                            sharedTransitionScope = sc, animatedVisibilityScope = this, playerControlBackdrop = backdrop
                        )
                    }
                }
            }
        }
    }
}
