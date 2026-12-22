package cz.natsu.accountant.quick

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import cz.natsu.accountant.R

/** Dlaždice v rychlém nastavení: otevře okénko rychlého zadání. */
class QuickEntryTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; updateTile() }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { open() } else open()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun open() {
        val i = Intent(this, QuickEntryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }

    companion object {
        /** Systém se zeptá na přidání dlaždice; [onResult] dostane zprávu pro uživatele. */
        @RequiresApi(33)
        fun requestAdd(context: Context, onResult: (String) -> Unit) {
            context.getSystemService(StatusBarManager::class.java).requestAddTileService(
                ComponentName(context, QuickEntryTile::class.java), context.getString(R.string.quick_entry),
                Icon.createWithResource(context, R.drawable.ic_quick_entry), context.mainExecutor,
            ) { r ->
                when (r) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> onResult("Dlaždice je přidaná")
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> onResult("Dlaždice už přidaná je")
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> {}
                    else -> onResult("Nepodařilo se – přidej ji ručně v úpravách rychlého nastavení")
                }
            }
        }
    }
}
