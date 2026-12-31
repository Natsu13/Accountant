package cz.natsu.accountant.ui

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.CalendarMonth
import cz.natsu.accountant.ui.screens.BackupScreen
import cz.natsu.accountant.ui.screens.BudgetsScreen
import cz.natsu.accountant.ui.screens.RateDetailScreen
import cz.natsu.accountant.ui.screens.NoteEditScreen
import cz.natsu.accountant.ui.screens.NotesScreen
import cz.natsu.accountant.ui.screens.CalendarScreen
import cz.natsu.accountant.ui.screens.PlannedDetailScreen
import cz.natsu.accountant.ui.screens.PlannedEditScreen
import cz.natsu.accountant.ui.screens.PlannedListScreen
import androidx.compose.material.icons.filled.People
import cz.natsu.accountant.data.DebtDirection
import cz.natsu.accountant.ui.screens.DebtItemEditScreen
import cz.natsu.accountant.ui.screens.DebtItemScreen
import cz.natsu.accountant.ui.screens.HistoryScreen
import cz.natsu.accountant.ui.screens.PeopleScreen
import cz.natsu.accountant.ui.screens.PersonEditScreen
import cz.natsu.accountant.ui.screens.PersonScreen
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import cz.natsu.accountant.ui.screens.AccountDetailScreen
import cz.natsu.accountant.ui.screens.AccountEditScreen
import cz.natsu.accountant.ui.screens.AccountTypeEditScreen
import cz.natsu.accountant.ui.screens.AccountTypesScreen
import cz.natsu.accountant.ui.screens.AccountsScreen
import cz.natsu.accountant.ui.screens.CategoriesScreen
import cz.natsu.accountant.ui.screens.CategoryEditScreen
import cz.natsu.accountant.ui.screens.HomeScreen
import cz.natsu.accountant.ui.screens.MoreScreen
import cz.natsu.accountant.ui.screens.RatesScreen
import cz.natsu.accountant.ui.screens.SettingsScreen
import cz.natsu.accountant.ui.screens.TransactionEditScreen
import cz.natsu.accountant.ui.screens.TransactionsScreen

