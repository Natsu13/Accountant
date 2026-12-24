package cz.natsu.accountant.data

import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.time.*
import kotlin.math.abs
import kotlin.test.*

class EvidenceTest {
    private fun day(y: Int, m: Int, d: Int) = localDate(y, m, d).toEpochDay()
    private fun plain(s: String) = s.replace(Regex("[\\u00A0\\u202F]"), " ")

    // ---------- půjčky ----------
    private val loan = Loan(id = 1, name = "Hypotéka", currency = "CZK", principal = 300_000_000, startDate = day(2025, 1, 15), rate = 5.0, payment = 1_979_867, payDay = 15, color = 0)

    @Test fun loanMatchesAnnuity() {
        // 3 mil. Kč na 5 % a 20 let = splátka 19 798,67 Kč
        val p = Loans.plan(loan, emptyList())
        assertEquals(1_250_000, p.rows[0].interest); assertEquals(day(2025, 2, 15), p.rows[0].day)
        assertTrue(p.rows.size in 240..241, "${p.rows.size}")
        assertTrue(abs(p.interest - 175_168_000) < 60_000, "${p.interest}")
        assertEquals(300_000_000, p.rows.sumOf { it.principal })
        assertEquals(0, Loans.balance(loan, emptyList(), p, day(2025, 1, 14)))
        assertEquals(300_000_000, Loans.balance(loan, emptyList(), p, day(2025, 2, 14)))
    }
    @Test fun loanExtraAndNewRate() {
        val today = localDate(2025, 6, 20)
        val e = LoanEvent(id = 1, loanId = 1, day = day(2025, 6, 16), amount = 50_000_000)
        val s = Loans.status(loan, listOf(e), today)
        val without = Loans.status(loan, emptyList(), today)
        assertEquals(50_000_000, without.balance - s.balance)
        val (saved, months) = Loans.whatIf(loan, emptyList(), 50_000_000, 0, today)!!
        assertTrue(saved > 50_000_000 && months in 50..70, "$saved $months")
        assertTrue(Loans.whatIf(loan, emptyList(), 0, 200_000, today)!!.second > 20)
        // vyšší sazba od refinancování → splátka nestačí na úrok
        assertNull(Loans.plan(loan, listOf(LoanEvent(loanId = 1, day = day(2026, 1, 15), rate = 9.0))).end)
        // splaceno najednou
        val done = Loans.status(loan, listOf(e.copy(amount = 400_000_000)), localDate(2026, 1, 1))
        assertTrue(done.done || done.balance < 1_000_000, "${done.balance}")
        assertEquals("1 rok a 2 měsíce", Loans.duration(14)); assertEquals("5 let", Loans.duration(60))
        assertEquals("4,89", Loans.number(4.89, true)); assertEquals(4.89, Loans.parse("4,89")); assertNull(Loans.parse("x"))
    }
    @Test fun loanWithoutInterestAndEndOfMonth() {
        val l = loan.copy(principal = 30_000, rate = 0.0, payment = 10_000, payDay = 31, startDate = day(2026, 1, 31))
        val p = Loans.plan(l, emptyList())
        assertEquals(listOf(day(2026, 2, 28), day(2026, 3, 31), day(2026, 4, 30)), p.rows.map { it.day })
        assertEquals(day(2026, 4, 30), p.end)
    }
    @Test fun loanInNetWorth() {
        val fin = FinanceState(loaded = true, accounts = listOf(acc(1, 100_000)), loans = listOf(loan.copy(principal = 30_000, rate = 0.0, payment = 10_000)))
        val d = day(2025, 2, 15)
        assertEquals(80_000, NetWorth.series(fin, d, d, "CZK", NoRates).last().total)
        assertEquals(100_000, NetWorth.series(fin, d, d, "CZK", NoRates, withDebts = false).last().total)
        assertEquals(100_000, NetWorth.series(fin, day(2025, 1, 1), day(2025, 1, 1), "CZK", NoRates).last().total)
    }

    // ---------- denní limit ----------
    private fun acc(id: Long, initial: Long, overview: Boolean = true) = Account(id = id, alias = "u$id", name = "Účet $id", typeId = 1, currency = "CZK", color = 0, initialBalance = initial, inOverview = overview)
    private val today = localDate(2026, 12, 24)
    private fun plan(id: Long, title: String, amount: Long, d: LocalDate, kind: TxKind = TxKind.EXPENSE, to: Long? = null) =
        PlannedPayment(id = id, alias = "p$id", kind = kind, accountId = 1, toAccountId = to, amount = amount, title = title, startDate = d.toEpochDay(), recurrence = Recurrence.MONTHLY)
    private fun daily(txs: List<Transaction>, plans: List<PlannedPayment>, reserve: Long = 0): DailyLimit.Result {
        val accounts = listOf(acc(1, 1_000_000), acc(2, 5_000_000))
        val fin = FinanceState(loaded = true, accounts = accounts, transactions = txs, planned = plans, balances = Balances.compute(accounts, txs))
        val occ = Occurrences.build(plans, emptyList(), txs, today.minusDays(60), today.plusDays(DailyLimit.HORIZON_DAYS), emptyList(), plans) { p, _ -> p.amount to null }
        return DailyLimit.compute(fin, DailyLimit.withoutGoals(accounts, listOf(Goal(id = 1, name = "Auto", target = 1, currency = "CZK", accountId = 2, color = 0))), occ, today, "CZK", NoRates, reserve)
    }
    private fun spend(amount: Long) = Transaction(id = 9, alias = "t9", kind = TxKind.EXPENSE, accountId = 1, amount = amount, timestamp = startOfDayMillis(today), title = "Oběd")

