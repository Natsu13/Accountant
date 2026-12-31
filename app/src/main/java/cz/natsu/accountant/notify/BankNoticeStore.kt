package cz.natsu.accountant.notify

import android.content.Context
import cz.natsu.accountant.bank.BankNotice
import cz.natsu.accountant.bank.BankNotices
import cz.natsu.accountant.bank.BankProfile
import cz.natsu.accountant.bank.BankProfiles
import cz.natsu.accountant.bank.NoticeWords
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** Platba z oznámení banky, která čeká na zapsání. Jen v tomhle zařízení (nesynchronizuje se). */
@Serializable
data class PendingNotice(
    val id: String, val ts: Long, val amount: Long, val currency: String, val income: Boolean, val merchant: String,
    val text: String,
    /** Účet, kam se zapíše (podle pravidel); 0 = starší návrh → výchozí účet. */
    val accountId: Long = 0,
    /** Název banky / aplikace, ze které oznámení přišlo. */
    val bank: String = "",
) {
    val notice get() = BankNotice(amount, currency, income, merchant)
}

/** Vyřízený návrh: [alias] = zapsaný pohyb (prázdné = zahozený nebo zapsaný přes editor). */
@Serializable
data class DoneNotice(val notice: PendingNotice, val alias: String = "", val linked: LinkedBefore? = null)

/** Platba se propojila s pohybem zapsaným jinak: jeho hodnoty bez banky, aby šlo propojení vrátit. [linkedAmount] = částka po propojení. */
@Serializable
data class LinkedBefore(val amount: Long, val expression: String, val source: String?, val estimate: Boolean, val linkedAmount: Long)

/** Zachycené oznámení z bankovní aplikace (i nerozpoznané) – pro kontrolu a doladění rozboru. */
@Serializable
data class RawNotice(val ts: Long, val title: String, val text: String, val parsed: Boolean, val bank: String = "", val pkg: String = "")

/**
 * Pravidlo: oznámení z banky [bank] (id profilu, prázdné = z jakékoli), které obsahuje [match] (název účtu,
 * číslo, karta…; prázdné = vše z té banky), patří k účtu [accountId]. [accountUid]: účet ze synchronizace,
 * který v tomhle zařízení ještě není (pak je [accountId] 0 a pravidlo se nepoužije).
 * [auto] = zapisovat bez potvrzení; null = podle společného nastavení [NoticeConfig.auto].
 */
@Serializable
data class AccountRule(val accountId: Long, val match: String, val bank: String = "", val accountUid: String = "",
    val auto: Boolean? = null)

/** Ručně přidaná aplikace, jejíž oznámení se čtou (banka, která není mezi známými). */
@Serializable
data class CustomApp(val pkg: String, val label: String)

/** Nastavení párování z notifikací – zálohuje se a synchronizuje jako celek (viz [BankNoticeStore.syncFields]). */
@Serializable
data class NoticeConfig(
    /** Výchozí účet; 0 = žádný (zpracují se jen oznámení, která odpovídají pravidlu). */
    val account: Long = 0,
    val accountUid: String = "",
    /** Id zapnutých bank (profilů i ručně přidaných aplikací). Výchozí jen Air Bank (dřívější chování). */
    val banks: Set<String> = setOf(BankProfiles.AIRBANK.id),
    val apps: List<CustomApp> = emptyList(),
    val rules: List<AccountRule> = emptyList(),
    val words: NoticeWords = NoticeWords(),
    /** Zapisovat platby rovnou, bez potvrzení (pravidlo to může mít jinak). */
    val auto: Boolean = false,
)

/** Úložiště návrhů z oznámení bank a nastavení (které banky se čtou, účty, slova). */
class BankNoticeStore(context: Context, prefsName: String = "bank_notices") {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val pendingSer = ListSerializer(PendingNotice.serializer())
    private val rawSer = ListSerializer(RawNotice.serializer())

    private val _pending = MutableStateFlow(load(KEY_PENDING, pendingSer))
    val pending: StateFlow<List<PendingNotice>> = _pending

    private val _recent = MutableStateFlow(load(KEY_RECENT, rawSer))
    val recent: StateFlow<List<RawNotice>> = _recent

    private val doneSer = ListSerializer(DoneNotice.serializer())
    private var done = load(KEY_DONE, doneSer)

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<NoticeConfig> = _config

    private fun loadConfig(): NoticeConfig {
        prefs.getString(KEY_CONFIG, null)?.let { s -> runCatching { json.decodeFromString(NoticeConfig.serializer(), s) }.getOrNull()?.let { return it } }
        // starší verze: jednotlivé klíče
        return NoticeConfig(
            account = prefs.getLong("account", 0L),
            banks = prefs.getStringSet("banks", null)?.toSet() ?: setOf(BankProfiles.AIRBANK.id),
            apps = load("apps", ListSerializer(CustomApp.serializer())),
            rules = load("rules", ListSerializer(AccountRule.serializer())),
        )
    }

