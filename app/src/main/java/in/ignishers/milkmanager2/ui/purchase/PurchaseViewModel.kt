package `in`.ignishers.milkmanager2.ui.purchase

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.ignishers.milkmanager2.database.MilkPurchaseRoomDao
import `in`.ignishers.milkmanager2.database.SupplierRoomDao
import `in`.ignishers.milkmanager2.models.MilkPurchase
import `in`.ignishers.milkmanager2.models.Supplier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * ViewModel orchestrating milk procurement / purchase operations.
 *
 * Manages daily intake entries by supplier and shift session, monthly supplier statement
 * aggregations, invoice paid-status toggling, and supplier vendor profile CRUD operations.
 *
 * @param supplierDao DAO for supplier database operations.
 * @param purchaseDao DAO for milk purchase database records.
 */
class PurchaseViewModel(
    private val supplierDao: SupplierRoomDao,
    private val purchaseDao: MilkPurchaseRoomDao
) : ViewModel() {

    private val _uiState = MutableStateFlow(PurchaseUiState())

    /** Observes the current purchase UI state as an immutable [StateFlow]. */
    val uiState: StateFlow<PurchaseUiState> = _uiState.asStateFlow()

    init {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val currentYearMonth = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val defaultSession = if (currentHour < 16) "Morning" else "Evening"

        _uiState.value = _uiState.value.copy(
            selectedDate = today,
            selectedSession = defaultSession,
            selectedYearMonth = currentYearMonth
        )
        loadData()
    }

    /**
     * Updates the selected calendar date and refreshes purchase intake records.
     *
     * @param date Date formatted as YYYY-MM-DD.
     */
    fun setDate(date: String) {
        _uiState.value = _uiState.value.copy(selectedDate = date)
        loadData()
    }

    /**
     * Updates the active shift session (Morning/Evening) and reloads entries.
     *
     * @param session Shift name ("Morning" or "Evening").
     */
    fun setSession(session: String) {
        _uiState.value = _uiState.value.copy(selectedSession = session)
        loadData()
    }

    /**
     * Updates the selected month for supplier monthly statements.
     *
     * @param yearMonth Month prefix string formatted as "YYYY-MM".
     */
    fun setYearMonth(yearMonth: String) {
        _uiState.value = _uiState.value.copy(selectedYearMonth = yearMonth)
        loadData()
    }

    /**
     * Sets the active view tab.
     *
     * @param tab 0 for Daily Entry, 1 for Monthly Summary.
     */
    fun setActiveTab(tab: Int) {
        _uiState.value = _uiState.value.copy(activeTab = tab)
    }

    /**
     * Queries database to populate daily input states and monthly supplier aggregations.
     */
    fun loadData() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val state = _uiState.value
            val suppliers = supplierDao.getAllActiveSuppliersList()

            // 1. Daily Inputs for selectedDate and selectedSession
            val dailyPurchases = purchaseDao.getPurchasesForDateAndSessionList(state.selectedDate, state.selectedSession)
            val purchaseBySupplier = dailyPurchases.associateBy { it.supplierId }

            var todayQty = BigDecimal.ZERO
            var todayAmt = BigDecimal.ZERO

            val inputs = suppliers.map { s ->
                val existing = purchaseBySupplier[s.id]
                if (existing != null) {
                    todayQty = todayQty.add(existing.quantity)
                    todayAmt = todayAmt.add(existing.totalAmount)
                }
                buildDailyInput(s, existing)
            }

            // 2. Monthly Summaries for selectedYearMonth
            val monthPurchases = purchaseDao.getPurchasesForMonthList(state.selectedYearMonth)
            val monthBySupplier = monthPurchases.groupBy { it.supplierId }

            var monthTotalQty = BigDecimal.ZERO
            var monthTotalAmt = BigDecimal.ZERO

            val summaries = suppliers.map { s ->
                val summary = buildSupplierMonthlySummary(s, monthBySupplier[s.id] ?: emptyList())
                monthTotalQty = monthTotalQty.add(summary.totalQuantity)
                monthTotalAmt = monthTotalAmt.add(summary.totalAmount)
                summary
            }

            _uiState.value = _uiState.value.copy(
                suppliers = suppliers,
                dailyInputs = inputs,
                monthlySummaries = summaries,
                todayTotalQuantity = todayQty,
                todayTotalAmount = todayAmt,
                monthTotalQuantity = monthTotalQty,
                monthTotalAmount = monthTotalAmt,
                isLoading = false
            )
        }
    }

    private fun buildDailyInput(
        supplier: Supplier,
        existing: MilkPurchase?
    ): SupplierDailyInputState {
        return if (existing != null) {
            SupplierDailyInputState(
                supplier = supplier,
                existingPurchaseId = existing.id,
                quantityInput = existing.quantity.stripTrailingZeros().toPlainString(),
                rateInput = existing.pricePerLitre.stripTrailingZeros().toPlainString(),
                isSaved = true
            )
        } else {
            SupplierDailyInputState(
                supplier = supplier,
                existingPurchaseId = 0,
                quantityInput = "",
                rateInput = supplier.defaultRate.stripTrailingZeros().toPlainString(),
                isSaved = false
            )
        }
    }

    private fun buildSupplierMonthlySummary(
        supplier: Supplier,
        purchases: List<MilkPurchase>
    ): SupplierMonthlySummary {
        var totalQty = BigDecimal.ZERO
        var morningQty = BigDecimal.ZERO
        var eveningQty = BigDecimal.ZERO
        var totalAmt = BigDecimal.ZERO
        var latestPaymentDate: String? = null

        purchases.forEach { p ->
            totalQty = totalQty.add(p.quantity)
            totalAmt = totalAmt.add(p.totalAmount)
            if (p.session.equals("Morning", ignoreCase = true)) {
                morningQty = morningQty.add(p.quantity)
            } else {
                eveningQty = eveningQty.add(p.quantity)
            }
            if (p.isPaid == 1 && p.paymentDate != null) {
                latestPaymentDate = p.paymentDate
            }
        }

        val allPaid = purchases.isNotEmpty() && purchases.all { it.isPaid == 1 }
        return SupplierMonthlySummary(
            supplier = supplier,
            totalQuantity = totalQty,
            morningQuantity = morningQty,
            eveningQuantity = eveningQty,
            totalAmount = totalAmt,
            isPaid = allPaid,
            paymentDate = latestPaymentDate,
            entryCount = purchases.size,
            dailyPurchases = purchases
        )
    }

    /**
     * Updates the temporary quantity text in memory for a specific supplier.
     *
     * @param supplierId ID of the supplier.
     * @param text New quantity string.
     */
    fun updateQuantityInput(supplierId: Long, text: String) {
        val updated = _uiState.value.dailyInputs.map { item ->
            if (item.supplier.id == supplierId) {
                item.copy(quantityInput = text, isSaved = false)
            } else {
                item
            }
        }
        _uiState.value = _uiState.value.copy(dailyInputs = updated)
    }

    /**
     * Updates the unit buying rate text in memory for a specific supplier.
     *
     * @param supplierId ID of the supplier.
     * @param text New unit price string.
     */
    fun updateRateInput(supplierId: Long, text: String) {
        val updated = _uiState.value.dailyInputs.map { item ->
            if (item.supplier.id == supplierId) {
                item.copy(rateInput = text, isSaved = false)
            } else {
                item
            }
        }
        _uiState.value = _uiState.value.copy(dailyInputs = updated)
    }

    /**
     * Persists the daily milk purchase entry for a supplier into the database.
     *
     * @param supplierId ID of the supplier.
     */
    fun savePurchaseEntry(supplierId: Long) {
        viewModelScope.launch {
            val input = _uiState.value.dailyInputs.find { it.supplier.id == supplierId } ?: return@launch
            val qty = input.quantityInput.trim().toBigDecimalOrNull()
            if (qty == null || qty <= BigDecimal.ZERO) {
                // If quantity is cleared/0, remove the entry if existed
                if (input.existingPurchaseId > 0) {
                    purchaseDao.delete(input.existingPurchaseId)
                }
                loadData()
                return@launch
            }

            val rate = input.rateInput.trim().toBigDecimalOrNull() ?: input.supplier.defaultRate
            val amount = qty.multiply(rate)

            val purchase = MilkPurchase(
                id = input.existingPurchaseId,
                supplierId = supplierId,
                purchaseDate = _uiState.value.selectedDate,
                session = _uiState.value.selectedSession,
                quantity = qty,
                pricePerLitre = rate,
                totalAmount = amount,
                isPaid = 0,
                updatedAt = System.currentTimeMillis()
            )
            purchaseDao.insert(purchase)
            loadData()
        }
    }

    /**
     * Deletes the milk purchase entry for a supplier on the selected date and session.
     *
     * @param supplierId ID of the supplier.
     */
    fun deletePurchaseEntry(supplierId: Long) {
        viewModelScope.launch {
            purchaseDao.deleteForSupplierDateSession(
                supplierId = supplierId,
                date = _uiState.value.selectedDate,
                session = _uiState.value.selectedSession
            )
            loadData()
        }
    }

    /**
     * Adds and persists a new supplier / vendor.
     *
     * @param name Supplier name.
     * @param mobile Contact number or null.
     * @param defaultRate Default buying rate per litre.
     */
    fun addSupplier(name: String, mobile: String?, defaultRate: BigDecimal) {
        viewModelScope.launch {
            val count = supplierDao.getAllActiveSuppliersList().size
            val supplier = Supplier(
                name = name.trim(),
                mobile = mobile?.trim()?.takeIf { it.isNotBlank() },
                defaultRate = defaultRate,
                sortOrder = count + 1
            )
            supplierDao.insert(supplier)
            loadData()
        }
    }

    /**
     * Updates profile details of an existing supplier.
     *
     * @param supplier Modified [Supplier] entity.
     */
    fun updateSupplier(supplier: Supplier) {
        viewModelScope.launch {
            supplier.updatedAt = System.currentTimeMillis()
            supplierDao.update(supplier)
            loadData()
        }
    }

    /**
     * Soft-deletes a supplier to archive their account while preserving historical intake records.
     *
     * @param supplierId ID of the supplier to archive.
     */
    fun deleteSupplier(supplierId: Long) {
        viewModelScope.launch {
            supplierDao.softDelete(supplierId)
            loadData()
        }
    }

    /**
     * Marks all purchases for a supplier in the active month as paid or unpaid.
     *
     * @param supplierId ID of the supplier.
     * @param markPaid True to mark settled/paid, false to mark unpaid.
     */
    fun toggleMonthPaidStatus(supplierId: Long, markPaid: Boolean) {
        viewModelScope.launch {
            val yearMonth = _uiState.value.selectedYearMonth
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val status = if (markPaid) 1 else 0
            val paymentDate = if (markPaid) today else null
            purchaseDao.updateMonthPaidStatus(
                supplierId = supplierId,
                yearMonth = yearMonth,
                isPaid = status,
                paymentDate = paymentDate
            )
            loadData()
        }
    }
}

