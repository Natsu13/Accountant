package cz.natsu.accountant.sync

import kotlin.test.Test
import kotlin.test.assertEquals

class SyncErrorsTest {
    @Test fun sqlite() {
        assertEquals("záznam se stejným klíčem už v telefonu je (plán, termín)",
            SyncErrors.reason("UNIQUE constraint failed: planned_exceptions.plannedId, planned_exceptions.occurrenceDate (code 2067 SQLITE_CONSTRAINT_UNIQUE)"))
        assertEquals("chybí nadřazený záznam (asi smazaný na jiném zařízení)",
            SyncErrors.reason("FOREIGN KEY constraint failed (code 787)"))
        assertEquals("chybí povinný údaj (název)", SyncErrors.reason("NOT NULL constraint failed: transactions.title (code 1299)"))
    }

    @Test fun other() {
        assertEquals("nejde rozšifrovat (jiný klíč nebo poškozená data)", SyncErrors.reason(null, "SodiumException"))
        assertEquals("neznámá chyba", SyncErrors.reason(null))
        assertEquals("něco", SyncErrors.reason("něco", "IllegalStateException"))
    }
}
