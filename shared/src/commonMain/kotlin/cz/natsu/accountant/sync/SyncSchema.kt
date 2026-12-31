package cz.natsu.accountant.sync

/**
 * Co se v řádcích převádí při synchronizaci: odkazy na jiné řádky (lokální id ↔ uid) a cesty k souborům
 * (absolutní cesta ↔ jen název souboru). Ostatní sloupce jdou beze změny.
 */
object SyncSchema {
    /** Pořadí = pořadí zápisu: rodiče před dětmi (kvůli cizím klíčům s CASCADE). */
    val TABLES: List<String> = listOf(
        "account_types", "accounts", "categories", "persons", "notes", "planned",
        "transactions", "transaction_items",
        "debt_imports", "debt_items", "debt_sub_items", "debt_history",
        "planned_sub_items", "planned_exceptions", "planned_price_changes",
        "goals", "trips", "dashboard_widgets",
        "invoice_suppliers", "invoice_series", "invoice_clients", "invoices", "invoice_items", "received_docs",
        "loans", "loan_events", "meters", "meter_readings", "vouchers", "price_items",
    ) // shodu s SyncMeta.TABLES (triggery v aplikaci) hlídá SyncEngine

    /** tabulka → (sloupec → cílová tabulka) */
    val REFS: Map<String, Map<String, String>> = mapOf(
        "accounts" to mapOf("typeId" to "account_types"),
        "transactions" to mapOf(
            "accountId" to "accounts", "toAccountId" to "accounts", "categoryId" to "categories", "plannedId" to "planned",
            "personId" to "persons",
        ),
        "transaction_items" to mapOf(
            "transactionId" to "transactions", "categoryId" to "categories", "personId" to "persons",
        ),
        "categories" to mapOf("parentId" to "categories"),
        "debt_items" to mapOf("personId" to "persons", "relatedItemId" to "debt_items", "importId" to "debt_imports"),
        "debt_sub_items" to mapOf("debtItemId" to "debt_items"),
        "debt_history" to mapOf("personId" to "persons", "itemId" to "debt_items"),
        "debt_imports" to mapOf("personId" to "persons"),
        "planned" to mapOf(
            "accountId" to "accounts", "toAccountId" to "accounts", "categoryId" to "categories", "followsPlanId" to "planned",
        ),
        "planned_sub_items" to mapOf("plannedId" to "planned"),
        "planned_exceptions" to mapOf("plannedId" to "planned"),
        "planned_price_changes" to mapOf("plannedId" to "planned"),
        "goals" to mapOf("accountId" to "accounts"),
        "invoice_suppliers" to mapOf("defaultAccountId" to "accounts"),
        "invoice_series" to mapOf("supplierId" to "invoice_suppliers"),
        "invoices" to mapOf(
            "supplierId" to "invoice_suppliers", "seriesId" to "invoice_series", "clientId" to "invoice_clients",
            "bankAccountId" to "accounts", "relatedInvoiceId" to "invoices", "paymentTxId" to "transactions",
            "repeatPlannedId" to "planned", "plannedId" to "planned",
        ),
        "invoice_items" to mapOf("invoiceId" to "invoices"),
        "loan_events" to mapOf("loanId" to "loans"),
        "meter_readings" to mapOf("meterId" to "meters"),
        "received_docs" to mapOf("supplierId" to "invoice_suppliers", "transactionId" to "transactions"),
    )

    /**
     * Co se maže spolu s rodičem: rodič → [(tabulka, sloupec s odkazem)]. Když rodiče zachová novější úprava,
     * musí se zachovat i tyhle záznamy (jinak by zůstal např. pohyb bez položek). Stejně web v `merge.ts`.
     */
    val CHILDREN: Map<String, List<Pair<String, String>>> = mapOf(
        "accounts" to listOf("transactions" to "accountId", "transactions" to "toAccountId", "goals" to "accountId"),
        "transactions" to listOf("transaction_items" to "transactionId"),
        "persons" to listOf("debt_imports" to "personId", "debt_items" to "personId", "debt_history" to "personId"),
        "debt_items" to listOf("debt_sub_items" to "debtItemId"),
        "planned" to listOf("planned_sub_items" to "plannedId", "planned_exceptions" to "plannedId", "planned_price_changes" to "plannedId"),
        "invoices" to listOf("invoice_items" to "invoiceId"),
        "loans" to listOf("loan_events" to "loanId"),
        "meters" to listOf("meter_readings" to "meterId"),
    )
    /** Smazané „spolu s rodičem“ = nejvýš tolik ms od něj (web maže záznamy jeden po druhém). */
    const val DELETED_TOGETHER_MS = 2000L

    /** Klíče v JSON sloupci `dashboard_widgets.config`, které odkazují na řádky. */
    val WIDGET_CONFIG_REFS = mapOf("accountId" to "accounts", "noteId" to "notes", "personId" to "persons", "tripId" to "trips")

    /** Sloupce s cestou k souboru: jedna cesta, nebo seznam cest po řádcích. */
    val FILE_COLUMNS: Map<String, Set<String>> = mapOf(
        "transactions" to setOf("receiptImage"),
        "debt_items" to setOf("receiptImage"),
        "debt_imports" to setOf("storedPath"),
    )
    val FILE_LIST_COLUMNS: Map<String, Set<String>> = mapOf("transactions" to setOf("attachments"))
}
