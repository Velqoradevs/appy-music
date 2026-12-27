package com.halo.music.account

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.halo.music.HaloApp

/** Spotify's own sign-in page. What is typed goes to Spotify; the app only takes the session once the player is showing. */
class SpotifyLoginActivity : ComponentActivity() {
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val host = TextView(this).apply { gravity = Gravity.CENTER; setTextColor(Color.GRAY); textSize = 12f }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply { text = "Cancel"; textSize = 16f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; setPadding(pad, pad, pad, pad); setOnClickListener { finish() } })
            addView(host, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = pad * 5 })
        }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // The phone's own browser, without the mark that makes Spotify offer its app instead.
            settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(Regex("Version/\\S+ "), "")
            setBackgroundColor(Color.parseColor("#121212"))
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val name = request.url.host?.lowercase().orEmpty()
                    return request.url.scheme != "https" || HOSTS.none { name == it || name.endsWith(".$it") }
                }
                override fun onPageStarted(view: WebView, url: String?, icon: android.graphics.Bitmap?) { host.text = android.net.Uri.parse(url.orEmpty()).host.orEmpty() }
                override fun onPageFinished(view: WebView, url: String?) { take() }
                override fun doUpdateVisitedHistory(view: WebView, url: String?, again: Boolean) { take() }
            }
            loadUrl("https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F")
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            addView(bar)
            addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val edges = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom)
            insets
        }
        setContentView(root)
        onBackPressedDispatcher.addCallback(this) { if (web.canGoBack()) web.goBack() else finish() }
    }

    /**
     * Spotify's player says "Playback disabled" inside an app, and never finishes loading. Its sign-in is
     * already done by then, so the page is not waited for: the session is looked for all along.
     */
    private fun take() {
        if (isFinishing || isDestroyed) return
        val cookies = CookieManager.getInstance()
        val session = listOf(SpotifyWeb.PLAYER, "https://accounts.spotify.com").firstNotNullOfOrNull { SpotifyWeb.sessionIn(cookies.getCookie(it)) } ?: return
        HaloApp.get().spotifyWeb.signIn(session)
        Toast.makeText(this, "Signed in to Spotify", Toast.LENGTH_SHORT).show()
        finish()
    }
    private val look = object : Runnable { override fun run() { take(); if (!isFinishing) web.postDelayed(this, 800) } }
    override fun onStart() { super.onStart(); web.postDelayed(look, 800) }
    override fun onStop() { web.removeCallbacks(look); super.onStop() }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    private companion object { val HOSTS = listOf("spotify.com", "scdn.co", "google.com", "gstatic.com", "facebook.com", "apple.com") }
}
