package dev.matrixportalx.picast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Favori adres denetimi. (org.json birim testinde sahte; burada yalnizca saf fonksiyonlar.) */
class FavoritesTest {
    @Test fun httpVeHttpsKabul() {
        assertNotNull(Favorites.safeUrl("https://ornek.com/film/1"))
        assertNotNull(Favorites.safeUrl("http://ornek.com"))
        assertEquals("https://ornek.com/a", Favorites.safeUrl("  https://ornek.com/a  "))
    }

    @Test fun tehlikeliSemalarRed() {
        listOf(
            "javascript:alert(1)", "JavaScript:alert(1)", "javascript://ornek.com/%0Aalert(1)",
            "intent://x#Intent;scheme=http;end", "file:///sdcard/a.html", "data:text/html,<b>x</b>",
            "content://x/y", "about:blank", "ftp://ornek.com",
        ).forEach { assertNull(it, Favorites.safeUrl(it)) }
    }

    @Test fun bozukAdreslerRed() {
        assertNull(Favorites.safeUrl(""))
        assertNull(Favorites.safeUrl("https://"))
        assertNull(Favorites.safeUrl("https://orn ek.com"))
        assertNull(Favorites.safeUrl("https://ornek.com/\nx"))
        assertNull(Favorites.safeUrl("https://banka.com@kotu.site/"))
        assertNull(Favorites.safeUrl("https://ornek.com/" + "a".repeat(3000)))
    }

    @Test fun ayniSayfa() {
        assertTrue(Favorites.same("https://www.ornek.com/", "http://ornek.com"))
        assertFalse(Favorites.same("https://ornek.com/a", "https://ornek.com/b"))
    }

    @Test fun baslikTemizligi() {
        assertEquals("ornek.com", Favorites.cleanTitle("  ", "https://www.ornek.com/x"))
        assertEquals("Film", Favorites.cleanTitle("Fi\u0000lm", "https://ornek.com"))
        assertEquals(120, Favorites.cleanTitle("a".repeat(500), "https://ornek.com").length)
    }
}
