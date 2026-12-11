package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.settings.AppIcon
import cz.natsu.accountant.settings.AppIcons

/** Výběr barvy ikony aplikace na ploše. */
@Composable
fun AppIconPicker(selected: String, onSelect: (String) -> Unit) {
    val context = LocalContext.current
    val current = AppIcon.of(selected)
    val dynamicOk = android.os.Build.VERSION.SDK_INT >= 31
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Ikona aplikace", style = MaterialTheme.typography.titleSmall)
        // všechny barvy v jednom řádku přes celou šířku
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AppIcon.entries.filter { it != AppIcon.DYNAMIC || dynamicOk }.forEach { icon ->
                val bg = icon.color?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
                Box(
                    Modifier.weight(1f).aspectRatio(1f).background(bg, CircleShape)
                        .then(if (icon == current) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                        .clickable {
                            AppIcons.apply(context, icon.name)
                            onSelect(icon.name)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (icon == current) Icons.Default.Check else Icons.Default.AccountBalanceWallet, icon.label,
                        Modifier.fillMaxSize(0.5f),
                        tint = if (icon.color == null) MaterialTheme.colorScheme.onPrimary else Color.White)
                }
            }
        }
        Text(
            "Vybráno: ${current.label}. " +
                (if (dynamicOk) "„Barvy systému“ (první s barvou motivu) bere barvu z tapety. " else "") +
                "Na Androidu 13+ ji obarví podle systému i zapnuté „Tematické ikony“ v nastavení plochy. " +
                "Změna se na ploše projeví za pár vteřin; ikonu přidanou na plochu může být potřeba přidat znovu.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
