package com.example.c001apk.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.c001apk.logic.model.FeedArticleContentBean
import com.example.c001apk.logic.model.HomeFeedResponse
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FeedExportUtil {

    private fun formatTime(epochSeconds: Long?): String {
        if (epochSeconds == null || epochSeconds <= 0L) return ""
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        return sdf.format(Date(epochSeconds * 1000L))
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("\n", "<br/>")

    fun buildMarkdown(
        feedId: String,
        author: String?,
        device: String?,
        dateline: Long?,
        feedData: HomeFeedResponse.Data?,
        articleList: List<FeedArticleContentBean.Data>?,
    ): String = buildString {
        val title = feedData?.messageTitle?.takeIf { it.isNotBlank() }
            ?: "${author.orEmpty().ifBlank { "酷友" }} 的动态"
        appendLine("# $title")
        appendLine()
        appendLine("- 作者：${author.orEmpty()}")
        if (!device.isNullOrBlank()) appendLine("- 设备：$device")
        val time = formatTime(dateline)
        if (time.isNotBlank()) appendLine("- 时间：$time")
        appendLine("- 链接：https://www.coolapk1s.com/feed/$feedId")
        appendLine()
        appendLine("---")
        appendLine()

        if (!articleList.isNullOrEmpty()) {
            articleList.forEach { block ->
                when (block.type) {
                    "text" -> if (!block.message.isNullOrBlank()) {
                        appendLine(block.message)
                        appendLine()
                    }
                    "image" -> if (!block.url.isNullOrBlank()) {
                        appendLine("![](${block.url.http2https})")
                        if (!block.description.isNullOrBlank()) {
                            appendLine("*${block.description}*")
                        }
                        appendLine()
                    }
                    "shareUrl" -> if (!block.url.isNullOrBlank()) {
                        appendLine("[${block.description?.takeIf { it.isNotBlank() } ?: block.url}](${block.url.http2https})")
                        appendLine()
                    }
                }
            }
        } else {
            val msg = feedData?.message.orEmpty()
            if (msg.isNotBlank()) {
                appendLine(msg)
                appendLine()
            }
            val pics = buildList {
                feedData?.picArr?.filter { it.isNotBlank() }?.let { addAll(it) }
                if (isEmpty() && !feedData?.pic.isNullOrBlank()) {
                    add(feedData!!.pic!!)
                }
            }
            pics.forEach { pic ->
                appendLine("![](${pic.http2https})")
                appendLine()
            }
        }
    }

    fun buildHtml(
        feedId: String,
        author: String?,
        device: String?,
        dateline: Long?,
        feedData: HomeFeedResponse.Data?,
        articleList: List<FeedArticleContentBean.Data>?,
    ): String = buildString {
        val title = feedData?.messageTitle?.takeIf { it.isNotBlank() }
            ?: "${author.orEmpty().ifBlank { "酷友" }} 的动态"
        val time = formatTime(dateline)
        appendLine("<!DOCTYPE html>")
        appendLine("<html lang=\"zh-CN\"><head><meta charset=\"UTF-8\">")
        appendLine("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        appendLine("<title>${escapeHtml(title)}</title>")
        appendLine("<style>body{max-width:760px;margin:24px auto;padding:0 16px;font-family:system-ui,-apple-system,sans-serif;line-height:1.7;color:#222}h1{font-size:1.4rem}.meta{color:#666;font-size:.9rem;margin-bottom:16px}img{max-width:100%;height:auto;border-radius:8px;margin:10px 0;display:block}hr{border:none;border-top:1px solid #eee;margin:16px 0}</style>")
        appendLine("</head><body>")
        appendLine("<h1>${escapeHtml(title)}</h1>")
        appendLine("<div class=\"meta\">作者：${escapeHtml(author.orEmpty())}")
        if (!device.isNullOrBlank()) append(" · 设备：${escapeHtml(device)}")
        if (time.isNotBlank()) append(" · 时间：${escapeHtml(time)}")
        append(" · <a href=\"https://www.coolapk1s.com/feed/$feedId\">原动态链接</a></div><hr/>")

        if (!articleList.isNullOrEmpty()) {
            articleList.forEach { block ->
                when (block.type) {
                    "text" -> if (!block.message.isNullOrBlank()) {
                        appendLine("<p>${escapeHtml(block.message)}</p>")
                    }
                    "image" -> if (!block.url.isNullOrBlank()) {
                        appendLine("<figure><img src=\"${block.url.http2https}\" alt=\"\"/>")
                        if (!block.description.isNullOrBlank()) {
                            appendLine("<figcaption>${escapeHtml(block.description)}</figcaption>")
                        }
                        appendLine("</figure>")
                    }
                    "shareUrl" -> if (!block.url.isNullOrBlank()) {
                        val label = block.description?.takeIf { it.isNotBlank() } ?: block.url
                        appendLine("<p><a href=\"${block.url.http2https}\">${escapeHtml(label)}</a></p>")
                    }
                }
            }
        } else {
            val msg = feedData?.message.orEmpty()
            if (msg.isNotBlank()) {
                appendLine("<p>${escapeHtml(msg)}</p>")
            }
            val pics = buildList {
                feedData?.picArr?.filter { it.isNotBlank() }?.let { addAll(it) }
                if (isEmpty() && !feedData?.pic.isNullOrBlank()) {
                    add(feedData!!.pic!!)
                }
            }
            pics.forEach { pic ->
                appendLine("<img src=\"${pic.http2https}\" alt=\"\"/>")
            }
        }
        appendLine("</body></html>")
    }

    fun saveToDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        content: String,
    ): Boolean {
        return runCatching {
            val bytes = content.toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/c001apk")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return false
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "c001apk"
                ).apply { mkdirs() }
                File(dir, fileName).writeBytes(bytes)
            }
            true
        }.getOrDefault(false)
    }

    fun shareExportFile(
        context: Context,
        fileName: String,
        mimeType: String,
        content: String,
    ) {
        val dir = File(context.externalCacheDir ?: context.cacheDir, "imageShare").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeText(content, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享导出文件"))
    }
}
