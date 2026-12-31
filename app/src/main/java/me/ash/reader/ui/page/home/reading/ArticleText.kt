package me.ash.reader.ui.page.home.reading

// Clean the display copy only. Cached originals remain available.
internal fun cleanReadingHtml(html: String, author: String?, url: String?, source: String = "", title: String? = null): String {
    if ('<' !in html) return html
    val doc = org.jsoup.Jsoup.parseBodyFragment(html)
    doc.outputSettings().prettyPrint(false)
    val body = doc.body()
    fun key(value: String) = value.lowercase().replace(Regex("""[^\p{L}\p{N}]"""), "")
    val headline = key(title.orEmpty())
    val credits = author.orEmpty().split(Regex("""(?i)\s+and\s+|[,;&]"""))
        .map { key(it) }.filter { it.length >= 6 && it != "thehindu" }
    val portrait = Regex("""(?i)avatar|head[-_ ]?shot|author[-_ ]?(?:photo|image|pic)|byline|profile[-_ ]?(?:pic|photo)|/authors?/|/by/|/staff/|/contributors?/""")
    if (body.text().matches(Regex("""(?i)▶\s*(watch|play) video(?: on \S+)?"""))) return ""
    body.select("video,iframe,source[type^=video],.video-player").remove()
    for (img in body.select("img").toList()) {
        if (img.closest("table,math,figure:has(figcaption)") != null) continue
        val src = img.attr("src").substringBefore('?')
        val alt = key(img.attr("alt"))
        val profile = img.closest("[rel=author],[itemprop=author],.byline,.avatar,.author-photo,a[href*=/author/],a[href*=/by/]")
        val identified = credits.any { it == alt || key(src.substringAfterLast('/')).contains(it) }
        val next = img.nextElementSibling() ?: img.parent()?.nextElementSibling()
        val adjacent = next != null && next.text().startsWith("By ",true) && next.text().length < 240
        val small = (img.attr("width").toIntOrNull() ?: 999) in 1..120
        if (profile != null || portrait.containsMatchIn(src + " " + img.className() + " " + img.attr("alt")) ||
            identified || (adjacent && small)) img.remove()
    }
    // Byline strips can survive older extraction as adjacent unlabelled portraits.
    for (line in body.select("p,div,strong").toList()) {
        if (!line.text().startsWith("By ",true) || line.text().length > 240) continue
        var prev = line.previousElementSibling()
        val strip = mutableListOf<org.jsoup.nodes.Element>()
        while (prev != null && prev.text().isBlank() && prev.tagName() in listOf("img","p","a","span") &&
            prev.selectFirst("img") != null && prev.selectFirst("figure,table,math") == null) {
            strip.add(prev)
            prev = prev.previousElementSibling()
        }
        if (strip.sumOf { it.select("img").size } >= 2) strip.forEach { it.remove() }
    }
    val prompts = Regex("""(?i)^(?:join (?:the )?conversation|share your thoughts in the comments|be respectful\s*[·•|—-]\s*(?:toi\s+)?community guidelines|(?:▶\s*)?(?:watch|play) video(?: on \S+)?|by\s*:|date\s*:)[.!]?$""")
    for (block in body.select("h1,h2,h3,h4,p,div,span,a,strong,b,li").toList()) {
        if (block.children().any { it.tagName() in listOf("div","p","h1","h2","h3","ul","ol") } ||
            block.selectFirst("img,table,figure,math") != null || block.closest("pre,blockquote,table") != null) continue
        val value = block.text().trim()
        if (headline.length >= 8 && key(value) == headline) {
            val before = block.previousElementSibling()
            if (before != null && before.text().lowercase() in setOf("report","nl interview","newsletter","opinion") &&
                before.selectFirst("img") == null) before.remove()
            block.remove()
        } else if (prompts.matches(value)) block.remove()
    }
    for (node in body.textNodes().toList()) {
        if (prompts.matches(node.text().trim()) || headline.length >= 8 && key(node.text()) == headline) node.remove()
    }
    val promo = Regex("""^(?:for the latest news.{0,300}download (?:the )?hindustan times app|take (?:the )?aiq test\b|you can use ai every day\b|you use ai every day\b)""", RegexOption.IGNORE_CASE)
    val heading = Regex("""^(read next|read also|read more|recommended stories|also read|you may also like|explore more|related stories|recommended for you)\s*[:|–—.…-]*$""", RegexOption.IGNORE_CASE)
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
        || source.startsWith("The Hindu", true)
    val menu = "live now|news|business|entertainment|life & style|society|technology|videos|sport|cities|states|science|chennai|delhi|bengaluru|hyderabad|movies|food|children|data|kochi|books|education|podcast|brandhub".split('|').toSet()
    fun label(e: org.jsoup.nodes.Element) = e.text().replace(Regex("""[\u200B-\u200D\uFEFF\u00A0]"""), " ").trim().lowercase()
    body.select("nav,[role=navigation],[role=menu],.social-share,.share-buttons,.advertisement,.ad-slot,.related-stories,.recommended-stories").remove()
    // Identify modules before links are unwrapped, including cached fragments with lost classes.
    val age = Regex("""(?i)\b\d+\s*(?:min(?:ute)?s?|hours?|days?)\s*ago""")
    val module = Regex("""(?i)(?:^|[-_\s])(?:read[-_]?next|also[-_]?read|related[-_]?(?:articles|stories|posts)|comments?[-_]?(?:widget|section)|recirculation|recommendations|more[-_]stories)(?:$|[-_\s])""")
    fun card(e: org.jsoup.nodes.Element): Boolean {
        if (protected(e) || e.closest(".footnotes,.references,[role=doc-endnotes]") != null) return false
        if (e.tagName() in listOf("ul","ol","section","div")) {
            val rows = e.children()
            if (rows.isNotEmpty() && rows.all { linked(it) || age.containsMatchIn(it.text()) }) return true
        }
        return linked(e) || (e.text().length < 280 && age.containsMatchIn(e.text()) && e.selectFirst("a,time") != null)
    }
    for (e in body.select("div,section,aside,ul,ol,h2,h3,h4,h5,p")) {
        if (e.ownerDocument() !== doc || protected(e) || e.closest(".footnotes,.references,figure") != null) continue
        val t = label(e)
        if (module.containsMatchIn(e.className()+" "+e.id()) && e.select("p").none { it.text().length>180 && !linked(it) }) {
            e.remove()
            continue
        }
        if (heading.matches(t) || t == "comments" || t == "end of article") {
            var sibling = e.nextElementSibling()
            while (sibling != null && card(sibling)) {
                val old = sibling
                sibling = old.nextElementSibling()
                old.remove()
            }
            e.remove()
        } else if ((t.startsWith("you can also check") && t.count { it=='|' }>=3 && e.selectFirst("p p,ul,ol")==null && t.length<600) ||
            (t.startsWith("stay updated with") && t.contains("download") && t.endsWith("app.") && t.length<180) ||
            (t.startsWith("about the author") && t.length in 18..95 && !t.startsWith("about the author ") && e.tagName()!="div") ||
            (t in setOf("follow us on social media","photostories","hot picks","explore every corner","across the globe")) ||
            (t.startsWith("read also:") && e.selectFirst("a")!=null && t.length<260)) e.remove()
    }
    for (list in body.select("ul,ol")) {
        if (list.closest("table,blockquote,.references,.footnotes") != null) continue
        val items = list.children().filter { it.tagName() == "li" }
        // Compact menus are predominantly short standalone links, unlike prose or citations.
        val shortLinks = items.count { item ->
            label(item).length in 1..24 && linked(item) && item.selectFirst("img,sup,code") == null
        }
        if (list.previousElementSiblings().none { it.tagName() == "p" && it.text().length > 55 } && items.size >= 5 && shortLinks == items.size && list.tagName() == "ul" &&
            list.selectFirst("li[id],li ol,li ul") == null && list.previousElementSibling()?.tagName() !in listOf("h2","h3","h4")) {
            list.remove()
            continue
        }
        val hits = items.filter { label(it) in menu }
        if (hits.size >= (if (hindu) 3 else 6) && hits.size * 2 >= items.size) {
            hits.forEach { it.remove() }
        }
    }
    body.select(".author-bio,.about-the-author,.author-description,.app-download,.download-app").forEach {
        if (it.text().length < 1000 && !protected(it)) it.remove()
    }
    for (e in body.select("h1,h2,h3,h4,h5,p,div,strong,b,li,a,span")) {
        if (e.ownerDocument() !== doc || e.children().size > 12 ||
            e.children().any { it.selectFirst("p,div,ul,ol,table,figure,video,blockquote") != null } || protected(e)) continue
        val t = label(e)
        if (t in setOf("by:", "date:", "read in app", "download now", "open in app", "download the app", "advertisement", "advertisements", "continue reading below", "ad ends in") ||
            (hindu && t.matches(Regex("""published\s*[-–—:]\s*.{1,100}\d{4}.*\bist\b.{0,50}""")))) {
            e.remove()
        } else if (t.matches(Regex("""about the authors?[\s.:…]*"""))) {
            val next = e.nextElementSibling()
            if (next != null && next.tagName() == "p" && next.text().length < 650 && !protected(next) &&
                next.text().contains(Regex("""(?i)\b(is (?:a|an|the)|writes for|journalist|correspondent|editor|reporter)\b"""))) next.remove()
            e.remove()
        } else if (t.startsWith("about the author:") && t.length < 650) e.remove()
        else if (e.tagName() in listOf("h1","h2","h3","h4","h5") && (t.length >= 95 || hindu && t.length >= 55)) {
            e.tagName("p")
            e.select("b,strong").toList().forEach { it.unwrap() }
        }
    }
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
        if (e.children().any { it.selectFirst("div,p,ul,ol,h2,h3") != null }) continue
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
        if (a.text().equals("Open original PDF", true)) {
            if (a.attr("title") != "Publisher article PDF") a.text("Open PDF")
            continue
        }
        if (href.endsWith(".pdf") || a.text().matches(Regex("(?i)(download|view|open) (article )?pdf|pdf version"))) continue
        a.select("b,strong").toList().forEach { it.unwrap() }
        val parent = a.parent()
        if (parent != null && parent.tagName() in listOf("b","strong") && parent.text() == a.text()) parent.unwrap()
        a.unwrap()
    }
    for (e in body.select("li,ul,ol").toList().asReversed()) {
        if (label(e).trim('•','·','-', ' ').isEmpty() && e.selectFirst("figure,table,video,audio,math,iframe,img[src]") == null) e.remove()
    }
    return body.html()
}

