package cz.natsu.accountant.data

import kotlinx.serialization.json.Json
import org.junit.Test
import java.io.File

/**
 * Zapisuje docs/backup-sample.json: data.json ze zálohy ve stejném tvaru jako BackupManager.exportZip.
 * Web podle něj testuje import zálohy (webapp/test/backup.test.ts). Po změně entit spusť a commitni.
 */
class BackupSampleTest {
    @Test fun writeSample() {
        val b = Backup(
            version = 3, exportedAt = 1_796_000_000_000,
            settings = mapOf("defaultCurrency" to "CZK", "budgetStartDay" to "15", "calendarAccounts" to "ids:2,3",
                "appLock" to "true", "optimistic" to "true"),
            accountTypes = listOf(AccountType(id = 1, name = "Banka", icon = "bank", fields = listOf(FieldDef(key = "iban", label = "IBAN")))),
            accounts = listOf(
                Account(id = 2, alias = "bezny", name = "Běžný", typeId = 1, currency = "CZK", color = -14575885, initialBalance = 1_000_000,
                    fieldValues = mapOf("iban" to "CZ65 0800 0000 1920 0014 5399"), inOverview = true, createdAt = 1_790_000_000_000),
                Account(id = 3, alias = "eura", name = "Eura", typeId = 1, currency = "EUR", color = -43230, archived = true, createdAt = 1_790_000_000_000),
            ),
            categories = listOf(Category(id = 4, name = "Jídlo", color = -26624), Category(id = 5, name = "Restaurace", color = -26624, parentId = 4)),
            transactions = listOf(
                Transaction(id = 6, alias = "obed", kind = TxKind.EXPENSE, accountId = 2, amount = 25_000, timestamp = 1_795_000_000_000,
                    title = "Oběd", categoryId = 5, receiptImage = "/data/user/0/cz.natsu.accountant/files/receipts/r1.jpg",
                    attachments = "/data/user/0/cz.natsu.accountant/files/receipts/a1.pdf\n/data/user/0/cz.natsu.accountant/files/receipts/a2.png"),
                Transaction(id = 7, alias = "prevod", kind = TxKind.TRANSFER, accountId = 2, toAccountId = 3, amount = 250_000, toAmount = 10_000,
                    timestamp = 1_795_100_000_000, title = "Na eura", plannedId = 9),
            ),
            transactionItems = listOf(TransactionItem(id = 8, transactionId = 6, name = "Polévka", amount = 5_000, quantity = 1.0, categoryId = 5)),
            persons = listOf(Person(id = 10, alias = "petr", name = "Petr", color = -16738680, createdAt = 1_790_000_000_000)),
            debtItems = listOf(DebtItem(id = 11, personId = 10, direction = DebtDirection.OWED_TO_ME, title = "Chata", amount = 50_000,
                currency = "CZK", timestamp = 1_795_200_000_000)),
            planned = listOf(PlannedPayment(id = 9, alias = "sporeni", title = "Spoření", kind = TxKind.TRANSFER, accountId = 2, toAccountId = 3,
                startDate = 20_400, amount = 250_000, recurrence = Recurrence.MONTHLY, createdAt = 1_790_000_000_000)),
            plannedExceptions = listOf(PlannedException(id = 12, plannedId = 9, occurrenceDate = 20_430, skip = true)),
            notes = listOf(Note(id = 13, title = "Rozpočet", content = "x = @bezny / 2", createdAt = 1_790_000_000_000, updatedAt = 1_790_000_000_000)),
            dashboard = listOf(DashboardWidget(id = 14, type = WidgetType.ACCOUNT, width = 2, height = 1, config = mapOf("accountId" to "2", "title" to "Hlavní"))),
            goals = listOf(Goal(id = 15, name = "Dovolená", target = 3_000_000, currency = "CZK", color = -16728876, accountId = 2, createdAt = 1_790_000_000_000)),
        )
        val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
        File("../docs/backup-sample.json").writeText(json.encodeToString(Backup.serializer(), b) + "\n")
    }
}