    @Synchronized fun update(f: (NoticeConfig) -> NoticeConfig) {
        val c = f(_config.value)
        if (c == _config.value) return
        prefs.edit().putString(KEY_CONFIG, json.encodeToString(NoticeConfig.serializer(), c)).apply()
        _config.value = c
    }

    val words get() = _config.value.words
    fun setAccount(id: Long) = update { it.copy(account = id, accountUid = "") }
    fun setRules(list: List<AccountRule>) = update { it.copy(rules = list) }
    fun setAuto(on: Boolean) = update { it.copy(auto = on) }
    fun setWords(w: NoticeWords) = update { it.copy(words = w) }
    fun setEnabled(id: String, on: Boolean) = update { it.copy(banks = if (on) it.banks + id else it.banks - id) }

    fun addApp(a: CustomApp) = update { c ->
        c.copy(apps = if (c.apps.any { it.pkg == a.pkg }) c.apps else c.apps + a, banks = c.banks + a.pkg)
    }

    fun removeApp(pkg: String) = update { c ->
        c.copy(apps = c.apps.filter { it.pkg != pkg }, banks = c.banks - pkg, rules = c.rules.filter { it.bank != pkg })
    }

    private fun ruleTriples() = _config.value.rules.map { Triple(it.accountId, it.match, it.bank) }

    /** Účet pro oznámení z banky [bank] (id profilu); 0 = žádný (nezpracovat). */
    fun accountFor(bank: String, text: String): Long =
        BankNotices.accountFor(bank, text, ruleTriples().filter { it.first != 0L }, _config.value.account)

    /** Index pravidla, podle kterého jde oznámení na účet; -1 = výchozí účet. */
    fun ruleFor(bank: String, text: String): Int {
        val rules = _config.value.rules
        val usable = rules.indices.filter { rules[it].accountId != 0L }
        val i = BankNotices.ruleFor(bank, text, usable.map { Triple(rules[it].accountId, rules[it].match, rules[it].bank) })
        return if (i >= 0) usable[i] else -1
    }

    /** Zapsat oznámení rovnou, bez potvrzení? Rozhoduje pravidlo, jinak společné nastavení. */
    fun autoFor(bank: String, text: String): Boolean {
        val c = _config.value
        return c.rules.getOrNull(ruleFor(bank, text))?.auto ?: c.auto
    }

    /** Účet návrhu (starší návrhy bez účtu → výchozí). */
    fun accountOf(p: PendingNotice) = p.accountId.takeIf { it != 0L } ?: _config.value.account

    /** Všechny banky, které jde zapnout: známé + ručně přidané. */
    fun profiles(): List<BankProfile> = BankProfiles.ALL + _config.value.apps.map { BankProfiles.custom(it.pkg, it.label) }

    /** Banka, ze které je aplikace [pkg] (i vypnutá); null = neznámá aplikace. */
    fun profileOf(pkg: String): BankProfile? =
        _config.value.apps.firstOrNull { it.pkg == pkg }?.let { BankProfiles.custom(it.pkg, it.label) }
            ?: BankProfiles.ALL.firstOrNull { it.matches(pkg) }

    /** Zapnutá banka, ze které je aplikace [pkg]; null = oznámení se nečte. */
    fun profileFor(pkg: String): BankProfile? = profileOf(pkg)?.takeIf { it.id in _config.value.banks }

    // ---------- záloha a synchronizace ----------

    /** Pro zálohu (id účtů se obnovují stejná). */
    fun backupJson(): String = json.encodeToString(NoticeConfig.serializer(), _config.value)

    fun restoreJson(s: String) {
        runCatching { json.decodeFromString(NoticeConfig.serializer(), s) }.getOrNull()?.let { c -> update { c } }
    }

    /**
     * Pole sdíleného záznamu (SharedSync): účty jako uid, ať sedí mezi zařízeními. Každé pole se slučuje zvlášť.
     */
    fun syncFields(uidOf: (Long) -> String?): Map<String, String?> {
        val c = _config.value
        fun uid(id: Long, fallback: String) = if (id == 0L) fallback.ifEmpty { null } else uidOf(id) ?: "id:$id"
        return mapOf(
            "account" to uid(c.account, c.accountUid),
            "banks" to json.encodeToString(SetSer, c.banks.sorted().toSet()),
            "apps" to json.encodeToString(ListSerializer(CustomApp.serializer()), c.apps),
            "rules" to json.encodeToString(ListSerializer(SyncRule.serializer()),
                c.rules.map { SyncRule(uid(it.accountId, it.accountUid).orEmpty(), it.match, it.bank, it.auto) }),
            "words" to json.encodeToString(NoticeWords.serializer(), c.words),
            // vypnuto = pole chybí, ať přechod ze starší verze nevypadá jako změna
            "auto" to if (c.auto) "true" else null,
        )
    }

