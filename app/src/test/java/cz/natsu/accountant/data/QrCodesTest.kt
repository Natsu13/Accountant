package cz.natsu.accountant.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Každý typ QR, který aplikace kreslí, se musí přečíst zpět na stejný text. */
class QrCodesTest {
    private fun roundTrip(text: String, size: Int = 600) = assertEquals(text, QrCodes.decode(QrCodes.encode(text, size)))

    @Test fun spaydInvoice() = roundTrip(
        Spayd.build("CZ65 0800 0000 1920 0014 5399", "GIBACZPX", 8_500_00, "CZK", "20260001", 20_800L,
            "Faktura 20260001", "Jiří Řehoř s.r.o."))

    @Test fun spaydSmall() = roundTrip(Spayd.build("CZ6508000000192000145399", amountMinor = 1, currency = "EUR"), 200)

    @Test fun nonAsciiText() = roundTrip("Klíč: žluťoučký kůň ✓")

    @Test fun longRecoveryLikeText() = roundTrip("accountant-recovery:" + "A1b2C3d4".repeat(20), 512)
}
