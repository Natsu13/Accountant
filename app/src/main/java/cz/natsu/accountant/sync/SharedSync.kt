package cz.natsu.accountant.sync

import android.content.Context
import cz.natsu.accountant.settings.SettingsRepository
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.Json

/**
 * Sdílená nastavení (měna, začátek rozpočtu, řazení účtů…) a naučené názvy položek z účtenek.
 * Nejsou v databázi, takže nemají sync_meta: každé je jeden záznam s pevným uid v kolekci „shared“.
 * Lokální změna = aktuální hodnota se liší od základu (poslední verze ze serveru).
 * Nastavení jen pro toto zařízení (ikona, zámek, motiv, Wi-Fi…) se neposílají.
 */
class SharedSync(
    private val context: Context, private val settings: SettingsRepository,
    private val bankNotices: cz.natsu.accountant.notify.BankNoticeStore? = null,
    /** Jiný název jen v testech (dvě „zařízení“ v jednom procesu). */
    prefsName: String = "sync_shared",
    private val shopping: cz.natsu.accountant.data.ShoppingStore? = null,
) {

    companion object {
        const val COLLECTION = "shared"
        const val SETTINGS_UID = "00000000-0000-4000-8000-000000000001"
        const val ALIASES_UID = "00000000-0000-4000-8000-000000000002"
        /** Párování z notifikací: banky, pravidla účtů, slova. */
        const val BANK_NOTICES_UID = "00000000-0000-4000-8000-000000000003"
        /** Nákupní seznam: co věc, to pole (stejné uid má web ve finance.ts). */
        const val SHOPPING_UID = "00000000-0000-4000-8000-000000000004"
        val UIDS = listOf(SETTINGS_UID, ALIASES_UID, BANK_NOTICES_UID, SHOPPING_UID)
        /** Záznamy s volnými klíči: chybějící pole znamená smazané. */
        private val OPEN = setOf(ALIASES_UID, SHOPPING_UID)

        /** Klíče nastavení společné pro všechna zařízení (viz docs/sync-design.md). */
        val SHARED_KEYS = listOf(
            "defaultCurrency", "decimalMode", "budgetStartDay", "accountGroup", "accountSort", "autoRates", "ratesPer100",
            "totalGreen", "totalRed", "thresholdsSet", "optimistic", "reminderDays", "calendarAccounts", "appIcon",
            "closedMonths", "dismissedAlerts", "dailyAccounts", "dailyReserve", "vatRates",
        )
        /** Výběry účtů: v telefonu ids, mezi zařízeními uid. */
        private val ACCOUNT_KEYS = setOf("calendarAccounts", "dailyAccounts")
        /** Klíče přidané později – viz init. */
        private val ADOPTED = listOf("closedMonths", "dismissedAlerts", "dailyAccounts", "dailyReserve", "vatRates")
        private const val ALIAS_PREFS = "item_aliases"
        private const val ALIAS_KEY = "aliases"
    }

    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)

    init {
        // Starší verze, která klíč neznala, si ho z webu mohla uložit jen do základu. Bez převzetí by chybějící
        // lokální hodnota vypadala jako smazání a hodnota (např. uzavřené měsíce) by zmizela i na webu.
        for (k in ADOPTED) {
            if (prefs.getBoolean("$k.adopted", false)) continue
            val v = (base(SETTINGS_UID)?.get(k) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
            if (!v.isNullOrBlank() && SettingsRepository.toMap(settings.settings.value)[k].isNullOrBlank())
                settings.update { SettingsRepository.fromMap(SettingsRepository.toMap(it) + (k to v)) }
            prefs.edit().putBoolean("$k.adopted", true).apply()
        }
    }

    fun seq(uid: String) = prefs.getLong("$uid.seq", 0)
    private fun base(uid: String): Map<String, JsonElement>? =
        prefs.getString("$uid.base", null)?.let { Json.parseToJsonElement(it).jsonObject }
    fun localTime(uid: String) = prefs.getLong("$uid.time", 0)

    /** Po odhlášení nebo přechodu na jiný server se začíná znovu. */
    fun reset() = prefs.edit().clear().apply { ADOPTED.forEach { putBoolean("$it.adopted", true) } }.apply()

    /** Zaznamená čas lokální změny (volá se při změně nastavení nebo názvů položek). */
    fun touch(uid: String) {
        if (isDirty(uid)) prefs.edit().putLong("$uid.time", System.currentTimeMillis()).apply()
    }

    fun isDirty(uid: String): Boolean {
        val b = base(uid) ?: return read(uid).values.any { it !is JsonNull }
        val local = read(uid)
        // pole z novější verze aplikace (v základu, ne lokálně) nejsou lokální změna
        return local.any { (k, v) -> (b[k] ?: JsonNull) != v } || (uid in OPEN && b.any { (k, v) -> v !is JsonNull && k !in local })
    }

    /** Co odeslat: základ (zachová neznámá pole) + lokální hodnoty. */
    fun outgoing(uid: String): Map<String, JsonElement> =
        if (uid in OPEN) read(uid) else (base(uid).orEmpty() + read(uid))

    // ---------- čtení a zápis lokálních hodnot ----------

    /** [uidOf] převádí id účtu na uid (výběr účtů pro kalendář jde mezi zařízeními přes uid). */
    var uidOf: (Long) -> String? = { null }
    var idOf: (String) -> Long? = { null }

    fun read(uid: String): Map<String, JsonElement> = when (uid) {
        SETTINGS_UID -> {
            val m = SettingsRepository.toMap(settings.settings.value)
            SHARED_KEYS.associateWith { k ->
                val v = m[k]
                if (k in ACCOUNT_KEYS && v != null && v.startsWith("ids:"))
                    JsonPrimitive("uids:" + v.removePrefix("ids:").split(',').mapNotNull { it.toLongOrNull()?.let(uidOf) }.joinToString(","))
                else v?.let(::JsonPrimitive) ?: JsonNull
            }
        }
        SHOPPING_UID -> shopping?.data?.value?.listFields().orEmpty().mapValues { (_, v) -> JsonPrimitive(v) }
        BANK_NOTICES_UID -> bankNotices?.syncFields(uidOf).orEmpty().mapValues { (_, v) -> v?.let(::JsonPrimitive) ?: JsonNull }
        else -> context.getSharedPreferences(ALIAS_PREFS, Context.MODE_PRIVATE).getStringSet(ALIAS_KEY, emptySet())!!
            .mapNotNull { e -> e.split('\t', limit = 2).takeIf { it.size == 2 } }
            .associate { it[0] to JsonPrimitive(it[1]) }
    }

    fun write(uid: String, fields: Map<String, JsonElement>) {
        when (uid) {
            SETTINGS_UID -> settings.update { cur ->
                val m = SettingsRepository.toMap(cur).toMutableMap()
                for (k in SHARED_KEYS) {
                    var v = (fields[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
                    if (k in ACCOUNT_KEYS && v != null && v.startsWith("uids:"))
                        v = "ids:" + v.removePrefix("uids:").split(',').mapNotNull(idOf).joinToString(",")
                    if (v == null) m.remove(k) else m[k] = v
                }
                SettingsRepository.fromMap(m)
            }
            SHOPPING_UID -> shopping?.update { d -> d.withListFields(fields.entries.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.let { k to it } }.toMap()) }
            BANK_NOTICES_UID -> bankNotices?.applySync(
                fields.mapValues { (_, v) -> (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content }, idOf)
            else -> context.getSharedPreferences(ALIAS_PREFS, Context.MODE_PRIVATE).edit()
                .putStringSet(ALIAS_KEY, fields.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.content?.let { "$k\t$it" } }.toSet())
                .apply()
        }
    }

    // ---------- napojení na SyncEngine ----------

    /** Verze ze serveru: sloučí se s lokální změnou po polích. Vrací pole, kde obě strany změnily totéž. */
    fun applyRemote(uid: String, seq: Long, remote: Map<String, JsonElement>, remoteTime: Long): Set<String> {
        if (uid !in UIDS || seq <= seq(uid)) return emptySet()
        val local = read(uid)
        val merged = if (isDirty(uid)) Merge.fields(base(uid) ?: if (uid == SHOPPING_UID) emptyMap() else null, local, localTime(uid), remote, remoteTime) else Merge.Result(remote, emptySet())
        // základ uložit dřív než hodnoty: posluchač změn nastavení pak nepovažuje zápis za lokální změnu
        prefs.edit().putLong("$uid.seq", seq).putString("$uid.base", JsonObject(remote).toString()).commit()
        if (merged.fields != local) write(uid, merged.fields)
        return merged.conflicts
    }

    /** Přijatá vlastní verze. */
    fun accepted(uid: String, seq: Long, sent: Map<String, JsonElement>) {
        prefs.edit().putLong("$uid.seq", seq).putString("$uid.base", JsonObject(sent).toString()).apply()
    }
}
