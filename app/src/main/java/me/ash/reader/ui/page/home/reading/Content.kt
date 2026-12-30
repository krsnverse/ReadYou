package me.ash.reader.ui.page.home.reading

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import java.util.Date
import me.ash.reader.infrastructure.preference.LocalReadingRenderer
import me.ash.reader.infrastructure.preference.LocalReadingSubheadUpperCase
import me.ash.reader.infrastructure.preference.ReadingRendererPreference
import me.ash.reader.ui.component.reader.LocalTextContentWidth
import me.ash.reader.ui.component.reader.Reader
import me.ash.reader.ui.component.scrollbar.drawVerticalScrollIndicator
import me.ash.reader.ui.component.webview.RYWebView
import me.ash.reader.ui.ext.extractDomain
import me.ash.reader.ui.ext.roundClick

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Content(
    modifier: Modifier = Modifier,
    content: String,
    feedName: String,
    title: String,
    author: String? = null,
    link: String? = null,
    publishedDate: Date,
    scrollState: ScrollState,
    listState: LazyListState,
    isLoading: Boolean,
    contentPadding: PaddingValues = PaddingValues(),
    onImageClick: ((imgUrl: String, altText: String) -> Unit)? = null,
    onOpenLink: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val displayHtml = androidx.compose.runtime.remember(content, author, link) {
        cleanReadingHtml(content, author, link)
    }
    val subheadUpperCase = LocalReadingSubheadUpperCase.current
    val renderer = LocalReadingRenderer.current

    val textContentWidth = LocalTextContentWidth.current
    val maxWidthModifier = Modifier.widthIn(max = textContentWidth)
    val uriHandler = LocalUriHandler.current
    val openLink: (String) -> Unit = onOpenLink ?: uriHandler::openUri

    val headline =
        @Composable {
            Column(modifier = Modifier.then(maxWidthModifier).padding(horizontal = 12.dp)) {
                DisableSelection {
                    Metadata(
                        feedName = feedName,
                        title = title,
                        author = author,
                        publishedDate = publishedDate,
                        modifier = Modifier.roundClick { link?.let { openLink(it) } },
                    )
                }
            }
        }

    if (isLoading) {
        Column { LoadingIndicator(modifier = Modifier.size(56.dp)) }
    } else {

        when (renderer) {
            ReadingRendererPreference.WebView -> {
                Column(
                    modifier =
                        modifier
                            .padding(top = contentPadding.calculateTopPadding())
                            .fillMaxSize()
                            .drawVerticalScrollIndicator(scrollState)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().verticalScroll(scrollState),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(modifier = Modifier.then(maxWidthModifier)) {
                            // Top bar height
                            Spacer(modifier = Modifier.height(64.dp))
                            // padding
                            headline()

                            RYWebView(
                                modifier = Modifier.fillMaxSize(),
                                content = displayHtml,
                                refererDomain = link.extractDomain(),
                                onImageClick = onImageClick,
                                onOpenLink = openLink,
                            )
                            Spacer(modifier = Modifier.height(128.dp))
                            Spacer(
                                modifier = Modifier.height(contentPadding.calculateBottomPadding())
                            )
                        }
                    }
                }
            }

            ReadingRendererPreference.NativeComponent -> {
                SelectionContainer {
                    LazyColumn(
                        modifier = modifier.fillMaxSize().drawVerticalScrollIndicator(listState),
                        state = listState,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        item {
                            // Top bar height
                            Spacer(modifier = Modifier.height(64.dp))
                            // padding
                            Spacer(modifier = Modifier.height(contentPadding.calculateTopPadding()))
                            headline()
                        }

                        Reader(
                            context = context,
                            subheadUpperCase = subheadUpperCase.value,
                            link = link ?: "",
                            content = displayHtml,
                            onImageClick = onImageClick,
                            onLinkClick = openLink,
                        )

                        item {
                            Spacer(modifier = Modifier.height(128.dp))
                            Spacer(
                                modifier = Modifier.height(contentPadding.calculateBottomPadding())
                            )
                        }
                    }
                }
            }
        }
    }
}


