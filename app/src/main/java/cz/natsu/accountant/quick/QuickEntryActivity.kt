package cz.natsu.accountant.quick

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import cz.natsu.accountant.AccountantApp
import cz.natsu.accountant.AccountantTheme
import cz.natsu.accountant.data.Category
import cz.natsu.accountant.data.CategoryKind
import cz.natsu.accountant.data.QuickEntry
import cz.natsu.accountant.data.Transaction
import cz.natsu.accountant.data.TxKind
import cz.natsu.accountant.ui.AppLock
import cz.natsu.accountant.ui.LocalContainer
import cz.natsu.accountant.ui.evaluateAmount
import cz.natsu.accountant.ui.rememberCalcContext
import cz.natsu.accountant.ui.rememberFinance
import cz.natsu.accountant.ui.rememberSettings
import cz.natsu.accountant.ui.screens.AccountDropdown
import cz.natsu.accountant.ui.screens.ActionButton
import cz.natsu.accountant.ui.screens.CategoryDropdown
import cz.natsu.accountant.ui.screens.categoryTree
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Okénko nad ostatními aplikacemi: jeden řádek „oběd 150“ → výdaj. Otevírá ho dlaždice [QuickEntryTile]. */
class QuickEntryActivity : FragmentActivity() {
    private var unlocked by mutableStateOf(false)
    private var asked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as AccountantApp).container
        unlocked = !container.settings.settings.value.appLock
        setContent {
            AccountantTheme {
                CompositionLocalProvider(LocalContainer provides container) {
                    if (unlocked) QuickEntryPanel { finish() }
                }
            }
        }
    }

    /** Ověření až když je okénko vidět – výzvu z onCreate systém zruší, protože aplikace ještě není v popředí. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || unlocked || asked) return
        asked = true
        AppLock.prompt(this, "Rychlé zadání", { unlocked = true }, { finish() })
    }

    /** Se zámkem aplikace nenechávat odemčené okénko v pozadí. */
    override fun onStop() {
        super.onStop()
        if (unlocked && !isChangingConfigurations && (application as AccountantApp).container.settings.settings.value.appLock) finish()
    }
}

private val NO_CATEGORY = Category(id = -1, name = "Bez kategorie", color = 0xFF9E9E9E.toInt())

@Composable
private fun QuickEntryPanel(onClose: () -> Unit) {
    val container = LocalContainer.current
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val fin = rememberFinance()
    val s = rememberSettings()
    val ctx = rememberCalcContext()
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    // null = podle textu, jinak ruční volba
    var pickedCategory by rememberSaveable { mutableStateOf<Long?>(null) }
    var pickedAccount by rememberSaveable { mutableStateOf<Long?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val parsed = remember(text) { QuickEntry.parse(text) }
    val kind = parsed?.kind ?: TxKind.EXPENSE
    val title = parsed?.title ?: text.trim()
    val account = remember(fin, kind, title, pickedAccount) {
        fin.accountById[pickedAccount] ?: fin.accountById[QuickEntry.account(fin, kind, title)]
    }
    val catKind = if (kind == TxKind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE
    val category = remember(fin, kind, title, pickedCategory) {
        when (val p = pickedCategory) {
            null -> fin.categoryById[QuickEntry.category(fin, kind, title)]
            else -> fin.categoryById[p]?.takeIf { it.kind == catKind }
        }
    }
    val currency = account?.currency ?: s.defaultCurrency
    val expression = parsed?.let { p ->
        val e = if (s.decimalComma) p.amount.replace('.', ',') else p.amount
        // měna patří k celému výpočtu
        when {
            p.currency == null || p.currency == currency -> e
            e.any { it in "+-*/" } -> "($e) * 1 ${p.currency}"
            else -> "$e ${p.currency}"
        }
    }
    val eval = remember(expression, currency, ctx) { evaluateAmount(expression ?: "", currency, ctx) }
    val valid = (eval.minor ?: 0) > 0 && account != null

    fun save() {
        val amount = eval.minor ?: return
        if (!valid || saving) return
        saving = true
        val finalTitle = title.ifBlank { category?.name ?: kind.label }
        val foreign = cz.natsu.accountant.data.ForeignPay.ofExpression(expression.orEmpty(), currency, ctx)
        scope.launch {
            try {
                container.finance.saveTransaction(
                    Transaction(
                        alias = container.finance.suggestAlias(finalTitle + "_" + LocalDate.now().toString().replace("-", "")),
                        kind = kind, accountId = account!!.id, amount = amount, categoryId = category?.id,
                        timestamp = System.currentTimeMillis(), title = finalTitle,
                        expression = if (foreign != null) cz.natsu.accountant.money.Money.toInput(amount, currency, ctx.decimalComma) else expression.orEmpty(),
                        foreignAmount = foreign?.amount, foreignCurrency = foreign?.currency, foreignEstimate = foreign != null,
                        tags = if (kind == TxKind.EXPENSE) cz.natsu.accountant.data.Trips.autoTags(container.db.trips().all(), System.currentTimeMillis()) else "",
                    ),
                    emptyList(),
                )
                Toast.makeText(appContext, "Zapsáno: $finalTitle ${eval.text}", Toast.LENGTH_SHORT).show()
                onClose()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Uložení se nepovedlo"
                saving = false
            }
        }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val noRipple = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(noRipple, null, onClick = onClose).safeDrawingPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            Modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) {},
            shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Rychlé zadání", style = MaterialTheme.typography.titleLarge)
                val problem = error ?: eval.error ?: if (fin.loaded && account == null) "Nejdřív v aplikaci založ účet" else null
                OutlinedTextField(
                    text, { text = it; error = null }, Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text("Co a za kolik") }, placeholder = { Text("oběd 150") }, singleLine = true, isError = problem != null,
                    supportingText = {
                        Text(problem ?: when {
                            parsed != null && eval.text != null -> kind.label + " " + eval.text
                            text.isBlank() -> "Příjem napiš s plusem: výplata +25 000"
                            else -> "Doplň částku"
                        })
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
                CategoryDropdown(
                    "Kategorie", listOf(NO_CATEGORY) + categoryTree(fin, catKind), category ?: NO_CATEGORY, fin,
                    { pickedCategory = it.id }, Modifier.fillMaxWidth(), specialIcon = Icons.Outlined.Category,
                )
                AccountDropdown("Účet", fin.accounts.filter { !it.archived }, account, { pickedAccount = it.id }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(Icons.Default.Close, "Zrušit", Modifier.weight(1f), primary = false, onClick = onClose)
                    ActionButton(Icons.Default.Check, "Zapsat", Modifier.weight(1f), enabled = valid && !saving) { save() }
                }
            }
        }
    }
}
