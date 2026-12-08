package cz.natsu.accountant.calc

import java.math.BigDecimal
import java.math.RoundingMode
import cz.natsu.accountant.data.CzechHolidays
import java.time.LocalDate
import java.time.YearMonth

class Evaluator(
    private val ctx: CalcContext,
    val vars: MutableMap<String, Value> = linkedMapOf(),
) {
    fun eval(n: Node): Value = when (n) {
        is Num -> Value(n.v)
        is Var -> vars[n.name] ?: throw CalcException("Neznámá proměnná '${n.name}'", n.pos, n.end)
        is Ref -> ctx.refs(n.alias) ?: run {
            val hint = ctx.refHint(n.alias)?.let { " – myslíš $it?" } ?: ""
            throw CalcException(
                if (n.alias.startsWith("$")) "Neznámý součet účtů '${n.alias}'$hint" else "Neznámé ID '@${n.alias}'$hint", n.pos, n.end,
            )
        }
        is WithCurrency -> {
            val v = eval(n.expr)
            if (v.currency == null) Value(v.amount, n.currency)
            else Value(convert(v.amount, v.currency, n.currency, ctx.rates), n.currency)
        }
        is Percent -> eval(n.expr).let { it.copy(amount = it.amount.divide(HUNDRED, CALC_MC)) }
        is Neg -> eval(n.expr).let { it.copy(amount = it.amount.negate()) }
        is Bin -> binary(n.op, eval(n.l), eval(n.r))
        is Call -> {
            val args = n.args.map { eval(it) }
            try {
                call(n.name, args)
            } catch (e: CalcException) {
                throw if (e.pos == null) CalcException(e.message ?: "", n.pos, n.end) else e
            }
        }
    }

    private fun inCurrencyOf(v: Value, target: String?): BigDecimal =
        if (target == null || v.currency == null || v.currency == target) v.amount
        else convert(v.amount, v.currency, target, ctx.rates)

    private fun promote(v: Value, other: Value): Value =
        if (v.currency == null && other.currency != null && ctx.defaultCurrency != null) v.copy(currency = ctx.defaultCurrency)
        else v

    private fun binary(op: String, l: Value, r: Value): Value = when (op) {
        "+", "-" -> {
            val pl = promote(l, r)
            val pr = promote(r, l)
            val cur = pl.currency ?: pr.currency
            val b = inCurrencyOf(pr, pl.currency)
            Value(if (op == "+") pl.amount.add(b) else pl.amount.subtract(b), cur)
        }
        "*" -> {
            if (l.currency != null && r.currency != null) throw CalcException("Nelze násobit dvě částky s měnou")
            Value(l.amount.multiply(r.amount, CALC_MC), l.currency ?: r.currency)
        }
        "/" -> {
            if (r.amount.signum() == 0) throw CalcException("Dělení nulou")
            when {
                l.currency != null && r.currency != null ->
                    Value(l.amount.divide(inCurrencyOf(r, l.currency), CALC_MC))
                r.currency != null -> throw CalcException("Nelze dělit číslo částkou s měnou")
                else -> Value(l.amount.divide(r.amount, CALC_MC), l.currency)
            }
        }
        "^" -> {
            if (l.currency != null || r.currency != null) throw CalcException("Mocnina nejde s měnou")
            val exp = r.amount
            val intExp = runCatching { exp.intValueExact() }.getOrNull()
            if (intExp != null && kotlin.math.abs(intExp) <= 999) {
                if (intExp < 0 && l.amount.signum() == 0) throw CalcException("Dělení nulou")
                Value(l.amount.pow(intExp, CALC_MC))
            } else {
                val d = Math.pow(l.amount.toDouble(), exp.toDouble())
                if (d.isNaN() || d.isInfinite()) throw CalcException("Mocninu nejde spočítat")
                Value(BigDecimal(d, CALC_MC))
            }
        }
        else -> throw CalcException("Neznámá operace '$op'")
    }

    private fun call(name: String, args: List<Value>): Value {
        fun need(count: IntRange) {
            if (args.size !in count) throw CalcException("Funkce $name: špatný počet argumentů")
        }
        return when (name.lowercase()) {
            "round", "zaokrouhli" -> {
                need(1..2)
                val digits = args.getOrNull(1)?.amount?.toInt() ?: 0
                args[0].copy(amount = args[0].amount.setScale(digits, RoundingMode.HALF_UP))
            }
            "floor" -> { need(1..1); args[0].copy(amount = args[0].amount.setScale(0, RoundingMode.FLOOR)) }
            "ceil" -> { need(1..1); args[0].copy(amount = args[0].amount.setScale(0, RoundingMode.CEILING)) }
            "abs" -> { need(1..1); args[0].copy(amount = args[0].amount.abs()) }
            "min", "max" -> {
                if (args.isEmpty()) throw CalcException("Funkce $name: chybí argumenty")
                val cur = args.firstNotNullOfOrNull { it.currency }
                val values = args.map { inCurrencyOf(it, cur) }
                Value(if (name.lowercase() == "min") values.min() else values.max(), cur)
            }
            "pracovni_dny", "pracovnidny" -> {
                // pracovni_dny() = tento měsíc, pracovni_dny(n) = n měsíců zpět, pracovni_dny(rok; měsíc)
                val ym = when (args.size) {
                    0 -> YearMonth.from(today())
                    1 -> YearMonth.from(today()).minusMonths(args[0].amount.toLong())
                    2 -> YearMonth.of(args[0].amount.toInt(), args[1].amount.toInt())
                    else -> throw CalcException("pracovni_dny(), pracovni_dny(n) nebo pracovni_dny(rok; měsíc)")
                }
                Value(BigDecimal(CzechHolidays.workingDays(ym)))
            }
            "dny_v_mesici" -> { need(0..0); Value(BigDecimal(today().lengthOfMonth())) }
            "den" -> { need(0..0); Value(BigDecimal(today().dayOfMonth)) }
            "mesic" -> { need(0..0); Value(BigDecimal(today().monthValue)) }
            "rok" -> { need(0..0); Value(BigDecimal(today().year)) }
            else -> throw CalcException("Neznámá funkce '$name'")
        }
    }

    private fun today(): LocalDate = ctx.date ?: LocalDate.now()

    companion object {
        private val HUNDRED = BigDecimal(100)
    }
}
