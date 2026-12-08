package cz.natsu.accountant.receipt

import android.content.Context
import cz.natsu.accountant.data.Prices

/** Naučená přejmenování položek z účtenek: normalizovaný přečtený název → název, který uživatel použil. */
object ItemAliases {
    private const val PREFS = "item_aliases"
    private const val KEY = "aliases"

    fun load(ctx: Context): Map<String, String> =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY, emptySet())!!
            .mapNotNull { e -> e.split('\t', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()

    /** Uloží dvojice (přečteno, použito), kde se název opravdu změnil. */
    fun learn(ctx: Context, pairs: List<Pair<String, String>>) {
        val add = pairs.mapNotNull { (raw, name) ->
            val r = Prices.normalize(raw)
            val n = name.trim()
            if (r.length < 2 || n.isBlank() || Prices.normalize(n) == r) null else r to n
        }
        if (add.isEmpty()) return
        val all = (load(ctx) + add).entries.toList().takeLast(2000)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet(KEY, all.map { "${it.key}\t${it.value}" }.toSet()).apply()
    }
}
