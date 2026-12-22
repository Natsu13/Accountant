package cz.natsu.accountant.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

/** Uložení v editoru nesmí ztratit pole, která editor neukazuje (stalo se u vazby na plán a u dluhu z účtenky). */
class EditorSaveTest {
    private val json = Json { encodeDefaults = true }
    private fun <T> fields(s: KSerializer<T>, v: T) = json.encodeToJsonElement(s, v) as JsonObject

    /** Názvy polí, která se liší. */
    private fun <T> diff(s: KSerializer<T>, a: T, b: T): Set<String> {
        val x = fields(s, a); val y = fields(s, b)
        return x.keys.filter { x[it] != y[it] }.toSet()
    }

    private val tx = Transaction(
        id = 7, alias = "ramen", kind = TxKind.EXPENSE, accountId = 1, toAccountId = 2, amount = 100, toAmount = 200, categoryId = 3, timestamp = 1000,
        title = "Ramen", note = "a", expression = "1", plannedId = 4, occurrenceDate = 5, receiptImage = "r.jpg", attachments = "p.pdf", tags = "jidlo",
        externalId = "airbank:1", source = "notice:auto:Air Bank", personId = 6, foreignAmount = 7, foreignCurrency = "USD", foreignEstimate = true,
    )
    private val debt = DebtItem(
        id = 8, personId = 1, direction = DebtDirection.I_OWE, title = "Hotel", amount = 100, currency = "JPY", timestamp = 1000, note = "a", expression = "1",
        paid = true, relatedItemId = 2, receiptImage = "r.jpg", dueDate = 3, tags = "japonsko", importId = 4, source = "items:ramen",
    )

    /** Nový sloupec musí mít ve vzoru vlastní hodnotu, jinak by ho testy níže nehlídaly. */
    @Test fun samplesFillEveryField() {
        assertEquals(fields(Transaction.serializer(), tx).keys, diff(Transaction.serializer(), tx, Transaction(alias = "", kind = TxKind.INCOME, accountId = 0, amount = 0, timestamp = 0, title = "")))
        assertEquals(fields(DebtItem.serializer(), debt).keys,
            diff(DebtItem.serializer(), debt, DebtItem(personId = 0, direction = DebtDirection.OWED_TO_ME, title = "", amount = 0, currency = "", timestamp = 0)))
    }

    private fun saveTx(e: Transaction?, link: Pair<Long, Long?>? = 40L to 50L, kind: TxKind = TxKind.INCOME) = EditorSave.transaction(
        e, "notice:Nova", "novy", kind, 10, 20, 1000, 2000, 30, 9000, "Nový", " b ", "2", "n.jpg", "nove", listOf("x.pdf", "y.pdf"), link, 60, ForeignAmount(8, "EUR"), false)

    @Test fun transactionKeepsHiddenFields() {
        val kept = fields(Transaction.serializer(), tx).keys - diff(Transaction.serializer(), tx, saveTx(tx))
        assertEquals(setOf("id", "externalId", "source"), kept)
    }

    @Test fun debtKeepsHiddenFields() {
        val r = EditorSave.debt(debt, 10, DebtDirection.OWED_TO_ME, false, "Nový", 1000, "CZK", 9000, " b ", "2", false, 20, "n.jpg", 30, "nove")
        assertEquals(setOf("id", "importId", "source"), fields(DebtItem.serializer(), debt).keys - diff(DebtItem.serializer(), debt, r))
    }

    @Test fun fieldsFollowKind() {
        val t = saveTx(tx, link = null, kind = TxKind.TRANSFER)
        assertEquals(listOf<Any?>(20L, null, null, null, null, null), listOf(t.toAccountId, t.categoryId, t.personId, t.receiptImage, t.plannedId, t.occurrenceDate))
        assertEquals("notice:Nova", saveTx(null).source)
        assertEquals(listOf<Any?>(null, null, false), listOf(t.foreignAmount, t.foreignCurrency, t.foreignEstimate))
        val r = EditorSave.debt(debt, 1, DebtDirection.I_OWE, true, "Splátka", 100, "CZK", 1, "", "", true, 20, "n.jpg", 30, "")
        assertEquals(listOf<Any?>(-100L, false, 20L, null, null), listOf(r.amount, r.paid, r.relatedItemId, r.receiptImage, r.dueDate))
    }
}
