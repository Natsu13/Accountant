package cz.natsu.accountant.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import cz.natsu.accountant.AccountantApp
import cz.natsu.accountant.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Jedna automatická záloha (ZIP stejný jako ruční export). */
data class BackupEntry(val name: String, val date: LocalDate?, val size: Long, val uri: Uri)

/**
 * Denní automatické zálohy: `accountant-auto-RRRR-MM-DD.zip`, drží se posledních [KEEP].
 * Ukládají se do složky vybrané uživatelem (SAF), jinak do složky aplikace
 * (Android/data/…/files/backups – smaže se s odinstalací aplikace).
 */
class AutoBackup(private val context: Context) {
    companion object {
        const val KEEP = 5
        private const val PREFIX = "accountant-auto-"
        private val NAME = Regex("""accountant-auto-(\d{4}-\d{2}-\d{2})\.zip""")
    }

    private val mutex = Mutex()

    private val localDir get() = (context.getExternalFilesDir("backups") ?: File(context.filesDir, "backups")).apply { mkdirs() }

    private fun folder(): Uri? = settings().backupFolder?.let(Uri::parse)?.takeIf { tree ->
        context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }
    }

    private fun settings() = (context.applicationContext as AccountantApp).container.settings.settings.value

    /** Popis, kam se zálohuje. */
    fun location(): String = folder()?.let { "Vybraná složka: " + (it.lastPathSegment?.substringAfter(':') ?: it.toString()) }
        ?: "Složka aplikace (Android/data/${context.packageName}/files/backups) – při odinstalaci se smaže"

    suspend fun list(): List<BackupEntry> = withContext(Dispatchers.IO) {
        val tree = folder()
        val all = if (tree == null) {
            localDir.listFiles().orEmpty().filter { it.isFile }.map { BackupEntry(it.name, null, it.length(), Uri.fromFile(it)) }
        } else {
            val docId = DocumentsContract.getTreeDocumentId(tree)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val out = mutableListOf<BackupEntry>()
            context.contentResolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_SIZE),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    out += BackupEntry(c.getString(1), null, c.getLong(2), DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)))
                }
            }
            out
        }
        all.mapNotNull { e ->
            NAME.matchEntire(e.name)?.let { m -> e.copy(date = runCatching { LocalDate.parse(m.groupValues[1]) }.getOrNull()) }
        }.sortedByDescending { it.date }
    }

    fun open(e: BackupEntry): InputStream = context.contentResolver.openInputStream(e.uri)!!

    /** Udělá zálohu (dnešní přepíše) a smaže starší než posledních [KEEP]. */
    suspend fun run(): BackupEntry = mutex.withLock { runLocked() }

    /** Záloha, jen pokud dnes ještě neproběhla (pro plánovač – víc úloh naráz se nepohádá). */
    suspend fun runIfDue() = mutex.withLock { if (list().none { it.date == LocalDate.now() }) runLocked() }

    private suspend fun runLocked(): BackupEntry {
        val container = (context.applicationContext as AccountantApp).container
        val name = "$PREFIX${LocalDate.now()}.zip"
        val existing = list()
        existing.firstOrNull { it.name == name }?.let { delete(it) }
        withContext(Dispatchers.IO) {
            create(name).use { container.backup.exportZip(SettingsRepository.toMap(settings()), it) }
        }
        val after = list()
        after.drop(KEEP).forEach { delete(it) }
        return after.first { it.name == name }
    }


    private fun create(name: String): OutputStream {
        val tree = folder() ?: return File(localDir, name).outputStream()
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val doc = DocumentsContract.createDocument(context.contentResolver, parent, "application/zip", name)
            ?: error("Do složky nejde zapisovat")
        return context.contentResolver.openOutputStream(doc, "wt")!!
    }

    private suspend fun delete(e: BackupEntry) = withContext(Dispatchers.IO) {
        if (e.uri.scheme == "file") File(e.uri.path!!).delete()
        else runCatching { DocumentsContract.deleteDocument(context.contentResolver, e.uri) }
    }
}

/** Jednou denně udělá zálohu, pokud je zapnutá a dnes ještě neproběhla. */
class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AccountantApp).container
        if (!container.settings.settings.value.autoBackup) return Result.success()
        return try {
            container.autoBackup.runIfDue()
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(
                "auto-backup", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<BackupWorker>(12, TimeUnit.HOURS).build(),
            )
            // Při spuštění aplikace hned dohnat dnešní zálohu
            wm.enqueueUniqueWork("auto-backup-now", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<BackupWorker>().build())
        }
    }
}
