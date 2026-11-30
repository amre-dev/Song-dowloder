package com.spiderstudio.songs

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast

/** تسجيل دخول بصفحة الموقع الحقيقية. كلمة السر ما بتمرّ على التطبيق، بس الجلسة بتنحفظ مشفّرة. */
class LoginActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val site = Cookies.SITES.firstOrNull { it.key == intent.getStringExtra("site") }
        if (site == null) {
            finish()
            return
        }
        title = "تسجيل دخول: ${site.label}"

        val web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        val done = Button(this).apply {
            text = "✔ تم — احفظ الجلسة"
            setOnClickListener {
                val n = Cookies.save(this@LoginActivity, site)
                Toast.makeText(
                    this@LoginActivity,
                    if (n > 0) "تم حفظ جلسة ${site.label}" else "ما لقيت جلسة: تأكد إنك سجّلت الدخول أولاً",
                    Toast.LENGTH_LONG,
                ).show()
                if (n > 0) finish()
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(web, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(done, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        setContentView(root)
        web.loadUrl(site.loginUrl)
    }
}
