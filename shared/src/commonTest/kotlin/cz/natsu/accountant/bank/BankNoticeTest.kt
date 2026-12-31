package cz.natsu.accountant.bank

import cz.natsu.accountant.data.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BankNoticeTest {
    private val hour = 3_600_000L
    private fun tx(amount: Long, foreign: Long? = null, estimate: Boolean = foreign != null, source: String? = null, ts: Long = 100 * hour, id: Long = 1, account: Long = 1) =
        Transaction(id = id, alias = "t$id", kind = TxKind.EXPENSE, accountId = account, amount = amount, timestamp = ts, title = "Nákup", source = source,
            foreignAmount = foreign, foreignCurrency = foreign?.let { "JPY" }, foreignEstimate = estimate)
    private fun link(n: BankNotice, t: Transaction, bank: String = "Air Bank", ts: Long = 101 * hour) = BankNotices.matchTransaction(n, bank, 1, "CZK", ts, listOf(t)) != null

    /** Nákup za 2 500 ¥ odhadnutý na 340 Kč; banka strhne podle svého kurzu. */
    @Test fun linksPurchaseWithBankRate() {
        val shop = tx(34_000, 2_500)
        val czk = BankNotice(35_120, "CZK", false, "LAWSON")
        assertEquals(true, link(czk, shop))
        assertEquals(true, link(BankNotice(2_500, "JPY", false, ""), shop))
        assertEquals(false, link(BankNotice(2_600, "JPY", false, ""), shop))
        assertEquals(false, link(czk.copy(amount = 40_000), shop))
        assertEquals(false, link(czk.copy(income = true), shop))
        assertEquals(false, link(czk, shop, ts = 113 * hour))
        assertEquals(false, link(czk, shop.copy(accountId = 2)))
        // skutečná částka už známá, nebo pohyb bez cizí měny: musí sedět přesně
        assertEquals(false, link(czk, shop.copy(foreignEstimate = false)))
        assertEquals(true, link(czk, tx(35_120)))
        // stejná banka podruhé = jiná platba; Wallet a po něm banka = ta samá
        assertEquals(false, link(czk, shop.copy(source = "notice:Air Bank")))
        assertEquals(true, link(czk, shop.copy(source = "notice:auto:Google Wallet")))
    }

    @Test fun findsPaymentRecordedBeforePurchase() {
        val yen = ForeignAmount(2_500, "JPY")
        fun find(t: Transaction, cost: Long, f: ForeignAmount?, now: Long = 101 * hour) = BankNotices.matchRecorded(cost, f, 1, now, listOf(t)).isNotEmpty()
        val bank = tx(35_120, source = "notice:auto:Air Bank")
        assertEquals(true, find(bank, 34_000, yen))
        assertEquals(false, find(bank, 34_000, null))
        assertEquals(true, find(bank, 35_120, null))
        assertEquals(false, find(bank.copy(source = null), 35_120, null))
        assertEquals(false, find(bank, 34_000, yen, now = 103 * hour))
        assertEquals(true, find(tx(34_000, 2_500, source = "notice:Google Wallet"), 34_000, yen))
    }

    @Test fun rescaleKeepsTotalAndShares() {
        fun item(a: Long, p: Long? = null) = TransactionItem(transactionId = 1, name = "x", amount = a, personId = p?.let { 1 }, personAmount = p)
        val out = ForeignPay.rescale(listOf(item(10_000, 5_000), item(25_001), item(-1_001)), 34_000, 35_120)
        assertEquals(35_120, out.sumOf { it.amount })
        assertEquals(5_165L, out[0].personAmount)
        assertEquals(34_000, ForeignPay.rescale(out, 35_120, 34_000).sumOf { it.amount })
    }

    private fun p(title: String, text: String) = BankNotices.parse(title, text)

    @Test fun cardPayment() {
        assertEquals(BankNotice(24590, "CZK", false, "ALBERT"),
            p("Platba kartou", "Zaplatili jste 245,90 Kč u ALBERT 0123, Praha. Zůstatek 12 345,67 Kč"))
        assertEquals(BankNotice(113301, "CZK", false, "KAUFLAND CZ"),
            p("Air Bank", "Platba kartou 1 133,01 CZK v KAUFLAND CZ 1010 Vitkovicka"))
        assertEquals(BankNotice(4900, "CZK", false, "KAVARNA"), p("Platba kartou", "Obchodník: KAVARNA, částka −49,00 Kč"))
    }

    /** Skutečné oznámení Air Bank (prosinec 2026). */
    @Test fun airBankReal() {
        assertEquals(BankNotice(1_081_109, "CZK", false, "KICKSTARTER.COM"),
            p("💳 Platba kartou", "10 811,09 CZK u KICKSTARTER.COM\n⚠️ Zůstatek je 1 794,22 CZK, Natsu"))
        assertEquals(BankNotice(24590, "CZK", false, "ALBERT"),
            p("💳 Platba kartou", "245,90 CZK u ALBERT 0123\nZůstatek je 12 345,67 CZK, Natsu"))
    }

    @Test fun foreignCurrency() {
        assertEquals(BankNotice(2000, "USD", false, "KICKSTARTER.COM"), p("Platba kartou", "Platba 20,00 USD u KICKSTARTER.COM"))
        assertEquals(BankNotice(1250, "EUR", false, "SPAR"), p("Platba kartou", "€12.50 v SPAR 4021 Zagreb"))
    }

    @Test fun thousandsWithNonBreakingSpace() {
        for (sp in listOf(" ", " ", " ", " "))
            assertEquals(103870L, p("Platba kartou", "Platba 1${sp}038,70 Kč u ALBERT")?.amount, "mezera U+${sp[0].code.toString(16)}")
    }

    @Test fun income() {
        assertEquals(BankNotice(2_000_000, "CZK", true, "Jan Novák"),
            p("Příchozí platba", "Na účet vám přišlo 20 000,00 Kč od Jan Novák"))
        assertEquals(BankNotice(15000, "CZK", true, ""), p("Air Bank", "Připsáno +150,00 CZK na účet"))
        assertEquals("Alza.cz a.s.", p("Příchozí platba", "Na účet vám přišlo 8 500,00 Kč od Alza.cz a.s.")!!.merchant)
    }

    @Test fun balanceIsNotTheAmount() {
        assertEquals(10000L, p("Platba kartou", "Zůstatek 5 000,00 Kč, platba 100,00 Kč u LIDL")!!.amount)
    }

    @Test fun accountByText() {
        val rules = listOf(Triple(1L, "Běžný účet", ""), Triple(2L, "*1234", ""), Triple(3L, "", "fio"), Triple(4L, "Spoření", "fio"))
        assertEquals(1L, BankNotices.accountFor("airbank", "Platba z účtu BEZNY UCET", rules, 9))
        assertEquals(2L, BankNotices.accountFor("airbank", "Platba kartou *1234 u ALBERT", rules, 9))
        assertEquals(9L, BankNotices.accountFor("airbank", "Platba u ALBERT", rules, 9))
        // vše z Fio → 3, ale text má přednost
        assertEquals(3L, BankNotices.accountFor("fio", "Platba u ALBERT", rules, 9))
        assertEquals(4L, BankNotices.accountFor("fio", "Příjem na Spoření", rules, 9))
        assertEquals(9L, BankNotices.accountFor("csas", "Příjem na Spoření", rules, 9))
        assertEquals(0L, BankNotices.accountFor("airbank", "Platba u ALBERT", listOf(Triple(1L, " ", "")), 0))
    }

    @Test fun fio() {
        assertEquals(BankNotice(35000, "CZK", false, "ALBERT PRAHA"),
            p("Fio banka", "Výdaj na kontě: 2001234567 Částka: 350,00 CZK VS: 123 US: ALBERT PRAHA Zůstatek: 12 000,00 CZK"))
        assertEquals(BankNotice(100000, "CZK", true, "Jan Novak"),
            p("Fio banka", "Prijem na konte: 2001234567 Castka: 1 000,00 Kc VS: 1 US: Jan Novak Zustatek: 5 000,00 Kc"))
    }

    @Test fun ceskaSporitelna() {
        assertEquals(BankNotice(24900, "CZK", false, "LIDL DEKUJE ZA NAKUP"), p("Platba kartou", "249,00 CZK, LIDL DEKUJE ZA NAKUP, Praha"))
        assertEquals(BankNotice(150000, "CZK", true, "Petr Svoboda"),
            p("Příchozí platba", "Na váš účet přišla platba 1 500,00 CZK od Petr Svoboda"))
    }

    @Test fun csobKb() {
        assertEquals(BankNotice(19900, "CZK", false, "TESCO PRAHA"), p("ČSOB", "Karta *1234: transakce 199,00 CZK, TESCO PRAHA"))
        assertEquals(BankNotice(12300, "CZK", false, "ALBERT HM"), p("KB", "Platba kartou 123,00 CZK v ALBERT HM"))
        assertEquals(BankNotice(50000, "CZK", false, "Nájem s.r.o."), p("Odchozí platba", "Odchozí platba 500,00 Kč, příjemce: Nájem s.r.o."))
        assertEquals(123400L, p("Platba", "CZK 1 234,00 u ALBERT")!!.amount)
    }

    @Test fun englishApps() {
        assertEquals(BankNotice(1250, "EUR", false, "Tesco"), p("🛒 Tesco", "Paid €12.50 with your card"))
        assertEquals(BankNotice(5000, "EUR", true, "John Smith"), p("Revolut", "You received €50.00 from John Smith"))
        assertEquals(BankNotice(123450, "CZK", false, "Albert"), p("Wise", "Spent 1,234.50 CZK at Albert"))
        assertEquals(BankNotice(24590, "CZK", false, "Albert"),
            BankNotices.parse("Albert", "245,90 Kč · Visa •••• 1234", BankProfiles.byId("gwallet")))
    }

    @Test fun customWords() {
        val w = NoticeWords.DEFAULT.with(WordKind.INCOME, NoticeWords.DEFAULT.income + "dobropis")
        assertEquals(true, BankNotices.parse("Banka", "Dobropis 100,00 Kč u ALZA", words = w)!!.income)
        assertNull(BankNotices.parse("Banka", "Platba 100,00 Kč u ALZA – test", words = NoticeWords.DEFAULT.with(WordKind.IGNORE, listOf("test"))))
        // „příjem“ v uvozovkách: celé slovo, „příjemce“ není příjem
        assertEquals(false, p("Odchozí", "Platba 500,00 Kč, příjemce: Nájem")!!.income)
    }

    @Test fun analysis() {
        val a = BankNotices.analyze("💳 Platba kartou", "10 811,09 CZK u KICKSTARTER.COM\n⚠️ Zůstatek je 1 794,22 CZK, Natsu")
        assertEquals("10 811,09 CZK", a.all.substring(a.amount!!))
        assertEquals("KICKSTARTER.COM", a.all.substring(a.merchant!!))
        assertEquals(listOf("1 794,22 CZK"), a.balanceAmounts.map { a.all.substring(it) })
        assertEquals(listOf("Platba kartou", "Zůstatek"), a.hits.map { a.all.substring(it.range) })
        assertEquals("Výdaj – slovo „platba kartou“", a.direction)
        val b = BankNotices.analyze("KB", "Platba 120,00 Kč u ALBERT byla zamítnuta")
        assertNull(b.notice)
        assertEquals("Není platba: slovo „zamítnut“", b.verdict)
        assertEquals("€12.50", BankNotices.analyze("Tesco", "Paid €12.50").let { it.all.substring(it.amount!!) })
    }

    @Test fun profiles() {
        assertEquals("fio", BankProfiles.ALL.first { it.matches("cz.fio.sb2") }.id)
        assertEquals("airbank", BankProfiles.ALL.first { it.matches("cz.airbank.android") }.id)
        assertNull(BankProfiles.ALL.firstOrNull { it.matches("cz.kbx.app") })
    }

    @Test fun ignored() {
        assertNull(p("Air Bank", "Přihlášení do internetového bankovnictví"))
        assertNull(p("Platba kartou", "Platba 120,00 Kč u ALBERT byla zamítnuta"))
        assertNull(p("Air Bank", "Máme pro vás novinky"))
        assertNull(p("George", "Ověřte platbu 500,00 Kč v aplikaci"))
        assertNull(p("Revolut", "Payment of €10.00 declined"))
        assertNull(p("KB", "Získejte odměnu 500 Kč za doporučení"))
    }
}