    fun applySync(f: Map<String, String?>, idOf: (String) -> Long?) {
        fun id(u: String?): Pair<Long, String> = when {
            u.isNullOrEmpty() -> 0L to ""
            u.startsWith("id:") -> 0L to ""
            else -> idOf(u)?.let { it to "" } ?: (0L to u)
        }
        update { c ->
            val (acc, accUid) = id(f["account"])
            c.copy(
                account = acc, accountUid = accUid,
                banks = f["banks"]?.let { runCatching { json.decodeFromString(SetSer, it) }.getOrNull() } ?: c.banks,
                apps = f["apps"]?.let { runCatching { json.decodeFromString(ListSerializer(CustomApp.serializer()), it) }.getOrNull() } ?: c.apps,
                rules = f["rules"]?.let { runCatching { json.decodeFromString(ListSerializer(SyncRule.serializer()), it) }.getOrNull() }
                    ?.map { r -> id(r.account).let { (a, u) -> AccountRule(a, r.match, r.bank, u, r.auto) } } ?: c.rules,
                words = f["words"]?.let { runCatching { json.decodeFromString(NoticeWords.serializer(), it) }.getOrNull() } ?: c.words,
                auto = f["auto"] == "true",
            )
        }
    }

    @Serializable private data class SyncRule(val account: String, val match: String, val bank: String = "", val auto: Boolean? = null)

    private fun <T> load(key: String, ser: kotlinx.serialization.KSerializer<List<T>>): List<T> =
        prefs.getString(key, null)?.let { runCatching { json.decodeFromString(ser, it) }.getOrNull() } ?: emptyList()

    @Synchronized fun addRaw(r: RawNotice) {
        val list = (listOf(r) + _recent.value).take(MAX_RECENT)
        prefs.edit().putString(KEY_RECENT, json.encodeToString(rawSer, list)).apply()
        _recent.value = list
    }

    /**
     * Přidá návrh; stejné oznámení (stejný text do 10 minut) podruhé nepřidá, ani když už je vyřízené
     * (banka oznámení občas pošle znovu). Vrací false u duplicity.
     */
    @Synchronized fun add(p: PendingNotice): Boolean {
        val dup = (_pending.value + done.map { it.notice }).any { it.text == p.text && kotlin.math.abs(it.ts - p.ts) < 10 * 60_000 }
        if (dup) return false
        save((_pending.value + p).takeLast(MAX_PENDING))
        return true
    }

    /** Návrh je vyřízený; [alias] = zapsaný pohyb (jde vrátit přes [reopen]). */
    @Synchronized fun finish(id: String, alias: String = "", linked: LinkedBefore? = null) {
        val p = get(id) ?: return
        saveDone((done + DoneNotice(p, alias, linked)).takeLast(MAX_DONE))
        save(_pending.value.filter { it.id != id })
    }

    /** Pohyb [alias] zapsaný z oznámení převzal nákup: „Vrátit“ pak nesmí smazat celý nákup, jen ho odpojit. */
    @Synchronized fun relink(alias: String, before: LinkedBefore) =
        saveDone(done.map { if (alias.isNotEmpty() && it.alias == alias) it.copy(linked = before) else it })

    fun getDone(id: String) = done.firstOrNull { it.notice.id == id }

    /** Vrátí vyřízený návrh mezi čekající. */
    @Synchronized fun reopen(id: String) {
        val d = getDone(id) ?: return
        saveDone(done.filter { it.notice.id != id })
        save((_pending.value + d.notice).takeLast(MAX_PENDING))
    }

    private fun saveDone(list: List<DoneNotice>) {
        prefs.edit().putString(KEY_DONE, json.encodeToString(doneSer, list)).apply()
        done = list
    }

    fun get(id: String) = _pending.value.firstOrNull { it.id == id }

    private fun save(list: List<PendingNotice>) {
        prefs.edit().putString(KEY_PENDING, json.encodeToString(pendingSer, list)).apply()
        _pending.value = list
    }

    companion object {
        private const val KEY_PENDING = "pending"
        private const val KEY_DONE = "done"
        private const val KEY_RECENT = "recent"
        private const val KEY_CONFIG = "config"
        private const val MAX_PENDING = 50
        private const val MAX_DONE = 30
        private const val MAX_RECENT = 20
        private val SetSer = kotlinx.serialization.builtins.SetSerializer(String.serializer())
    }
}
