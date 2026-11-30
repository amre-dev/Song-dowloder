package com.spiderstudio.songs

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.webkit.CookieManager
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * جلسات تسجيل الدخول لمواقع التواصل (كوكيز). بتنحفظ مشفّرة (AES-GCM بمفتاح Android Keystore)،
 * وبتنفك بملف مؤقت بس وقت تشغيل yt-dlp وبعدها بينحذف. كلمة السر ما بتمرّ على التطبيق أبداً.
 */
object Cookies {

    class Site(val key: String, val label: String, val loginUrl: String, val urls: List<String>, val domains: List<String>)

    val SITES = listOf(
        Site("instagram", "Instagram", "https://www.instagram.com/accounts/login/",
            listOf("https://www.instagram.com/", "https://i.instagram.com/"), listOf(".instagram.com", ".instagram.com")),
        Site("facebook", "Facebook", "https://m.facebook.com/login/",
            listOf("https://www.facebook.com/", "https://m.facebook.com/"), listOf(".facebook.com", ".facebook.com")),
        Site("x", "X (Twitter)", "https://x.com/i/flow/login",
            listOf("https://x.com/", "https://twitter.com/"), listOf(".x.com", ".twitter.com")),
    )

    /** أي موقع تسجيل دخول بيخص هالرابط؟ */
    fun siteFor(url: String): Site? {
        val h = try { java.net.URI(url).host?.lowercase() ?: "" } catch (e: Exception) { "" }
        return when {
            h.endsWith("instagram.com") -> SITES[0]
            h.endsWith("facebook.com") || h == "fb.watch" || h.endsWith("fb.com") -> SITES[1]
            h == "x.com" || h.endsWith(".x.com") || h.endsWith("twitter.com") || h == "t.co" -> SITES[2]
            else -> null
        }
    }

    // ---------- تشفير ----------

    private const val ALIAS = "amrtune_sessions"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return c.iv + c.doFinal(plain)
    }

    private fun decrypt(data: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data.copyOfRange(0, 12)))
        return c.doFinal(data, 12, data.size - 12)
    }

    // ---------- التخزين ----------

    private fun dir(ctx: Context) = File(ctx.filesDir, "sessions").apply { mkdirs() }
    private fun fileOf(ctx: Context, site: Site) = File(dir(ctx), "${site.key}.enc")

    /** يحفظ كوكيز الموقع من الـ WebView (مشفّرة). بيرجّع عدد الكوكيز المحفوظة. */
    fun save(ctx: Context, site: Site): Int {
        val cm = CookieManager.getInstance()
        cm.flush()
        val expiry = System.currentTimeMillis() / 1000 + 180L * 24 * 3600
        val lines = ArrayList<String>()
        for ((i, url) in site.urls.withIndex()) {
            val raw = cm.getCookie(url) ?: continue
            val domain = site.domains.getOrElse(i) { site.domains.last() }
            for (part in raw.split(";")) {
                val kv = part.trim()
                val eq = kv.indexOf('=')
                if (eq <= 0) continue
                lines.add("$domain\tTRUE\t/\tTRUE\t$expiry\t${kv.substring(0, eq)}\t${kv.substring(eq + 1)}")
            }
        }
        val f = fileOf(ctx, site)
        if (lines.isEmpty()) {
            f.delete()
        } else {
            f.writeBytes(encrypt((lines.joinToString("\n") + "\n").toByteArray()))
        }
        return lines.size
    }

    fun isLoggedIn(ctx: Context, site: Site): Boolean = fileOf(ctx, site).exists()

    /** ملف كوكيز مؤقت (نصي) لـ yt-dlp. على المستدعي يحذفه بعد الاستعمال. */
    fun tempFile(ctx: Context, site: Site): File? {
        val f = fileOf(ctx, site)
        if (!f.exists()) return null
        return try {
            val text = String(decrypt(f.readBytes()))
            File(ctx.cacheDir, "ck_${site.key}_${System.nanoTime()}.txt").apply {
                writeText("# Netscape HTTP Cookie File\n$text")
            }
        } catch (e: Exception) {
            f.delete()      // مفتاح أو ملف تالف: نمسح ونطلب تسجيل دخول جديد
            null
        }
    }

    fun logout(ctx: Context, site: Site) {
        fileOf(ctx, site).delete()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }
}
