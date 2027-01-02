package com.prasadchamod.aviator

import android.annotation.SuppressLint
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import java.security.MessageDigest

class ThirdPartyVerifierActivity : ComponentActivity() {
    private var verifierWebView: WebView? = null
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val webView = WebView(this)
        verifierWebView = webView
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = false
        webView.settings.allowFileAccess = true
        webView.settings.allowContentAccess = false
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = true
        }
        webView.addJavascriptInterface(VerifierBridge(), "Android")
        setContentView(webView)
        webView.loadUrl("file:///android_asset/aviator-verifier/index.html")
    }

    private class VerifierBridge {
        @JavascriptInterface
        fun sha512(input: String): String {
            val digest = MessageDigest.getInstance("SHA-512").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }

    override fun onDestroy() {
        verifierWebView?.apply {
            removeJavascriptInterface("Android")
            stopLoading()
            destroy()
        }
        verifierWebView = null
        super.onDestroy()
    }
}
