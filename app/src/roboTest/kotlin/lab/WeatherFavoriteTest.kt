package lab

import androidx.compose.ui.semantics.*
import com.lladlam.melox.core.music.model.*
import com.lladlam.melox.core.music.provider.MeloXUnifiedFavorites
import com.lladlam.melox.core.music.provider.FavoriteStateCapability
import com.lladlam.melox.core.music.provider.ProviderAccountChanges
import com.lladlam.melox.core.provider.local.LocalMusicRepository
import com.lladlam.melox.core.provider.local.LocalTrackRecord
import com.lladlam.melox.core.weather.*
import com.lladlam.melox.playback.PlaybackFavorites
import com.lladlam.melox.ui.discovery.WeatherPage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Empty::class, qualifiers = "zh-rCN-w390dp-h844dp-port-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class WeatherFavoriteTest {
    @Test @Config(qualifiers = "zh-rCN-w192dp-h192dp-round-watch-xhdpi")
    fun watchRound() = watch("watchRound")
    @Test @Config(qualifiers = "zh-rCN-w180dp-h210dp-notround-watch-xhdpi")
    fun watchSquare() = watch("watchSquare")
    private fun watch(name: String) {
        val lab = Checks()
        lab.render(name, after = { activity ->
            lab.waitUntil(activity) { all ->
                val labels = all.mapNotNull { it.config.getOrElseNullable(SemanticsProperties.Text) { null }?.firstOrNull()?.text }
                "曲库" in labels && "队列" in labels
            }
        }) {
            assertTrue(com.lladlam.melox.ui.watch.isWatch())
            com.lladlam.melox.ui.watch.WatchHome(false, 0)
        }
    }
    @Test fun phoneStaysMobile() {
        Checks().render("phoneRouting") { assertFalse(com.lladlam.melox.ui.watch.isWatch()) }
    }
    @Test fun proxyTunnelFollowsPortChanges() = runBlocking {
        assertNull(WeatherRepository.weatherProxy("localhost", 7890, true))
        assertNull(WeatherRepository.weatherProxy("localhost", 0, false))
        for (name in listOf("api.open-meteo.com", "geocoding-api.open-meteo.com")) {
            java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
                server.soTimeout = 4000
                val first = async(Dispatchers.IO) {
                    server.accept().use { socket ->
                        socket.soTimeout = 4000
                        val line = socket.getInputStream().bufferedReader().readLine()
                        socket.getOutputStream().write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n".toByteArray())
                        line
                    }
                }
                val proxy = requireNotNull(WeatherRepository.weatherProxy("127.0.0.1", server.localPort, false))
                val client = WeatherRepository.weatherClient(proxy)
                val request = okhttp3.Request.Builder().url("https://$name/").build()
                withContext(Dispatchers.IO) {
                    assertTrue(runCatching { client.newCall(request).execute().close() }.isFailure)
                }
                assertEquals("CONNECT $name:443 HTTP/1.1", first.await())
            }
        }
    }
    private val app get() = RuntimeEnvironment.getApplication()
    private val city = WeatherCity("杭州", "浙江 · 中国", 30.2, 120.2)
    private fun fixture(night: Boolean): String {
        val t = LocalDateTime.parse(if (night) "2026-12-24T21:15" else "2026-12-24T09:15")
        val hours = (1L..24L).map { t.withMinute(0).plusHours(it) }
        val days = (0L..6L).map { t.toLocalDate().plusDays(it) }
        return """{
           "current":{"time":"$t","temperature_2m":12.8,"weather_code":0,"is_day":${if (night) 0 else 1},
             "relative_humidity_2m":57,"apparent_temperature":12.1,"wind_speed_10m":8,"pressure_msl":1012.3},
           "hourly":{"time":[${hours.joinToString { "\"$it\"" }}],"temperature_2m":${hours.map { 10 + it.hour % 6 }},
             "weather_code":${hours.map { it.hour % 4 }},"is_day":${hours.map { if (it.hour in 6..17) 1 else 0 }},
             "precipitation_probability":${hours.map { if (it.hour % 4 > 1) it.hour else 0 }}},
           "daily":{"time":[${days.joinToString { "\"$it\"" }}],"weather_code":[0,1,2,61,3,0,2],
             "temperature_2m_min":[6,8,8,9,5,6,7],"temperature_2m_max":[17,18,15,14,14,17,19],
             "precipitation_probability_max":[5,0,10,64,40,0,12],"sunrise":["2026-12-24T06:37"],"sunset":["2026-12-24T17:06"]}
        }"""
    }

    @Test fun phone() = render("weatherPhone", false)
    @Test fun moon() = render("weatherMoon", true)
    @Test fun rain() = render("weatherRain", false, 63)
    @Test fun snow() = render("weatherSnow", true, 71)
    @Test @Config(qualifiers = "zh-rCN-w1120dp-h764dp-land-night-mdpi")
    fun tablet() = render("weatherTablet", true)

    private fun render(name: String, night: Boolean, code: Int = 0) {
        val lab = Checks()
        val data = WeatherForecast.parse(fixture(night).replaceFirst("\"weather_code\":0", "\"weather_code\":$code"), city, System.currentTimeMillis())
        lab.render(name, after = { activity ->
            lab.waitUntil(activity) { all ->
                val labels = all.mapNotNull { it.config.getOrElseNullable(SemanticsProperties.Text) { null }?.firstOrNull()?.text }
                "杭州" in labels && "七日预报" in labels && "逐小时预报" in labels && "13°" in labels
            }
        }) { WeatherPage(city, data, null, false, false, {}, {}, {}) }
    }
    @Test fun refreshAndCityRace() = runBlocking {
        WeatherRepository.choose(app, city)
        val value = WeatherRepository.forecast(app, city, false) { url ->
            assertEquals("7", url.queryParameter("forecast_days"))
            assertEquals("auto", url.queryParameter("timezone"))
            fixture(true)
        }
        assertEquals(value?.current, WeatherRepository.cached(app, city))
        assertEquals(24, value?.hours?.size)
        assertEquals(value, WeatherRepository.forecast(app, city, false) { error("cache miss") })
        assertTrue(runCatching { WeatherRepository.forecast(app, city, true) { "bad" } }.isFailure)
        assertEquals(value, WeatherRepository.cachedForecast(app, city))
        val other = WeatherCity("厦门", "", 24.5, 118.0)
        val late = WeatherRepository.forecast(app, city, true) {
            WeatherRepository.choose(app, other)
            fixture(false)
        }
        assertNull(late)
        assertNull(WeatherRepository.cachedForecast(app, other))
        assertNull(WeatherRepository.cachedForecast(app, city))
        assertNull(WeatherRepository.cached(app, city))
    }
    private fun track(source: MusicSource) = MusicTrack(
        MusicResourceId(source, "654321"), "测试记录", listOf(MusicArtistRef(name = "示例")), durationMs = 123000L
    )
    @Test fun savingRenamedSongReplacesOldMetadata() = runBlocking {
        MeloXUnifiedFavorites.initialize(app, emptySet())
        val original = track(MusicSource.Local)
        val renamed = original.copy(title = "新标题")
        MeloXUnifiedFavorites.set(app, original, true)
        MeloXUnifiedFavorites.set(app, renamed, true)
        assertEquals(renamed.title, MeloXUnifiedFavorites.tracks(app).single().title)
        assertTrue(MeloXUnifiedFavorites.contains(app, renamed))
    }
    @Test fun syncedUnifiedAcrossSourceAndCollectors() = runBlocking {
        withTimeout(9000) {
            MeloXUnifiedFavorites.initialize(app, emptySet())
            val observers = listOf(MusicSource.Netease, MusicSource.QQMusic, MusicSource.Spotify, MusicSource.Local)
                .map { PlaybackFavorites.observe(app, track(it)).stateIn(this) }
            try {
                assertTrue(observers.all { it.value == false })
                PlaybackFavorites.set(app, track(MusicSource.Spotify), true)
                observers.forEach { it.first { liked -> liked == true } }
                assertTrue(observers.all { it.value == true })
                PlaybackFavorites.set(app, track(MusicSource.Local), false)
                observers.forEach { it.first { liked -> liked == false } }
                assertTrue(MeloXUnifiedFavorites.tracks(app).isEmpty())
            } finally { coroutineContext.cancelChildren() }
        }
    }
    @Test fun deviceOnlyIsScopedAndDoesNotEnableUnifiedOrMergeSameTitles() = runBlocking {
        val a = track(MusicSource.Kuwo)
        val b = track(MusicSource.Kugou)
        assertTrue(PlaybackFavorites.deviceOnly(app, a.id))
        assertTrue(PlaybackFavorites.deviceOnly(app, b.id))
        assertFalse(PlaybackFavorites.deviceOnly(app, track(MusicSource.Spotify).id))
        PlaybackFavorites.set(app, a, true)
        assertTrue(PlaybackFavorites.observe(app, a).first() == true)
        assertEquals(false, PlaybackFavorites.cached(app, b))
        assertFalse(MeloXUnifiedFavorites.enabled(app))
        assertEquals("本机收藏", MeloXUnifiedFavorites.playlistSummary(app)?.title)
        PlaybackFavorites.set(app, a, false)
        assertNull(MeloXUnifiedFavorites.playlistSummary(app))
    }

    private class DelayedProvider : FavoriteStateCapability {
        val entered = CompletableDeferred<Unit>()
        val result = CompletableDeferred<Boolean>()
        override suspend fun isFavorite(track: MusicTrack): Boolean { entered.complete(Unit); return result.await() }
        override suspend fun setFavorite(track: MusicTrack, favorite: Boolean) { error("no cloud writes") }
    }

    @Test fun delayedReadCannotUndoNewerEdit() = runBlocking {
        val song = track(MusicSource.Spotify)
        val provider = DelayedProvider()
        withTimeout(7000) {
            val read = async { PlaybackFavorites.resolve(app, song, provider) }
            provider.entered.await()
            PlaybackFavorites.confirm(song.id, true, PlaybackFavorites.owner(app, song.id))
            provider.result.complete(false)
            assertTrue(read.await())
            assertEquals(true, PlaybackFavorites.cached(app, song))
        }
    }

    @Test fun anotherAccountCannotInheritOldRead() = runBlocking {
        val song = track(MusicSource.Jellyfin)
        val provider = DelayedProvider()
        withTimeout(7000) {
            val read = async { runCatching { PlaybackFavorites.resolve(app, song, provider) } }
            provider.entered.await()
            ProviderAccountChanges.changed(MusicSource.Jellyfin)
            provider.result.complete(true)
            assertTrue(read.await().isFailure)
            assertNull(PlaybackFavorites.cached(app, song))
        }
    }

    @Test fun localWriteSurvivesGenerationChange() = runBlocking {
        val song = track(MusicSource.Local)
        val repository = LocalMusicRepository(app)
        repository.replaceTracks(listOf(LocalTrackRecord("654321", "content://test/fake", "test.flac", song.title,
            "示例", "", 123000L, null, 0L, 0L)))
        withTimeout(9000) {
            val a = PlaybackFavorites.observe(app, song).stateIn(this)
            val b = PlaybackFavorites.observe(app, song).stateIn(this)
            try {
                a.first { it == false }
                PlaybackFavorites.set(app, song, true)
                b.first { it == true }
                assertEquals(true, PlaybackFavorites.cached(app, song))
                repository.setFavorite("654321", false)
                a.first { it == false }
                b.first { it == false }
                assertEquals(false, PlaybackFavorites.cached(app, song))
            } finally { coroutineContext.cancelChildren() }
        }
    }
}