object Routes {
    const val HOME = "home"
    const val ACCOUNTS = "accounts"
    const val TXS = "transactions"
    const val MORE = "more"
    const val PEOPLE = "people"
    const val CALENDAR = "calendar"
    const val PLANNED = "planned"
    const val RECEIPT_SEARCH = "receipt/search"
    /** Jedna uložená účtenka podle cesty k fotce. */
    fun receipt(file: String) = "$RECEIPT_SEARCH?file=${android.net.Uri.encode(file)}"
    /** Hledání napříč aplikací. */
    const val SEARCH = "search"
    fun search(q: String) = "$SEARCH?q=${android.net.Uri.encode(q)}"
    const val BACKUP = "backup"
    const val NOTES = "notes"
    fun note(id: Long) = "note/$id"
    const val TYPES = "types"
    const val CATEGORIES = "categories"
    const val BUDGETS = "budgets"
    const val GOALS = "goals"
    const val TRIPS = "trips"
    const val INVOICES = "invoices"
    fun invoice(id: Long) = "invoice/$id"
    fun invoiceEdit(id: Long = 0, clientId: Long = 0) = "invoice/edit/$id?client=$clientId"
    fun invoicePreview(id: Long) = "invoice/preview/$id"
    const val INVOICE_SETTINGS = "invoices/settings"
    /** [tab] = název záložky (SettingsTab). */
    fun invoiceSettings(tab: String) = "$INVOICE_SETTINGS?tab=$tab"
    const val INVOICE_TEMPLATE_PREVIEW = "invoices/settings/preview"
    const val INVOICE_CLIENTS = "invoices/clients"
    const val INVOICE_EXPORT = "invoices/export"
    const val INVOICE_IMPORT = "invoices/import"
    fun clientEdit(id: Long = 0) = "invoices/client/edit/$id"
    fun client(id: Long) = "invoices/client/$id"
    const val RECURRING = "recurring"
    const val SUBSCRIPTIONS = "subscriptions"
    const val NET_WORTH = "networth"
    const val MONTH_CLOSE = "month-close"
    const val UNUSUAL = "unusual"
    const val REPORT = "report"
    const val YEAR_REPORT = "yearreport"
    const val FLOW = "flow"
    const val PRICES = "prices"
    const val INFLATION = "inflation"
    const val WARRANTIES = "warranties"
    const val DAILY = "daily"
    const val LOANS = "loans"
    const val METERS = "meters"
    const val VOUCHERS = "vouchers"
    const val PRICE_LIST = "pricelist"
    /** Živá nákupní kalkulačka. */
    const val SHOPPING = "shopping"
    const val VAT = "vat"
    fun loanEdit(id: Long = 0) = "loan/edit/$id"
    fun meterEdit(id: Long = 0) = "meter/edit/$id"
    fun priceItem(id: Long = 0) = "pricelist/edit/$id"
    fun voucherEdit(id: Long = 0) = "voucher/edit/$id"
    const val TAXES = "taxes"
    const val TAX_RETURN = "taxReturn"
    const val RECEIVED = "received"
    fun receivedDoc(id: Long = 0) = "received/$id"
    fun priceDetail(q: String, exact: Boolean) = "prices/detail?q=${android.net.Uri.encode(q)}&exact=$exact"
    fun goalEdit(id: Long = 0) = "goal/edit/$id"
    fun trip(id: Long) = "trip/$id"
    fun tripEdit(id: Long = 0) = "trip/edit/$id"
    fun forecast(scope: String = "overview", days: Int = 90, spend: String = "NONE") = "forecast?scope=$scope&days=$days&spend=$spend"
    fun bankImport(accountId: Long = 0) = "bank/import?account=$accountId"
    const val RATES = "rates"
    const val SETTINGS = "settings"
    /** Nastavení odrolované na položku [focus] (klíče v SearchPlaces). */
    fun settings(focus: String) = "$SETTINGS?focus=$focus"
    const val BANK_NOTICES = "settings/bank-notices"
    const val BANK_NOTICE_WORDS = "settings/bank-notices/words"
    const val SYNC = "sync"
    const val SYNC_STATUS = "sync/status"
    const val SYNC_SECURITY = "sync/security"

    /** [month] = „2026-11“; prázdné = aktuální období. */
    fun report(month: String) = "report?month=$month"
    fun rate(code: String) = "rate/$code"
    fun account(id: Long) = "account/$id"
    fun accountEdit(id: Long = 0) = "account/edit/$id"
    fun typeEdit(id: Long = 0) = "type/edit/$id"
    /** [kind] = předvolený typ, [tpl] = šablona (rychlá platba), [start] = „scan“ / „qr“ hned otevře skenování. */
    /** [trip] = výdaj rovnou se štítkem výletu. */
    /** [notice] = návrh z oznámení banky (předvyplní částku, obchodníka a účet; po uložení se návrh smaže). */
    fun txEdit(id: Long = 0, accountId: Long = 0, kind: String = "", tpl: Long = 0, start: String = "", notice: String = "", trip: Long = 0) =
        "tx/edit/$id?account=$accountId&kind=$kind&tpl=$tpl&start=$start&notice=$notice&trip=$trip"
    const val QUICK_ACTIONS = "settings/quick"
    const val NAV_BAR = "settings/navbar"
    fun planned(id: Long) = "planned/$id"
    fun plannedEdit(id: Long = 0, follow: Long = 0) = "planned/edit/$id" + if (follow > 0) "?follow=$follow" else ""
    fun person(id: Long) = "person/$id"
    fun personImport(id: Long) = "person/$id/import"
    fun personImports(id: Long) = "person/$id/imports"
    fun debtExport(personId: Long = 0, tripId: Long = 0) = "debts/export?person=$personId&trip=$tripId"
    fun tripSettle(id: Long, personId: Long = 0) = "trip/$id/settle?person=$personId"
    fun personEdit(id: Long = 0) = "person/edit/$id"
    fun debt(id: Long) = "debt/$id"
    fun debtEdit(
        id: Long = 0, personId: Long = 0, direction: DebtDirection = DebtDirection.OWED_TO_ME,
        repayment: Boolean = false, relatedId: Long = 0, tripId: Long = 0,
    ) = "debt/edit/$id?person=$personId&dir=${direction.name}&repay=$repayment&related=$relatedId&trip=$tripId"
    fun history(personId: Long = 0, itemId: Long = 0) = "history?person=$personId&item=$itemId"
    fun categoryEdit(id: Long = 0, income: Boolean = false) = "category/edit/$id?income=$income"
}

