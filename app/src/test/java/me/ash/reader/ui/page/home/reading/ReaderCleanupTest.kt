package me.ash.reader.ui.page.home.reading

import org.junit.Assert.*
import org.junit.Test

class ReaderCleanupTest {
    @Test fun hinduNavigationAndStandfirst() {
        val result = cleanReadingHtml("<img src='lead'><ul><li>Live Now</li><li>News</li><li>Business</li><li>Sport</li></ul><h2><strong>Deduction of SDRF from central drought assistance angers state government</strong></h2><p>Body</p>",null,"https://www.thehindu.com/opinion/editorial/")
        assertFalse(result.contains("Live Now"))
        assertFalse(result.contains("<h2"))
        assertFalse(result.contains("<strong"))
        assertTrue(result.contains("SDRF") && result.contains("lead") && result.contains("Body"))
    }
    @Test fun newslaundry() {
        val result = cleanReadingHtml("<p>By:</p><p>Date:</p><ul><li> </li><li>&nbsp;</li><li><a href='#'></a></li></ul><p>Read in app</p><p>Interview</p>",null,null)
        assertEquals("<p>Interview</p>",result)
    }
    @Test fun unseenPublisher() {
        val links = (1..6).joinToString("") { "<li><a href='/section/$it'>Topic $it</a></li>" }
        val result = cleanReadingHtml("<ul>"+links+"</ul><p>Download now</p><ol><li>First fact</li><li>Second fact</li></ol><h3>About the author</h3><p>Asha is a reporter.</p><p>Next paragraph</p><a href='/file.pdf'>Open original PDF</a>",null,"https://example.org/item")
        assertFalse(result.contains("Topic") || result.contains("reporter") || result.contains("Download now"))
        assertTrue(result.contains("Next paragraph") && result.contains("First fact") && result.contains("file.pdf"))
    }
    @Test fun youtube() {
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk", youtubeWatchUrl("https://www.youtube-nocookie.com/embed/abcdefghijk?rel=0"))
        assertNull(youtubeWatchUrl("https://example.org/embed/abcdefghijk"))
    }
}
