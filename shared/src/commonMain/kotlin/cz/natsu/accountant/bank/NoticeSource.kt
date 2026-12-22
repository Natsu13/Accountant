package cz.natsu.accountant.bank

/**
 * Značka pohybu zapsaného z oznámení banky (Transaction.source): „notice:Air Bank“ = potvrzený ručně,
 * „notice:auto:Air Bank“ = zapsaný automaticky.
 */
object NoticeSource {
    private const val PREFIX = "notice:"
    private const val AUTO = "auto:"

    fun of(bank: String, auto: Boolean = false): String = PREFIX + (if (auto) AUTO else "") + bank.ifBlank { "banka" }

    fun isAuto(source: String?): Boolean = source?.startsWith(PREFIX + AUTO) == true

    /** Název banky; null = pohyb není z oznámení. */
    fun bank(source: String?): String? = source?.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)?.removePrefix(AUTO)
}
