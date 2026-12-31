package cz.natsu.accountant.calc

import cz.natsu.accountant.data.CzechHolidays
import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.*
import kotlin.math.abs
import kotlin.math.pow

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
        is Percent -> eval(n.expr).let { it.copy(amount = it.amount.dDiv64(HUNDRED)) }
        is Neg -> eval(n.expr).let { it.copy(amount = it.amount.dNeg()) }
        is Bin -> {
            val l = eval(n.l)
            // „50 - 20 %“ jako na kalkulačce: procenta z toho, co je vlevo
            if (ctx.relativePercent && n.r is Percent && (n.op == "+" || n.op == "-")) {
                val part = l.amount.dTimes64(eval(n.r).amount)
                l.copy(amount = if (n.op == "+") l.amount.dPlus(part) else l.amount.dMinus(part))
            } else binary(n.op, l, eval(n.r))
        }
        is Call -> {
            val args = n.args.map { eval(it) }
            try {
                call(n.name, args)
            } catch (e: CalcException) {
                throw if (e.pos == null) CalcException(e.message ?: "", n.pos, n.end) else e
            }
        }
    }

    private fun inCurrencyOf(v: Value, target: String?): Decimal =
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
            Value(if (op == "+") pl.amount.dPlus(b) else pl.amount.dMinus(b), cur)
        }
        "*" -> {
            if (l.currency != null && r.currency != null) throw CalcException("Nelze násobit dvě částky s měnou")
            Value(l.amount.dTimes64(r.amount), l.currency ?: r.currency)
        }
        "/" -> {
            if (r.amount.dSignum() == 0) throw CalcException("Dělení nulou")
            when {
                l.currency != null && r.currency != null ->
                    Value(l.amount.dDiv64(inCurrencyOf(r, l.currency)))
                r.currency != null -> throw CalcException("Nelze dělit číslo částkou s měnou")
                else -> Value(l.amount.dDiv64(r.amount), l.currency)
            }
        }
        "^" -> {
            if (l.currency != null || r.currency != null) throw CalcException("Mocnina nejde s měnou")
            val exp = r.amount
            val intExp = exp.dIntExactOrNull()
            if (intExp != null && abs(intExp) <= 999) {
                if (intExp < 0 && l.amount.dSignum() == 0) throw CalcException("Dělení nulou")
                Value(l.amount.dPow64(intExp))
            } else {
                val d = l.amount.dToDouble().pow(exp.dToDouble())
                if (d.isNaN() || d.isInfinite()) throw CalcException("Mocninu nejde spočítat")
                Value(decimalOf64(d))
            }
        }
        else -> throw CalcException("Neznámá operace '$op'")
    }

    private fun call(name: String, args: List<Value>): Value {
        fun need(count: IntRange) {
            if (args.size !in count) throw CalcException("Funkce $name: špatný počet argumentů")
        }
        fun num(n: Int) = Value(decimal(n.toLong()))
        return when (name.lowercase()) {
            "round", "zaokrouhli" -> {
                need(1..2)
                val digits = args.getOrNull(1)?.amount?.dToInt() ?: 0
                args[0].copy(amount = args[0].amount.dSetScale(digits, Rounding.HALF_UP))
            }
            "floor" -> { need(1..1); args[0].copy(amount = args[0].amount.dSetScale(0, Rounding.FLOOR)) }
            "ceil" -> { need(1..1); args[0].copy(amount = args[0].amount.dSetScale(0, Rounding.CEILING)) }
            "abs" -> { need(1..1); args[0].copy(amount = args[0].amount.dAbs()) }
            "min", "max" -> {
                if (args.isEmpty()) throw CalcException("Funkce $name: chybí argumenty")
                val cur = args.firstNotNullOfOrNull { it.currency }
                val values = args.map { inCurrencyOf(it, cur) }
                val min = name.lowercase() == "min"
                Value(values.reduce { a, b -> if (if (min) b.dCmp(a) < 0 else b.dCmp(a) > 0) b else a }, cur)
            }
            "pracovni_dny", "pracovnidny" -> {
                // pracovni_dny() = tento měsíc, pracovni_dny(n) = n měsíců zpět, pracovni_dny(rok; měsíc)
                val first = localDate(today().yearNum, today().monthNum, 1)
                val (y, m) = when (args.size) {
                    0 -> first.yearNum to first.monthNum
                    1 -> first.addMonths(-args[0].amount.dToInt().toLong()).let { it.yearNum to it.monthNum }
                    2 -> args[0].amount.dToInt() to args[1].amount.dToInt()
                    else -> throw CalcException("pracovni_dny(), pracovni_dny(n) nebo pracovni_dny(rok; měsíc)")
                }
                if (m !in 1..12) throw CalcException("Neplatný měsíc $m")
                num(CzechHolidays.workingDays(y, m))
            }
            "dny_v_mesici" -> { need(0..0); num(today().monthLength) }
            "den" -> { need(0..0); num(today().dayNum) }
            "mesic" -> { need(0..0); num(today().monthNum) }
            "rok" -> { need(0..0); num(today().yearNum) }
            else -> throw CalcException("Neznámá funkce '$name'")
        }
    }

    private fun today(): LocalDate = ctx.date ?: todayDate()

    companion object {
        private val HUNDRED = decimal(100L)
    }
}
