package com.example.c001apk.util

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.view.View
import androidx.annotation.DrawableRes
import net.mikaelzero.mojito.interfaces.ActivityCoverLoader
import net.mikaelzero.mojito.interfaces.IMojitoActivity
import net.mikaelzero.mojito.interfaces.ImageViewLoadFactory
import net.mikaelzero.mojito.loader.ContentLoader
import net.mikaelzero.mojito.view.sketch.SketchImageLoadFactory
import net.mikaelzero.mojito.view.sketch.core.SketchImageView

fun String.isCoolApkHdrUrl(): Boolean =
    contains("-uhdr", ignoreCase = true) || contains("-xhdr", ignoreCase = true)

class HdrActivityCoverLoader : ActivityCoverLoader {

    private var coverView: View? = null

    override fun attach(context: IMojitoActivity) {
        val activity = context.getContext() as? Activity
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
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
    }

    override fun loadContentFail(view: View, @DrawableRes drawableResId: Int) {
        delegate.loadContentFail(view, drawableResId)
    }

    override fun newContentLoader(): ContentLoader = delegate.newContentLoader()
}
