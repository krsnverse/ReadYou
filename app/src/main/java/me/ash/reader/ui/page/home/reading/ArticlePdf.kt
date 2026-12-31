package me.ash.reader.ui.page.home.reading

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

internal suspend fun shareArticlePdf(
    context: Context, title: String, source: String, author: String?, url: String?,
    published: Date, html: String
) {
    try {
        Toast.makeText(context, "Preparing PDF…", Toast.LENGTH_SHORT).show()
        val file = withContext(Dispatchers.IO) {
            val body = Jsoup.parseBodyFragment(cleanReadingHtml(html, author, url, source, title), url.orEmpty()).body()
            require(body.text().isNotBlank())
            val dir = File(context.cacheDir, "article-pdfs").apply { mkdirs() }
            val cutoff = System.currentTimeMillis() - 86400000L
            dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
            val folder = File(dir, java.util.UUID.randomUUID().toString()).apply { mkdirs() }
            val name = title.replace(Regex("[^\\p{L}\\p{N} -]"), "").take(60).trim().ifBlank { "Article" }
            val out = File(folder, "$name.pdf")
            val pdf = PdfDocument()
            try {
                val writer = ArticlePages(pdf)
                try {
                    writer.text(source, "source")
                    writer.text(title, "title")
                    writer.text(listOfNotNull(author, DateFormat.getDateInstance(DateFormat.LONG).format(published)).joinToString("  •  "), "meta")
                    writer.article(context.applicationContext, body)
                    if (!url.isNullOrBlank()) writer.text(url.substringBefore('?').substringBefore('#'), "meta")
                } finally { writer.finish() }
                out.outputStream().buffered().use { pdf.writeTo(it) }
            } finally { pdf.close() }
            out
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = ClipData.newRawUri("Article PDF", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share as PDF"))
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        Toast.makeText(context, "Could not export this article. Try sharing the link.", Toast.LENGTH_LONG).show()
    }
}

private class ArticlePages(private val pdf: PdfDocument) {
    private var number = 0
    private var page = start()
    private var y = 34
    private fun start(): PdfDocument.Page {
        val p = pdf.startPage(PdfDocument.PageInfo.Builder(360, 624, ++number).create())
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff657278.toInt(); textSize = 9f }
        p.canvas.drawColor(Color.WHITE)
        p.canvas.drawLine(34f, 584f, 326f, 584f, ink)
        p.canvas.drawText("Read You", 34f, 602f, ink)
        p.canvas.drawText(number.toString(), 306f, 602f, ink)
        return p
    }
    fun finish() = pdf.finishPage(page)
    private fun next() { finish(); page = start(); y = 34 }

    fun text(value: String, tag: String) {
        if (value.isBlank()) return
        val heading = tag == "title" || tag in listOf("h1","h2","h3","h4","h5","h6")
        val small = tag in listOf("meta","source","figcaption","caption","tr")
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = when { tag == "title" -> 21f; heading -> 15f; small -> 10.5f; else -> 14f }
            typeface = Typeface.create(if (small) "sans-serif" else "serif",
                when { heading -> Typeface.BOLD; tag == "blockquote" -> Typeface.ITALIC; else -> Typeface.NORMAL })
            color = if (small) 0xff425f67.toInt() else 0xff20272b.toInt()
        }
        val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, 292)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(1f, 1.22f).build()
        if (heading && y > 34 && y + layout.height + 38 > 570) next()
        var first = 0
        while (first < layout.lineCount) {
            val top = layout.getLineTop(first)
            var end = first
            while (end < layout.lineCount && y + layout.getLineBottom(end) - top <= 570) end++
            if (end == first) { next(); continue }
            val height = layout.getLineBottom(end - 1) - top
            val canvas = page.canvas
            canvas.save()
            canvas.clipRect(34, y, 326, y + height)
            canvas.translate(34f, (y - top).toFloat())
            layout.draw(canvas)
            canvas.restore()
            y += height
            first = end
            if (end < layout.lineCount) next()
        }
        y += 10
    }

    private suspend fun image(context: Context, el: Element) {
        val url = listOf("data-original", "data-src", "data-lazy-src", "src")
            .map { el.absUrl(it) }.firstOrNull { it.startsWith("https://") } ?: return
        if (!url.startsWith("https://")) return
        val bitmap = withTimeoutOrNull(6000L) { runCatching {
            val request = ImageRequest.Builder(context).data(url).allowHardware(false)
                .size(1000, 1100).networkCachePolicy(CachePolicy.ENABLED).build()
            context.imageLoader.execute(request).drawable?.toBitmap()
        }.getOrNull() } ?: run {
            text(el.attr("alt"), "caption")
            return
        }
        val scale = minOf(292f / bitmap.width, 395f / bitmap.height, 1f)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        if (y + h + 65 > 570) next()
        val x = (360f - w) / 2
        page.canvas.drawBitmap(bitmap, null, RectF(x, y.toFloat(), x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
        y += h.toInt() + 9
    }

    suspend fun article(context: Context, root: Element) {
        val buffer = StringBuilder()
        fun flush(tag: String) {
            text(buffer.toString().trim(), tag)
            buffer.clear()
        }
        suspend fun visit(node: Node, style: String) {
            currentCoroutineContext().ensureActive()
            if (node is TextNode) { buffer.append(node.text()); return }
            if (node !is Element) return
            val tag = node.tagName()
            if (tag in listOf("script","style","noscript","button","form")) return
            if (tag == "br") { buffer.append('\n'); return }
            if (tag == "img") { flush(style); image(context, node); return }
            if (tag == "tr") {
                flush(style)
                text(node.children().joinToString("   |   ") { it.text() },tag)
                return
            }
            val block = node.tag().isBlock
            if (block) flush(style)
            val kind = if (!block || style == "blockquote") style else tag
            if (tag == "li") buffer.append("•  ")
            node.childNodes().forEach { visit(it,kind) }
            if (block) flush(kind)
        }
        visit(root,"p")
        flush("p")
    }
}
