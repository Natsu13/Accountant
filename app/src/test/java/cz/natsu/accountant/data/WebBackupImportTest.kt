package cz.natsu.accountant.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Záloha stažená z webu (resources/backup-from-web.json, vytvoří `GEN_WEB_BACKUP=1 npx vitest run test/gen-web-backup.test.ts`
 * ve webapp/) musí jít načíst stejně jako BackupManager.read a mít platné odkazy.
 */
class WebBackupImportTest {
    @Test fun webBackupDecodes() {
        val text = javaClass.classLoader!!.getResource("backup-from-web.json")!!.readText()
        val b: Backup = Json { ignoreUnknownKeys = true }.decodeFromString(text)
        assertEquals(3, b.version)
        assertEquals(2, b.accounts.size)
        val ids = b.accounts.map { it.id }.toSet()
        val bezny = b.accounts.first { it.alias == "bezny" }
        assertEquals(mapOf("iban" to "CZ65 0800 0000 1920 0014 5399"), bezny.fieldValues)
        assertTrue(b.accounts.first { it.alias == "eura" }.archived)
        val t = b.transactions.first { it.alias == "prevod" }
        assertEquals(bezny.id, t.accountId)
        assertTrue(t.toAccountId in ids)
        assertEquals(b.planned.first { it.alias == "sporeni" }.id, t.plannedId)
        assertEquals(b.categories.first { it.name == "Jídlo" }.id, b.categories.first { it.name == "Restaurace" }.parentId)
        assertEquals("r1.jpg", b.transactions.first { it.alias == "obed" }.receiptImage)
        assertEquals(bezny.id.toString(), b.dashboard.single().config["accountId"])
        val cal = b.settings.getValue("calendarAccounts").removePrefix("ids:").split(',').map { it.toLong() }.toSet()
        assertEquals(ids, cal)
    }
}
