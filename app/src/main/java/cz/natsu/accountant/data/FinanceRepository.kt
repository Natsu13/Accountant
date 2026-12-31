package cz.natsu.accountant.data

import androidx.room.withTransaction
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.Value
import cz.natsu.accountant.calc.convert
import java.math.BigDecimal
import cz.natsu.accountant.money.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class AliasTakenException(alias: String) : Exception("ID @$alias už používá jiný záznam")

class FinanceRepository(
    private val db: AppDatabase,
    scope: CoroutineScope,
    /** Desetinná čárka pro texty v historii dluhů. */
    private val decimalComma: () -> Boolean = { true },
) {
    private val types = db.accountTypes()
    private val accounts = db.accounts()
    private val txs = db.transactions()
    private val categories = db.categories()
    private val debts = db.debts()
    private val plannedDao = db.planned()

    private data class Extra(
        val persons: List<Person>, val debts: List<DebtItem>,
        val planned: List<PlannedPayment>, val exceptions: List<PlannedException>,
        val prices: List<PlannedPriceChange>, val loans: List<Loan> = emptyList(), val loanEvents: List<LoanEvent> = emptyList(),
    )

    val state: StateFlow<FinanceState> = combine(
        types.observeAll(), accounts.observeAll(), txs.observeAll(), categories.observeAll(),
        combine(
            debts.observePersons(), debts.observeItems(), plannedDao.observeAll(), plannedDao.observeExceptions(),
            plannedDao.observePriceChanges(),
        ) { p, d, pl, ex, pr -> Extra(p, d, pl, ex, pr) }
            .combine(db.evidence().observeLoans()) { e, l -> e.copy(loans = l) }
            .combine(db.evidence().observeLoanEvents()) { e, l -> e.copy(loanEvents = l) },
    ) { t, a, x, c, e ->
        FinanceState(true, t, a, x, c, Balances.compute(a, x), e.persons, e.debts, e.planned, e.exceptions, e.prices, e.loans, e.loanEvents)
    }.stateIn(scope, SharingStarted.Eagerly, FinanceState())

    // ---- ID (alias) ----

    /** Volné ID odvozené z názvu. [current] = ID záznamu, který se upravuje (smí si ho ponechat). */
    suspend fun suggestAlias(name: String, current: String? = null): String {
        val taken = accounts.allAliases().toSet() - setOfNotNull(current)
        return Aliases.unique(Aliases.slug(name), taken)
    }

    private suspend fun checkAlias(alias: String, previous: String?) {
        require(Aliases.isValid(alias)) { "ID smí obsahovat jen písmena, číslice a _" }
        if (alias != previous && alias in accounts.allAliases()) throw AliasTakenException(alias)
    }

    // ---- Typy účtů ----

    suspend fun saveType(t: AccountType): Long =
        if (t.id == 0L) types.insert(t) else t.id.also { types.update(t) }

    /** Smaže typ, pokud ho nepoužívá žádný účet. */
    suspend fun deleteType(t: AccountType): Boolean {
        if (accounts.countWithType(t.id) > 0) return false
        types.delete(t)
        return true
    }

    // ---- Účty ----

    /** Uloží vlastní pořadí účtů podle [ids]. */
    suspend fun reorderAccounts(ids: List<Long>) {
        val byId = state.value.accountById
        accounts.updateAll(ids.mapIndexedNotNull { i, id -> byId[id]?.copy(sortOrder = i) })
    }

    suspend fun saveAccount(a: Account): Long {
        val previous = state.value.accountById[a.id]?.alias
        checkAlias(a.alias, previous)
        return if (a.id == 0L) accounts.insert(a) else a.id.also { accounts.update(a) }
    }

    /** Smaže účet i se všemi jeho pohyby. */
    suspend fun deleteAccount(a: Account) = db.withTransaction {
        txs.deleteForAccount(a.id)
        accounts.delete(a)
    }

    // ---- Pohyby ----

    suspend fun items(txId: Long) = txs.items(txId)

    suspend fun saveTransaction(t0: Transaction, items: List<TransactionItem>): Long {
        val old = state.value.transactions.firstOrNull { it.id == t0.id }
        checkAlias(t0.alias, old?.alias)
        // Nový příjem z banky (oznámení, výpis) bez osoby: komu patřil minule příjem se stejným názvem
        val t = if (t0.id == 0L && t0.kind == TxKind.INCOME && t0.personId == null && (t0.source != null || t0.externalId != null))
            t0.copy(personId = Repayments.guessPayer(t0.title, t0.accountId, state.value.transactions)?.takeIf { state.value.personById[it] != null })
        else t0
        val id = db.withTransaction {
            val id = if (t.id == 0L) txs.insert(t) else t.id.also { txs.update(t) }
            txs.deleteItems(id)
            txs.insertItems(items.mapIndexed { i, it -> it.copy(id = 0, transactionId = id, sortOrder = i) })
            id
        }
        // dodělávky doběhnou, i když obrazovka (dialog) mezitím zavře svůj scope
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            syncRepayment(t.copy(id = id), old)
            syncItemDebts(t.copy(id = id), old, items)
        }
        return id
    }

    suspend fun deleteTransaction(t: Transaction) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        txs.delete(t)
        (debts.itemsBySource(Repayments.source(t)) + debts.itemsBySource(Repayments.itemsSource(t)))
            .filter { !it.paid || it.amount < 0 }.forEach { deleteDebtItem(it) }
    }

    /**
     * Rozpočítaná účtenka: za položky přiřazené osobě (celé nebo jejich část) jí vznikne jeden dluh „dluží mně“
     * s rozpisem. Při úpravě pohybu se dluh přepočítá; osoba bez položek → nezaplacený dluh zmizí.
     */
    private suspend fun syncItemDebts(t: Transaction, old: Transaction?, items: List<TransactionItem>) {
        val source = Repayments.itemsSource(t)
        val oldSource = old?.let { Repayments.itemsSource(it) }?.takeIf { it != source }
        val existing = debts.itemsBySource(source) + (oldSource?.let { debts.itemsBySource(it) } ?: emptyList())
        val shares = if (t.kind == TxKind.EXPENSE) Repayments.itemShares(items).filterKeys { state.value.personById[it] != null }
            else emptyMap()
        if (existing.isEmpty() && shares.isEmpty()) return
        val repaid = existing.filter { e -> debts.itemsOfPerson(e.personId).any { it.relatedItemId == e.id } }.map { it.id }.toSet()
        existing.filter { it.personId !in shares && !it.paid && it.id !in repaid }.forEach { deleteDebtItem(it) }
        val cur = state.value.accountById[t.accountId]?.currency ?: "CZK"
        for ((pid, rows) in shares) {
            val keep = existing.firstOrNull { it.personId == pid }
            val item = DebtItem(id = keep?.id ?: 0, personId = pid, direction = DebtDirection.OWED_TO_ME, title = t.title,
                amount = rows.sumOf { it.second }, currency = cur, timestamp = t.timestamp, note = keep?.note ?: "",
                tags = keep?.tags ?: t.tags, paid = keep?.paid ?: false, relatedItemId = keep?.relatedItemId,
                dueDate = keep?.dueDate, source = source)
            val sub = rows.mapIndexed { i, (n, a) -> DebtSubItem(debtItemId = 0, name = n, amount = a, sortOrder = i) }
            val oldSub = keep?.let { debts.subItems(it.id).map { s -> s.name to s.amount } }
            if (keep == null || keep != item || oldSub != rows) saveDebtItem(item, sub)
            pairRepayments(pid)
        }
    }

    /**
     * Příjem od osoby = splátka jejího dluhu „dluží mně“: založí, upraví nebo (osoba odebrána, není to příjem)
     * smaže položku dluhu se značkou pohybu a pak spáruje splátky s dluhy téže částky.
     */
    private suspend fun syncRepayment(t: Transaction, old: Transaction?) {
        val oldSource = old?.let { Repayments.source(it) }
        val source = Repayments.source(t)
        val existing = debts.itemsBySource(source) + (if (oldSource != null && oldSource != source) debts.itemsBySource(oldSource) else emptyList())
        val person = t.personId?.takeIf { t.kind == TxKind.INCOME && t.amount > 0 }?.let { state.value.personById[it] }
        if (person == null) { existing.forEach { deleteDebtItem(it) }; return }
        val cur = state.value.accountById[t.accountId]?.currency ?: "CZK"
        val keep = existing.firstOrNull { it.personId == person.id }
        existing.filter { it !== keep }.forEach { deleteDebtItem(it) }
        val item = DebtItem(id = keep?.id ?: 0, personId = person.id, direction = DebtDirection.OWED_TO_ME,
            title = "Splátka – ${t.title}", amount = -t.amount, currency = cur, timestamp = t.timestamp,
            note = keep?.note ?: "", tags = keep?.tags ?: "", relatedItemId = keep?.relatedItemId?.takeIf { keep.amount == -t.amount },
            paid = keep?.paid ?: false, source = source)
        if (keep == null || keep.copy(note = "") != item.copy(note = "")) saveDebtItem(item, emptyList())
        pairRepayments(person.id)
    }

    /** Spáruje splátky z příjmů s dluhy osoby (stejná částka) a dluh označí jako zaplacený. */
    suspend fun pairRepayments(personId: Long) {
        for ((r, d) in Repayments.match(debts.itemsOfPerson(personId))) {
            debts.updateItem(r.copy(relatedItemId = d.id))
            saveDebtItem(d.copy(paid = true), debts.subItems(d.id))
        }
    }

    /** Odpojí pohyb od termínu plánu – termín zase čeká na potvrzení, pohyb zůstane. */
    suspend fun unlinkTransaction(t: Transaction) = txs.update(t.copy(plannedId = null, occurrenceDate = null))

    /** Spáruje už zapsaný pohyb s termínem plánu (termín se tím bere jako potvrzený). */
    suspend fun linkTransaction(t: Transaction, o: Occurrence) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        val payer = o.planned.payer.takeIf { o.planned.kind == TxKind.INCOME && it.isNotBlank() && t.personId == null }
            ?.let { a -> state.value.persons.firstOrNull { it.alias == a }?.id }
        val linked = t.copy(plannedId = o.planned.id, occurrenceDate = o.original.toEpochDay(), personId = payer ?: t.personId)
        txs.update(linked)
        if (payer != null) syncRepayment(linked, t)
        addShareDebts(o.planned, o.original.toEpochDay(), t.amount, t.timestamp)
    }

    /**
     * Podíly lidí na plánu: za zaplacený termín vznikne každému dluh „dluží mně“. Dluh se značkou téhož
     * termínu už existuje (opakované potvrzení, druhé zařízení) → nic. Vrací počet nových dluhů.
     */
    suspend fun addShareDebts(p: PlannedPayment, occurrenceDate: Long, paid: Long, timestamp: Long): Int =
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { addShareDebtsNow(p, occurrenceDate, paid, timestamp) }

    private suspend fun addShareDebtsNow(p: PlannedPayment, occurrenceDate: Long, paid: Long, timestamp: Long): Int {
        val shares = PlanShares.parse(p.shares)
        if (shares.isEmpty() || p.kind != TxKind.EXPENSE) return 0
        val st = state.value
        val source = PlanShares.source(p, occurrenceDate)
        val cur = st.accountById[p.accountId]?.currency ?: "CZK"
        val day = java.time.LocalDate.ofEpochDay(occurrenceDate)
        var n = 0
        for (sh in shares) {
            val person = st.persons.firstOrNull { it.alias == sh.alias } ?: continue
            val amount = sh.of(paid).coerceAtMost(paid)
            if (amount <= 0 || debts.countBySource(person.id, source) > 0) continue
            saveDebtItem(DebtItem(personId = person.id, direction = DebtDirection.OWED_TO_ME,
                title = "${p.title} · ${day.dayOfMonth}. ${day.monthValue}. ${day.year}", amount = amount, currency = cur,
                timestamp = timestamp, tags = p.tags, source = source), emptyList())
            n++
        }
        if (n > 0) shares.mapNotNull { sh -> st.persons.firstOrNull { it.alias == sh.alias }?.id }.distinct().forEach { pairRepayments(it) }
        return n
    }

    /** Dluhy vzniklé z termínu plánu (podíly), které ještě nikdo nezaplatil – při zrušení potvrzení se smažou. */
    suspend fun deleteShareDebts(p: PlannedPayment, occurrenceDate: Long) = kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
        val source = PlanShares.source(p, occurrenceDate)
        state.value.debtItems.filter { it.source == source && !it.paid && state.value.debtItems.none { r -> r.relatedItemId == it.id } }
            .forEach { deleteDebtItem(it) }
    }

    // ---- Kategorie ----

    suspend fun saveCategory(c: Category): Long =
        if (c.id == 0L) categories.insert(c) else c.id.also { categories.update(c) }

    /** Pohyby kategorii ztratí, podkategorie se přesunou na nejvyšší úroveň. */
    suspend fun deleteCategory(c: Category) = db.withTransaction {
        txs.clearCategory(c.id)
        txs.clearItemCategory(c.id)
        categories.detachChildren(c.id)
        categories.delete(c)
    }

    // ---- Lidé a dluhy ----

    fun observeSubItems(itemId: Long) = debts.observeSubItems(itemId)

    /** Rozpisy všech dluhů podle id položky (pro export). */
    suspend fun allDebtSubItems(): Map<Long, List<DebtSubItem>> = debts.allSubItems().groupBy { it.debtItemId }
    suspend fun subItems(itemId: Long) = debts.subItems(itemId)
    fun observeHistory(personId: Long? = null, itemId: Long? = null) = debts.observeHistory(personId, itemId)

    suspend fun savePerson(p: Person): Long {
        checkAlias(p.alias, state.value.personById[p.id]?.alias)
        return if (p.id == 0L) debts.insertPerson(p) else p.id.also { debts.updatePerson(p) }
    }

    /** Smaže osobu i se všemi jejími dluhy a historií. */
    suspend fun deletePerson(p: Person) = debts.deletePerson(p)

    private fun describe(i: DebtItem, sub: List<DebtSubItem>): String = DebtLog(decimalComma()).describe(i, sub)

    suspend fun saveDebtItem(item: DebtItem, sub: List<DebtSubItem>): Long = db.withTransaction {
        val old = state.value.debtItemById[item.id]
        val oldSub = if (old != null) debts.subItems(old.id) else emptyList()
        val id = if (item.id == 0L) debts.insertItem(item) else item.id.also { debts.updateItem(item) }
        val newSub = sub.mapIndexed { i, s -> s.copy(id = 0, debtItemId = id, sortOrder = i) }
        debts.deleteSubItems(id)
        debts.insertSubItems(newSub)

        if (old == null) {
            debts.insertHistory(
                DebtHistory(personId = item.personId, itemId = id, direction = item.direction,
                    action = HistoryAction.CREATED, itemTitle = item.title, details = describe(item, newSub))
            )
        } else {
            val changes = DebtLog(decimalComma()).changes(old, oldSub, item, newSub)
            if (changes.isNotEmpty()) debts.insertHistory(
                DebtHistory(personId = item.personId, itemId = id, direction = item.direction,
                    action = HistoryAction.UPDATED, itemTitle = item.title, details = changes)
            )
            if (old.paid != item.paid) logPaid(item)
        }
        id
    }

    /**
     * Hromadný import dluhů (CSV) v jedné transakci: založí záznam [DebtImport] (s cestou ke kopii souboru
     * [storedPath]), položky na něj odkážou; do historie jako „Přidáno“ s poznámkou o importu. Vrátí id importu.
     */
    suspend fun importDebtItems(items: List<DebtItem>, source: String, storedPath: String? = null): Long = db.withTransaction {
        val first = items.firstOrNull()
        val importId = if (first == null) null else debts.insertImport(
            DebtImport(personId = first.personId, direction = first.direction, fileName = source,
                storedPath = storedPath, itemCount = items.size)
        )
        items.forEach { item ->
            val id = debts.insertItem(item.copy(importId = importId))
            debts.insertHistory(
                DebtHistory(personId = item.personId, itemId = id, direction = item.direction,
                    action = HistoryAction.CREATED, itemTitle = item.title,
                    details = describe(item, emptyList()) + " · import z $source")
            )
        }
        importId ?: 0L
    }

    fun observeDebtImports() = debts.observeImports()

    /** Položky importu, které ještě existují. */
    suspend fun importItems(importId: Long) = debts.itemsOfImport(importId)

    /** Vrátí import: smaže jeho dosud existující položky (s historií jako u ručního smazání) a označí ho jako vrácený. */
    suspend fun undoDebtImport(imp: DebtImport): Int = db.withTransaction {
        val items = debts.itemsOfImport(imp.id)
        items.forEach { deleteDebtItem(it) }
        debts.updateImport(imp.copy(undoneAt = System.currentTimeMillis(), undoneCount = items.size))
        items.size
    }

    private suspend fun logPaid(item: DebtItem) = debts.insertHistory(
        DebtHistory(personId = item.personId, itemId = item.id, direction = item.direction,
            action = if (item.paid) HistoryAction.PAID else HistoryAction.UNPAID, itemTitle = item.title,
            details = DebtLog(decimalComma()).paid(item))
    )

    suspend fun setPaid(item: DebtItem, paid: Boolean) = db.withTransaction {
        val updated = item.copy(paid = paid)
        debts.updateItem(updated)
        logPaid(updated)
    }

    suspend fun deleteDebtItem(item: DebtItem) = db.withTransaction {
        val sub = debts.subItems(item.id)
        debts.unlinkRepayments(item.id)
        debts.deleteItem(item)
        debts.insertHistory(
            DebtHistory(personId = item.personId, itemId = item.id, direction = item.direction,
                action = HistoryAction.DELETED, itemTitle = item.title, details = describe(item, sub))
        )
    }

    // ---- Plánované pohyby ----

    suspend fun plannedSubItems(id: Long) = plannedDao.subItems(id)
    fun observePlannedSubItems(id: Long) = plannedDao.observeSubItems(id)

    /** Uloží plán. Změna ceny se zapíše do historie; nová pevná cena platí od [priceFrom] (epoch day, výchozí dnes). */
    /** Založí plán z nalezené opakované platby a dosavadní pohyby k němu přiřadí (výhled je pak nepočítá do běžné útraty). */
    suspend fun createPlanFromHistory(c: RecurringCandidate): Long = db.withTransaction {
        val p = PlannedPayment(alias = suggestAlias(c.title), title = c.title, kind = c.kind, accountId = c.accountId,
            categoryId = c.categoryId, amount = c.amount, expression = "", startDate = c.next.toEpochDay(),
            recurrence = c.recurrence, interval = c.interval)
        val id = plannedDao.insert(p)
        val byId = state.value.transactions.associateBy { it.id }
        c.txIds.mapNotNull { byId[it] }.forEach { txs.update(it.copy(plannedId = id)) }
        id
    }

    suspend fun savePlanned(p: PlannedPayment, sub: List<PlannedSubItem>, priceFrom: Long? = null): Long {
        val old = state.value.plannedById[p.id]
        checkAlias(p.alias, old?.alias)
        return db.withTransaction {
            val id = if (p.id == 0L) plannedDao.insert(p) else p.id.also { plannedDao.update(p) }
            if (old != null) {
                val from = priceFrom ?: java.time.LocalDate.now().toEpochDay()
                when {
                    // U částky v cizí měně se změna kurzu nepočítá jako změna ceny – jen změna zadání
                    !old.useFormula && !p.useFormula && old.amount != p.amount &&
                        (!(old.followsRate || p.followsRate) || old.expression.trim() != p.expression.trim()) ->
                        plannedDao.insertPriceChange(PlannedPriceChange(plannedId = id, effectiveFrom = from,
                            oldAmount = old.amount, newAmount = p.amount, oldExpression = old.expression, newExpression = p.expression))
                    old.useFormula != p.useFormula || (p.useFormula && old.expression != p.expression) ->
                        plannedDao.insertPriceChange(PlannedPriceChange(plannedId = id, effectiveFrom = from,
                            oldAmount = old.amount.takeIf { !old.useFormula }, newAmount = p.amount.takeIf { !p.useFormula },
                            oldExpression = if (old.useFormula) old.expression else "",
                            newExpression = if (p.useFormula) p.expression else ""))
                }
            }
            plannedDao.deleteSubItems(id)
            plannedDao.insertSubItems(sub.mapIndexed { i, s -> s.copy(id = 0, plannedId = id, sortOrder = i) })
            id
        }
    }

    /** Pozastaví plán od [from] do [until] (null = do odvolání); from = null obnoví. */
    suspend fun pausePlanned(p: PlannedPayment, from: Long?, until: Long?) =
        plannedDao.update(p.copy(pausedFrom = from, pausedUntil = if (from == null) null else until))

    /** Smaže plán; potvrzené pohyby zůstanou jako běžné pohyby. */
    suspend fun deletePlanned(p: PlannedPayment) = db.withTransaction {
        // navázané plány (převody po výplatě) poběží dál samy, se stejným opakováním
        val today = java.time.LocalDate.now()
        state.value.planned.filter { it.followsPlanId == p.id }.forEach { plannedDao.update(Schedule.detach(it, p, today)) }
        plannedDao.unlinkTransactions(p.id)
        plannedDao.delete(p.id)
    }

    suspend fun setException(e: PlannedException) {
        if (!e.skip && e.movedTo == null && e.amount == null) plannedDao.deleteException(e.plannedId, e.occurrenceDate)
        else plannedDao.upsertException(e)
    }

    /** Potvrdí výskyt: vytvoří skutečný pohyb s přesným časem. U výdaje se rozpis zkopíruje jako položky. */
    suspend fun confirmOccurrence(
        o: Occurrence, amount: Long, timestamp: Long, expression: String, extraNote: String = "", externalId: String? = null,
        source: String? = null, foreign: ForeignAmount? = null, estimate: Boolean = false,
    ): Long {
        val p = o.planned
        // plán v cizí měně: i když je částka zadaná podle banky, zůstane u pohybu původní částka
        val f = (foreign ?: ForeignPay.ofPlan(p, state.value.accountById[p.accountId]?.currency ?: "CZK", decimalComma())).takeIf { !p.isTransfer }
        val sub = plannedDao.subItems(p.id)
        val tx = Transaction(
            alias = suggestAlias(p.alias + "_" + o.original.toString().replace("-", "")),
            kind = p.kind, accountId = p.accountId, amount = amount, categoryId = if (p.isTransfer) null else p.categoryId,
            toAccountId = p.toAccountId.takeIf { p.isTransfer },
            timestamp = timestamp, title = p.title, expression = expression,
            note = listOf(p.note, extraNote).filter { it.isNotBlank() }.joinToString(" · "),
            plannedId = p.id, occurrenceDate = o.original.toEpochDay(), tags = p.tags, externalId = externalId,
            source = source,
            personId = p.payer.takeIf { p.kind == TxKind.INCOME && it.isNotBlank() }
                ?.let { a -> state.value.persons.firstOrNull { it.alias == a }?.id },
            foreignAmount = f?.amount, foreignCurrency = f?.currency, foreignEstimate = f != null && estimate,
        )
        val items = if (p.kind == TxKind.EXPENSE) sub.map {
            TransactionItem(transactionId = 0, name = it.name, amount = it.amount, expression = it.expression)
        } else emptyList()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
            saveTransaction(tx, items).also { addShareDebts(p, o.original.toEpochDay(), amount, timestamp) }
        }
    }

    // ---- Import výpisu z banky ----

    /**
     * Zapíše vybrané řádky importu na účet [accountId]: nové pohyby, potvrzení plánovaných a u spárovaných
     * doplní kód z banky. [adjustments] = opravy zůstatku (den, změna). Vrací počet zapsaných / upravených pohybů.
     */
    suspend fun applyBankImport(
        accountId: Long, rows: List<cz.natsu.accountant.bank.ImportRow>, adjustments: List<Pair<java.time.LocalDate, Long>>,
        source: String,
    ): Int {
        val cur = state.value.accountById[accountId]?.currency ?: "CZK"
        val zone = java.time.ZoneId.systemDefault()
        fun ts(d: java.time.LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        var n = 0
        db.withTransaction {
            for (r in rows.filter { it.include }) {
                val b = r.bank
                val note = buildList {
                    if (b.executed != b.booked) add("provedeno ${b.executed.dayOfMonth}. ${b.executed.monthValue}.")
                    if (r.foreign == null) b.foreign?.let { add(it) }
                    addAll(b.details.drop(if (b.isCard) 1 else 0).filter { it.isNotBlank() })
                    if (b.fee != 0L) add("poplatek ${Money.format(-b.fee, cur, decimalComma())}")
                    add(source)
                }.joinToString(" · ")
                when (r.status) {
                    cz.natsu.accountant.bank.RowStatus.DUPLICATE -> continue
                    cz.natsu.accountant.bank.RowStatus.MATCHED -> r.matchedTx?.let { t ->
                        val fixed = r.applyTo(t) { Money.toInput(it, cur, decimalComma()) }
                        // oprava odhadu na skutečnou částku se promítne i do splátky dluhu, která z pohybu vznikla
                        if (r.correction != null) saveTransaction(fixed, ForeignPay.rescale(txs.items(t.id), t.amount, fixed.amount)) else txs.update(fixed)
                    }
                    cz.natsu.accountant.bank.RowStatus.PLANNED -> r.occurrence?.let {
                        confirmOccurrence(it, kotlin.math.abs(b.amount), ts(b.booked),
                            Money.toInput(kotlin.math.abs(b.amount), cur, decimalComma()), note, r.externalId, foreign = r.foreign)
                    }
                    cz.natsu.accountant.bank.RowStatus.NEW -> {
                        val incoming = b.amount > 0
                        val transfer = r.kind == TxKind.TRANSFER && r.otherAccountId != null
                        saveTransaction(
                            Transaction(
                                alias = suggestAlias(r.title),
                                kind = if (transfer) TxKind.TRANSFER else if (r.kind != TxKind.TRANSFER) r.kind
                                    else if (incoming) TxKind.INCOME else TxKind.EXPENSE,
                                accountId = if (transfer && incoming) r.otherAccountId!! else accountId,
                                toAccountId = if (!transfer) null else if (incoming) accountId else r.otherAccountId,
                                amount = kotlin.math.abs(b.amount), categoryId = if (transfer) null else r.categoryId,
                                timestamp = ts(b.booked), title = r.title, note = note,
                                expression = Money.toInput(kotlin.math.abs(b.amount), cur, decimalComma()),
                                externalId = r.externalId,
                                foreignAmount = r.foreign?.amount.takeIf { !transfer }, foreignCurrency = r.foreign?.currency.takeIf { !transfer },
                            ),
                            emptyList(),
                        )
                    }
                }
                n++
            }
            for ((d, delta) in adjustments.filter { it.second != 0L }) {
                saveTransaction(
                    Transaction(
                        alias = suggestAlias("oprava_vypis"), kind = TxKind.ADJUSTMENT, accountId = accountId, amount = delta,
                        timestamp = d.atTime(23, 59).atZone(zone).toInstant().toEpochMilli(),
                        title = "Oprava zůstatku podle výpisu", note = source,
                        expression = Money.toInput(delta, cur, decimalComma()),
                    ),
                    emptyList(),
                )
                n++
            }
        }
        return n
    }

    // ---- Výchozí data ----

    suspend fun seedIfEmpty() {
        if (types.count() == 0) {
            val acc = FieldDef("cislo_uctu", "Číslo účtu", FieldKind.ACCOUNT_NUMBER)
            val iban = FieldDef("iban", "IBAN", FieldKind.ACCOUNT_NUMBER)
            val bank = FieldDef("banka", "Banka", FieldKind.SELECT, BANKS)
            types.insertAll(
                listOf(
                    AccountType(name = "Bankovní účet", icon = "bank", fields = listOf(acc, iban, bank), sortOrder = 0),
                    AccountType(name = "Hotovost", icon = "cash", sortOrder = 1),
                    AccountType(
                        name = "Spořicí účet", icon = "savings", sortOrder = 2,
                        fields = listOf(acc, bank, FieldDef("urok", "Úrok %", FieldKind.NUMBER)),
                    ),
                    AccountType(name = "Investice", icon = "invest", sortOrder = 3,
                        fields = listOf(FieldDef("broker", "Broker"))),
                    AccountType(name = "Krypto", icon = "crypto", sortOrder = 4,
                        fields = listOf(FieldDef("penezenka", "Burza / peněženka"))),
                    AccountType(name = "Stravenky", icon = "meal", sortOrder = 5),
                    AccountType(name = "Jiné", icon = "other", sortOrder = 6),
                )
            )
        }
        if (categories.count() == 0) {
            val p = Palette.colors
            val food = categories.insert(Category(name = "Jídlo", color = p[0]))
            categories.insert(Category(name = "Potraviny", parentId = food, color = p[1]))
            categories.insert(Category(name = "Restaurace", parentId = food, color = p[2]))
            listOf("Bydlení", "Doprava", "Zdraví", "Zábava", "Oblečení", "Předplatné", "Dárky", "Ostatní")
                .forEachIndexed { i, n -> categories.insert(Category(name = n, color = p[(i + 3) % p.size])) }
            listOf("Mzda", "Prodej", "Dárek", "Ostatní příjmy").forEachIndexed { i, n ->
                categories.insert(Category(name = n, color = p[(i + 11) % p.size], kind = CategoryKind.INCOME))
            }
        }
    }
}

/** Výchozí seznam bank pro pole „Banka“ (jde upravit v editoru typů). */
val BANKS = listOf(
    "Air Bank", "Česká spořitelna", "ČSOB", "Fio banka", "Komerční banka", "mBank", "MONETA Money Bank",
    "Raiffeisenbank", "UniCredit Bank", "Partners Banka", "Banka CREDITAS", "J&T Banka", "Max banka",
    "Revolut", "Wise", "Jiná",
)

object Palette {
    val colors: List<Int> = listOf(
        0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF5E35B1, 0xFF3949AB, 0xFF1E88E5,
        0xFF039BE5, 0xFF00ACC1, 0xFF00897B, 0xFF43A047, 0xFF7CB342, 0xFFC0CA33,
        0xFFFDD835, 0xFFFFB300, 0xFFFB8C00, 0xFFF4511E, 0xFF6D4C41, 0xFF757575,
    ).map { it.toInt() }

    /** Barvy nabízené k výběru, ostatní si jde namíchat; na webu QUICK_COLORS. */
    val quick: List<Int> = listOf(0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF1E88E5, 0xFF8E24AA, 0xFF757575).map { it.toInt() }
}
