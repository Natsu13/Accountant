package cz.natsu.accountant.data

import cz.natsu.accountant.num.*

import cz.natsu.accountant.time.*
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.Value
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money

/** Všechna data najednou – u osobních financí je jich málo a obrazovky tak nemusí nic dotahovat. */
data class FinanceState(
    val loaded: Boolean = false,
    val types: List<AccountType> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val transactions: List<Transaction> = emptyList(),
    val categories: List<Category> = emptyList(),
    val balances: Map<Long, Long> = emptyMap(),
    val persons: List<Person> = emptyList(),
    val debtItems: List<DebtItem> = emptyList(),
    val planned: List<PlannedPayment> = emptyList(),
    val plannedExceptions: List<PlannedException> = emptyList(),
    val priceChanges: List<PlannedPriceChange> = emptyList(),
    val loans: List<Loan> = emptyList(),
    val loanEvents: List<LoanEvent> = emptyList(),
) {
    val plannedById = planned.associateBy { it.id }
    val personById = persons.associateBy { it.id }
    val debtItemById = debtItems.associateBy { it.id }
    val typeById = types.associateBy { it.id }
    val accountById = accounts.associateBy { it.id }
    val categoryById = categories.associateBy { it.id }

    fun balance(accountId: Long) = balances[accountId] ?: 0L
    fun currencyOf(tx: Transaction) = accountById[tx.accountId]?.currency ?: "CZK"

    /**
     * Hodnota pro `@id` ve výpočtech: zůstatek účtu, částka pohybu, nebo u osoby
     * „dluží mně“ minus „dlužím já“ ve výchozí měně.
     */
    fun resolveRef(alias: String, rates: RateProvider, defaultCurrency: String, allowFormula: Boolean = true): Value? {
        // $… = součet skupiny účtů (viz resolveGroup)
        if (alias.startsWith("$")) return resolveGroup(alias, rates, defaultCurrency)
        accounts.firstOrNull { sameAlias(it.alias, alias) }?.let {
            return Value(Money.fromMinor(balance(it.id), it.currency), it.currency)
        }
        transactions.firstOrNull { sameAlias(it.alias, alias) }?.let {
            val cur = currencyOf(it)
            return Value(Money.fromMinor(it.amount, cur), cur)
        }
        planned.firstOrNull { sameAlias(it.alias, alias) }?.let {
            val cur = accountById[it.accountId]?.currency ?: defaultCurrency
            if (!it.useFormula) return Value(Money.fromMinor(it.amount, cur), cur)
            // Plán se vzorcem (např. výplata podle pracovních dnů): částka nejbližšího termínu
            if (!allowFormula) return null
            return plannedFormulaValue(it, cur, rates, defaultCurrency)
        }
        persons.firstOrNull { sameAlias(it.alias, alias) }?.let { p ->
            var sum = DECIMAL_ZERO
            for (d in debtItems) if (d.personId == p.id) {
                val v = convert(Money.fromMinor(d.amount, d.currency), d.currency, defaultCurrency, rates)
                sum = if (d.direction == DebtDirection.OWED_TO_ME) sum.dPlus(v) else sum.dMinus(v)
            }
            return Value(sum, defaultCurrency)
        }
        return null
    }

    /** Vzorec plánu spočítaný k nejbližšímu termínu (od dneška); odkazy uvnitř jen bez dalších vzorců (žádné zacyklení). */
    private fun plannedFormulaValue(p: PlannedPayment, cur: String, rates: RateProvider, defaultCurrency: String): Value? {
        val today = todayDate()
        val date = runCatching { Schedule.dates(p, today.minusDays(p.windowDays.toLong()), today.plusDays(400)).firstOrNull() }.getOrNull() ?: today
        // Vzorec mohl být psaný s desetinnou čárkou i tečkou
        for (comma in listOf(true, false)) {
            val ctx = cz.natsu.accountant.calc.CalcContext(rates, comma, defaultCurrency, date = date) {
                resolveRef(it, rates, defaultCurrency, allowFormula = false)
            }
            val v = runCatching { cz.natsu.accountant.calc.Calc.evaluateExpression(p.expression, ctx) }.getOrNull() ?: continue
            return if (v.currency == null) v.copy(currency = cur) else v
        }
        return null
    }
}
