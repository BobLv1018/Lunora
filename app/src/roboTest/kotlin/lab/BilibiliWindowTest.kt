package lab

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.runtime.snapshots.Snapshot
import com.lladlam.melox.ui.account.BilibiliLoginActivity
import com.lladlam.melox.ui.settings.MeloXSettingsRuntime
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Empty::class, qualifiers = "zh-rCN-w375dp-h814dp-port-night-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class BilibiliWindowTest {
    private fun View.browsers(): List<WebView> = when (this) {
        is WebView -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).browsers() }
        else -> emptyList()
    }

    @Test fun primaryProfileFollowsAccountChangesAndLogout() {
        val app = RuntimeEnvironment.getApplication()
        val store = com.lladlam.melox.core.provider.bilibili.BilibiliSessionStore
        val source = com.lladlam.melox.core.music.model.MusicSource.Bilibili
        fun target() = com.lladlam.melox.ui.account.providerProfileId(app, source)
        assertNull(target())
        try {
            for (id in listOf("42", "93")) {
                store.write(app, "DedeUserID=" + id + "; SESSDATA=fixture; bili_jct=fixture")
                assertEquals(id, target())
            }
        } finally {
            store.clear(app, clearWebCookies = false)
        }
        assertNull(target())
    }

    private fun frames() {
        repeat(12) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        }
    }

    // Robolectric replaces WebView. No network, login, credentials or real audio.
    @Test fun windowRetainsTheSameMobilePageAcrossResumeAndRelayout() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        MeloXSettingsRuntime.initialize(RuntimeEnvironment.getApplication(), force = true)
        val controller = Robolectric.buildActivity(BilibiliLoginActivity::class.java).setup().visible()
        try {
            frames()
            controller.windowFocusChanged(true)
            frames()
            val activity = controller.get()
            val view = activity.window.decorView
            val page = view.browsers().single()
            val mobile = "https://passport.bilibili.com/h5-app/passport/login"
            assertEquals(mobile, shadowOf(page).lastLoadedUrl)
            assertFalse(page.settings.allowFileAccess)
            assertFalse(page.settings.allowContentAccess)
            page.webViewClient.onPageFinished(page, mobile)
            page.requestLayout()
            frames()
            controller.pause().resume()
            frames()
            assertSame(page, view.browsers().single())
            assertFalse(activity.isFinishing)
            activity.onBackPressedDispatcher.onBackPressed()
            assertTrue(activity.isFinishing)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
