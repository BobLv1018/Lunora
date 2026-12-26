package com.lladlam.melox.core.provider.qqmusic

import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QQMusicPhoneAuthClientTest {
    @Test
    fun sendPayloadMatchesReferenceContract() {
        val payload = buildQQMusicSendCodePayload("13800138000", uid = "123", sid = "abc")
        val comm = payload.getJSONObject("comm")
        val req = payload.getJSONObject("req_0")
        val param = req.getJSONObject("param")

        // comm 逐字段对齐参考实现（拾音 AndroidLoginApi.comm()，完整反编译后精确还原）。
        assertEquals("11", comm.getString("ct"))
        assertEquals("9000", comm.getString("cv"))
        // ★ v 与 cv 使用登录专属版本号 "9000"（避免 20276 风控），chid 为渠道号 "10003505"。
        assertEquals("9000", comm.getString("v"))
        assertEquals("10003505", comm.getString("chid"))
        assertEquals("qqmusic", comm.getString("tmeAppID"))
        // ★ traceid 前缀是 "10002_"，后面跟 guid + "_" + 秒级时间戳。
        assertTrue(comm.getString("traceid").startsWith("10002_"))
        assertTrue(comm.getString("traceid").contains("_"))
        assertTrue(comm.has("os_ver"))
        assertTrue(comm.has("phonetype"))

        // 会话在 comm，模块用 req_0 包裹。
        assertEquals("123", comm.getString("uid"))
        assertEquals("abc", comm.getString("sid"))
        assertEquals(3, comm.getInt("tmeLoginMethod"))
        assertEquals("music.login.LoginServer", req.getString("module"))
        assertEquals("SendPhoneAuthCode", req.getString("method"))
        assertEquals("qqmusic", param.getString("tmeAppid"))
        assertEquals("13800138000", param.getString("phoneNo"))
        assertFalse(param.has("uid"))
    }

    @Test
    fun getSessionPayloadUsesSessionModuleAndReq0Envelope() {
        val payload = buildQQMusicGetSessionPayload(caller = 2)
        val req = payload.getJSONObject("req_0")
        val param = req.getJSONObject("param")

        assertEquals("music.getSession.session", req.getString("module"))
        assertEquals("GetSession", req.getString("method"))
        assertEquals("", param.getString("uid"))
        assertEquals(0, param.getInt("vkey"))
        assertEquals(2, param.getInt("caller"))
    }

    @Test
    fun loginPayloadMatchesReferenceContract() {
        val payload = buildQQMusicPhoneLoginPayload("13800138000", "123456", uid = "123", sid = "abc")
        val comm = payload.getJSONObject("comm")
        val param = payload.getJSONObject("req_0").getJSONObject("param")

        assertEquals("Login", payload.getJSONObject("req_0").getString("method"))
        assertEquals("123456", param.getString("code"))
        assertEquals("13800138000", param.getString("phoneNo"))
        assertEquals("qqmusic", param.getString("tmeAppid"))
        // ★ loginMode 是整数 1，areaCode 是独立字符串 "86"。
        assertEquals(1, param.getInt("loginMode"))
        assertEquals("86", param.getString("areaCode"))
        assertEquals(3, comm.getInt("tmeLoginMethod"))
        assertEquals(0, comm.getInt("tmeLoginType"))
        assertEquals("20090008", comm.getString("cv"))
        assertEquals("20090008", comm.getString("v"))
    }

    @Test
    fun userAgentMatchesOfficialClientShape() {
        assertTrue(qqMusicUserAgent().startsWith("QQMusic 20090008(android "))
    }

    @Test
    fun zzcSignMatchesReferenceAlgorithm() {
        // 与参考实现同算法：SHA-1 → hex → 取 PART_1/PART_2 → xor SCRAMBLE → Base64
        // → 剔除 \ / + = → "zzc" + p1 + b64 + p2 → 小写。
        val sig = QQMusicSigner.zzcSign("""{"req_0":{"module":"test"}}""")
        assertTrue(sig.startsWith("zzc"))
        assertTrue(sig.none { it == '\\' || it == '/' || it == '+' || it == '=' })
        assertEquals(sig.lowercase(), sig)
        // 同一输入稳定（无随机因子）。
        assertEquals(sig, QQMusicSigner.zzcSign("""{"req_0":{"module":"test"}}"""))
    }

    @Test
    fun parsesReq0EnvelopeResponse() {
        // ★ 0.9.7 的真实回归：请求体改成 req_0 信封后，响应也是 req_0 槽，
        //   旧解析只认模块名做 key ⇒ 报「QQ音乐响应缺少登录结果」。
        val response = JSONObject(
            """{"code":0,"req_0":{"code":0,"data":{"musicid":"98765","musickey":"req0-key"}}}""",
        )
        val cookie = parseQQMusicPhoneAuthResponse(response, requireSession = true)
        assertEquals("98765", QQMusicSessionStore.parse(cookie).uin)
        assertEquals("req0-key", QQMusicSessionStore.parse(cookie).musicKey)
    }

    @Test
    fun parsesReq0EnvelopeWithNestedSessionData() {
        val response = JSONObject(
            """{"code":0,"req_0":{"code":0,"data":{"session":{"musicid":"111","musickey":"sess-key"}}}}""",
        )
        val cookie = parseQQMusicPhoneAuthResponse(response, requireSession = true)
        assertEquals("111", QQMusicSessionStore.parse(cookie).uin)
        assertEquals("sess-key", QQMusicSessionStore.parse(cookie).musicKey)
    }

    @Test
    fun parsesReq0BusinessError() {
        val error = assertThrows(IOException::class.java) {
            parseQQMusicPhoneAuthResponse(
                JSONObject("""{"code":0,"req_0":{"code":20271,"data":{}}}"""),
                requireSession = false,
            )
        }
        assertTrue(error.message.orEmpty().contains("20271"))
    }

    @Test
    fun parsesSuccessfulSessionAndLimitedCaseVariants() {
        val response = JSONObject(
            """{"CODE":0,"data":{"result":{"Music.Login.LoginServer":{"Code":0,"Data":{"MusicId":"12345","MusicKey":"key-value","refresh_Key":"refresh-value"}}}}}""",
        )

        val cookie = parseQQMusicPhoneAuthResponse(response, requireSession = true)

        assertEquals("key-value", QQMusicSessionStore.parse(cookie).musicKey)
        assertEquals("12345", QQMusicSessionStore.parse(cookie).uin)
        assertTrue(cookie.contains("refresh_key=refresh-value"))
    }

    @Test
    fun mergesSetCookieAndRemovesExpiredCookie() {
        val response = successfulResponse(JSONObject().put("str_musicid", "24680").put("musickey", "body-key"))
        val cookie = parseQQMusicPhoneAuthResponse(
            response = response,
            existingCookie = "stale=value; token=old",
            setCookieHeaders = listOf(
                "qm_keyst=cookie-key; Path=/; Secure; HttpOnly",
                "token=new; Path=/",
                "stale=; Max-Age=0; Path=/",
            ),
            requireSession = true,
        )

        assertEquals("cookie-key", QQMusicSessionStore.parse(cookie).musicKey)
        assertEquals("24680", QQMusicSessionStore.parse(cookie).uin)
        assertTrue(cookie.contains("token=new"))
        assertFalse(cookie.contains("stale="))
    }

    @Test
    fun rejectsOuterAndBusinessErrorsUsingServerMessages() {
        val outer = assertThrows(IOException::class.java) {
            parseQQMusicPhoneAuthResponse(
                JSONObject().put("code", 100).put("message", "请求无效"),
                requireSession = false,
            )
        }
        assertEquals("请求无效", outer.message)

        val business = assertThrows(IOException::class.java) {
            parseQQMusicPhoneAuthResponse(
                JSONObject().put("code", 0).put(
                    "music.login.LoginServer",
                    JSONObject().put("code", 1).put("data", JSONObject().put("errTip", "验证码错误")),
                ),
                requireSession = false,
            )
        }
        assertEquals("验证码错误", business.message)
    }

    @Test
    fun mapsErrorCodesToActionableHints() {
        val cases = mapOf(
            20271 to "20271",
            104400 to "验证码无效",
            20279 to "设备数量超限",
            20277 to "受限",
            1000 to "验证码已失效",
        )
        cases.forEach { (code, fragment) ->
            val error = assertThrows(IOException::class.java) {
                parseQQMusicPhoneAuthResponse(JSONObject().put("code", code), requireSession = false)
            }
            assertTrue("code=$code msg=${error.message}", error.message.orEmpty().contains(fragment))
        }
    }

    @Test
    fun exposesSecurityUrlOnlyOnDedicatedException() {
        val error = assertThrows(QQMusicSecurityChallengeException::class.java) {
            parseQQMusicPhoneAuthResponse(
                JSONObject().put("code", 0).put(
                    "music.login.LoginServer",
                    JSONObject().put("code", 20276).put("errMsg", "robot defense").put(
                        "data",
                        JSONObject().put("securityURL", "https://security.example.test/challenge?token=secret"),
                    ),
                ),
                requireSession = false,
            )
        }

        assertTrue(error.securityUrl.startsWith("https://security.example.test/"))
        assertFalse(error.message.orEmpty().contains("secret"))
    }

    @Test
    fun rejectsLoginWithoutMusicKey() {
        val error = assertThrows(IOException::class.java) {
            parseQQMusicPhoneAuthResponse(
                successfulResponse(JSONObject().put("musicid", 12345)),
                requireSession = true,
            )
        }

        assertTrue(error.message.orEmpty().contains("音乐密钥"))
        assertTrue(error.message.orEmpty().contains("网页登录"))
    }

    private fun successfulResponse(data: JSONObject): JSONObject = JSONObject()
        .put("code", 0)
        .put(
            "music.login.LoginServer",
            JSONObject().put("code", 0).put("data", data),
        )
}
