package dev.matrixportalx.picast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class VideoSnifferTest {
    private fun media(headers: Map<String, String>) =
        FoundMedia("https://cdn.site/a.m3u8", "hls", "https://oynatici.site/embed/1", "https://oynatici.site", "Film", headers)

    @Test fun gercekBasliklarOnceGelir() {
        val h = VideoSniffer.headersFor(
            media(mapOf("referer" to "https://ust.site/", "user-agent" to "Gecko UA", "cookie" to "a=1")),
            "Yedek UA",
        )
        assertEquals("https://ust.site/", h["referer"])
        assertEquals("Gecko UA", h["user_agent"])
        assertEquals("a=1", h["cookie"])
        assertEquals("https://oynatici.site", h["origin"])
    }

    @Test fun baslikYoksaCerceveVeMotorUA() {
        val h = VideoSniffer.headersFor(media(emptyMap()), "Motor UA")
        assertEquals("https://oynatici.site/embed/1", h["referer"])
        assertEquals("Motor UA", h["user_agent"])
        assertFalse(h.containsKey("cookie"))
    }

    @Test fun satirSonuIcerenBaslikReddedilir() {
        assertNull(VideoSniffer.cleanHeader("a=1\r\nX-Evil: 1", 100))
        assertNull(VideoSniffer.cleanHeader("x".repeat(101), 100))
        assertEquals("a=1", VideoSniffer.cleanHeader("a=1", 100))
    }

    @Test fun uzantidanTur() {
        assertEquals("hls", VideoSniffer.kindFromUrl("https://a.b/x/master.m3u8?t=1"))
        assertEquals("dash", VideoSniffer.kindFromUrl("https://a.b/x.mpd"))
        assertEquals("mp4", VideoSniffer.kindFromUrl("https://a.b/x.mp4#t=3"))
        assertNull(VideoSniffer.kindFromUrl("javascript:a.m3u8"))
    }
}