@Composable
fun AppRoot(openRoute: String? = null, onRouteOpened: () -> Unit = {}) {
    val nav = rememberNavController()
    // obrazovka z oznámení (např. „Upravit“ u platby z banky)
    androidx.compose.runtime.LaunchedEffect(openRoute) {
        if (openRoute != null) { nav.navigate(openRoute); onRouteOpened() }
    }
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    // Lišta je na každé sekci (i té otevřené z „Více“), ne na detailech a formulářích
    // a ne na nákupní kalkulačce, ta má dole vlastní klávesnici
    val section = NavSection.forRoute(route).takeIf { it != NavSection.SHOPPING }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (section != null) AppBottomBar(nav, section)
        },
    ) { padding ->
        val calcOn = rememberSettings().floatingCalc
        androidx.compose.foundation.layout.Box(Modifier.padding(padding)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalBottomBar provides (section != null)) {
        NavHost(nav, startDestination = Routes.HOME) {
            composable(Routes.HOME) { HomeScreen(nav) }
            composable(Routes.ACCOUNTS) { AccountsScreen(nav) }
            composable(Routes.TXS) { TransactionsScreen(nav) }
            composable(Routes.MORE) { MoreScreen(nav) }
            composable(Routes.PEOPLE) { PeopleScreen(nav) }
            composable(Routes.CALENDAR) { CalendarScreen(nav) }
            composable(Routes.PLANNED) { PlannedListScreen(nav) }
            composable("receipt/search?file={file}", listOf(navArgument("file") { type = NavType.StringType; defaultValue = "" })) {
                cz.natsu.accountant.ui.screens.ReceiptSearchScreen(nav, it.arguments!!.getString("file").orEmpty())
            }
            composable("search?q={q}", listOf(navArgument("q") { type = NavType.StringType; defaultValue = "" })) {
                cz.natsu.accountant.ui.screens.SearchScreen(nav, it.arguments!!.getString("q").orEmpty())
            }
            composable(Routes.BACKUP) { BackupScreen(nav) }
            composable(Routes.NOTES) { NotesScreen(nav) }
            composable("note/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                NoteEditScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("planned/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                PlannedDetailScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("planned/edit/{id}?follow={follow}", listOf(navArgument("id") { type = NavType.LongType },
                navArgument("follow") { type = NavType.LongType; defaultValue = 0L })) {
                PlannedEditScreen(nav, it.arguments!!.getLong("id"), it.arguments!!.getLong("follow"))
            }
            composable("person/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                PersonScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("debts/export?person={person}&trip={trip}", listOf(navArgument("person") { type = NavType.LongType; defaultValue = 0L },
                navArgument("trip") { type = NavType.LongType; defaultValue = 0L })) {
                cz.natsu.accountant.ui.screens.DebtExportScreen(nav, it.arguments!!.getLong("person"), it.arguments!!.getLong("trip"))
            }
            composable("person/{id}/import", listOf(navArgument("id") { type = NavType.LongType })) {
                cz.natsu.accountant.ui.screens.DebtImportScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("person/{id}/imports", listOf(navArgument("id") { type = NavType.LongType })) {
                cz.natsu.accountant.ui.screens.DebtImportsScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("person/edit/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                PersonEditScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("debt/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                DebtItemScreen(nav, it.arguments!!.getLong("id"))
            }
            composable(
                "debt/edit/{id}?person={person}&dir={dir}&repay={repay}&related={related}&trip={trip}",
                listOf(
                    navArgument("id") { type = NavType.LongType },
                    navArgument("person") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("dir") { type = NavType.StringType; defaultValue = DebtDirection.OWED_TO_ME.name },
                    navArgument("repay") { type = NavType.BoolType; defaultValue = false },
                    navArgument("related") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("trip") { type = NavType.LongType; defaultValue = 0L },
                ),
            ) {
                val a = it.arguments!!
                DebtItemEditScreen(
                    nav, a.getLong("id"), a.getLong("person"), DebtDirection.valueOf(a.getString("dir")!!),
                    a.getBoolean("repay"), a.getLong("related"), a.getLong("trip"),
                )
            }
            composable(
                "history?person={person}&item={item}",
                listOf(
                    navArgument("person") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("item") { type = NavType.LongType; defaultValue = 0L },
                ),
            ) {
                HistoryScreen(nav, it.arguments!!.getLong("person"), it.arguments!!.getLong("item"))
            }
            composable(Routes.TYPES) { AccountTypesScreen(nav) }
            composable(Routes.CATEGORIES) { CategoriesScreen(nav) }
            composable(Routes.BUDGETS) { BudgetsScreen(nav) }
            composable(Routes.INFLATION) { cz.natsu.accountant.ui.screens.InflationScreen(nav) }
            composable(Routes.PRICES) { cz.natsu.accountant.ui.screens.PriceSearchScreen(nav) }
            composable("prices/detail?q={q}&exact={exact}", listOf(
                navArgument("q") { type = NavType.StringType; defaultValue = "" },
                navArgument("exact") { type = NavType.BoolType; defaultValue = false },
            )) { cz.natsu.accountant.ui.screens.PriceDetailScreen(nav, it.arguments!!.getString("q")!!, it.arguments!!.getBoolean("exact")) }
            composable("report?month={month}", listOf(navArgument("month") { type = NavType.StringType; defaultValue = "" })) {
                cz.natsu.accountant.ui.screens.ReportScreen(nav, it.arguments!!.getString("month").orEmpty())
            }
            composable(Routes.YEAR_REPORT) { cz.natsu.accountant.ui.screens.YearReportScreen(nav) }
            composable(Routes.FLOW) { cz.natsu.accountant.ui.screens.FlowScreen(nav) }
            composable(Routes.RECURRING) { cz.natsu.accountant.ui.screens.RecurringScreen(nav) }
            composable(Routes.SUBSCRIPTIONS) { cz.natsu.accountant.ui.screens.SubscriptionsScreen(nav) }
            composable(Routes.NET_WORTH) { cz.natsu.accountant.ui.screens.NetWorthScreen(nav) }
            composable(Routes.MONTH_CLOSE) { cz.natsu.accountant.ui.screens.MonthCloseScreen(nav) }
            composable(Routes.TAXES) { cz.natsu.accountant.ui.screens.TaxScreen(nav) }
            composable(Routes.RECEIVED) { cz.natsu.accountant.ui.screens.ReceivedDocsScreen(nav) }
            composable("received/{id}", listOf(navArgument("id") { type = NavType.LongType })) { cz.natsu.accountant.ui.screens.ReceivedDocScreen(nav, it.arguments!!.getLong("id")) }
            composable(Routes.TAX_RETURN) { cz.natsu.accountant.ui.screens.TaxReturnScreen(nav) }
            composable(Routes.WARRANTIES) { cz.natsu.accountant.ui.screens.WarrantiesScreen(nav) }
            composable(Routes.DAILY) { cz.natsu.accountant.ui.screens.DailyLimitScreen(nav) }
            composable(Routes.LOANS) { cz.natsu.accountant.ui.screens.LoansScreen(nav) }
            composable("loan/edit/{id}", listOf(navArgument("id") { type = NavType.LongType })) { cz.natsu.accountant.ui.screens.LoanEditScreen(nav, it.arguments!!.getLong("id")) }
            composable(Routes.METERS) { cz.natsu.accountant.ui.screens.MetersScreen(nav) }
            composable("meter/edit/{id}", listOf(navArgument("id") { type = NavType.LongType })) { cz.natsu.accountant.ui.screens.MeterEditScreen(nav, it.arguments!!.getLong("id")) }
            composable(Routes.SHOPPING) { cz.natsu.accountant.ui.screens.ShoppingScreen(nav) }
            composable(Routes.VAT) { cz.natsu.accountant.ui.screens.VatScreen(nav) }
            composable(Routes.PRICE_LIST) { cz.natsu.accountant.ui.screens.PriceListScreen(nav) }
            composable("pricelist/edit/{id}", listOf(navArgument("id") { type = NavType.LongType })) { cz.natsu.accountant.ui.screens.PriceItemEditScreen(nav, it.arguments!!.getLong("id")) }
            composable(Routes.VOUCHERS) { cz.natsu.accountant.ui.screens.VouchersScreen(nav) }
            composable("voucher/edit/{id}", listOf(navArgument("id") { type = NavType.LongType })) { cz.natsu.accountant.ui.screens.VoucherEditScreen(nav, it.arguments!!.getLong("id")) }
            composable(Routes.UNUSUAL) { cz.natsu.accountant.ui.screens.UnusualScreen(nav) }
            composable(Routes.TRIPS) { cz.natsu.accountant.ui.screens.TripsScreen(nav) }
            composable(Routes.GOALS) { cz.natsu.accountant.ui.screens.GoalsScreen(nav) }
            composable(Routes.INVOICES) { cz.natsu.accountant.ui.screens.InvoicesScreen(nav) }
            composable("invoice/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                cz.natsu.accountant.ui.screens.InvoiceDetailScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("invoice/edit/{id}?client={client}", listOf(navArgument("id") { type = NavType.LongType },
                navArgument("client") { type = NavType.LongType; defaultValue = 0L })) {
                cz.natsu.accountant.ui.screens.InvoiceEditScreen(nav, it.arguments!!.getLong("id"), it.arguments!!.getLong("client"))
            }
            composable("invoice/preview/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                cz.natsu.accountant.ui.screens.InvoicePreviewScreen(nav, it.arguments!!.getLong("id"))
            }
            composable(Routes.INVOICE_TEMPLATE_PREVIEW) { cz.natsu.accountant.ui.screens.InvoiceTemplatePreviewScreen(nav) }
            composable("invoices/settings?tab={tab}", listOf(navArgument("tab") { type = NavType.StringType; defaultValue = "" })) {
                cz.natsu.accountant.ui.screens.InvoiceSettingsScreen(nav, it.arguments!!.getString("tab").orEmpty())
            }
            composable(Routes.INVOICE_EXPORT) { cz.natsu.accountant.ui.screens.InvoiceExportScreen(nav) }
            composable(Routes.INVOICE_IMPORT) { cz.natsu.accountant.ui.screens.InvoiceImportScreen(nav) }
            composable(Routes.INVOICE_CLIENTS) { cz.natsu.accountant.ui.screens.InvoiceClientsScreen(nav) }
            composable("invoices/client/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                cz.natsu.accountant.ui.screens.InvoiceClientDetailScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("invoices/client/edit/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                cz.natsu.accountant.ui.screens.InvoiceClientEditScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("trip/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                cz.natsu.accountant.ui.screens.TripScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("trip/{id}/settle?person={person}", listOf(navArgument("id") { type = NavType.LongType },
                navArgument("person") { type = NavType.LongType; defaultValue = 0L })) {
                cz.natsu.accountant.ui.screens.TripSettleScreen(nav, it.arguments!!.getLong("id"), it.arguments!!.getLong("person"))
            }
            composable("trip/edit/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                cz.natsu.accountant.ui.screens.TripEditScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("goal/edit/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                cz.natsu.accountant.ui.screens.GoalEditScreen(nav, it.arguments!!.getLong("id"))
            }
            composable(
                "forecast?scope={scope}&days={days}&spend={spend}",
                listOf(
                    navArgument("scope") { type = NavType.StringType; defaultValue = "overview" },
                    navArgument("days") { type = NavType.IntType; defaultValue = 90 },
                    navArgument("spend") { type = NavType.StringType; defaultValue = "NONE" },
                ),
            ) {
                val a = it.arguments!!
                cz.natsu.accountant.ui.screens.ForecastScreen(nav, a.getString("scope")!!, a.getInt("days"), a.getString("spend")!!)
            }
            composable("bank/import?account={account}", listOf(navArgument("account") { type = NavType.LongType; defaultValue = 0L })) {
                cz.natsu.accountant.ui.screens.BankImportScreen(nav, it.arguments!!.getLong("account"))
            }
            composable(Routes.RATES) { RatesScreen(nav) }
            composable("rate/{code}") { RateDetailScreen(nav, it.arguments!!.getString("code")!!) }
            composable("settings?focus={focus}", listOf(navArgument("focus") { type = NavType.StringType; defaultValue = "" })) {
                SettingsScreen(nav, it.arguments!!.getString("focus").orEmpty())
            }
            composable(Routes.BANK_NOTICES) { cz.natsu.accountant.ui.screens.BankNoticesSettingsScreen(nav) }
            composable(Routes.BANK_NOTICE_WORDS) { cz.natsu.accountant.ui.screens.BankNoticeWordsScreen(nav) }
            composable(Routes.SYNC) { cz.natsu.accountant.ui.screens.SyncAccountScreen(nav) }
            composable(Routes.SYNC_STATUS) { cz.natsu.accountant.ui.screens.SyncStatusScreen(nav) }
            composable(Routes.SYNC_SECURITY) { cz.natsu.accountant.ui.screens.SyncSecurityScreen(nav) }
            composable("account/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                AccountDetailScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("account/edit/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                AccountEditScreen(nav, it.arguments!!.getLong("id"))
            }
            composable("type/edit/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                AccountTypeEditScreen(nav, it.arguments!!.getLong("id"))
            }
            composable(
                "tx/edit/{id}?account={account}&kind={kind}&tpl={tpl}&start={start}&notice={notice}&trip={trip}",
                listOf(
                    navArgument("id") { type = NavType.LongType },
                    navArgument("account") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("kind") { type = NavType.StringType; defaultValue = "" },
                    navArgument("tpl") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("start") { type = NavType.StringType; defaultValue = "" },
                    navArgument("notice") { type = NavType.StringType; defaultValue = "" },
                    navArgument("trip") { type = NavType.LongType; defaultValue = 0L },
                ),
            ) {
                val a = it.arguments!!
                TransactionEditScreen(nav, a.getLong("id"), a.getLong("account"),
                    a.getString("kind").orEmpty(), a.getLong("tpl"), a.getString("start").orEmpty(), a.getString("notice").orEmpty(), a.getLong("trip"))
            }
            composable(Routes.NAV_BAR) { NavBarEditScreen(nav) }
            composable(Routes.QUICK_ACTIONS) { cz.natsu.accountant.ui.screens.QuickActionsScreen(nav) }
            composable(
                "category/edit/{id}?income={income}",
                listOf(
                    navArgument("id") { type = NavType.LongType },
                    navArgument("income") { type = NavType.BoolType; defaultValue = false },
                ),
            ) {
                CategoryEditScreen(nav, it.arguments!!.getLong("id"), it.arguments!!.getBoolean("income"))
            }
        }
        }
        if (calcOn && route != Routes.SHOPPING) FloatingCalculator()
        }
    }
}
