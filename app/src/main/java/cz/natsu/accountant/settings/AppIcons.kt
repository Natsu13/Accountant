package cz.natsu.accountant.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Varianty ikony aplikace = aliasy aktivity v manifestu (zapnutý je vždy jen jeden).
 * DEFAULT a ostatní mají i monochromatickou vrstvu, takže je Android 13+ při zapnutých
 * „tematických ikonách“ obarví sám podle systému. DYNAMIC bere barvu z tapety (Android 12+).
 */
enum class AppIcon(val alias: String, val label: String, val color: Long?) {
    DEFAULT("IconDefault", "Modrá (výchozí)", 0xFF1E88E5),
    DYNAMIC("IconDynamic", "Barvy systému", null),
    GREEN("IconGreen", "Zelená", 0xFF2E7D32),
    BLUE("IconBlue", "Tmavě modrá", 0xFF1565C0),
    PURPLE("IconPurple", "Fialová", 0xFF6A1B9A),
    PINK("IconPink", "Růžová", 0xFFAD1457),
    RED("IconRed", "Červená", 0xFFC62828),
    ORANGE("IconOrange", "Oranžová", 0xFFEF6C00),
    TEAL("IconTeal", "Tyrkysová", 0xFF00796B),
    GRAY("IconGray", "Tmavě šedá", 0xFF37474F),
    ;

    companion object {
        fun of(key: String): AppIcon = entries.firstOrNull { it.name == key } ?: DEFAULT
    }
}

object AppIcons {
    /** Zapne alias pro [key] a ostatní vypne. Nic nedělá, když už je stav správně. */
    fun apply(context: Context, key: String) {
        val pm = context.packageManager
        val wanted = AppIcon.of(key)
        fun cn(i: AppIcon) = ComponentName(context.packageName, "cz.natsu.accountant.${i.alias}")
        fun enabled(i: AppIcon): Boolean = when (pm.getComponentEnabledSetting(cn(i))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
            else -> i == AppIcon.DEFAULT // výchozí stav z manifestu
        }
        // nejdřív zapnout nový, ať aplikace nikdy nezůstane bez ikony
        if (!enabled(wanted)) pm.setComponentEnabledSetting(cn(wanted),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        AppIcon.entries.filter { it != wanted && enabled(it) }.forEach {
            pm.setComponentEnabledSetting(cn(it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
