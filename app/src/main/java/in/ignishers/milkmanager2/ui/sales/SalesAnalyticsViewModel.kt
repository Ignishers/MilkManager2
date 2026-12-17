package `in`.ignishers.milkmanager2.ui.sales

import android.content.Context
import `in`.ignishers.milkmanager2.database.CustomerRoomDao
import `in`.ignishers.milkmanager2.database.DailyTransactionRoomDao
import `in`.ignishers.milkmanager2.database.PaymentRoomDao
import `in`.ignishers.milkmanager2.database.RouteGroupRoomDao
import `in`.ignishers.milkmanager2.models.DailyTransaction
import `in`.ignishers.milkmanager2.models.Payment
import `in`.ignishers.milkmanager2.ui.BaseViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * ViewModel powering the sales analytics, revenue trends, route breakdown, and debtor recovery views.
 *
 * Performs background aggregations on [Dispatchers.IO] across milk sales transactions, payments,
 * customer due balances, and route memberships.
 *
 * @param transactionDao DAO for daily milk delivery transactions.
 * @param paymentDao DAO for customer payment collections.
 * @param customerDao DAO for customer balances and profiles.
 * @param routeGroupDao DAO for geographic delivery route groupings.
 */
class SalesAnalyticsViewModel(
    private val transactionDao: DailyTransactionRoomDao,
    private val paymentDao: PaymentRoomDao,
    private val customerDao: CustomerRoomDao,
    private val routeGroupDao: RouteGroupRoomDao
) : BaseViewModel() {

    private val _uiState = MutableStateFlow(SalesAnalyticsState())
    /** Observes the current sales analytics UI state as an immutable [StateFlow]. */
    val uiState: StateFlow<SalesAnalyticsState> = _uiState.asStateFlow()

    init {
        loadAnalytics(SalesPeriodFilter.YEAR, LocalDate.now().year)
    }

    /**
     * Changes the analytics time filter period (Lifetime, Year, This Month, Last Month).
     *
     * @param filter The desired [SalesPeriodFilter].
     */
    fun setFilter(filter: SalesPeriodFilter) {
        if (_uiState.value.selectedFilter == filter && !_uiState.value.isLoading) return
        loadAnalytics(filter, _uiState.value.selectedYear)
    }

    /**
     * Selects the calendar year for annual report analysis.
     *
     * @param year Four-digit year integer (e.g. 2026).
     */
    fun setYear(year: Int) {
        if (_uiState.value.selectedYear == year && _uiState.value.selectedFilter == SalesPeriodFilter.YEAR && !_uiState.value.isLoading) return
        loadAnalytics(SalesPeriodFilter.YEAR, year)
    }

    /**
     * Switches the active sub-tab view (Monthly Table, Charts, Territory Routes, Priority Recovery).
     *
     * @param subView The chosen [AnalyticsSubView].
     */
    fun setSubView(subView: AnalyticsSubView) {
        _uiState.value = _uiState.value.copy(activeSubView = subView)
    }

    /**
     * Refreshes analytics data for current filter parameters.
     */
    fun refresh() {
        loadAnalytics(_uiState.value.selectedFilter, _uiState.value.selectedYear)
    }

    private fun loadAnalytics(filter: SalesPeriodFilter, targetYear: Int) {
        launchSafe {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                selectedFilter = filter,
                selectedYear = targetYear
            )

            withContext(Dispatchers.IO) {
                val now = LocalDate.now()
                val (startDate, endDate) = resolveDateRange(filter, targetYear, now)

                val transactions = fetchTransactions(startDate, endDate)
                val payments = fetchPayments(startDate, endDate)
                val allLifetimeTransactions = if (startDate == null) transactions else transactionDao.getAllMilkTransactions()
                val allLifetimePayments = if (startDate == null) payments else paymentDao.getAllPaymentsList()

                val availableYears = collectAvailableYears(now.year, allLifetimeTransactions, allLifetimePayments)
                val allCustomers = customerDao.getAllCustomersList()
                val routeMap = buildRouteMap(routeGroupDao.getAllRouteGroupsList())

                val totalPendingDue = customerDao.getTotalOutstandingDue() ?: BigDecimal.ZERO
                val overview = computeSalesOverview(transactions, payments, totalPendingDue)
                val monthlyList = buildMonthlyBreakdown(
                    filter = filter,
                    targetYear = targetYear,
                    now = now,
                    transactions = transactions,
                    payments = payments,
                    allLifetimeTransactions = allLifetimeTransactions,
                    allLifetimePayments = allLifetimePayments
                )
                val routeSalesList = buildRouteBreakdown(allCustomers, transactions, overview.totalRevenue, routeMap)
                val topDueList = buildTopDueList(customerDao.getTopDueCustomers(5), routeMap)

                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    selectedYear = targetYear,
                    availableYears = availableYears,
                    overview = overview,
                    monthlySales = monthlyList,
                    routeSales = routeSalesList,
                    topDueCustomers = topDueList
                )
            }
        }
    }

    private fun resolveDateRange(filter: SalesPeriodFilter, targetYear: Int, now: LocalDate): Pair<String?, String?> {
        return when (filter) {
            SalesPeriodFilter.LIFETIME -> null to null
            SalesPeriodFilter.YEAR -> {
                LocalDate.of(targetYear, 1, 1).toString() to LocalDate.of(targetYear, 12, 31).toString()
            }
            SalesPeriodFilter.THIS_MONTH -> {
                val ym = YearMonth.from(now)
                ym.atDay(1).toString() to ym.atEndOfMonth().toString()
            }
            SalesPeriodFilter.LAST_MONTH -> {
                val ym = YearMonth.from(now.minusMonths(1))
                ym.atDay(1).toString() to ym.atEndOfMonth().toString()
            }
        }
    }

    private suspend fun fetchTransactions(startDate: String?, endDate: String?): List<DailyTransaction> {
        return if (startDate != null && endDate != null) {
            transactionDao.getTransactionsDateRange(startDate, endDate)
        } else {
            transactionDao.getAllMilkTransactions()
        }
    }

    private suspend fun fetchPayments(startDate: String?, endDate: String?): List<Payment> {
        return if (startDate != null && endDate != null) {
            paymentDao.getPaymentsDateRange(startDate, endDate)
        } else {
            paymentDao.getAllPaymentsList()
        }
    }

    private fun collectAvailableYears(
        currentYear: Int,
        transactions: List<DailyTransaction>,
        payments: List<Payment>
    ): List<Int> {
        val yearsSet = sortedSetOf(currentYear)
        transactions.mapNotNull { it.date?.takeIf { d -> d.length >= 4 }?.substring(0, 4)?.toIntOrNull() }
            .forEach { yearsSet.add(it) }
        payments.mapNotNull { it.date.takeIf { d -> d.length >= 4 }?.substring(0, 4)?.toIntOrNull() }
            .forEach { yearsSet.add(it) }
        return yearsSet.toList().sortedDescending()
    }

    private fun buildRouteMap(routes: List<`in`.ignishers.milkmanager2.models.RouteGroup>): Map<Long, String> {
        return routes.mapNotNull { r ->
            val id = r.id ?: return@mapNotNull null
            id to (r.name ?: "Route #$id")
        }.toMap()
    }

    private fun computeSalesOverview(
        transactions: List<DailyTransaction>,
        payments: List<Payment>,
        totalPendingDue: BigDecimal
    ): SalesOverview {
        val totalMilk = transactions.fold(BigDecimal.ZERO) { acc, t -> acc.add(t.quantity ?: BigDecimal.ZERO) }
        val totalRevenue = transactions.fold(BigDecimal.ZERO) { acc, t -> acc.add(t.amount ?: BigDecimal.ZERO) }
        val totalCollected = payments.fold(BigDecimal.ZERO) { acc, p -> acc.add(p.amount) }

        var morningMilk = BigDecimal.ZERO
        var eveningMilk = BigDecimal.ZERO
        for (t in transactions) {
            val q = t.quantity ?: BigDecimal.ZERO
            if (t.session.equals("Morning", ignoreCase = true)) {
                morningMilk = morningMilk.add(q)
            } else if (t.session.equals("Evening", ignoreCase = true)) {
                eveningMilk = eveningMilk.add(q)
            }
        }

        return SalesOverview(
            totalMilk = totalMilk,
            totalRevenue = totalRevenue,
            totalCollected = totalCollected,
            totalPendingDue = totalPendingDue,
            morningMilk = morningMilk,
            eveningMilk = eveningMilk
        )
    }

    private fun buildMonthlyBreakdown(
        filter: SalesPeriodFilter,
        targetYear: Int,
        now: LocalDate,
        transactions: List<DailyTransaction>,
        payments: List<Payment>,
        allLifetimeTransactions: List<DailyTransaction>,
        allLifetimePayments: List<Payment>
    ): List<MonthlySalesItem> {
        val monthFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)
        return when (filter) {
            SalesPeriodFilter.YEAR -> (1..12).map { monthNum ->
                val ym = YearMonth.of(targetYear, monthNum)
                buildMonthlyItem(ym.toString(), ym.format(monthFormatter), transactions, payments)
            }
            SalesPeriodFilter.THIS_MONTH, SalesPeriodFilter.LAST_MONTH -> {
                val ym = if (filter == SalesPeriodFilter.THIS_MONTH) YearMonth.from(now) else YearMonth.from(now.minusMonths(1))
                listOf(buildMonthlyItemFromSubset(ym.toString(), ym.format(monthFormatter), transactions, payments))
            }
            SalesPeriodFilter.LIFETIME -> {
                val allMonthKeys = sortedSetOf(Comparator.reverseOrder<String>())
                allLifetimeTransactions.mapNotNull { it.date?.takeIf { d -> d.length >= 7 }?.substring(0, 7) }
                    .forEach { allMonthKeys.add(it) }
                allLifetimePayments.mapNotNull { it.date.takeIf { d -> d.length >= 7 }?.substring(0, 7) }
                    .forEach { allMonthKeys.add(it) }
                allMonthKeys.add(YearMonth.now().toString())

                allMonthKeys.map { ymKey ->
                    val ym = try { YearMonth.parse(ymKey) } catch (_: Exception) { YearMonth.now() }
                    buildMonthlyItem(ymKey, ym.format(monthFormatter), allLifetimeTransactions, allLifetimePayments)
                }
            }
        }
    }

    private fun buildMonthlyItem(
        ymKey: String,
        displayName: String,
        allTransactions: List<DailyTransaction>,
        allPayments: List<Payment>
    ): MonthlySalesItem {
        val mTrans = allTransactions.filter { it.date?.startsWith(ymKey) == true }
        val mPays = allPayments.filter { it.date.startsWith(ymKey) }
        return buildMonthlyItemFromSubset(ymKey, displayName, mTrans, mPays)
    }

    private fun buildMonthlyItemFromSubset(
        ymKey: String,
        displayName: String,
        mTrans: List<DailyTransaction>,
        mPays: List<Payment>
    ): MonthlySalesItem {
        val mMilk = mTrans.fold(BigDecimal.ZERO) { acc, t -> acc.add(t.quantity ?: BigDecimal.ZERO) }
        val mAmt = mTrans.fold(BigDecimal.ZERO) { acc, t -> acc.add(t.amount ?: BigDecimal.ZERO) }
        val mCol = mPays.fold(BigDecimal.ZERO) { acc, p -> acc.add(p.amount) }
        return MonthlySalesItem(
            monthKey = ymKey,
            monthDisplayName = displayName,
            milkSold = mMilk,
            revenue = mAmt,
            collected = mCol,
            gap = mAmt.subtract(mCol)
        )
    }

    private fun buildRouteBreakdown(
        allCustomers: List<`in`.ignishers.milkmanager2.models.Customer>,
        transactions: List<DailyTransaction>,
        totalRevenue: BigDecimal,
        routeMap: Map<Long, String>
    ): List<RouteSalesItem> {
        val customersByRoute = allCustomers.groupBy { it.routeGroupId?.takeIf { id -> id > 0L } }
        return customersByRoute.map { (routeId, custList) ->
            val custIds = custList.mapNotNull { it.id }.toSet()
            val rTrans = transactions.filter { custIds.contains(it.customerId) }
            val rMilk = rTrans.fold(BigDecimal.ZERO) { acc, t -> acc.add(t.quantity ?: BigDecimal.ZERO) }
            val rRev = rTrans.fold(BigDecimal.ZERO) { acc, t -> acc.add(t.amount ?: BigDecimal.ZERO) }
            val rDue = custList.fold(BigDecimal.ZERO) { acc, c -> acc.add(c.currentDue ?: BigDecimal.ZERO) }
            val pct = if (totalRevenue > BigDecimal.ZERO) {
                rRev.divide(totalRevenue, 4, RoundingMode.HALF_UP).toFloat() * 100f
            } else 0f
            val rName = if (routeId != null) routeMap[routeId] ?: "Route #$routeId" else "Direct / Unassigned"

            RouteSalesItem(
                routeId = routeId,
                routeName = rName,
                customerCount = custList.size,
                milkSold = rMilk,
                revenue = rRev,
                pendingDue = rDue,
                percentageOfTotal = pct
            )
        }.sortedByDescending { it.revenue }
    }

    private fun buildTopDueList(
        topDueRaw: List<`in`.ignishers.milkmanager2.models.Customer>,
        routeMap: Map<Long, String>
    ): List<TopCustomerDueItem> {
        return topDueRaw.map { c ->
            TopCustomerDueItem(
                customerId = c.id ?: 0L,
                customerName = c.name ?: "Customer #${c.id}",
                mobile = c.mobile,
                currentDue = c.currentDue ?: BigDecimal.ZERO,
                routeName = c.routeGroupId?.let { routeMap[it] } ?: "Direct"
            )
        }
    }

    /**
     * Generates an executive A4 PDF sales analytics report for the active filter.
     *
     * @param context Application context.
     * @return Created PDF [File], or null on failure.
     */
    suspend fun exportPdfReport(context: Context): File? = withContext(Dispatchers.IO) {
        _uiState.value = _uiState.value.copy(isExportingPdf = true)
        try {
            val scopeTitle = when (_uiState.value.selectedFilter) {
                SalesPeriodFilter.YEAR -> "Year ${_uiState.value.selectedYear}"
                else -> _uiState.value.selectedFilter.label
            }
            val generator = SalesAnalyticsPDFGenerator(
                context = context,
                filterLabel = scopeTitle,
                overview = _uiState.value.overview,
                monthlySales = _uiState.value.monthlySales,
                routeSales = _uiState.value.routeSales,
                topDue = _uiState.value.topDueCustomers
            )
            generator.generatePDF()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            _uiState.value = _uiState.value.copy(isExportingPdf = false)
        }
    }
}
