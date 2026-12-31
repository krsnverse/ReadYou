package me.ash.reader.ui.page.home.reading

fun main() {
    ReaderCleanupTest().apply {
        hinduNavigationAndStandfirst()
        newslaundry()
        unseenPublisher()
        bylines()
        duplicateTitle()
        conversation()
        oldVideos()
        proseAndPromos()
        boundaries()
        documents()
    }
    println("Ten reader fixture checks passed")
}

private fun assertFalse(value: Boolean) = check(!value)
private fun assertTrue(value: Boolean) = check(value)
private fun assertEquals(expected: String, actual: String?) = check(expected == actual) { "Expected $expected, received $actual" }

class ReaderCleanupTest {
    fun boundaries() {
        val html = "<p>Start</p><h2>Read Next</h2><ul><li>5 mins agoWorld<p>Promo</p></li><li>1 hour agoMarkets</li></ul><p>More prose</p><ol><li>Evidence</li></ol><p>Read also: <a href='/ads'>Promo</a></p><p>End</p>"
        val result = cleanReadingHtml(html,null,null)
        assertEquals("<p>Start</p><p>More prose</p><ol><li>Evidence</li></ol><p>End</p>", result)
    }
    fun documents() {
        val html = "<a href='/report.pdf'>Open original PDF</a><table><tr><td>Read Next</td></tr></table><math>x</math><figure><img src='chart'><figcaption>Evidence</figcaption></figure>"
        val result = cleanReadingHtml(html,null,null)
        assertTrue(result.contains("Open PDF") && result.contains("chart") && result.contains("Read Next") && result.contains("<math>"))
    }
    fun hinduNavigationAndStandfirst() {
        val result = cleanReadingHtml("<img src='lead'><ul><li>Live Now</li><li>News</li><li>Business</li><li>Sport</li></ul><h2><strong>Deduction of SDRF from central drought assistance angers state government</strong></h2><p>Body</p>",null,"https://www.thehindu.com/opinion/editorial/")
        assertFalse(result.contains("Live Now"))
        assertFalse(result.contains("<h2"))
        assertFalse(result.contains("<strong"))
        assertTrue(result.contains("SDRF") && result.contains("lead") && result.contains("Body"))
    }
    fun newslaundry() {
        val result = cleanReadingHtml("<p>By:</p><p>Date:</p><ul><li> </li><li>&nbsp;</li><li><a href='#'></a></li></ul><p>Read in app</p><p>Interview</p>",null,null)
        assertEquals("<p>Interview</p>",result)
    }
    fun unseenPublisher() {
        val links = (1..6).joinToString("") { "<li><a href='/section/$it'>Topic $it</a></li>" }
        val result = cleanReadingHtml("<ul>"+links+"</ul><p>Download now</p><ol><li>First fact</li><li>Second fact</li></ol><h3>About the author</h3><p>Asha is a reporter.</p><p>Next paragraph</p><a href='/file.pdf'>Open original PDF</a>",null,"https://example.org/item")
        assertFalse(result.contains("Topic") || result.contains("reporter") || result.contains("Download now"))
        assertTrue(result.contains("Next paragraph") && result.contains("First fact") && result.contains("file.pdf"))
    }
    fun proseAndPromos() {
        val content = cleanReadingHtml("<p>The first paragraph</p><h3>Recommended stories</h3><ul><li><a href='/promo'>An unrelated recommendation</a></li></ul><p>The second paragraph</p><p>Take the AIQ test now</p><table><tr><td>100</td></tr></table>", null, null)
        assertTrue(content.contains("first paragraph") && content.contains("second paragraph") && content.contains("100"))
        assertFalse(content.contains("recommendation") || content.contains("AIQ"))
    }
    fun bylines() {
        val html = """<figure><img src="lead.jpg"><figcaption>Protest</figcaption></figure>
            <p>Introduction</p><img src="henry-olsen.png"><img alt="Guest" src="/headshots/guest.jpg">
            <img src="a.png"><img src="b.png"><p>By A and B</p><p>Story</p>"""
        val text = cleanReadingHtml(html, "Henry Olsen", null)
        assertTrue(text.contains("lead.jpg") && text.contains("Story"))
        assertFalse(text.contains(".png") || text.contains("guest.jpg"))
    }
    fun duplicateTitle() {
        val text = cleanReadingHtml("<p>Report</p><h2>At the heart of the TVS dispute: Equal heirs?</h2><p>By:</p><p>Actual story</p>", null,null,"Newslaundry","At the heart of the TVS dispute — Equal heirs")
        assertEquals("<p>Actual story</p>", text)
    }
    fun conversation() {
        val text = cleanReadingHtml("<p>Start</p><p>Join conversation</p><p>Share your thoughts in the comments</p><p>Be respectful · TOI community guidelines</p><p>Finish</p>", null,null)
        assertEquals("<p>Start</p><p>Finish</p>",text)
    }
    fun oldVideos() {
        val text = cleanReadingHtml("<p>Story</p><p><a href='/video'>▶ Watch video on www.example.org</a></p><iframe src='video'></iframe>",null,null)
        assertEquals("<p>Story</p>",text)
    }
}
