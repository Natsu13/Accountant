package cz.natsu.accountant.ui

import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.navArgument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Přepínání sekcí dolní lišty: z lišty jde vždy odejít a sekce se vrátí ve stavu, v jakém zůstala. */
@RunWith(AndroidJUnit4::class)
class SwitchTabTest {
    /** Zásobník bez obrazovek: všechny sekce + detail plánu a stránka Více. */
    private fun test(block: NavController.() -> Unit) {
        val i = InstrumentationRegistry.getInstrumentation()
        i.runOnMainSync {
            val nav = NavController(i.targetContext)
            nav.navigatorProvider.addNavigator(ComposeNavigator())
            nav.graph = nav.createGraph(startDestination = Routes.HOME) {
                NavSection.entries.forEach { s -> composable(s.base) {} }
                composable("planned/{id}", listOf(navArgument("id") { type = NavType.LongType })) {}
                composable(Routes.MORE) {}
            }
            nav.block()
        }
    }

    private fun NavController.stack() = currentBackStack.value.mapNotNull { it.destination.route }
    private fun NavController.open(s: NavSection) = switchTab(s.base)

    @Test fun everySectionOpensAndLeaves() = test {
        NavSection.entries.filter { it != NavSection.HOME }.forEach { s ->
            open(s)
            assertEquals(listOf(Routes.HOME, s.base), stack())
        }
        open(NavSection.HOME)
        assertEquals(listOf(Routes.HOME), stack())
    }

    /** Kalendář → Plány tlačítkem: Plány leží na přehledu, ne na kalendáři, a oba taby zůstanou dostupné. */
    @Test fun sectionOpenedFromSection() = test {
        open(NavSection.CALENDAR)
        open(NavSection.PLANNED)
        assertEquals(listOf(Routes.HOME, Routes.PLANNED), stack())
        open(NavSection.CALENDAR)
        assertEquals(listOf(Routes.HOME, Routes.CALENDAR), stack())
        open(NavSection.PLANNED)
        popBackStack()
        assertEquals(listOf(Routes.HOME), stack())
    }

    @Test fun sectionKeepsItsDetail() = test {
        open(NavSection.PLANNED)
        navigate(Routes.planned(5))
        open(NavSection.ACCOUNTS)
        open(NavSection.PLANNED)
        assertEquals(listOf(Routes.HOME, Routes.PLANNED, "planned/{id}"), stack())
        assertEquals(5L, currentBackStackEntry!!.arguments!!.getLong("id"))
    }

    /** Oprava 1d2d00d: sekce otevřená přes navigate nad jinou sekcí se nesmí obnovit místo ní. */
    @Test fun stackedSectionIsNotRestored() = test {
        open(NavSection.CALENDAR)
        navigate(Routes.PLANNED)
        open(NavSection.ACCOUNTS)
        open(NavSection.CALENDAR)
        assertEquals(listOf(Routes.HOME, Routes.CALENDAR), stack())
    }

    /** Přehled → stránka Více → Uzávěrka: přehled musí jít otevřít a nesmí vrátit uzávěrku. */
    @Test fun homeIsReachableFromMorePage() = test {
        navigate(Routes.MORE)
        navigate(Routes.MONTH_CLOSE)
        open(NavSection.HOME)
        assertEquals(listOf(Routes.HOME), stack())
        open(NavSection.ACCOUNTS)
        open(NavSection.HOME)
        assertEquals(listOf(Routes.HOME), stack())
    }
}
