package cz.natsu.accountant.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import cz.natsu.accountant.AccountantApp
import cz.natsu.accountant.AppContainer
import cz.natsu.accountant.MainActivity
import cz.natsu.accountant.R
import cz.natsu.accountant.bank.BankNotices
import cz.natsu.accountant.bank.BankProfile
import cz.natsu.accountant.bank.BankProfiles
import cz.natsu.accountant.bank.NoticeSource
import cz.natsu.accountant.calc.CalcContext
import cz.natsu.accountant.data.FinanceState
import cz.natsu.accountant.data.Ledger
import cz.natsu.accountant.data.Occurrence
import cz.natsu.accountant.data.Occurrences
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.money.Money
import cz.natsu.accountant.ui.screens.formulaAmount
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId

/**
 * Oznámení ze zapnuté banky → návrh pohybu. Zpracuje se jen s účtem (Nastavení → Párování z notifikací)
 * a s povoleným přístupem k oznámením. Návrh se ukáže na Přehledu a jako vlastní oznámení s tlačítkem „Zapsat“,
 * nebo se při zapnutém automatickém potvrzování rovnou zapíše.
 */
class BankNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // ladicí build bere i oznámení z `adb shell cmd notification post` (test bez bankovní aplikace)
        val debugShell = sbn.packageName == "com.android.shell" &&
            (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val profile = (applicationContext as AccountantApp).container.bankNotices.profileFor(sbn.packageName)
            ?: (if (debugShell) BankProfiles.custom("adb", "Test (adb)") else return)
        val ex = sbn.notification.extras
        val title = ex.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(android.app.Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(android.app.Notification.EXTRA_TEXT))
            ?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        BankNoticeFlow.received(applicationContext, profile, title, text, sbn.postTime, sbn.packageName)
    }
}

object BankNoticeFlow {
    private const val CHANNEL = "bank_notices"
    /** Oznámení se zachycenou platbou zmizí po 30 minutách. */
    const val NOTICE_TIMEOUT_MS = 30 * 60_000L
    const val CHANNEL_ID = CHANNEL
    const val ACTION_RECORD = "cz.natsu.accountant.BANK_NOTICE_RECORD"
    const val ACTION_DISMISS = "cz.natsu.accountant.BANK_NOTICE_DISMISS"
    const val ACTION_UNDO = "cz.natsu.accountant.BANK_NOTICE_UNDO"
    const val EXTRA_ID = "id"

    private fun container(ctx: Context) = (ctx.applicationContext as AccountantApp).container

