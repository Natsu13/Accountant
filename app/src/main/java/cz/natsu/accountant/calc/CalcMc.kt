package cz.natsu.accountant.calc

import java.math.MathContext

/** Přesnost výpočtů v aplikaci (sdílený kód používá stejnou přes Decimal.dTimes64/dDiv64). */
val CALC_MC: MathContext = MathContext.DECIMAL64
