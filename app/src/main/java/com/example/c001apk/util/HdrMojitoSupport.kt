package com.example.c001apk.util

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.VideoView
import androidx.annotation.DrawableRes
import net.mikaelzero.mojito.interfaces.ActivityCoverLoader
import net.mikaelzero.mojito.interfaces.IMojitoActivity
import net.mikaelzero.mojito.interfaces.ImageViewLoadFactory
import net.mikaelzero.mojito.interfaces.OnMojitoViewCallback
import net.mikaelzero.mojito.loader.ContentLoader
import net.mikaelzero.mojito.loader.OnLongTapCallback
import net.mikaelzero.mojito.loader.OnTapCallback
import net.mikaelzero.mojito.view.sketch.SketchImageLoadFactory
import net.mikaelzero.mojito.view.sketch.core.SketchImageView
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

fun String.isCoolApkHdrUrl(): Boolean =
    contains("-uhdr", ignoreCase = true) || contains("-xhdr", ignoreCase = true)

fun String.isCoolApkLivePhotoUrl(): Boolean =
    contains("-livepic", ignoreCase = true)

fun String.isCoolApkRichMediaUrl(): Boolean =
    isCoolApkHdrUrl() || isCoolApkLivePhotoUrl()

class HdrActivityCoverLoader(
    private val enableHdr: Boolean = true,
) : ActivityCoverLoader {

    private var coverView: View? = null

    override fun attach(context: IMojitoActivity) {
        val activity = context.getContext() as? Activity
        if (enableHdr && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            activity?.window?.colorMode = ActivityInfo.COLOR_MODE_HDR
        }
        coverView = View(context.getContext()).apply {
            isClickable = false
            setBackgroundColor(Color.TRANSPARENT)
        }
    }

    override fun providerView(): View = checkNotNull(coverView)

    override fun move(moveX: Float, moveY: Float) = Unit

    override fun fingerRelease(isToMax: Boolean, isToMin: Boolean) = Unit

    override fun pageChange(totalSize: Int, position: Int) = Unit
}

class HdrSketchImageLoadFactory(
    private val imageUrl: String,
    private val delegate: ImageViewLoadFactory = SketchImageLoadFactory(),
) : ImageViewLoadFactory {

    private var liveLoader: LivePhotoContentLoader? = null

    override fun loadSillContent(view: View, uri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            imageUrl.isCoolApkHdrUrl() && view is SketchImageView
        ) {
            view.options
                .setBitmapConfig(Bitmap.Config.ARGB_8888)
                .setBitmapPoolDisabled(true)
                .setCacheProcessedImageInDisk(false)
        }
        delegate.loadSillContent(view, uri)

        val file = uri.path?.let(::File) ?: return
        if (file.isFile && file.length() > 16L) {
            val loader = liveLoader ?: return
            val expectLive = imageUrl.isCoolApkLivePhotoUrl()
            MEDIA_EXECUTOR.execute {
                val mp4File = MotionPhotoHelper.extractEmbeddedMp4(view.context, file, expectLive)
                    ?: if (expectLive) MotionPhotoHelper.fetchRemoteLiveVideo(view.context, imageUrl) else null
                if (mp4File != null) {
                    view.post { loader.bindVideoFile(mp4File) }
                }
            }
        }
    }

    override fun loadContentFail(view: View, @DrawableRes drawableResId: Int) {
        delegate.loadContentFail(view, drawableResId)
    }

    override fun newContentLoader(): ContentLoader {
        liveLoader?.release()
        return LivePhotoContentLoader(delegate.newContentLoader()).also {
            liveLoader = it
        }
    }

    private companion object {
        val MEDIA_EXECUTOR = Executors.newSingleThreadExecutor()
    }
}

