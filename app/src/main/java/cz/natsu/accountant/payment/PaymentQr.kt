package cz.natsu.accountant.payment

import java.math.BigDecimal
import java.net.URLDecoder
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Platba z QR kódu. Umí český „QR Platba“ (SPD / SCD), „QR Faktura“ (SID)
 * a evropský EPC kód (BCD, SEPA převod).
 */
data class PaymentQr(
    val format: String,
    val iban: String? = null,
    val bic: String? = null,
    val amount: BigDecimal? = null,
    val currency: String? = null,
    val message: String? = null,
    val recipient: String? = null,
    val vs: String? = null,
    val ss: String? = null,
    val ks: String? = null,
    val dueDate: LocalDate? = null,
    val reference: String? = null,
) {
    /** Český zápis čísla účtu z CZ IBANu: předčíslí-číslo/banka. */
    val czAccount: String?
        get() {
            val i = iban?.replace(" ", "")?.uppercase() ?: return null
            if (!i.startsWith("CZ") || i.length != 24) return null
            val bank = i.substring(4, 8)
            val prefix = i.substring(8, 14).trimStart('0')
            val number = i.substring(14).trimStart('0')
            return (if (prefix.isNotEmpty()) "$prefix-" else "") + number + "/" + bank
        }

    /** Text do poznámky: příjemce, účet, symboly, zpráva, splatnost. */
    fun noteText(): String = buildList {
        recipient?.let { add("Příjemce: $it") }
        (czAccount ?: iban)?.let { add("Účet: $it" + if (czAccount != null && iban != null) " (IBAN $iban)" else "") }
        bic?.let { add("BIC: $it") }
        vs?.let { add("VS: $it") }
        ss?.let { add("SS: $it") }
        ks?.let { add("KS: $it") }
        reference?.let { add("Reference: $it") }
        message?.let { add("Zpráva: $it") }
        dueDate?.let { add("Splatnost: ${it.format(DateTimeFormatter.ofPattern("d. M. yyyy"))}") }
    }.joinToString("\n")

    companion object {
        /** Rozpozná platbu v textu QR kódu, jinak null. */
        fun parse(raw: String): PaymentQr? {
            val text = raw.trim()
            return when {
                text.startsWith("SPD*") || text.startsWith("SCD*") || text.startsWith("SID*") -> parseSpd(text)
                text.startsWith("BCD") -> parseEpc(text)
                else -> null
            }
        }

        private fun parseSpd(text: String): PaymentQr? {
            val parts = text.split('*')
            val map = HashMap<String, String>()
            for (p in parts.drop(2)) {
                val i = p.indexOf(':')
                if (i <= 0) continue
                val key = p.substring(0, i).uppercase()
                // Hvězdička je v hodnotách zakódovaná jako %2A
                val value = runCatching { URLDecoder.decode(p.substring(i + 1).replace("+", "%2B"), "UTF-8") }
                    .getOrDefault(p.substring(i + 1)).trim()
                if (value.isNotEmpty() && key !in map) map[key] = value
            }
            val acc = map["ACC"]
            val (iban, bic) = acc?.split('+')?.let { it[0] to it.getOrNull(1) } ?: (null to null)
            fun date(s: String?) = s?.let { runCatching { LocalDate.parse(it, DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() }
            val q = PaymentQr(
                format = parts[0],
                iban = iban?.takeIf { it.isNotBlank() },
                bic = bic?.takeIf { it.isNotBlank() },
                amount = map["AM"]?.replace(',', '.')?.toBigDecimalOrNull(),
                currency = map["CC"]?.uppercase(),
                message = map["MSG"],
                recipient = map["RN"],
                vs = map["X-VS"] ?: map["VS"],
                ss = map["X-SS"] ?: map["SS"],
                ks = map["X-KS"] ?: map["KS"],
                dueDate = date(map["DT"]) ?: date(map["DUE"]),
                reference = map["RF"] ?: map["ID"],
            )
            return q.takeIf { it.amount != null || it.iban != null }
        }

        /** EPC (SEPA) kód: pevné řádky, částka např. „EUR12.50“. */
        private fun parseEpc(text: String): PaymentQr? {
            val l = text.lines().map { it.trim() }
            if (l.size < 7 || l.getOrNull(3) != "SCT") return null
            val am = l.getOrNull(7).orEmpty()
            val cur = am.takeWhile { it.isLetter() }.uppercase().ifEmpty { null }
            return PaymentQr(
                format = "EPC",
                bic = l.getOrNull(4)?.ifBlank { null },
                recipient = l.getOrNull(5)?.ifBlank { null },
                iban = l.getOrNull(6)?.replace(" ", "")?.ifBlank { null },
                currency = cur,
                amount = am.drop(cur?.length ?: 0).toBigDecimalOrNull(),
                reference = l.getOrNull(9)?.ifBlank { null },
                message = (l.getOrNull(10)?.ifBlank { null } ?: l.getOrNull(11)?.ifBlank { null }),
            )
        }
    }
}
