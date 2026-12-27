package com.lladlam.melox.core.provider.qqmusic

import com.lladlam.melox.core.music.model.MusicSource
import com.lladlam.melox.core.music.model.MusicTrack
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

internal const val QQ_LIKED_DIRECTORY_ID = 201
internal fun qqFavoriteWriteMethod(favorite: Boolean): String =
    if (favorite) "AddSonglist" else "DelSonglist"

internal fun qqMusicLoginType(musicKey: String): Int =
    if (musicKey.startsWith("W_X")) 1 else 2

/** Authenticated QQ Music "我喜欢" writer. */
class QQMusicFavoriteClient(
    private val sessionProvider: () -> QQMusicSession,
    private val httpClient: OkHttpClient = com.lladlam.melox.core.network.MeloXHttpClient.shared,
) {
    internal data class SongWriteRef(val songId: Long)

    // The legacy endpoint mutates a playlist even though it uses GET.
    private val writer by lazy {
        httpClient.newBuilder().retryOnConnectionFailure(false).followRedirects(false).cache(null).build()
    }

    suspend fun setFavorite(
        track: MusicTrack,
        favorite: Boolean,
        expectedUin: String? = null,
        revision: Long = QQMusicSessionStore.accountRevision.value,
    ) = withContext(Dispatchers.IO) {
        require(track.id.source == MusicSource.QQMusic) { "QQMusicFavoriteClient only accepts QQ Music tracks" }
        val uin = expectedUin ?: sessionProvider().uin
        fun currentSession(): QQMusicSession {
            val session = sessionProvider()
            if (!session.isLoggedIn) throw IOException("请先登录 QQ音乐账号")
            if (session.uin != uin || revision != QQMusicSessionStore.accountRevision.value) {
                throw IOException("QQ 音乐账号已变更，请重试")
            }
            return session
        }
        val session = currentSession()

        val songMid = track.id.value
        val metadata = track.providerMetadata as? com.lladlam.melox.core.music.model.ProviderTrackMetadata.QQMusic
        val song = metadata?.takeIf { it.songMid == songMid }?.numericSongId
            ?.takeIf { it > 0L }?.let(::SongWriteRef)
            ?: resolveWriteRef(songMid, session)
        fun write(web: Boolean) {
            val data = postMusicu(currentSession(), "music.musicasset.PlaylistDetailWrite",
                qqFavoriteWriteMethod(favorite), buildWriteParam(song), web)
            checkWriteStatus(data)
        }
        // Only retry a definite rejection. A timeout may have happened after the write.
        try {
            write(false)
        } catch (failure: Rejected) {
            if (failure.code == 80105) {
                try {
                    write(true)
                    currentSession()
                    return@withContext
                } catch (_: Rejected) {
                    // Older accounts can still use the legacy endpoint.
                }
            }
            val latest = currentSession()
            try {
                legacySetFavorite(latest, songMid, song, favorite)
            } catch (e: IOException) {
                throw IOException("QQ 音乐未确认收藏状态（${failure.code}），请刷新收藏或重新登录后重试", e)
            }
        }
        currentSession()
        Unit
    }

    private class Rejected(val code: Int) : IOException("QQ 音乐请求被拒绝（$code）")

    private fun resolveWriteRef(songMid: String, session: QQMusicSession): SongWriteRef {
        val appResult = runCatching {
            val data = postMusicu(
                session = session,
                module = "music.trackInfo.UniformRuleCtrl",
                method = "CgiGetTrackInfo",
                param = JSONObject()
                    .put("ctx", 0)
                    .put("client", 1)
                    .put("types", JSONArray().put(0))
                    .put("modify_stamp", JSONArray().put(0))
                    .put("mids", JSONArray().put(songMid)),
            )
            parseWriteRef(data, songMid)
        }.getOrNull()
        if (appResult != null) return appResult

        return resolveWebSongRef(songMid, session)
            ?: throw IOException("QQ音乐无法解析歌曲收藏标识")
    }

    private fun resolveWebSongRef(songMid: String, session: QQMusicSession): SongWriteRef? {
        val url = "https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg".toHttpUrl()
            .newBuilder()
            .addQueryParameter("songmid", songMid)
            .addQueryParameter("tpl", "yqq_song_detail")
            .addQueryParameter("format", "json")
            .addQueryParameter("g_tk", hash33(session.musicKey).toString())
            .addQueryParameter("loginUin", session.uin)
            .addQueryParameter("hostUin", "0")
            .addQueryParameter("outCharset", "utf8")
            .addQueryParameter("notice", "0")
            .addQueryParameter("platform", "yqq")
            .addQueryParameter("needNewCode", "0")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DesktopUserAgent)
            .header("Referer", "https://y.qq.com/")
            .header("Cookie", session.cookie)
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val root = runCatching { JSONObject(response.body.string()) }.getOrNull() ?: return null
            val tracks = root.optJSONArray("data") ?: return null
            return matchingTrack(tracks, songMid)
        }
    }

    internal fun buildWriteParam(song: SongWriteRef): JSONObject = JSONObject()
        .put("dirId", QQ_LIKED_DIRECTORY_ID)
        .put(
            "v_songInfo",
            JSONArray().put(
                JSONObject()
                    .put("songId", song.songId)
                    // Directory entries use the playlist song type, not the catalog track type.
                    .put("songType", 13),
            ),
        )

    internal fun parseWriteRef(data: JSONObject, expectedMid: String): SongWriteRef? {
        val tracks = findArray(data, "tracks", "track_list", "songlist") ?: return null
        return matchingTrack(tracks, expectedMid)
    }

    private fun matchingTrack(tracks: JSONArray, expectedMid: String): SongWriteRef? {
        for (index in 0 until tracks.length()) {
            val item = tracks.optJSONObject(index) ?: continue
            val mid = firstString(item, "mid", "songmid", "songMid")
            // Some single-track replies omit mid. A multi-row reply must positively match.
            if (mid.isBlank() && tracks.length() > 1) continue
            if (mid.isNotBlank() && mid != expectedMid) continue
            val id = firstLong(item, "id", "songid", "songId")
            if (id > 0L) return SongWriteRef(id)
        }
        return null
    }

    private fun postMusicu(
        session: QQMusicSession,
        module: String,
        method: String,
        param: JSONObject,
        web: Boolean = false,
    ): JSONObject {
        val payload = JSONObject()
            .put(
                "comm",
                JSONObject()
                    .put("ct", AndroidClientType)
                    .put("cv", AndroidClientVersion)
                    .put("v", AndroidClientVersion)
                    .put("chid", "10003505")
                    .put("qq", session.uin)
                    .put("authst", session.musicKey)
                    .put("tmeAppID", "qqmusic")
                    .put("tmeLoginType", qqMusicLoginType(session.musicKey)),
            )
            .put(
                "req_0",
                JSONObject()
                    .put("module", module)
                    .put("method", method)
                    .put("param", param),
            )

        if (web) payload.put("comm", JSONObject()
            .put("ct", 20).put("cv", 4747474).put("uin", session.uin)
            .put("platform", "yqq.json").put("format", "json")
            .put("g_tk", hash33(session.musicKey)).put("authst", session.musicKey))
        val payloadStr = payload.toString()
        val endpoint = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        val url = if (web) endpoint else "$endpoint?sign=${QQMusicSigner.zzcSign(payloadStr)}"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", if (web) DesktopUserAgent else "QQMusic $AndroidClientVersion(android 15)")
            .apply { if (web) header("Referer", "https://y.qq.com/").header("Origin", "https://y.qq.com") }
            .header(com.lladlam.melox.core.network.RetryInterceptor.NO_RETRY_HEADER, "true")
            .apply { if (session.cookie.isNotBlank()) header("Cookie", session.cookie) }
            .post(payloadStr.toRequestBody(JsonMediaType))
            .build()

        val client = if (module == "music.musicasset.PlaylistDetailWrite") writer else httpClient
        client.newCall(request).execute().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) throw IOException("QQ音乐账号写入请求失败：HTTP ${response.code}")
            if (body.isBlank()) throw IOException("QQ音乐账号写入返回空响应")
            val root = runCatching { JSONObject(body) }
                .getOrElse { throw IOException("QQ音乐账号写入返回无法解析的数据", it) }
            checkEnvelope(root, required = false)
            val req = root.optJSONObject("req_0") ?: throw IOException("QQ 音乐未确认请求")
            checkEnvelope(req, required = true)
            return req.optJSONObject("data") ?: throw IOException("QQ 音乐响应缺少结果，请刷新收藏确认")
        }
    }

    private fun checkEnvelope(obj: JSONObject, required: Boolean) {
        if (required && !obj.has("code")) throw IOException("QQ 音乐响应缺少状态")
        for (key in statusKeys) {
            if (!obj.has(key)) continue
            val code = obj.opt(key)?.toString()?.trim()?.toIntOrNull()
                ?: throw IOException("QQ 音乐响应状态无效，请刷新收藏确认")
            // The credential interceptor already handled explicit login rejection.
            if (code == 1000 || code == 2001) throw IOException("请重新登录 QQ 音乐后再收藏")
            if (code != 0) throw Rejected(code)
        }
    }

    // A successful envelope can still contain a per-song rejection.
    private fun checkWriteStatus(value: Any?) {
        when (value) {
            is JSONObject -> {
                checkEnvelope(value, required = false)
                value.keys().forEach { checkWriteStatus(value.opt(it)) }
            }
            is JSONArray -> for (i in 0 until value.length()) checkWriteStatus(value.opt(i))
        }
    }

    private fun legacySetFavorite(
        session: QQMusicSession,
        songMid: String,
        song: SongWriteRef,
        favorite: Boolean,
    ) {
        val gtk = hash33(session.musicKey).toString()
        val builder = if (favorite) {
            "https://c.y.qq.com/splcloud/fcgi-bin/fcg_music_add2songdir.fcg".toHttpUrl()
                .newBuilder()
                .addQueryParameter("g_tk", gtk)
                .addQueryParameter("midlist", songMid)
                .addQueryParameter("typelist", "13")
                .addQueryParameter("dirid", QQ_LIKED_DIRECTORY_ID.toString())
                .addQueryParameter("addtype", "")
                .addQueryParameter("sender", "4")
                .addQueryParameter("formsender", "4")
                .addQueryParameter("r2", "0")
                .addQueryParameter("r3", "1")
                .addQueryParameter("utf8", "1")
        } else {
            "https://c.y.qq.com/qzone/fcg-bin/fcg_music_delbatchsong.fcg".toHttpUrl()
                .newBuilder()
                .addQueryParameter("g_tk", gtk)
                .addQueryParameter("loginUin", session.uin)
                .addQueryParameter("hostUin", "0")
                .addQueryParameter("format", "json")
                .addQueryParameter("inCharset", "utf8")
                .addQueryParameter("outCharset", "utf-8")
                .addQueryParameter("notice", "0")
                .addQueryParameter("platform", "yqq.post")
                .addQueryParameter("needNewCode", "0")
                .addQueryParameter("uin", session.uin)
                .addQueryParameter("dirid", QQ_LIKED_DIRECTORY_ID.toString())
                .addQueryParameter("ids", song.songId.toString())
                .addQueryParameter("source", "103")
                .addQueryParameter("types", "3")
                .addQueryParameter("formsender", "4")
                .addQueryParameter("flag", "2")
                .addQueryParameter("utf8", "1")
                .addQueryParameter("from", "3")
        }
        val request = Request.Builder()
            .url(builder.build())
            .header("User-Agent", DesktopUserAgent)
            .header("Referer", "https://y.qq.com/n/yqq/playlist")
            .header(com.lladlam.melox.core.network.RetryInterceptor.NO_RETRY_HEADER, "true")
            .header("Cookie", session.cookie)
            .get()
            .build()
        writer.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("QQ音乐 Web 收藏请求失败：HTTP ${response.code}")
            val body = response.body.string().trim()
            if (body.isBlank()) throw IOException("QQ音乐 Web 收藏返回空响应")
            val json = runCatching { JSONObject(stripJsonp(body)) }
                .getOrElse { throw IOException("QQ音乐 Web 收藏响应无法解析", it) }
            if (statusKeys.none(json::has)) throw IOException("QQ 音乐未确认收藏结果")
            checkWriteStatus(json)
        }
    }

    private fun stripJsonp(value: String): String {
        val trimmed = value.trim()
        if (trimmed.startsWith('{')) return trimmed
        val first = trimmed.indexOf('{')
        val last = trimmed.lastIndexOf('}')
        if (first >= 0 && last > first) return trimmed.substring(first, last + 1)
        throw IOException("QQ音乐返回无法解析的数据")
    }

    private fun hash33(value: String): Int {
        var hash = 5381L
        value.forEach { char -> hash += (hash shl 5) + char.code }
        return (hash and 0x7fffffffL).toInt()
    }

    private fun findArray(value: Any?, vararg keys: String): JSONArray? = when (value) {
        is JSONObject -> {
            keys.asSequence().mapNotNull(value::optJSONArray).firstOrNull()
                ?: value.keys().asSequence().mapNotNull { key -> findArray(value.opt(key), *keys) }.firstOrNull()
        }
        is JSONArray -> (0 until value.length()).asSequence().mapNotNull { index -> findArray(value.opt(index), *keys) }.firstOrNull()
        else -> null
    }

    private fun firstString(value: JSONObject, vararg keys: String): String =
        keys.asSequence().map(value::optString).firstOrNull(String::isNotBlank).orEmpty()

    private fun firstLong(value: JSONObject, vararg keys: String): Long =
        keys.asSequence().mapNotNull { key ->
            when (val raw = value.opt(key)) {
                is Number -> raw.toLong()
                is String -> raw.toLongOrNull()
                else -> null
            }
        }.firstOrNull() ?: -1L

    private companion object {
        val statusKeys = listOf("code", "retCode", "retcode")
        const val AndroidClientType = 11
        const val AndroidClientVersion = 14_090_008
        val JsonMediaType = "application/json; charset=utf-8".toMediaType()
        const val DesktopUserAgent =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    }
}
