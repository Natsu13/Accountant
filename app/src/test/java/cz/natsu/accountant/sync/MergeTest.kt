package cz.natsu.accountant.sync

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeTest {
    private fun m(vararg kv: Pair<String, Any?>) = kv.associate { (k, v) ->
        k to when (v) { null -> JsonNull; is Number -> JsonPrimitive(v); else -> JsonPrimitive(v.toString()) }
    }

    @Test fun differentFieldsMerge() {
        val r = Merge.fields(m("title" to "A", "note" to ""), m("title" to "B", "note" to ""), 10,
            m("title" to "A", "note" to "x"), 20)
        assertEquals(m("title" to "B", "note" to "x"), r.fields)
        assertTrue(r.conflicts.isEmpty())
    }

    @Test fun sameFieldNewerWins() {
        val base = m("amount" to 1)
        assertEquals(JsonPrimitive(3), Merge.fields(base, m("amount" to 2), 10, m("amount" to 3), 20).fields["amount"])
        val r = Merge.fields(base, m("amount" to 2), 30, m("amount" to 3), 20)
        assertEquals(JsonPrimitive(2), r.fields["amount"])
        assertEquals(setOf("amount"), r.conflicts)
    }

    @Test fun unknownRemoteFieldKept() {
        val r = Merge.fields(m("a" to 1), m("a" to 2), 10, m("a" to 1, "newField" to "z"), 5)
        assertEquals(m("a" to 2, "newField" to "z"), r.fields)
    }

    @Test fun noBaseWholeRecordNewerWins() {
        assertEquals(m("a" to 9), Merge.fields(null, m("a" to 1), 1, m("a" to 9), 2).fields)
    }
}
