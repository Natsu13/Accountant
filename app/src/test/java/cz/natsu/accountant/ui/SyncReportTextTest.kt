package cz.natsu.accountant.ui

import cz.natsu.accountant.sync.SyncEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SyncReportTextTest {
    @Test fun breakdownGroupsAndSorts() {
        val by = mapOf("transactions" to 3, "transaction_items" to 2, "invoices" to 1, "files" to 1, "neznama" to 2)
        assertEquals("transakce 5, ostatní 2, faktury 1, soubory 1", pulledBreakdown(by))
    }

    @Test fun emptyBreakdown() = assertNull(pulledBreakdown(emptyMap()))

    @Test fun reportText() {
        val r = SyncEngine.Report(pulled = 4, pushed = 1, pulledBy = mapOf("accounts" to 1, "categories" to 3))
        assertEquals("Staženo: kategorie 3, účty 1; odesláno 1", syncReportText(r))
        assertEquals("Synchronizováno: staženo 0, odesláno 2", syncReportText(SyncEngine.Report(pushed = 2)))
        assertEquals("Synchronizováno, vše aktuální", syncReportText(SyncEngine.Report()))
    }
}
