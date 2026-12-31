package cz.natsu.accountant.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.calc.Currencies
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.num.*
import cz.natsu.accountant.time.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Výlet nebo projekt: pohyby se štítkem [tag] a rozpočet na ně. [budget] v nejmenší jednotce [currency], null = bez rozpočtu;
 * [startDay] a [endDay] (včetně) = epoch day, null = bez termínu.
 */
@Serializable
@Entity(tableName = "trips")
data class Trip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val tag: String,
    val budget: Long? = null,
    val currency: String,
    val startDay: Long? = null,
    val endDay: Long? = null,
    /** Nové výdaje v termínu dostanou štítek samy. */
    val autoTag: Boolean = false,
    val color: Int,
    val note: String = "",
    val archived: Boolean = false,
    /** Měna v cílové zemi: částky se ukazují i v ní; null = stejná jako [currency]. */
    val localCurrency: String? = null,
    /** Vlastní kurz (směnárna): kolik [currency] stojí 1 [localCurrency], desetinné číslo s tečkou; null = podle ČNB. */
    val localRate: String? = null,
    val createdAt: Long = nowMillis(),
    /** Další peníze k rozpočtu, i v jiných měnách: JSON pole [TripMoney]; null = jen [budget]. */
    val budgetExtra: String? = null,
) {
    /** Všechny části rozpočtu, hlavní první; prázdné = bez rozpočtu. */
    fun money(): List<TripMoney> = listOfNotNull(budget?.let { TripMoney(it, currency) }) + TripMoney.parse(budgetExtra)

    /** Druhá měna, jen když se liší od měny rozpočtu. */
    val local: String? get() = localCurrency?.takeIf { it.isNotBlank() && it != currency }
}

/** Část rozpočtu: [amount] v nejmenší jednotce [currency], [label] třeba „Hotovost“. */
@Serializable
data class TripMoney(val amount: Long, val currency: String, val label: String = "") {
    companion object {
        private val JSON = Json { ignoreUnknownKeys = true }
        fun parse(s: String?): List<TripMoney> = if (s.isNullOrBlank()) emptyList() else
            runCatching { JSON.decodeFromString<List<TripMoney>>(s) }.getOrDefault(emptyList()).filter { it.amount > 0 && it.currency.isNotBlank() }
        fun text(l: List<TripMoney>): String? = l.takeIf { it.isNotEmpty() }?.let { JSON.encodeToString(it) }
    }
}

/** Kolik zbývá v jedné měně rozpočtu. [budget] = připravené peníze včetně směn se štítkem výletu. */
data class TripPurse(val currency: String, val label: String, val budget: Long, val spent: Long) {
    val remaining get() = budget - spent
}

enum class TripState { NO_DATES, BEFORE, ACTIVE, DONE }

/** Útrata v jedné hlavní kategorii (null = bez kategorie). */
data class TripCategory(val categoryId: Long?, val amount: Long)

/** Stav výletu; částky v měně výletu podle dnešních kurzů. */
data class TripProgress(
    val trip: Trip,
    /** Výdaje mínus příjmy se štítkem (vratky, příspěvky ostatních). */
    val spent: Long,
    val state: TripState,
    /** Kolik dní zbývá včetně dneška (před začátkem celá délka); null = bez termínu nebo po něm. */
    val daysLeft: Int?,
    /** Kolik jde z rozpočtu utratit na den; null = bez rozpočtu nebo termínu, 0 = vyčerpáno. */
    val perDay: Long?,
    /** Od největší. */
    val categories: List<TripCategory>,
    /** Pohyby se štítkem, nejnovější první. */
    val transactions: List<Transaction>,
    /** Výdaje v termínu bez štítku – nabídka k přidání, nejnovější první. */
    val candidates: List<Transaction>,
    /** Kolik pohybů se nezapočítalo, protože chybí kurz. */
    val missingRates: Int,
    /** Utraceno dnes. */
    val today: Long,
    /** Kolik šlo utratit dnes, než dnes něco padlo; jen během výletu s rozpočtem. */
    val todayLimit: Long?,
    /** Útrata po dnech (epoch day): během termínu včetně dní bez útraty, u projektu bez termínu posledních 14 dní. */
    val days: List<Pair<Long, Long>>,
    /** Denní limit pro graf: rozpočet bez útraty mimo termín rozdělený na všechny dny. */
    val dayLimit: Long?,
    /** Celý rozpočet v měně výletu; null = bez rozpočtu. */
    val budget: Long? = trip.budget,
    /** Zbytek po měnách, jen když má rozpočet víc částí. */
    val purses: List<TripPurse> = emptyList(),
    /** Utraceno v měnách, které v rozpočtu nejsou. */
    val otherSpent: Long = 0,
    /** Měny rozpočtu, ke kterým chybí kurz (v [budget] nejsou). */
    val missingBudget: List<String> = emptyList(),
) {
    /** Záporné = přečerpáno. */
    val remaining: Long? get() = budget?.let { it - spent }
    val ratio: Double get() = budget?.takeIf { it > 0 }?.let { spent.toDouble() / it } ?: 0.0
}

