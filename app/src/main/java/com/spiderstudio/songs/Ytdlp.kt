package com.spiderstudio.songs

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * محرك مواقع التواصل (إنستغرام، فيسبوك، X…) عبر yt-dlp المضمّن.
 * يوتيوب بيضل على NewPipe. التجربة: بنحاول بدون حساب أولاً، ولو الموقع طلب دخول وفي جلسة محفوظة بنعيد فيها.
 */
object Ytdlp {

    /** الموقع بيطلب تسجيل دخول (ما في جلسة، أو الجلسة منتهية). */
    class LoginRequired(val siteKey: String, val siteLabel: String, val expired: Boolean) :
        Exception("login required: $siteLabel")

    class Failure(message: String) : Exception(message)

    private class Fmt(val height: Int, val fps: Int, val size: Long, val videoOnly: Boolean)

    private class Info(
        val key: String,
        val title: String,
        val uploader: String,
        val durationSec: Long,
        val thumb: String?,
        val fmts: List<Fmt>,
        val audioSize: Long,
    )

    private val downloadLock = Semaphore(1)
    @Volatile private var inited = false

    @Synchronized
    fun init(ctx: Context) {
        if (inited) return
        val app = ctx.applicationContext
        YoutubeDL.getInstance().init(app)
        FFmpeg.getInstance().init(app)
        inited = true
    }

    fun version(ctx: Context): String? {
        init(ctx)
        return YoutubeDL.getInstance().version(ctx.applicationContext)
    }

    /** يحدّث yt-dlp. بيرجّع (حالة التحديث، النسخة القديمة، الجديدة). */
    fun update(ctx: Context): Triple<String, String?, String?> {
        init(ctx)
        val app = ctx.applicationContext
        val old = YoutubeDL.getInstance().version(app)
        val r = YoutubeDL.getInstance().updateYoutubeDL(app)
        val now = YoutubeDL.getInstance().version(app)
        Store.markYtdlpUpdated(app)
        return Triple("$r", old, now)
    }

