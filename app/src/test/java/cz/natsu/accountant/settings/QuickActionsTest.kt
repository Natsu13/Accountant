package cz.natsu.accountant.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickActionsTest {
    private val known = setOf("convert", "notes", "planned", "edit", "more")
    private val required = listOf("edit", "more")

    @Test fun defaultsAndRoundTrip() {
        assertEquals(QuickActions(), QuickActions.parse(""))
        assertEquals(QuickActions(), QuickActions.parse("nesmysl"))
        val q = QuickActions().withTemplate(QuickTemplate(0, "Káva", amount = "65", icon = "cafe"), toolbar = true)
        assertEquals(q, QuickActions.parse(QuickActions.encode(q)))
        // nová šablona dostane id 1 a tlačítko před „Upravit“ / „Více“
        assertEquals(listOf("search", "convert", "notes", "tpl:1", "edit", "more"), q.slots.map { it.key })
    }

    @Test fun normalizedDropsUnknownAndKeepsRequired() {
        val q = QuickActions(slots = listOf(ToolbarSlot("planned"), ToolbarSlot("tpl:9"), ToolbarSlot("bogus"), ToolbarSlot("planned")))
        val n = q.normalized(known, required)
        assertEquals(listOf("planned", "edit", "more"), n.map { it.key })
        assertEquals(listOf(false, true, true), n.map { it.menu })
    }

    @Test fun removeTemplateRemovesSlot() {
        val q = QuickActions().withTemplate(QuickTemplate(0, "A"), true).withTemplate(QuickTemplate(0, "B"), false)
        assertEquals(listOf(1L, 2L), q.templates.map { it.id })
        val r = q.withoutTemplate(1)
        assertEquals(listOf(2L), r.templates.map { it.id })
        assertEquals(QuickActions.DEFAULT_SLOTS, r.slots)
    }
}