// Clean the display copy only. Cached originals remain available.
internal fun cleanReadingHtml(html: String, author: String?, url: String?): String {
    if ('<' !in html) return html
    val doc = org.jsoup.Jsoup.parseBodyFragment(html)
    doc.outputSettings().prettyPrint(false)
    val body = doc.body()
    val promo = Regex("""^(?:for the latest news.{0,300}download (?:the )?hindustan times app|take (?:the )?aiq test\b|you can use ai every day\b|you use ai every day\b)""", RegexOption.IGNORE_CASE)
    val heading = Regex("""^(recommended stories|also read|you may also like|explore more|related stories|recommended for you)\s*[:|–—-]?$""", RegexOption.IGNORE_CASE)
    fun names(s: String) = s.lowercase().replace(Regex("""^by\s+|\band\b|[^\p{L}\p{N}]"""), "")
    val by = names(author.orEmpty())
    fun protected(e: org.jsoup.nodes.Element) =
        e.selectFirst("table, sup, sub, code, math, video, audio, blockquote, a[href*=.pdf]") != null ||
            e.closest("table, pre, blockquote, sup, sub, code, math") != null ||
            e.text().startsWith("▶")
    fun linked(e: org.jsoup.nodes.Element): Boolean {
        val links = e.select("a")
        return links.isNotEmpty() && links.sumOf { it.text().length } >= e.text().length * 0.85
    }
    val hindu = url.orEmpty().contains("thehindu.com", true)
    for (e in body.select("h1,h2,h3,h4,h5,p,div,strong,b,li,ul,ol,a").toList()) {
        if (e.ownerDocument() !== doc || e.children().size > 80) continue
        val t = e.text().trim()
        if (t.length > 1200 || protected(e)) continue
        if (e.tagName() in listOf("ul","ol")) {
            val links = e.select("a")
            if (linked(e) && e.previousElementSibling()?.text()?.let { heading.matches(it) } == true) {
                e.remove()
                continue
            }
            if (linked(e) && links.all { it.attr("href").contains("#") || it.text().matches(Regex("""^\d+\s*\p{L}.{0,75}""")) } &&
                e.selectFirst("li[id], [role=doc-endnote]") == null && e.closest(".references,.footnotes") == null &&
                links.any { it.text().matches(Regex("""^\d+\s*\p{L}.{0,75}""")) }) e.remove()
            continue
        }
        if (e.selectFirst("div,p,ul,ol,h2,h3") != null) continue
        if (e.tagName() == "li" && linked(e) && t.matches(Regex("""^\d+\s*\p{L}.{0,75}""")) &&
            !e.hasAttr("id") && e.closest(".references,.footnotes") == null) {
            val list = e.parent()
            e.remove()
            if (list != null && list.tagName() in listOf("ol","ul") && list.children().isEmpty()) list.remove()
            continue
        }
        if (heading.matches(t) || (t.equals("Contents",true) && e.nextElementSibling()?.tagName() in listOf("ul","ol"))) {
            var next: org.jsoup.nodes.Element? = e.nextElementSibling()
            while (next != null && !protected(next) && (linked(next) ||
                    (next.text().isEmpty() && next.selectFirst("img") != null))) {
                val old = next
                next = old.nextElementSibling()
                old.remove()
            }
            e.remove()
        } else if ((t.length < 450 && promo.containsMatchIn(t)) ||
            (by.isNotEmpty() && t.length < 200 && names(t) == by && e.tagName() in listOf("p","div")) ||
            (t.startsWith("Also Read", true) && t.length < 260 && e.selectFirst("a") != null &&
                (linked(e) || t.startsWith("Also Read:", true))) ||
            (hindu && t.length in 15..240 && linked(e) && e.tagName() in listOf("p","div","h3") &&
                e.closest("figure,li,figcaption") == null && e.selectFirst("img") != null)) {
            e.remove()
        } else if (hindu && e.tagName() in listOf("p","h3","a") && linked(e) && t.length in 15..240 &&
            e.parent() === body) {
            val thumb = e.nextElementSibling()
            if (thumb != null && thumb.text().isEmpty() && thumb.selectFirst("img") != null &&
                thumb.tagName() != "figure" && thumb.selectFirst("figcaption") == null) {
                thumb.remove()
                e.remove()
            }
        }
    }
    for (a in body.select("a").toList()) {
        val href = a.attr("href").substringBefore('?').lowercase()
        if (a.text().startsWith("▶") || a.text().equals("Open original PDF", true) ||
            listOf(".pdf",".mp4",".webm",".m3u8",".mp3").any { href.endsWith(it) }) continue
        a.select("b,strong").toList().forEach { it.unwrap() }
        val parent = a.parent()
        if (parent != null && parent.tagName() in listOf("b","strong") && parent.text() == a.text()) parent.unwrap()
        a.unwrap()
    }
    return body.html().ifBlank { html }
}