    fun isUnmetered(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    // ============ تنفيذ yt-dlp ============

    private fun errText(e: Throwable): String = e.message ?: e.toString()

    private fun needsLogin(msg: String): Boolean {
        val m = msg.lowercase()
        return m.contains("login required") || m.contains("log in") || m.contains("sign in") ||
            m.contains("cookies") || m.contains("requires authentication")
    }

    private fun shortError(msg: String): String {
        if (msg.contains("Unsupported URL", ignoreCase = true)) return "الرابط غير مدعوم"
        val line = msg.lines().lastOrNull { it.contains("ERROR") } ?: msg.lines().lastOrNull { it.isNotBlank() } ?: msg
        return line.trim().take(220)
    }

    private fun execOnce(
        url: String,
        pid: String,
        configure: (YoutubeDLRequest) -> Unit,
        cookies: File?,
        onProgress: ((Float) -> Unit)?,
        isCanceled: () -> Boolean,
    ): String {
        val req = YoutubeDLRequest(url)
        req.addOption("--no-playlist")
        configure(req)
        if (cookies != null) req.addOption("--cookies", cookies.absolutePath)

        val done = AtomicBoolean(false)
        val watcher = Thread {
            while (!done.get()) {
                if (isCanceled()) {
                    try { YoutubeDL.getInstance().destroyProcessById(pid) } catch (e: Throwable) { }
                    break
                }
                try { Thread.sleep(400) } catch (e: InterruptedException) { break }
            }
        }
        watcher.isDaemon = true
        watcher.start()
        try {
            val resp = YoutubeDL.getInstance().execute(req, pid) { p, _, _ -> onProgress?.invoke(p) }
            return resp.out
        } finally {
            done.set(true)
        }
    }

    /** بدون حساب أولاً. لو طلب دخول: بنعيد بجلسة الموقع المحفوظة (إن وُجدت)، وإلا LoginRequired. */
    private fun run(
        ctx: Context,
        url: String,
        pid: String,
        configure: (YoutubeDLRequest) -> Unit,
        onProgress: ((Float) -> Unit)?,
        isCanceled: () -> Boolean,
    ): String {
        try {
            return execOnce(url, pid, configure, null, onProgress, isCanceled)
        } catch (e: Throwable) {
            if (e is Engine.Canceled) throw e
            if (isCanceled()) throw Engine.Canceled()
            val msg = errText(e)
            if (!needsLogin(msg)) throw Failure(shortError(msg))
            val site = Cookies.siteFor(url) ?: throw Failure(shortError(msg))
            val cf = Cookies.tempFile(ctx, site) ?: throw LoginRequired(site.key, site.label, false)
            try {
                return execOnce(url, pid, configure, cf, onProgress, isCanceled)
            } catch (e2: Throwable) {
                if (e2 is Engine.Canceled) throw e2
                if (isCanceled()) throw Engine.Canceled()
                val m2 = errText(e2)
                if (needsLogin(m2)) throw LoginRequired(site.key, site.label, true)
                throw Failure(shortError(m2))
            } finally {
                cf.delete()
            }
        }
    }

    // ============ معلومات الرابط ============

    private fun str(j: JSONObject, name: String): String = if (j.isNull(name)) "" else j.optString(name)

    private fun parseInfo(out: String): Info {
        val line = out.lines().map { it.trim() }.lastOrNull { it.startsWith("{") }
            ?: throw Failure("ما قدرت أقرأ معلومات الرابط")
        val j = JSONObject(line)
        val extractor = str(j, "extractor_key").ifEmpty { str(j, "extractor") }.lowercase()
        val key = extractor + ":" + str(j, "id")
        val title = str(j, "title").ifEmpty { str(j, "fulltitle") }.ifEmpty { "مقطع" }
        val uploader = str(j, "uploader").ifEmpty { str(j, "channel") }
        val duration = j.optDouble("duration", 0.0).let { if (it.isNaN()) 0L else it.toLong() }
        val thumb = str(j, "thumbnail").ifEmpty { null }

        val fmts = ArrayList<Fmt>()
        var audioSize = -1L
        val arr = j.optJSONArray("formats")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val v = str(f, "vcodec")
                val a = str(f, "acodec")
                val hasVideo = v.isNotEmpty() && v != "none"
                val hasAudio = a.isNotEmpty() && a != "none"
                val fs = f.optLong("filesize", 0L)
                val fa = f.optLong("filesize_approx", 0L)
                val size = if (fs > 0) fs else if (fa > 0) fa else -1L
                if (hasVideo) {
                    val h = f.optInt("height", 0)
                    if (h >= 240) fmts.add(Fmt(h, f.optDouble("fps", 0.0).let { if (it.isNaN()) 0 else it.toInt() }, size, !hasAudio))
                } else if (hasAudio && size > audioSize) {
                    audioSize = size
                }
            }
        }
        if (fmts.isEmpty()) {
            val h = j.optInt("height", 0)
            if (h > 0) fmts.add(Fmt(h, 0, -1L, false))
        }
        return Info(key, title, uploader, duration, thumb, fmts, audioSize)
    }

    private fun fetchInfo(ctx: Context, url: String, isCanceled: () -> Boolean): Info {
        val out = run(
            ctx, url, "yi" + System.nanoTime(),
            { req ->
                req.addOption("--dump-single-json")
                req.addOption("--skip-download")
            },
            null, isCanceled,
        )
        return parseInfo(out)
    }

    private fun downloadBytes(url: String): ByteArray? = try {
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", AppDownloader.USER_AGENT).build()
        AppDownloader.instance.client.newCall(req).execute().use { if (it.isSuccessful) it.body?.bytes() else null }
    } catch (e: Exception) {
        null
    }

    /** لورقة الخيارات: العنوان والغلاف والدقات المتاحة. */
    fun analyze(ctx: Context, url: String): Engine.Analysis {
        init(ctx)
        Store.markYtdlpUsed(ctx.applicationContext)
        val info = fetchInfo(ctx, url) { false }
        val cover = info.thumb?.let { t -> downloadBytes(t)?.let { Engine.squareJpeg(it) } }

        val videos = info.fmts
            .groupBy { it.height }
            .map { (_, list) ->
                // لكل دقة: نفضّل الجاهز بصوت، ثم الأكبر حجماً
                val best = list.maxWithOrNull(compareBy<Fmt>({ if (!it.videoOnly) 1 else 0 }, { it.size }))!!
                val total = if (best.size > 0 && best.videoOnly && info.audioSize > 0) best.size + info.audioSize else best.size
                Engine.VideoOpt(best.height, best.fps, total, !best.videoOnly)
            }
            .sortedByDescending { it.height }
            .take(6)

        val d = Engine.dupInfo(
            Store.doneKeys(ctx), Engine.libraryNames(ctx, false), Engine.libraryNames(ctx, true), url, info.title,
        )
        return Engine.Analysis(url, info.title, info.uploader, info.durationSec, cover, info.audioSize, videos, d.audio, d.video)
    }

    // ============ التنزيل ============

    fun download(
        ctx: Context,
        url: String,
        fmt: String,
        onTitle: (String) -> Unit,
        onMeta: (artist: String, durationSec: Long, coverPath: String?) -> Unit,
        onProgress: (Int) -> Unit,
        isCanceled: () -> Boolean,
    ): Engine.Result {
        init(ctx)
        val app = ctx.applicationContext
        Store.markYtdlpUsed(app)
        if (isCanceled()) throw Engine.Canceled()

        val info = fetchInfo(ctx, url, isCanceled)
        onTitle(info.title)
        val coverJpeg = info.thumb?.let { t -> downloadBytes(t)?.let { Engine.squareJpeg(it) } }
        val thumbPath = coverJpeg?.let { Engine.saveThumb(app, info.key.replace(Regex("[^A-Za-z0-9_-]"), "_"), it) }
        onMeta(info.uploader, info.durationSec, thumbPath)
        if (isCanceled()) throw Engine.Canceled()

        while (!downloadLock.tryAcquire(500, TimeUnit.MILLISECONDS)) {
            if (isCanceled()) throw Engine.Canceled()
        }
        val dir = File(app.cacheDir, "ytdlp/${System.nanoTime()}").apply { mkdirs() }
        try {
            var last = 0
            run(
                ctx, url, "yd" + System.nanoTime(),
                { req ->
                    req.addOption("-o", File(dir, "%(id)s.%(ext)s").absolutePath)
                    when {
                        fmt.startsWith("mp4") -> {
                            val h = fmt.substringAfter(':', "720").toIntOrNull() ?: 720
                            req.addOption(
                                "-f",
                                "bv*[height<=$h][vcodec^=avc1]+ba[ext=m4a]/b[height<=$h][ext=mp4]/bv*[height<=$h]+ba/b[height<=$h]/b",
                            )
                            req.addOption("--merge-output-format", "mp4")
                        }
                        fmt == "mp3" -> {
                            req.addOption("-f", "ba/b")
                            req.addOption("-x")
                            req.addOption("--audio-format", "mp3")
                            req.addOption("--audio-quality", "0")
                        }
                        else -> {
                            req.addOption("-f", "ba/b")
                            req.addOption("-x")
                            req.addOption("--audio-format", "m4a")
                            req.addOption("--audio-quality", "0")
                        }
                    }
                },
                { p ->
                    // التقدّم بيرجع للصفر بين ستريم الفيديو والصوت: بنعرض أعلى قيمة وصلنا لها
                    val v = (p * 0.9f).toInt()
                    if (v > last) {
                        last = v
                        onProgress(v)
                    }
                },
                isCanceled,
            )
            if (isCanceled()) throw Engine.Canceled()

            val f = dir.listFiles()
                ?.filter { !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && !it.name.endsWith(".json") }
                ?.maxByOrNull { it.length() }
                ?: throw Failure("ما انحفظ ملف ناتج")
            onProgress(93)
            val result = saveOutput(app, f, info.title, info.uploader, fmt)
            onProgress(100)
            return result
        } finally {
            downloadLock.release()
            dir.deleteRecursively()
        }
    }

    /** ينسخ الملف الناتج لمكتبة الجهاز (الموسيقى أو الأفلام). */
    private fun saveOutput(ctx: Context, f: File, title: String, artist: String, fmt: String): Engine.Result {
        val ext = f.extension.lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        val isAudio = mime.startsWith("audio/")
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, Engine.safeName(title) + "." + ext)
            put(MediaStore.MediaColumns.TITLE, title)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (isAudio) "Music/SongsDownloader" else "Movies/SongsDownloader")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = if (isAudio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values) ?: throw IOException("فشل إنشاء الملف بالتخزين")
        try {
            resolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
                ?: throw IOException("فشل فتح الملف للكتابة")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
        val note = when {
            fmt.startsWith("mp4") -> "🎬 ${fmt.substringAfter(':', "")}p"
            fmt == "mp3" -> "🎵 MP3"
            else -> "🎵 M4A"
        }
        return Engine.Result(title, f.length(), uri, 0, note)
    }
}
