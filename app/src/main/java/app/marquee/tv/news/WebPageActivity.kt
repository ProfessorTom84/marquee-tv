package app.marquee.tv.news

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast

/**
 * A story's own web page, shown as the site serves it, for outlets whose stories Marquee doesn't read itself (the
 * New York Times). This is Android's ordinary built-in browser view and nothing more: the page loads exactly as it
 * would in any browser, sign-in and subscription included, and nothing on it is blocked or changed. Used only when
 * no browser app is installed on the TV. The remote's arrows scroll; Back goes back a page, then closes.
 */
class WebPageActivity : Activity() {
    private var web: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL)?.takeIf { it.startsWith("https://") } ?: return finish()
        val view = runCatching { WebView(this) }.getOrElse {
            Toast.makeText(this, "This TV has no web view to show the page", Toast.LENGTH_LONG).show()
            return finish()
        }
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.webViewClient = WebViewClient() // links open here rather than leaving for another app
        web = view
        setContentView(view)
        view.requestFocus()
        view.loadUrl(url)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val w = web
        if (keyCode == KeyEvent.KEYCODE_BACK && w != null && w.canGoBack()) { w.goBack(); return true }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() { web?.destroy(); web = null; super.onDestroy() }

    companion object {
        const val EXTRA_URL = "url"
        fun start(ctx: Context, url: String) =
            ctx.startActivity(Intent(ctx, WebPageActivity::class.java).putExtra(EXTRA_URL, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
