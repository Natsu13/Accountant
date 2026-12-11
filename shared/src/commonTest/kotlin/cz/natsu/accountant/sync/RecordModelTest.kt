package cz.natsu.accountant.sync

import cz.natsu.accountant.calc.NoRates
import cz.natsu.accountant.data.*
import cz.natsu.accountant.num.dPlain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertEquals

/** Záznamy ve tvaru, jaký posílá aplikace (RecordCodec: sloupce, 1/0, uid, JSON text). */
class RecordModelTest {
    private val recs = """[
      {"c":"account_types","u":"T","f":{"name":"Běžný","icon":"bank","fields":"[{\"key\":\"iban\",\"label\":\"IBAN\",\"kind\":\"ACCOUNT_NUMBER\"}]","sortOrder":0}},
      {"c":"accounts","u":"A","f":{"alias":"bezny","name":"Běžný účet","typeId":"T","currency":"CZK","color":-1,"initialBalance":100000,
        "initialExpression":"","inOverview":1,"fieldValues":"{\"iban\":\"CZ65\"}","note":"","archived":0,"sortOrder":0,"createdAt":1,"groupName":"","redBelow":null,"greenAbove":null,"icon":null}},
      {"c":"accounts","u":"B","f":{"alias":"euro","name":"Euro","typeId":"T","currency":"EUR","color":-1,"initialBalance":5000,"inOverview":0,"archived":0}},
      {"c":"transactions","u":"X","f":{"alias":"kava","kind":"EXPENSE","accountId":"A","amount":5000,"timestamp":1000,"title":"Káva","tags":"a,b","futureColumn":7}},
      {"c":"transactions","u":"Y","f":{"alias":"prevod","kind":"TRANSFER","accountId":"A","toAccountId":"B","amount":2500,"toAmount":100,"timestamp":2000,"title":"Převod"}},
      {"c":"persons","u":"P","f":{"alias":"pepa","name":"Pepa","color":1,"archived":0}},
      {"c":"debt_items","u":"D1","f":{"personId":"P","direction":"OWED_TO_ME","title":"Oběd","amount":30000,"currency":"CZK","timestamp":1,"paid":0,"dueDate":20000}},
      {"c":"debt_items","u":"D2","f":{"personId":"P","direction":"OWED_TO_ME","title":"Splátka","amount":-10000,"currency":"CZK","timestamp":2,"paid":0,"relatedItemId":"D1"}}
    ]"""

    @Test fun decodesAppRecords() {
        val m = RecordModel().apply { load(Json.parseToJsonElement(recs).jsonArray) }
        val f = m.state
        assertEquals(2, f.accounts.size)
        val a = f.accounts.first { it.alias == "bezny" }
        assertEquals(true, a.inOverview)
        assertEquals(mapOf("iban" to "CZ65"), a.fieldValues)
        assertEquals(FieldKind.ACCOUNT_NUMBER, f.types.single().fields.single().kind)
        assertEquals(a.typeId, f.types.single().id)
        assertEquals(false, f.accounts.first { it.alias == "euro" }.inOverview)
        assertEquals(100000L - 5000 - 2500, f.balance(a.id))
        assertEquals(5100L, f.balance(f.accounts.first { it.alias == "euro" }.id))
        assertEquals("a,b", f.transactions.first { it.alias == "kava" }.tags)
        assertEquals("200", f.resolveRef("pepa", NoRates, "CZK")!!.amount.dPlain().substringBefore('.'))
        val d1 = f.debtItems.first { it.title == "Oběd" }
        assertEquals(20000L, DebtDue.remaining(d1, f.debtItems))
        assertEquals("A", m.uidOf(a.id))
    }
}
