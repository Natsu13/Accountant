package cz.natsu.accountant

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import cz.natsu.accountant.ui.LockScreen
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.collectAsState
import androidx.activity.SystemBarStyle
import cz.natsu.accountant.settings.ThemeMode
import cz.natsu.accountant.ui.AppRoot
import cz.natsu.accountant.ui.LocalContainer

class MainActivity : FragmentActivity() {
    /** Zamčeno – při spuštění a po návratu z pozadí po víc než [LOCK_AFTER_MS]. */
    private var locked by mutableStateOf(false)
    private var stoppedAt = 0L
    /** Obrazovka, kterou otevřít (z tlačítka v oznámení, např. „Upravit“). */
    private var openRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
                .launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val container = (application as AccountantApp).container
        locked = savedInstanceState?.getBoolean("locked") ?: container.settings.settings.value.appLock
        if (savedInstanceState == null) openRoute = intent?.getStringExtra(EXTRA_ROUTE)
        setContent {
            AccountantTheme {
                CompositionLocalProvider(LocalContainer provides container) {
                    // AppRoot zůstává pod zámkem, aby se po odemčení neztratila rozdělaná obrazovka
                    androidx.compose.foundation.layout.Box {
                        AppRoot(openRoute) { openRoute = null }
                        if (locked) LockScreen { locked = false }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_ROUTE)?.let { openRoute = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("locked", locked)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) stoppedAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        val lock = (application as AccountantApp).container.settings.settings.value.appLock
        if (lock && stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt > LOCK_AFTER_MS) locked = true
        stoppedAt = 0
    }

    companion object {
        const val LOCK_AFTER_MS = 30_000L
        const val EXTRA_ROUTE = "route"
    }
}

@Composable
fun AccountantTheme(content: @Composable () -> Unit) {
    val container = (LocalContext.current.applicationContext as AccountantApp).container
    val settings by container.settings.settings.collectAsState()
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val scheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        dark -> DarkColors
        else -> LightColors
    }
    // Ikony stavového řádku podle zvoleného režimu (ne jen podle systému)
    val activity = LocalContext.current as? androidx.activity.ComponentActivity
    androidx.compose.runtime.LaunchedEffect(dark) {
        val t = android.graphics.Color.TRANSPARENT
        activity?.enableEdgeToEdge(
            statusBarStyle = if (dark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t),
            navigationBarStyle = if (dark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Vlastní paleta (když nejsou barvy z tapety): klidná modrá, neutrální plochy. */
private val LightColors = lightColorScheme(
    primary = Color(0xFF3557A8), onPrimary = Color.White,
    primaryContainer = Color(0xFFDAE2FF), onPrimaryContainer = Color(0xFF001848),
    secondary = Color(0xFF575E71), secondaryContainer = Color(0xFFDCE2F9), onSecondaryContainer = Color(0xFF141B2C),
    tertiary = Color(0xFF715573), tertiaryContainer = Color(0xFFFBD7FC),
    background = Color(0xFFF8F9FC), surface = Color(0xFFF8F9FC),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF2F3F7), surfaceContainer = Color(0xFFECEEF2),
    surfaceContainerHigh = Color(0xFFE6E8EC), surfaceContainerHighest = Color(0xFFE1E2E7),
    outline = Color(0xFF757780), outlineVariant = Color(0xFFC5C6D0),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB1C5FF), onPrimary = Color(0xFF002C71),
    primaryContainer = Color(0xFF1A3F8F), onPrimaryContainer = Color(0xFFDAE2FF),
    secondary = Color(0xFFC0C6DC), secondaryContainer = Color(0xFF404659), onSecondaryContainer = Color(0xFFDCE2F9),
    tertiary = Color(0xFFDEBCDF), tertiaryContainer = Color(0xFF583E5B),
    background = Color(0xFF111318), surface = Color(0xFF111318),
    surfaceContainerLowest = Color(0xFF0C0E13), surfaceContainerLow = Color(0xFF191B20), surfaceContainer = Color(0xFF1D2024),
    surfaceContainerHigh = Color(0xFF282A2F), surfaceContainerHighest = Color(0xFF33353A),
    outline = Color(0xFF8F9099), outlineVariant = Color(0xFF44464F),
)