object Trips {
    fun progress(t: Trip, fin: FinanceState, rates: RateProvider, today: LocalDate = todayDate()): TripProgress {
        val day = today.toEpochDay()
        val tagged = fin.transactions.filter { (it.kind == TxKind.EXPENSE || it.kind == TxKind.INCOME) && Tags.has(it.tags, t.tag) }
        var spent = 0L
        var missing = 0
        val byCategory = HashMap<Long?, Long>()
        val byDay = HashMap<Long, Long>()
        for (x in tagged) {
            val v = toTrip(t, x.amount, fin.currencyOf(x), rates)
            if (v == null) { missing++; continue }
            if (x.kind == TxKind.INCOME) { spent -= v; continue }
            spent += v
            dateOfMillis(x.timestamp).toEpochDay().let { byDay[it] = (byDay[it] ?: 0) + v }
            val c = x.categoryId?.let { fin.categoryById[it] }
            val top = c?.parentId?.takeIf { it in fin.categoryById } ?: c?.id
            byCategory[top] = (byCategory[top] ?: 0) + v
        }
        val s = t.startDay
        val e = t.endDay
        val state = when {
            s == null || e == null -> TripState.NO_DATES
            day < s -> TripState.BEFORE
            day > e -> TripState.DONE
            else -> TripState.ACTIVE
        }
        val left = when (state) {
            TripState.BEFORE -> (e!! - s!! + 1).toInt()
            TripState.ACTIVE -> (e!! - day + 1).toInt()
            else -> null
        }
        val todaySpent = byDay[day] ?: 0
        val money = t.money()
        val missingBudget = mutableListOf<String>()
        val budget = if (money.isEmpty()) null else money.sumOf { x -> toTrip(t, x.amount, x.currency, rates) ?: 0L.also { missingBudget += x.currency } }
        val purses = if (money.size > 1) purses(t, money, tagged, fin) else emptyList()
        val own = purses.mapTo(HashSet()) { it.currency }
        val other = if (purses.isEmpty()) 0 else tagged.filter { fin.currencyOf(it) !in own }
            .sumOf { (toTrip(t, it.amount, fin.currencyOf(it), rates) ?: 0) * if (it.kind == TxKind.INCOME) -1 else 1 }
        val shown = if (s == null || e == null) day - 13..day else s..minOf(e, day)
        val outside = if (s == null || e == null) 0 else byDay.entries.filter { it.key !in s..e }.sumOf { it.value }
        return TripProgress(
            t, spent, state, left,
            if (left == null || budget == null) null else (budget - spent).coerceAtLeast(0) / left,
            byCategory.map { TripCategory(it.key, it.value) }.sortedByDescending { it.amount },
            tagged.sortedByDescending { it.timestamp },
            if (s == null || e == null) emptyList() else fin.transactions.filter {
                it.kind == TxKind.EXPENSE && it.plannedId == null && !Tags.has(it.tags, t.tag) && dateOfMillis(it.timestamp).toEpochDay() in s..e
            }.sortedByDescending { it.timestamp },
            missing, todaySpent,
            if (state != TripState.ACTIVE || budget == null) null else (budget - (spent - todaySpent)).coerceAtLeast(0) / left!!,
            shown.map { it to (byDay[it] ?: 0) },
            if (s == null || e == null || budget == null) null else (budget - outside).coerceAtLeast(0) / (e - s + 1),
            budget, purses, other, missingBudget.distinct(),
        )
    }

    /** Zbytek po měnách: platby podle měny účtu, směny se štítkem výletu přesunou peníze mezi měnami. */
    private fun purses(t: Trip, money: List<TripMoney>, tagged: List<Transaction>, fin: FinanceState): List<TripPurse> {
        val budget = LinkedHashMap<String, Long>()
        money.forEach { budget[it.currency] = (budget[it.currency] ?: 0) + it.amount }
        fin.transactions.filter { it.kind == TxKind.TRANSFER && Tags.has(it.tags, t.tag) }.forEach { x ->
            val from = fin.currencyOf(x)
            val to = x.toAccountId?.let { fin.accountById[it] }?.currency
            val got = x.toAmount
            if (to == null || got == null || from == to || from !in budget && to !in budget) return@forEach
            budget[from]?.let { budget[from] = it - x.amount }
            budget[to] = (budget[to] ?: 0) + got
        }
        return budget.map { (cur, sum) ->
            TripPurse(cur, money.filter { it.currency == cur && it.label.isNotBlank() }.joinToString(", ") { it.label.trim() }, sum,
                tagged.filter { fin.currencyOf(it) == cur }.sumOf { if (it.kind == TxKind.INCOME) -it.amount else it.amount })
        }
    }

