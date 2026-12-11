package cz.natsu.accountant.sync

import cz.natsu.accountant.data.SyncMeta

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
        "goals", "dashboard_widgets",
    ).also { require(it.toSet() == SyncMeta.TABLES.toSet()) { "SyncSchema.TABLES ≠ SyncMeta.TABLES" } }

    /** tabulka → (sloupec → cílová tabulka) */
    val REFS: Map<String, Map<String, String>> = mapOf(
        "accounts" to mapOf("typeId" to "account_types"),
        "transactions" to mapOf(
            "accountId" to "accounts", "toAccountId" to "accounts", "categoryId" to "categories", "plannedId" to "planned",
        ),
        "transaction_items" to mapOf("transactionId" to "transactions", "categoryId" to "categories"),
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
    )

    /** Klíče v JSON sloupci `dashboard_widgets.config`, které odkazují na řádky. */
    val WIDGET_CONFIG_REFS = mapOf("accountId" to "accounts", "noteId" to "notes", "personId" to "persons")

    /** Sloupce s cestou k souboru: jedna cesta, nebo seznam cest po řádcích. */
    val FILE_COLUMNS: Map<String, Set<String>> = mapOf(
        "transactions" to setOf("receiptImage"),
        "debt_items" to setOf("receiptImage"),
        "debt_imports" to setOf("storedPath"),
    )
    val FILE_LIST_COLUMNS: Map<String, Set<String>> = mapOf("transactions" to setOf("attachments"))
}
