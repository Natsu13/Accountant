package cz.natsu.accountant.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.natsu.accountant.data.TaxDeadlines

/** Do kdy podat přiznání a přehledy. S [onOpen] karta na přehledu (jde skrýt), bez něj v Přiznání a pojištění. [onSet] uloží klíč do taxData. */
@Composable
internal fun TaxDeadlinesCard(t: TaxDeadlines, onOpen: (() -> Unit)? = null, onSet: (String, String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Termíny pro podání za rok ${t.year}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = cs.primary)
                if (onOpen != null) IconButton(onClick = { onSet(TaxDeadlines.HIDDEN, "1") }) { Icon(Icons.Default.Close, "Skrýt termíny pro tento rok") }
            }
            t.items.forEach { x ->
                val late = x.left < 0 && !x.done
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(x.label, Modifier.weight(1f).padding(end = 8.dp), color = if (x.done) cs.onSurfaceVariant else cs.onSurface)
                        Text(x.leftText, fontWeight = FontWeight.Bold, color = if (late) cs.error else if (x.done) cs.onSurfaceVariant else cs.onSurface)
                    }
                    if (!x.done) LinearProgressIndicator(
                        progress = { x.progress }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                        color = if (late) cs.error else cs.primary, trackColor = cs.surfaceContainerHighest, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("do ${x.dateText}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        FilterChip(x.done, { onSet(TaxDeadlines.doneKey(x.id), if (x.done) "" else "1") }, { Text(if (x.done) "Podáno" else "Mám podáno") },
                            leadingIcon = if (x.done) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null)
                    }
                }
            }
            if (onOpen != null) ActionButton(Icons.Default.Description, "Vyplnit přiznání", Modifier.fillMaxWidth(), onClick = onOpen)
            else if (t.hidden) ActionButton(Icons.Default.Dashboard, "Ukázat na přehledu", Modifier.fillMaxWidth(), primary = false) { onSet(TaxDeadlines.HIDDEN, "") }
        }
    }
}
