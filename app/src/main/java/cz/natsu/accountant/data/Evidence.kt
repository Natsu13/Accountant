package cz.natsu.accountant.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction as DbTransaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Půjčky, měřiče energií a poukazy s kartami. */
@Dao
interface EvidenceDao {
    @Query("SELECT * FROM loans ORDER BY archived, sortOrder, id") fun observeLoans(): Flow<List<Loan>>
    @Query("SELECT * FROM loans") suspend fun allLoans(): List<Loan>
    @Insert suspend fun insert(v: Loan): Long
    @Insert suspend fun insertLoans(v: List<Loan>)
    @Update suspend fun update(v: Loan)
    @Delete suspend fun delete(v: Loan)

    @Query("SELECT * FROM loan_events ORDER BY day DESC, id DESC") fun observeLoanEvents(): Flow<List<LoanEvent>>
    @Query("SELECT * FROM loan_events") suspend fun allLoanEvents(): List<LoanEvent>
    @Insert suspend fun insert(v: LoanEvent): Long
    @Insert suspend fun insertLoanEvents(v: List<LoanEvent>)
    @Delete suspend fun delete(v: LoanEvent)

    @Query("SELECT * FROM meters ORDER BY archived, sortOrder, id") fun observeMeters(): Flow<List<Meter>>
    @Query("SELECT * FROM meters") suspend fun allMeters(): List<Meter>
    @Insert suspend fun insert(v: Meter): Long
    @Insert suspend fun insertMeters(v: List<Meter>)
    @Update suspend fun update(v: Meter)
    @Delete suspend fun delete(v: Meter)

    @Query("SELECT * FROM meter_readings ORDER BY day DESC, id DESC") fun observeReadings(): Flow<List<MeterReading>>
    @Query("SELECT * FROM meter_readings") suspend fun allReadings(): List<MeterReading>
    @Insert suspend fun insert(v: MeterReading): Long
    @Insert suspend fun insertReadings(v: List<MeterReading>)
    @Delete suspend fun delete(v: MeterReading)

    @Query("SELECT * FROM vouchers ORDER BY archived, sortOrder, id") fun observeVouchers(): Flow<List<Voucher>>
    @Query("SELECT * FROM vouchers") suspend fun allVouchers(): List<Voucher>
    @Insert suspend fun insert(v: Voucher): Long
    @Insert suspend fun insertVouchers(v: List<Voucher>)
    @Update suspend fun update(v: Voucher)
    @Delete suspend fun delete(v: Voucher)

    @Query("DELETE FROM loan_events") suspend fun clearLoanEvents()
    @Query("DELETE FROM loans") suspend fun clearLoans()
    @Query("DELETE FROM meter_readings") suspend fun clearReadings()
    @Query("DELETE FROM meters") suspend fun clearMeters()
    @Query("DELETE FROM vouchers") suspend fun clearVouchers()
    @DbTransaction suspend fun clearAll() { clearLoanEvents(); clearLoans(); clearReadings(); clearMeters(); clearVouchers() }
}
