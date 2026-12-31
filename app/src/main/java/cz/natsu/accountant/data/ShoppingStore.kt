package cz.natsu.accountant.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Nákupní seznam, známé zboží a limit; synchronizuje se jen seznam (SharedSync), všechno je v záloze. Rozepsaný košík je v klíči „cart“. */
class ShoppingStore(context: Context, prefsName: String = "shopping") {
    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val _data = MutableStateFlow(ShoppingData.parse(prefs.getString(KEY, null)))
    val data: StateFlow<ShoppingData> = _data.asStateFlow()

    fun update(f: (ShoppingData) -> ShoppingData) {
        val d = f(_data.value)
        if (d == _data.value) return
        _data.value = d
        prefs.edit().putString(KEY, ShoppingData.encode(d)).apply()
    }

    fun backupJson(): String = ShoppingData.encode(_data.value)
    fun restoreJson(json: String) = update { ShoppingData.parse(json) }

    private companion object { const val KEY = "data" }
}
