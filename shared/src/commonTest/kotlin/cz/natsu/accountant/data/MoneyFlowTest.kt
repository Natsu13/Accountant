package cz.natsu.accountant.data

import cz.natsu.accountant.time.*
import cz.natsu.accountant.num.*

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.Test

class MoneyFlowTest {
    private fun sums(): MoneyFlow.Sums = MoneyFlow.Sums().apply {
        income[1L to 10L] = 40_000L          // výplata na běžný
        transfers[1L to 2L] = 5_000L         // na obálku
        expense[1L to 20L] = 30_000L         // jídlo z běžného
        expense[2L to 21L] = 7_000L          // auto z obálky (víc, než přišlo)
    }

    private fun flowOk(g: FlowGraph) {
        // u vnitřních uzlů se přítok rovná odtoku
        for (n in g.nodes) {
            val inn = g.links.filter { it.to == n.id }.sumOf { it.value }
            val out = g.links.filter { it.from == n.id }.sumOf { it.value }
            if (inn > 0 && out > 0) assertEquals(inn, out, n.id)
        }
    }

    @Test fun accounts() {
        val g = MoneyFlow.build(FinanceState(), sums(), FlowMode.ACCOUNTS)
        flowOk(g)
        // běžný: 40 000 − 5 000 převod = 35 000 zůstane, utratí 30 000 → zůstalo 5 000
        assertEquals(35_000L, g.links.single { it.from == "a1:1" && it.to == "a2:1" }.value)
        // obálka: přišlo 5 000, utratila 7 000 → 2 000 z úspor
        assertEquals(2_000L, g.links.single { it.from == "save" }.value)
        assertEquals(5_000L, g.links.single { it.from == "a2:1" && it.to == "rest" }.value)
        assertEquals(40_000L, g.income); assertEquals(37_000L, g.expense)
    }

    @Test fun categories() {
        val g = MoneyFlow.build(FinanceState(), sums(), FlowMode.CATEGORIES)
        flowOk(g)
        assertEquals(3_000L, g.links.single { it.to == "rest" }.value)
        assertNull(g.nodes.firstOrNull { it.id == "save" })
        assertEquals(40_000L, g.node("mid").value)
    }
}
