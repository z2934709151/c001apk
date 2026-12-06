package com.example.c001apk.ui.login

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.viewModels
import androidx.core.view.isVisible
import com.example.c001apk.R
import com.example.c001apk.constant.Constants
import com.example.c001apk.databinding.ActivityLoginBinding
import com.example.c001apk.ui.base.BaseActivity
import com.example.c001apk.ui.main.MainActivity
import com.example.c001apk.util.ActivityCollector
import com.example.c001apk.util.PrefManager
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class LoginActivity : BaseActivity<ActivityLoginBinding>() {

    companion object {
        private const val LOGIN_URL = "https://account.coolapk.com/auth/login?type=mobile"
        private const val COOLAPK_HOME_URL = "https://www.coolapk.com"
    }

    private val viewModel by viewModels<LoginViewModel>()
    private var completingLogin = false
    private var isDestroyedFlag = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setSupportActionBar(binding.toolBar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        initObserve()
        initWebView()
    }

    private fun initObserve() {
        viewModel.toastText.observe(this) { event ->
            event.getContentIfNotHandledOrReturnNull()?.let {
                Toast.makeText(this, it, Toast.LENGTH_SHORT).show()
            }
        }

        viewModel.afterLogin.observe(this) { event ->
            event.getContentIfNotHandledOrReturnNull()?.let {
                afterLogin()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebView() {
        binding.webView.settings.also {
            it.javaScriptEnabled = true
            it.blockNetworkImage = false
            it.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            it.domStorageEnabled = true
            it.setSupportZoom(true)
            it.builtInZoomControls = true
            it.displayZoomControls = false
            it.cacheMode = WebSettings.LOAD_NO_CACHE
            it.defaultTextEncodingName = "UTF-8"
            it.allowContentAccess = true
            it.useWideViewPort = true
            it.loadWithOverviewMode = true
            it.javaScriptCanOpenWindowsAutomatically = true
            it.loadsImagesAutomatically = true
            it.allowFileAccess = false
            it.userAgentString = WebSettings.getDefaultUserAgent(this)
        }

        binding.webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                finishLoginIfReady(url)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                finishLoginIfReady(url)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val requestUrl = request?.url?.toString() ?: return false
                if (finishLoginIfReady(requestUrl)) return true
                if (!requestUrl.startsWith("http://") && !requestUrl.startsWith("https://")) {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(requestUrl)))
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                    return true
                }
                return super.shouldOverrideUrlLoading(view, request)
            }
        }

        binding.webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress == 100) {
                    binding.progressBar.isVisible = false
                } else {
                    binding.progressBar.isVisible = true
                    binding.progressBar.progress = newProgress
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                super.onReceivedTitle(view, title)
                if (!title.isNullOrBlank()) {
                    binding.toolBar.title = title
                }
            }
        }

        prepareCookiesAndLoad()
    }

    private fun prepareCookiesAndLoad() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(binding.webView, true)
        cookieManager.removeAllCookies {
            if (isDestroyedFlag) return@removeAllCookies
            val baseCookies = mutableListOf(
                "displayVersion=v14",
                "forward=$COOLAPK_HOME_URL"
            )
            if (PrefManager.SZLMID.isNotBlank()) {
                baseCookies.add("DID=${PrefManager.SZLMID}")
            }
            var remaining = baseCookies.size
            baseCookies.forEach { item ->
                cookieManager.setCookie(
                    COOLAPK_HOME_URL,
                    "$item; Domain=.coolapk.com; Path=/; Secure"
                ) {
                    remaining--
                    if (remaining == 0 && !isDestroyedFlag) {
                        cookieManager.flush()
                        binding.webView.post {
                            if (!isDestroyedFlag) {
                                binding.webView.loadUrl(
                                    LOGIN_URL,
                                    mutableMapOf("X-Requested-With" to Constants.APP_ID)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun finishLoginIfReady(url: String?): Boolean {
        if (completingLogin || url.isNullOrBlank() || isDestroyedFlag) return false
        val uri = Uri.parse(url)
        val host = uri.host.orEmpty()
        if (host != "www.coolapk.com" && host != "m.coolapk.com") return false

        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()
        val combinedCookie = listOfNotNull(
            cookieManager.getCookie(url),
            cookieManager.getCookie(COOLAPK_HOME_URL)
        ).joinToString("; ")

        val cookieMap = combinedCookie.split(';')
            .map { it.trim() }
            .filter { '=' in it }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }

        val uid = cookieMap["uid"]
        val username = cookieMap["username"]
        val token = cookieMap["token"]
        if (uid.isNullOrEmpty() || username.isNullOrEmpty() || token.isNullOrEmpty()) {
            return false
        }

        completingLogin = true
        PrefManager.isLogin = true
        PrefManager.uid = uid
        PrefManager.username = username
        PrefManager.token = token
        viewModel.onWebLoginSuccess(uid)
        return true
    }

    override fun onCreateOptionsMenu(menu: Menu?): Boolean {
        menu?.add(0, R.id.refresh, 0, R.string.refresh)?.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> finish()
            R.id.refresh -> binding.webView.reload()
        }
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && binding.webView.canGoBack()) {
            binding.webView.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun afterLogin() {
        ActivityCollector.recreateActivity(MainActivity::class.java.name)
        Toast.makeText(this, "登录成功", Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() {
        isDestroyedFlag = true
        try {
            binding.webView.apply {
                stopLoading()
                webChromeClient = null
                loadUrl("about:blank")
                (parent as? ViewGroup)?.removeView(this)
                removeAllViews()
                destroy()
            }
        } catch (e: Throwable) {
            e.printStackTrace()
        }
        super.onDestroy()
    }

}