    /** Právě probíhající první (dřív končící dřív), pak budoucí, bez termínu, skončené a archivované. */
    fun sort(list: List<TripProgress>): List<TripProgress> = list.sortedWith(
        compareBy<TripProgress> { it.trip.archived }
            .thenBy { when (it.state) { TripState.ACTIVE -> 0; TripState.BEFORE -> 1; TripState.NO_DATES -> 2; TripState.DONE -> 3 } }
            .thenBy { when (it.state) { TripState.ACTIVE -> it.trip.endDay!!; TripState.BEFORE -> it.trip.startDay!!; TripState.DONE -> -it.trip.endDay!!; else -> 0L } }
            .thenBy { it.trip.name })

    /** Štítky, které má dostat nový výdaj v daný den, připojené k [tags]. */
    fun autoTags(trips: List<Trip>, timestamp: Long, tags: String = ""): String {
        val day = dateOfMillis(timestamp).toEpochDay()
        return Tags.join(listOf(tags) + trips.filter {
            it.autoTag && !it.archived && it.startDay != null && it.endDay != null && day in it.startDay..it.endDay
        }.map { it.tag })
    }

    /** „1. 7. 2027 – 10. 7. 2027 · zbývá 6 dní“; bez termínu prázdné. */
    fun dates(p: TripProgress, today: LocalDate): String {
        val s = p.trip.startDay ?: return ""
        val e = p.trip.endDay ?: return ""
        fun d(day: Long) = dateOfEpochDay(day).let { "${it.dayOfMonth}. ${it.monthValue}. ${it.year}" }
        fun days(n: Long) = "$n " + when (n) { 1L -> "den"; in 2L..4L -> "dny"; else -> "dní" }
        val left = p.daysLeft?.toLong() ?: 0
        return (if (s == e) d(s) else d(s) + " – " + d(e)) + when (p.state) {
            TripState.BEFORE -> (s - today.toEpochDay()).let { if (it == 1L) " · začíná zítra" else " · začíná za " + days(it) }
            TripState.ACTIVE -> if (left == 1L) " · poslední den" else (if (left in 2..4) " · zbývají " else " · zbývá ") + days(left)
            TripState.DONE -> " · skončilo"
            TripState.NO_DATES -> ""
        }
    }

    /** Text jako štítek: bez čárek a křížku, které štítky oddělují. */
    fun cleanTag(s: String): String = Tags.parse(s.replace(',', ' ').replace(';', ' ')).firstOrNull()?.replace(Regex("\\s+"), " ") ?: ""

    /** Částka v měně výletu; měna cílové země podle vlastního kurzu, když je zadaný. null = chybí kurz. */
    fun toTrip(t: Trip, minor: Long, from: String, rates: RateProvider): Long? {
        val own = ownRate(t)
        return if (own != null && from == t.local) Money.toMinor(Money.fromMinor(minor, from).dTimes64(own), t.currency)
        else toCur(minor, from, t.currency, rates)
    }

    /** Částka z měny výletu v měně cílové země; null = výlet ji nemá nebo chybí kurz. */
    fun toLocal(t: Trip, minor: Long, rates: RateProvider): Long? {
        val l = t.local ?: return null
        val own = ownRate(t)
        return if (own != null) Money.toMinor(Money.fromMinor(minor, t.currency).dDiv64(own), l) else toCur(minor, t.currency, l, rates)
    }

    private fun ownRate(t: Trip): Decimal? = t.localRate?.let { runCatching { decimal(it) }.getOrNull() }?.takeIf { it.dSignum() > 0 }

    /** Text z pole „100 JPY = …“ → kurz za 1 jednotku; prázdné nebo neplatné = null. */
    fun parseRate(text: String, code: String): String? {
        val v = text.filterNot { it.isWhitespace() }.replace(',', '.')
        if (!Regex("\\d+(\\.\\d+)?").matches(v)) return null
        val r = decimal(v).takeIf { it.dSignum() > 0 } ?: return null
        return r.dDiv64(decimal(Currencies.rateUnit(code, true).toLong())).dPlain()
    }

    /** Uložený kurz pro pole „100 JPY = …“. */
    fun rateInput(rate: String?, code: String, decimalComma: Boolean): String {
        val r = rate?.let { runCatching { decimal(it) }.getOrNull() } ?: return ""
        val s = r.dTimes64(decimal(Currencies.rateUnit(code, true).toLong())).dRoundSig(10).dStripZeros().dPlain()
        return if (decimalComma) s.replace('.', ',') else s
    }

    internal fun toCur(minor: Long, from: String, to: String, rates: RateProvider): Long? =
        if (from == to) minor else try {
            Money.toMinor(convert(Money.fromMinor(minor, from), from, to, rates), to)
        } catch (e: CalcException) { null }
}
