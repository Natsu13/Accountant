package cz.natsu.accountant.sync

import cz.natsu.accountant.ui.syncDuration
import cz.natsu.accountant.ui.syncRunSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncHistoryTest {
    private fun run(ts: Long, error: String? = null) =
        SyncRun(ts, 1500, error, SyncEngine.Report(pulled = 3, pushed = 1, filesDown = 2, pulledBy = mapOf("invoices" to 3),
            pulledItems = listOf(SyncEngine.SyncItem("invoices", "u1", false), SyncEngine.SyncItem("files", "u2", true))))

    @Test fun roundTrip() {
        val r = run(42, "Server nedostupný")
        assertEquals(listOf(r), SyncHistory.decode(SyncHistory.encode(listOf(r))))
    }

    @Test fun keepsNewestFive() {
        var json: String? = null
        for (ts in 1L..7L) json = SyncHistory.add(json, run(ts))
        assertEquals(listOf(7L, 6L, 5L, 4L, 3L), SyncHistory.decode(json).map { it.ts })
    }

    @Test fun brokenJsonIsEmpty() = assertEquals(emptyList<SyncRun>(), SyncHistory.decode("{nesmysl"))

    @Test fun texts() {
        assertEquals("staženo 3, odesláno 1, souborů staženo 2", syncRunSummary(run(1).report))
        assertEquals("bez změn", syncRunSummary(SyncEngine.Report()))
        assertEquals("1,5 s", syncDuration(1500))
        assertEquals("2 min 5 s", syncDuration(125_000))
    }
}