private class LivePhotoContentLoader(
    private val delegate: ContentLoader,
) : ContentLoader {

    private var container: FrameLayout? = null
    private var videoView: VideoView? = null
    private var liveBadge: TextView? = null
    private var videoFile: File? = null
    private var isPlaying = false

    override val displayRect: RectF
        get() = delegate.displayRect

    override fun init(
        context: Context,
        originUrl: String,
        targetUrl: String?,
        onMojitoViewCallback: OnMojitoViewCallback?
    ) {
        delegate.init(context, originUrl, targetUrl, onMojitoViewCallback)
        val root = delegate.providerView()
        if (root is FrameLayout) {
            container = root
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = Unit
                override fun onViewDetachedFromWindow(v: View) {
                    stopPlayback()
                }
            })
        }
    }

    fun bindVideoFile(mp4File: File) {
        val root = container ?: return
        videoFile = mp4File
        if (liveBadge != null) return

        val ctx = root.context
        val dp = { value: Int ->
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value.toFloat(),
                ctx.resources.displayMetrics
            ).toInt()
        }

        val badge = TextView(ctx).apply {
            text = "LIVE"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(0x99000000.toInt())
                cornerRadius = dp(16).toFloat()
            }
            setOnClickListener {
                if (isPlaying) stopPlayback() else startPlayback()
            }
        }
        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            leftMargin = dp(20)
            bottomMargin = dp(64)
        }
        root.addView(badge, params)
        liveBadge = badge
    }

    private fun startPlayback() {
        val root = container ?: return
        val file = videoFile ?: return
        if (!file.exists()) return

        if (videoView == null) {
            val vv = VideoView(root.context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER
                )
                setOnCompletionListener {
                    stopPlayback()
                }
                setOnErrorListener { _, _, _ ->
                    stopPlayback()
                    true
                }
                setOnClickListener {
                    stopPlayback()
                }
            }
            val insertIndex = liveBadge?.let { root.indexOfChild(it) } ?: root.childCount
            root.addView(vv, insertIndex.coerceAtLeast(0))
            videoView = vv
        }

        isPlaying = true
        liveBadge?.text = "LIVE · 播放中"
        videoView?.apply {
            visibility = View.VISIBLE
            setVideoURI(Uri.fromFile(file))
            start()
        }
    }

    private fun stopPlayback() {
        isPlaying = false
        liveBadge?.text = "LIVE"
        videoView?.apply {
            runCatching { stopPlayback() }
            visibility = View.GONE
        }
    }

    fun release() {
        stopPlayback()
        videoView?.let { container?.removeView(it) }
        videoView = null
    }

    override fun providerView(): View = delegate.providerView()

    override fun providerRealView(): View = delegate.providerRealView()

    override fun dispatchTouchEvent(
        isDrag: Boolean,
        isActionUp: Boolean,
        isDown: Boolean,
        isHorizontal: Boolean
    ): Boolean {
        if (isDrag && isPlaying) {
            stopPlayback()
        }
        return delegate.dispatchTouchEvent(isDrag, isActionUp, isDown, isHorizontal)
    }

    override fun dragging(width: Int, height: Int, ratio: Float) {
        if (isPlaying) stopPlayback()
        delegate.dragging(width, height, ratio)
    }

    override fun beginBackToMin(isResetSize: Boolean) {
        stopPlayback()
        delegate.beginBackToMin(isResetSize)
    }

    override fun backToNormal() = delegate.backToNormal()

    override fun loadanimstatu(isRunning: Boolean) = delegate.loadanimstatu(isRunning)

    override fun needReBuildSize(): Boolean = delegate.needReBuildSize()

    override fun useTransitionApi(): Boolean = delegate.useTransitionApi()

    override fun isLongImage(width: Int, height: Int): Boolean = delegate.isLongImage(width, height)

    override fun onTapCallback(onTapCallback: OnTapCallback) = delegate.onTapCallback(onTapCallback)

    override fun onLongTapCallback(onLongTapCallback: OnLongTapCallback) =
        delegate.onLongTapCallback(onLongTapCallback)

    override fun pageChange(isHidden: Boolean) {
        if (isHidden) stopPlayback()
        delegate.pageChange(isHidden)
    }
}

private object MotionPhotoHelper {