    /** Má aplikace přístup k oznámením? */
    fun hasAccess(ctx: Context): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
        val me = ComponentName(ctx, BankNotificationListener::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    fun accessSettingsIntent() = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Zpracuje text oznámení z banky (volá listener; jde použít i z testu). */
    fun received(ctx: Context, bank: BankProfile, title: String, text: String, ts: Long, pkg: String = "") {
        val c = container(ctx)
        val n = BankNotices.parse(title, text, bank, c.bankNotices.words)
        c.bankNotices.addRaw(RawNotice(ts, title, text, n != null, bank.name, pkg))
        val accId = c.bankNotices.accountFor(bank.id, "$title\n$text")
        if (n == null || accId == 0L) return
        val p = PendingNotice("$ts-${(title + text).hashCode()}", ts, n.amount, n.currency, n.income, n.merchant,
            "$title\n$text".trim(), accId, bank.name)
        if (!c.bankNotices.add(p)) return
        c.scope.launch {
            val fin = c.finance.state.first { it.loaded }
            val what = describe(c, fin, p)
            val account = fin.accountById[c.bankNotices.accountOf(p)]?.name
            // automaticky; když to nejde (chybí kurz…), zůstane návrh k potvrzení
            val tx = if (c.bankNotices.autoFor(bank.id, "$title\n$text")) runCatching { write(c, p.id, auto = true) }.getOrNull() else null
            showNotification(ctx, p, if (c.bankNotices.getDone(p.id)?.linked != null) what.replace("Propojí se", "Propojeno") else if (tx?.plannedId != null) "Potvrzený plán: ${tx.title}" else what, account, tx)
        }
    }

    /** Krátký popis, co se zapíše: „Potvrdí plán Nájem“ / „Výdaj · Potraviny“. */
    fun describe(c: AppContainer, fin: FinanceState, p: PendingNotice): String {
        matchTx(c, fin, p)?.let { return "Propojí se s nákupem: ${linkText(c, fin, it)}" }
        match(c, fin, p)?.let { return "Potvrdí plán: ${it.planned.title}" }
        val kind = if (p.income) TxKind.INCOME else TxKind.EXPENSE
        val cat = categoryFor(fin, kind, title(p))?.let { fin.categoryById[it]?.name }
        return listOfNotNull(kind.label, cat).joinToString(" · ")
    }

    fun title(p: PendingNotice) = p.merchant.ifBlank { if (p.income) "Příchozí platba" else "Platba kartou" }

    private fun day(ts: Long) = java.time.Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate()

    /** Částka v měně účtu (cizí měna přepočtená dnešním kurzem ČNB); null = kurz chybí. */
    fun amountIn(c: AppContainer, p: PendingNotice, currency: String): Long? {
        if (p.currency == currency) return p.amount
        val r = c.rates.provider
        val from = r.czkPerUnit(p.currency)?.toString()?.toBigDecimal() ?: return null
        val to = r.czkPerUnit(currency)?.toString()?.toBigDecimal() ?: return null
        return BigDecimal(p.amount).multiply(from).divide(to, 0, RoundingMode.HALF_UP).toLong()
    }

    /** Už zapsaný pohyb, ke kterému platba patří; propojí se, místo aby se zapsala podruhé. */
    fun matchTx(c: AppContainer, fin: FinanceState, p: PendingNotice): Transaction? {
        val accId = c.bankNotices.accountOf(p)
        val cur = fin.accountById[accId]?.currency ?: return null
        return BankNotices.matchTransaction(p.notice, p.bank, accId, cur, p.ts, fin.transactions)
    }

    /** „Lawson (v obchodě 2 500 ¥)“ */
    private fun linkText(c: AppContainer, fin: FinanceState, t: Transaction): String {
        val dc = c.settings.settings.value.decimalComma
        val shop = cz.natsu.accountant.data.ForeignPay.of(t)?.let { "v obchodě " + Money.format(it.amount, it.currency, dc) }
        return t.title + " (" + (shop ?: Money.format(t.amount, fin.accountById[t.accountId]?.currency ?: "CZK", dc)) + ")"
    }

    /** Zapíše k pohybu, co banka opravdu strhla; částka z obchodu zůstává v „Zaplaceno v cizí měně“. */
    private suspend fun link(c: AppContainer, p: PendingNotice, t: Transaction, currency: String, source: String): Transaction {
        val real = p.currency == currency && t.foreignEstimate
        val fixed = if (!real) t.copy(source = source)
            else t.copy(amount = p.amount, expression = Money.toInput(p.amount, currency, c.settings.settings.value.decimalComma), foreignEstimate = false, source = source)
        c.finance.saveTransaction(fixed, cz.natsu.accountant.data.ForeignPay.rescale(c.finance.items(t.id), t.amount, fixed.amount))
        withTimeoutOrNull(5_000) { c.finance.state.first { s -> s.transactions.any { it.id == t.id && it.source == source && it.amount == fixed.amount } } }
        c.bankNotices.finish(p.id, t.alias, LinkedBefore(t.amount, t.expression, t.source, t.foreignEstimate, fixed.amount))
        return fixed
    }

    fun match(c: AppContainer, fin: FinanceState, p: PendingNotice): Occurrence? {
        if (matchTx(c, fin, p) != null) return null
        val accId = c.bankNotices.accountOf(p)
        val cur = fin.accountById[accId]?.currency ?: return null
        val amount = amountIn(c, p, cur) ?: return null
        val s = c.settings.settings.value
        val ctx = CalcContext(c.rates.provider, s.decimalComma, s.defaultCurrency) { fin.resolveRef(it, c.rates.provider, s.defaultCurrency) }
        val d = day(p.ts)
        val occ = Occurrences.build(fin.planned.filter { it.active }, fin.plannedExceptions, fin.transactions,
            d.minusDays(40), d.plusDays(10), fin.priceChanges, fin.planned) { plan, date -> formulaAmount(plan, date, fin, ctx) }
        return BankNotices.matchOccurrence(p.notice.copy(amount = amount), accId, d, occ)
    }

    /** Kategorie nejnovějšího pohybu se stejným obchodníkem (jako u importu výpisu). */
    fun categoryFor(fin: FinanceState, kind: TxKind, title: String): Long? {
        val key = Ledger.key(title)
        val first = key.substringBefore(' ')
        val txs = fin.transactions.filter { it.kind == kind && it.categoryId != null }.sortedByDescending { it.timestamp }
        return (txs.firstOrNull { Ledger.key(it.title) == key } ?: txs.firstOrNull { Ledger.key(it.title).substringBefore(' ') == first })
            ?.categoryId
    }

    /** Zapíše návrh: potvrdí odpovídající termín plánu, jinak nový pohyb. Vrací popis pro uživatele, null = nejde. */
    suspend fun record(c: AppContainer, id: String): String? {
        val p = c.bankNotices.get(id) ?: return null
        val tx = write(c, id, auto = false) ?: return null
        NotificationManagerCompat.from(c.context).cancel(id.hashCode())
        val cur = c.finance.state.value.accountById[tx.accountId]?.currency ?: p.currency
        return (if (c.bankNotices.getDone(id)?.linked != null) "Propojeno: " else if (tx.plannedId != null) "Potvrzeno: " else "Zapsáno: ") + tx.title + " " +
            Money.format(tx.amount, cur, c.settings.settings.value.decimalComma)
    }

    /** Zapisuje se po jednom: dvě platby těsně po sobě nesmí potvrdit stejný termín. */
    private val writing = Mutex()

    private suspend fun write(c: AppContainer, id: String, auto: Boolean): Transaction? = writing.withLock {
        val p = c.bankNotices.get(id) ?: return null
        val fin = c.finance.state.first { it.loaded }
        val accId = c.bankNotices.accountOf(p)
        val acc = fin.accountById[accId] ?: return null
        matchTx(c, fin, p)?.let { return link(c, p, it, acc.currency, NoticeSource.of(p.bank, auto)) }
        val amount = amountIn(c, p, acc.currency) ?: return null
        val dc = c.settings.settings.value.decimalComma
        // platba v cizí měně: v měně účtu je to zatím odhad podle ČNB
        val foreign = if (p.currency != acc.currency) cz.natsu.accountant.data.ForeignAmount(p.amount, p.currency) else null
        val source = NoticeSource.of(p.bank, auto)
        val o = match(c, fin, p)
        val txId = if (o != null) {
            c.finance.confirmOccurrence(o, amount, p.ts, Money.toInput(amount, acc.currency, dc), source = source, foreign = foreign, estimate = foreign != null)
        } else {
            val kind = if (p.income) TxKind.INCOME else TxKind.EXPENSE
            val title = title(p)
            c.finance.saveTransaction(
                Transaction(
                    alias = c.finance.suggestAlias(title + "_" + day(p.ts).toString().replace("-", "")),
                    kind = kind, accountId = accId, amount = amount, categoryId = categoryFor(fin, kind, title),
                    timestamp = p.ts, title = title, expression = Money.toInput(amount, acc.currency, dc),
                    source = source, foreignAmount = foreign?.amount, foreignCurrency = foreign?.currency, foreignEstimate = foreign != null,
                    tags = if (kind == TxKind.EXPENSE) cz.natsu.accountant.data.Trips.autoTags(c.db.trips().all(), p.ts) else "",
                ),
                emptyList(),
            )
        }
        // počkat, až se zápis objeví ve stavu – další platba podle něj hledá nepotvrzené termíny
        val tx = withTimeoutOrNull(5_000) { c.finance.state.first { s -> s.transactions.any { it.id == txId } } }
            ?.transactions?.first { it.id == txId }
        c.bankNotices.finish(id, tx?.alias.orEmpty())
        tx
    }

    /** Vrátí zápis: pohyb smaže a platba zase čeká na Přehledu. */
    suspend fun undo(c: AppContainer, id: String): String {
        val done = c.bankNotices.getDone(id)
        val alias = done?.alias
        val fin = c.finance.state.first { it.loaded }
        val tx = fin.transactions.firstOrNull { it.alias == alias } ?: return "Pohyb už neexistuje"
        done?.linked?.let { b ->
            // nákup zůstane, jen se od platby odpojí (mezitím ručně změněnou částku nechat)
            val old = if (tx.amount == b.linkedAmount) tx.copy(amount = b.amount, expression = b.expression, foreignEstimate = b.estimate, source = b.source) else tx.copy(source = b.source)
            c.finance.saveTransaction(old, cz.natsu.accountant.data.ForeignPay.rescale(c.finance.items(tx.id), tx.amount, old.amount))
            c.bankNotices.reopen(id)
            return "Odpojeno: ${tx.title} zůstává, platba čeká na Přehledu"
        }
        c.finance.deleteTransaction(tx)
        val plan = fin.plannedById[tx.plannedId]
        if (plan != null && tx.occurrenceDate != null) c.finance.deleteShareDebts(plan, tx.occurrenceDate!!)
        c.bankNotices.reopen(id)
        return "Vráceno: ${tx.title} – čeká na Přehledu"
    }

    fun dismiss(c: AppContainer, id: String) {
        c.bankNotices.finish(id)
        NotificationManagerCompat.from(c.context).cancel(id.hashCode())
    }

    /** Oznámení o zachycené platbě; [tx] = už je automaticky zapsaná (místo „Zapsat“ jde vrátit). */
    @Suppress("MissingPermission")
    private fun showNotification(ctx: Context, p: PendingNotice, what: String, account: String?, tx: Transaction?) {
        if (Build.VERSION.SDK_INT >= 26) ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Platby z oznámení banky", NotificationManager.IMPORTANCE_DEFAULT),
        )
        fun action(a: String, req: Int) = PendingIntent.getBroadcast(ctx, p.id.hashCode() * 2 + req,
            Intent(ctx, BankNoticeReceiver::class.java).setAction(a).putExtra(EXTRA_ID, p.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // „Upravit“ otevře zapsaný pohyb, jinak editor předvyplněný z oznámení
        val edit = PendingIntent.getActivity(ctx, p.id.hashCode() * 2 + 2,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(MainActivity.EXTRA_ROUTE, if (tx != null) cz.natsu.accountant.ui.Routes.txEdit(tx.id) else cz.natsu.accountant.ui.Routes.txEdit(notice = p.id)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val dc = container(ctx).settings.settings.value.decimalComma
        val time = java.time.Instant.ofEpochMilli(p.ts).atZone(ZoneId.systemDefault()).toLocalTime().toString().take(5)
        val linked = what.startsWith("Propoj")
        val details = listOfNotNull(
            "Zapsáno automaticky".takeIf { tx != null && !linked },
            what, account?.let { "Účet: $it" }, listOf(p.bank, time).filter { it.isNotBlank() }.joinToString(" · "),
        ).joinToString("\n")
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${if (p.income) "+" else "−"}${Money.format(p.amount, p.currency, dc)} · ${title(p)}")
            .setContentText((if (tx != null && !linked) "Zapsáno automaticky · " else "") + what + (account?.let { " · $it" } ?: ""))
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setContentIntent(open)
            .setAutoCancel(true)
            // ať tam nestraší: po 30 minutách zmizí (návrh zůstává v aplikaci na Přehledu)
            .setTimeoutAfter(NOTICE_TIMEOUT_MS)
            .setSilent(tx != null)
            .apply { if (tx == null) addAction(0, if (linked) "Propojit" else "Zapsat", action(ACTION_RECORD, 0)) }
            .addAction(0, "Upravit", edit)
            .apply { if (tx == null) addAction(0, "Zahodit", action(ACTION_DISMISS, 1)) else addAction(0, "Vrátit", action(ACTION_UNDO, 1)) }
            .build()
        NotificationManagerCompat.from(ctx).notify(p.id.hashCode(), n)
    }
}

/** Tlačítka „Zapsat“ / „Zahodit“ v oznámení. */
class BankNoticeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(BankNoticeFlow.EXTRA_ID) ?: return
        val c = (context.applicationContext as AccountantApp).container
        val done = goAsync()
        c.scope.launch {
            try {
                when (intent.action) {
                    BankNoticeFlow.ACTION_RECORD -> QuickConfirm.showResult(context, id.hashCode(), BankNoticeFlow.CHANNEL_ID,
                        runCatching { BankNoticeFlow.record(c, id) }.getOrNull() ?: "Nejde zapsat automaticky – otevři aplikaci")
                    BankNoticeFlow.ACTION_UNDO -> QuickConfirm.showResult(context, id.hashCode(), BankNoticeFlow.CHANNEL_ID,
                        runCatching { BankNoticeFlow.undo(c, id) }.getOrElse { "Nepodařilo se vrátit: ${it.message}" })
                    BankNoticeFlow.ACTION_DISMISS -> BankNoticeFlow.dismiss(c, id)
                }
            } finally { done.finish() }
        }
    }
}
