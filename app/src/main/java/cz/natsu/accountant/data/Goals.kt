package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import cz.natsu.accountant.bank.BankImport
import cz.natsu.accountant.calc.CalcException
import cz.natsu.accountant.calc.RateProvider
import cz.natsu.accountant.calc.convert
import cz.natsu.accountant.money.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

/**
 * Spořicí cíl. Naspořeno je buď zůstatek účtu [accountId], nebo ručně vedená částka [saved].
 * Částky v nejmenší jednotce [currency]; [targetDate] = epoch day, null = bez termínu.
 */
@Serializable
@Entity(tableName = "goals")
data class Goal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val target: Long,
    val currency: String,
    val accountId: Long? = null,
    val saved: Long = 0,
    val targetDate: Long? = null,
    val color: Int,
    val note: String = "",
    val archived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface GoalDao {
    @Query("SELECT * FROM goals ORDER BY archived, sortOrder, id") fun observeAll(): Flow<List<Goal>>
    @Query("SELECT * FROM goals") suspend fun all(): List<Goal>
    @Insert suspend fun insert(g: Goal): Long
    @Insert suspend fun insertAll(v: List<Goal>)
    @Update suspend fun update(g: Goal)
    @Delete suspend fun delete(g: Goal)
    @Query("DELETE FROM goals") suspend fun clear()
}

enum class GoalState(val label: String) {
    REACHED("Splněno"), ON_TRACK("Stíhá se"), BEHIND("Nestíhá se"), NO_DATE("Bez termínu"), NO_PACE("Zatím bez tempa")
}

/** Stav cíle k [today]. Částky v měně cíle. */
data class GoalProgress(
    val goal: Goal,
    val current: Long,
    /** Kolik měsíčně je potřeba spořit, aby to vyšlo do termínu (null = bez termínu nebo už splněno). */
    val perMonthNeeded: Long?,
    /** Průměrný měsíční přírůstek (u účtu za poslední 3 měsíce, u ruční částky od založení). */
    val pacePerMonth: Long?,
    /** Kdy bude splněno při současném tempu (null = nelze odhadnout). */
    val eta: LocalDate?,
    val state: GoalState,
) {
    val remaining: Long get() = (goal.target - current).coerceAtLeast(0)
    val ratio: Double get() = if (goal.target <= 0) 1.0 else current.toDouble() / goal.target
}

object Goals {
    private const val DAYS_PER_MONTH = 30.44

    private fun toCur(minor: Long, from: String, to: String, rates: RateProvider): Long? =
        if (from == to) minor else try {
            Money.toMinor(convert(Money.fromMinor(minor, from), from, to, rates), to)
        } catch (e: CalcException) { null }

    fun progress(g: Goal, fin: FinanceState, rates: RateProvider, today: LocalDate = LocalDate.now()): GoalProgress {
        val acc = g.accountId?.let { fin.accountById[it] }
        val current = if (acc != null) toCur(fin.balance(acc.id), acc.currency, g.currency, rates) ?: 0L else g.saved
        val remaining = (g.target - current).coerceAtLeast(0)

        // Tempo: účet = změna zůstatku za 90 dní; ručně = naspořeno od založení (aspoň měsíc)
        val pace: Long? = if (acc != null) {
            val before = toCur(BankImport.appBalance(fin, acc.id, today.minusDays(90)), acc.currency, g.currency, rates)
            before?.let { ((current - it) / (90 / DAYS_PER_MONTH)).toLong() }
        } else {
            val created = Instant.ofEpochMilli(g.createdAt).atZone(ZoneId.systemDefault()).toLocalDate()
            val days = today.toEpochDay() - created.toEpochDay()
            if (days >= 30) (g.saved / (days / DAYS_PER_MONTH)).toLong() else null
        }
        val eta = when {
            remaining == 0L -> today
            pace != null && pace > 0 -> today.plusDays(ceil(remaining.toDouble() / pace * DAYS_PER_MONTH).toLong())
            else -> null
        }
        val target = g.targetDate?.let { LocalDate.ofEpochDay(it) }
        val perMonth = if (target == null || remaining == 0L) null else {
            val months = ((target.toEpochDay() - today.toEpochDay()) / DAYS_PER_MONTH).coerceAtLeast(1.0)
            ceil(remaining / months).toLong()
        }
        val state = when {
            remaining == 0L -> GoalState.REACHED
            target == null -> if (eta == null) GoalState.NO_PACE else GoalState.NO_DATE
            eta == null -> if (pace == null) GoalState.NO_PACE else GoalState.BEHIND
            eta <= target -> GoalState.ON_TRACK
            else -> GoalState.BEHIND
        }
        return GoalProgress(g, current, perMonth, pace, eta, state)
    }
}