    @Test fun dailyUntilSalary() {
        val plans = listOf(plan(1, "Výplata", 3_000_000, localDate(2027, 1, 3), TxKind.INCOME), plan(2, "Podíl", 5_000, localDate(2026, 12, 27), TxKind.INCOME),
            plan(3, "Nájem", 400_000, localDate(2026, 12, 28)), plan(4, "Po výplatě", 100_000, localDate(2027, 1, 5)), plan(5, "Spoření", 100_000, localDate(2026, 12, 30), TxKind.TRANSFER, 2))
        val r = daily(emptyList(), plans, reserve = 100_000)
        assertEquals("Výplata", r.income); assertEquals(10, r.days)
        assertEquals(500_000, r.planned); assertEquals(400_000, r.free); assertEquals(40_000, r.left)
        val s = daily(listOf(spend(10_000)), plans, reserve = 100_000)
        assertEquals(40_000, s.perDay); assertEquals(30_000, s.left)
        assertEquals("Dnes už padlo 100,00 Kč z 400,00 Kč.", plain(DailyLimit.hint(s, true)))
        val over = daily(listOf(spend(100_000)), plans, reserve = 100_000)
        assertEquals("Dnešní limit překročen o", DailyLimit.title(over)); assertEquals(300_000L / 9, over.tomorrow)
        assertEquals("Do výplaty chybí", DailyLimit.title(daily(emptyList(), plans, reserve = 900_000)))
    }
    @Test fun dailyWithoutIncome() {
        val r = daily(emptyList(), emptyList())
        assertEquals(localDate(2027, 1, 1), r.until); assertEquals(8, r.days); assertEquals(125_000, r.left)
        assertEquals("Do konce měsíce zbývá 8 dní", DailyLimit.until(r))
    }

    // ---------- energie ----------
    private val meter = Meter(id = 1, name = "Byt", kind = "ELECTRICITY", unit = "kWh", currency = "CZK", price = 6.0, fixed = 10_000, advance = 150_000, periodStart = day(2024, 1, 1))
    private fun reading(d: Long, v: Double) = MeterReading(id = d, meterId = 1, day = d, value = v)
    @Test fun meterLinear() {
        val e = Meters.estimate(meter, listOf(reading(day(2026, 1, 1), 1000.0), reading(day(2026, 4, 11), 1500.0)), localDate(2026, 4, 12))!!
        assertEquals(500.0, e.used); assertEquals(1825.0, e.expected, 0.01); assertFalse(e.seasonal)
        assertEquals(1_095_000 + 120_000, e.cost); assertEquals(585_000, e.difference)
        assertEquals("Čeká tě přeplatek" to "≈ 5 850,00 Kč", Meters.headline(meter, e, true).let { it.first to plain(it.second) })
        assertNull(Meters.estimate(meter, listOf(reading(day(2026, 1, 1), 1.0)), localDate(2026, 4, 12)))
    }
    @Test fun meterSeasonalAndReplaced() {
        // loni 800 do dubna a 200 zbytek; letos do dubna 400 → zbytek 100
        val l = listOf(reading(day(2025, 1, 1), 0.0), reading(day(2025, 4, 11), 800.0), reading(day(2026, 1, 1), 1000.0), reading(day(2026, 4, 11), 1400.0))
        val e = Meters.estimate(meter, l, localDate(2026, 4, 12))!!
        assertTrue(e.seasonal); assertEquals(500.0, e.expected, 0.5)
        // nový měřič začal od nuly
        val r = Meters.estimate(meter, listOf(reading(day(2026, 1, 1), 1000.0), reading(day(2026, 2, 1), 30.0)), localDate(2026, 2, 2))!!
        assertEquals(30.0, r.used)
    }

    // ---------- poukazy ----------
    @Test fun vouchers() {
        val v = Voucher(id = 1, name = "Alza", currency = "CZK", initial = 100_000, remaining = 40_000, expires = day(2026, 12, 31), color = 0)
        assertTrue(Vouchers.soon(v, today)); assertEquals("Platí do 31. 12. 2026, ještě 7 dní", Vouchers.validity(v, today))
        assertEquals("400,00 Kč z 1 000,00 Kč", plain(Vouchers.value(v, true)!!))
        val card = v.copy(id = 2, name = "Klub", initial = null, remaining = null, expires = null)
        val gone = v.copy(id = 3, expires = day(2026, 1, 1))
        assertEquals(listOf(1L, 2L, 3L), Vouchers.sort(listOf(gone, card, v), today).map { it.id })
        assertEquals("EAN_13", Barcodes.guess("8594001022038"))
        assertEquals("CODE_128", Barcodes.guess("KLUB-123")); assertEquals("QR_CODE", Barcodes.guess("žluť"))
    }
}
