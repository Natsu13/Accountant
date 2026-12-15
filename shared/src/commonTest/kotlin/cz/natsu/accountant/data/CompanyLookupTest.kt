package cz.natsu.accountant.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CompanyLookupTest {
    // zkrácené skutečné odpovědi ARES / VIES (12/2026)
    private val alza = """{"ico":"27082440","obchodniJmeno":"Alza.cz a.s.","sidlo":{"kodStatu":"CZ","nazevStatu":"Česká republika",
        "nazevObce":"Praha","nazevMestskeCastiObvodu":"Praha 7","nazevUlice":"Jankovcova","cisloDomovni":1522,"nazevCastiObce":"Holešovice",
        "cisloOrientacni":53,"psc":17000,"textovaAdresa":"Jankovcova 1522/53, Holešovice, 17000 Praha 7","typCisloDomovni":1},
        "pravniForma":"121","dic":"CZ27082440"}"""

    @Test fun aresSubject() {
        val c = Ares.parseSubject(alza)!!
        assertEquals("Alza.cz a.s.", c.name)
        assertEquals("27082440", c.ico)
        assertEquals("CZ27082440", c.dic)
        assertEquals("Jankovcova 1522/53", c.street)
        assertEquals("170 00", c.zip)
        assertEquals("Praha 7", c.city)
        assertEquals("CZ", c.country)
    }

    @Test fun aresVillageWithoutStreet() {
        val c = Ares.parseSubject("""{"ico":"12345678","obchodniJmeno":"Jan Novák","sidlo":{"kodStatu":"CZ","nazevObce":"Lhota",
            "nazevCastiObce":"Lhota","cisloDomovni":12,"psc":25001,"typCisloDomovni":1}}""")!!
        assertEquals("Lhota č. p. 12", c.street)
        assertEquals("250 01", c.zip)
        assertEquals("Lhota", c.city)
        assertEquals("", c.dic)
    }

    @Test fun aresNotFoundAndSearch() {
        assertNull(Ares.parseSubject("""{"kod":"NENALEZENO","popis":"Ekonomický subjekt nenalezen"}"""))
        assertNull(Ares.parseSubject("nesmysl"))
        val list = Ares.parseSearch("""{"pocetCelkem":1,"ekonomickeSubjekty":[$alza]}""")
        assertEquals(listOf("Alza.cz a.s."), list.map { it.name })
        assertTrue(Ares.searchBody("alza").contains("\"obchodniJmeno\":\"alza\""))
    }

    @Test fun vies() {
        assertEquals("https://ec.europa.eu/taxation_customs/vies/rest-api/ms/CZ/vat/27082440", Vies.url("cz 27082440"))
        assertEquals("EL" to "123456789", Vies.split("GR123456789"))
        assertNull(Vies.url("27082440"))
        val r = Vies.parse("""{"isValid":true,"userError":"VALID","name":"Alza.cz a.s.",
            "address":"Jankovcova 1522/53\nPRAHA 7 - HOLEŠOVICE\n170 00  PRAHA 7"}""")!!
        assertTrue(r.valid)
        assertEquals("Alza.cz a.s.", r.name)
        assertEquals("Jankovcova 1522/53", r.street)
        assertEquals("170 00", r.zip)
        assertEquals("PRAHA 7", r.city)
        val bad = Vies.parse("""{"isValid":false,"userError":"INVALID","name":"---","address":"---"}""")!!
        assertFalse(bad.valid)
        assertEquals("", bad.name)
        assertNull(Vies.parse("""{"errorWrappers":[{"error":"MS_UNAVAILABLE"}]}"""))
    }
}
