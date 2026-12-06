package com.example.c001apk.util

import com.example.c001apk.constant.Constants.APP_ID
import com.example.c001apk.constant.Constants.CHANNEL
import com.example.c001apk.constant.Constants.DARK_MODE
import com.example.c001apk.constant.Constants.LOCALE
import com.example.c001apk.constant.Constants.MODE
import com.example.c001apk.constant.Constants.REQUEST_WITH
import com.example.c001apk.util.CookieUtil.SESSID
import com.example.c001apk.util.TokenDeviceUtils.getTokenV2
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

object AddCookiesInterceptor : Interceptor {

    private const val REPLY_VERSION_NAME = "16.6.4"
    private const val REPLY_VERSION_CODE = 2609291L
    private const val REPLY_API_VERSION = 16
    private val coolMarketAgent = Regex("""\+CoolMarket/\S+""")

    @Throws(IOException::class)
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val isCoolapkApi = original.url.host in setOf("api.coolapk.com", "api2.coolapk.com")
        if (isCoolapkApi && !SzlmProtocol.isValidId(PrefManager.SZLMID)) {
            SzlmProtocol.ensureValidId(forceRefresh = false)
        }

        val request = buildRequest(original)
        val response = chain.proceed(request)

        if (isCoolapkApi && isCaptchaSensitivePath(original.url.encodedPath)) {
            val preview = runCatching { response.peekBody(4096).string() }.getOrNull().orEmpty()
            if (preview.contains("err_request_captcha_v2")) {
                if (SzlmProtocol.ensureValidId(forceRefresh = true)) {
                    response.close()
                    return chain.proceed(buildRequest(original))
                }
            }
        }
        return response
    }

    private fun isCaptchaSensitivePath(path: String): Boolean {
        return path == "/v6/feed/replyList" ||
            path == "/v6/feed/reply" ||
            path == "/v6/feed/detail"
    }

    private fun buildRequest(original: Request): Request {
        val builder: Request.Builder = original.newBuilder()
        val deviceCode = TokenDeviceUtils.getLastingDeviceCode()
        val token = deviceCode.getTokenV2()
        builder.apply {
            header("User-Agent", PrefManager.USER_AGENT)
            header("X-Requested-With", REQUEST_WITH)
            header("X-Sdk-Int", PrefManager.SDK_INT)
            header("X-Sdk-Locale", LOCALE)
            header("X-App-Id", APP_ID)
            header("X-App-Token", token)
            header("X-App-Version", PrefManager.VERSION_NAME)
            header("X-App-Code", PrefManager.VERSION_CODE)
            header("X-Api-Version", PrefManager.API_VERSION)
            header("X-App-Device", deviceCode)
            header("X-Dark-Mode", DARK_MODE)
            header("X-App-Channel", CHANNEL)
            header("X-App-Mode", MODE)
            header("X-App-Supported", PrefManager.VERSION_CODE)
            header("Content-Type", "application/x-www-form-urlencoded")
            header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7")
            if (PrefManager.isLogin)
                header(
                    "Cookie",
                    "uid=${PrefManager.uid}; username=${PrefManager.username}; token=${PrefManager.token}"
                )
            else header("Cookie", SESSID)
        }
        return builder.build().withFeedApiCompatibility()
    }

    private fun Request.withFeedApiCompatibility(): Request {
        if (url.host !in setOf("api.coolapk.com", "api2.coolapk.com")) return this
        val isReplyApi = url.encodedPath == "/v6/feed/replyList" || url.encodedPath == "/v6/feed/reply"
        val isPrivateFeed = method == "POST" && url.encodedPath == "/v6/feed/createFeed" &&
            (body as? FormBody)?.let { form ->
                (0 until form.size).any { form.name(it) == "publish_status" && form.value(it) == "1" }
            } == true
        if (!isReplyApi && !isPrivateFeed) return this

        return newBuilder().apply {
            if ((header("X-App-Code")?.toLongOrNull() ?: 0L) < REPLY_VERSION_CODE) {
                header("X-App-Version", REPLY_VERSION_NAME)
                header("X-App-Code", REPLY_VERSION_CODE.toString())
                header("X-App-Supported", REPLY_VERSION_CODE.toString())

                val agent = header("User-Agent").orEmpty()
                val appAgent = "+CoolMarket/$REPLY_VERSION_NAME-$REPLY_VERSION_CODE-$MODE"
                header(
                    "User-Agent",
                    if (coolMarketAgent.containsMatchIn(agent)) {
                        coolMarketAgent.replace(agent, appAgent)
                    } else {
                        "$agent $appAgent".trim()
                    }
                )
            }
            if ((header("X-Api-Version")?.toIntOrNull() ?: 0) < REPLY_API_VERSION) {
                header("X-Api-Version", REPLY_API_VERSION.toString())
            }
        }.build()
    }
}
