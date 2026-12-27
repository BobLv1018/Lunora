package lab

import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.provider.ProviderAccountChanges
import com.lladlam.melox.core.provider.qqmusic.QQMusicSessionStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Empty::class)
class QQFavoriteAccountTest {
    @Test fun renewalLeavesFavoriteOwnerAndPlaybackAccountAlone() {
        val app = RuntimeEnvironment.getApplication()
        val before = QQMusicSessionStore.write(app, "uin=42; qm_keyst=mock-a")
        val playback = QQMusicSessionStore.write(app, "uin=74; qm_keyst=mock-b", playback = true)
        val next = QQMusicSessionStore.parse("uin=42; qm_keyst=mock-c")
        val revision = QQMusicSessionStore.accountRevision.value
        val owner = ProviderAccountChanges.current(MusicSource.QQMusic)
        assertTrue(QQMusicSessionStore.replaceIfCurrent(app, before, next))
        assertEquals(next, QQMusicSessionStore.read(app))
        assertEquals(playback, QQMusicSessionStore.read(app, playback = true))
        assertEquals(revision, QQMusicSessionStore.accountRevision.value)
        assertEquals(owner, ProviderAccountChanges.current(MusicSource.QQMusic))
        assertFalse(QQMusicSessionStore.replaceIfCurrent(app, before, before))
    }

    @Test fun changedIdentityAndLateRefreshCannotReplaceCurrentLogin() {
        val app = RuntimeEnvironment.getApplication()
        val original = QQMusicSessionStore.write(app, "uin=42; qm_keyst=mock-a")
        val other = QQMusicSessionStore.parse("uin=71; qm_keyst=mock-b")
        assertFalse(QQMusicSessionStore.replaceIfCurrent(app, original, other))
        assertEquals(original, QQMusicSessionStore.read(app))
        val revision = QQMusicSessionStore.accountRevision.value
        QQMusicSessionStore.write(app, other.cookie)
        assertTrue(QQMusicSessionStore.accountRevision.value > revision)
        assertFalse(QQMusicSessionStore.replaceIfCurrent(app, original, original))
        assertEquals(other, QQMusicSessionStore.read(app))
    }
}