    private const val MAX_XMP_SCAN_BYTES = 512 * 1024
    private val itemTagRegex = Regex("""<[^>]+Item:Mime="video/mp4"[^>]*>""")
    private val lengthRegex = Regex("""Item:Length="(\d+)"""")
    private val microVideoOffsetRegex = Regex("""GCamera:MicroVideoOffset="(\d+)"""")
    private val onePlusVideoLengthRegex = Regex("""OpCamera:VideoLength="(\d+)"""")

    private val apiClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(AddCookiesInterceptor)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }

    private val downloadClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun fetchRemoteLiveVideo(context: Context, imageUrl: String): File? {
        return runCatching {
            val outDir = File(context.cacheDir, "livephoto").apply { mkdirs() }
            val outFile = File(outDir, "remote_${imageUrl.hashCode()}.mp4")
            if (outFile.exists() && outFile.length() > 128L) return outFile

            val apiUrl = "https://api.coolapk.com/v6/livePhoto/showVideo"
                .toHttpUrl()
                .newBuilder()
                .addQueryParameter("picUrl", imageUrl)
                .build()
            val req = Request.Builder().url(apiUrl).get().build()
            val videoUrl = apiClient.newCall(req).execute().use { resp ->
                val loc = resp.header("Location")
                if (!loc.isNullOrBlank()) {
                    loc
                } else if (resp.isSuccessful) {
                    val bodyStr = resp.body?.string().orEmpty()
                    runCatching {
                        val root = JsonParser.parseString(bodyStr).asJsonObject
                        val data = root.get("data")
                        when {
                            data == null || data.isJsonNull -> null
                            data.isJsonPrimitive -> data.asString
                            data.isJsonObject -> (data.asJsonObject.get("videoUrl")
                                ?: data.asJsonObject.get("url"))?.asString
                            else -> null
                        }
                    }.getOrNull()
                } else null
            } ?: return null

            downloadClient.newCall(Request.Builder().url(videoUrl).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val input = resp.body?.byteStream() ?: return null
                FileOutputStream(outFile).use { fos ->
                    input.copyTo(fos)
                }
            }
            outFile.takeIf { it.exists() && it.length() > 128L }
        }.getOrNull()
    }

    fun extractEmbeddedMp4(context: Context, file: File, expectMotionPhoto: Boolean): File? {
        return runCatching {
            val videoLength = findEmbeddedVideoLength(file, expectMotionPhoto) ?: return null
            val offset = file.length() - videoLength
            if (offset <= 0L || videoLength < 128L) return null

            val outDir = File(context.cacheDir, "livephoto").apply { mkdirs() }
            val outFile = File(outDir, "live_${file.name.hashCode()}_${file.length()}.mp4")
            if (outFile.exists() && outFile.length() == videoLength) {
                return outFile
            }
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(offset)
                FileOutputStream(outFile).use { fos ->
                    val buffer = ByteArray(8192)
                    var remaining = videoLength
                    while (remaining > 0L) {
                        val read = raf.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (read <= 0) break
                        fos.write(buffer, 0, read)
                        remaining -= read
                    }
                }
            }
            outFile.takeIf { it.exists() && it.length() > 128L }
        }.getOrNull()
    }

    private fun findEmbeddedVideoLength(file: File, expectMotionPhoto: Boolean): Long? {
        if (!file.isFile || file.length() < 64L) return null
        val xmp = readPrefix(file)
        val declaresMotion = expectMotionPhoto ||
            xmp.contains("GCamera:MotionPhoto=\"1\"") ||
            xmp.contains("GCamera:MicroVideo=\"1\"") ||
            xmp.contains("OpCamera:OLivePhotoVersion=\"")
        if (!declaresMotion) return null

        val declaredLength = itemTagRegex.find(xmp)?.value
            ?.let { lengthRegex.find(it)?.groupValues?.get(1)?.toLongOrNull() }
            ?: microVideoOffsetRegex.find(xmp)?.groupValues?.get(1)?.toLongOrNull()
            ?: onePlusVideoLengthRegex.find(xmp)?.groupValues?.get(1)?.toLongOrNull()

        if (declaredLength != null &&
            declaredLength in 128L until file.length() &&
            hasFtypAtTail(file, declaredLength)
        ) {
            return declaredLength
        }
        return findMp4LengthFromTail(file)
    }

    private fun readPrefix(file: File): String {
        val len = minOf(file.length(), MAX_XMP_SCAN_BYTES.toLong()).toInt()
        val bytes = ByteArray(len)
        RandomAccessFile(file, "r").use { it.readFully(bytes) }
        return String(bytes, StandardCharsets.ISO_8859_1)
    }

    private fun hasFtypAtTail(file: File, videoLength: Long): Boolean {
        val offset = file.length() - videoLength
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(offset + 4L)
                val box = ByteArray(4)
                raf.readFully(box)
                String(box, StandardCharsets.US_ASCII) == "ftyp"
            }
        }.getOrDefault(false)
    }

    private fun findMp4LengthFromTail(file: File): Long? {
        val fileLen = file.length()
        val scanLen = minOf(fileLen, 8L * 1024 * 1024).toInt()
        val startOffset = fileLen - scanLen
        val bytes = ByteArray(scanLen)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(startOffset)
            raf.readFully(bytes)
        }
        for (i in 4 until bytes.size - 8) {
            if (bytes[i] == 'f'.code.toByte() &&
                bytes[i + 1] == 't'.code.toByte() &&
                bytes[i + 2] == 'y'.code.toByte() &&
                bytes[i + 3] == 'p'.code.toByte()
            ) {
                val boxStart = i - 4
                val boxSize = ((bytes[boxStart].toInt() and 0xFF) shl 24) or
                    ((bytes[boxStart + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[boxStart + 2].toInt() and 0xFF) shl 8) or
                    (bytes[boxStart + 3].toInt() and 0xFF)
                if (boxSize in 16..64) {
                    return fileLen - (startOffset + boxStart)
                }
            }
        }
        return null
    }
}
