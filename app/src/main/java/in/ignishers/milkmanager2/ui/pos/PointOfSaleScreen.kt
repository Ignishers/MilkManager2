package `in`.ignishers.milkmanager2.ui.pos

import android.app.DatePickerDialog
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import `in`.ignishers.milkmanager2.R
import `in`.ignishers.milkmanager2.database.toCleanString
import `in`.ignishers.milkmanager2.ui.dashboard.UnitSegmentedButtons
import org.koin.androidx.compose.koinViewModel
import java.math.BigDecimal
import java.util.Calendar
import java.util.Locale
import `in`.ignishers.milkmanager2.models.DailyTransaction
import `in`.ignishers.milkmanager2.models.Payment
import `in`.ignishers.milkmanager2.models.Customer
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import `in`.ignishers.milkmanager2.utils.PDFGenerator
import kotlinx.coroutines.launch

sealed class TodayHistoryItem {
    data class Milk(val transaction: DailyTransaction) : TodayHistoryItem()
    data class Pay(val payment: Payment) : TodayHistoryItem()
}

/**
 * Point of Sale (POS) screen for recording real-time customer milk deliveries.
 *
 * Displays customer balance, quick delivery quota buttons, session switcher (Morning/Evening),
 * date controls, customer route navigation, statement previews, and payment collection actions.
 *
 * @param customerId ID of the customer initially being viewed.
 * @param onBack Callback when navigating back.
 * @param viewModel Injected [PointOfSaleViewModel].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PointOfSaleScreen(
    customerId: Long,
    onBack: () -> Unit,
    viewModel: PointOfSaleViewModel = koinViewModel()
) {
    val context = LocalContext.current

    var initialLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(customerId) {
        if (!initialLoaded) {
            viewModel.loadCustomer(customerId)
            initialLoaded = true
        }
    }

    val customer by viewModel.customer.collectAsState()
    val currentDate by viewModel.currentDate.collectAsState()
    val session by viewModel.session.collectAsState()
    val milkRate by viewModel.milkRate.collectAsState()
    val todayTransactions by viewModel.todayTransactions.collectAsState()
    val todayPayments by viewModel.todayPayments.collectAsState()
    val currentMonthBill by viewModel.currentMonthBill.collectAsState()
    val lastMonthDue by viewModel.lastMonthDue.collectAsState()

    var showManualEntrySheet by remember { mutableStateOf(false) }
    var showPaymentDialog by remember { mutableStateOf(false) }
    var itemToDelete by remember { mutableStateOf<TodayHistoryItem?>(null) }

    var showDefaultQtyDialog by remember { mutableStateOf(false) }
    var showBillDialog by remember { mutableStateOf(false) }
    var statementPreviewData by remember { mutableStateOf<BillReportData?>(null) }
    var currentViewingMonth by remember { mutableStateOf<YearMonth?>(null) }
    val coroutineScope = rememberCoroutineScope()

    val openBillForMonth: (YearMonth) -> Unit = { ym ->
        currentViewingMonth = ym
        coroutineScope.launch {
            val report = viewModel.getMonthlyBillReport(ym)
            if (report != null) {
                statementPreviewData = report
            } else {
                Toast.makeText(
                    context,
                    context.getString(R.string.could_not_load_bill, ym.format(DateTimeFormatter.ofPattern("MMMM yyyy"))),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    Scaffold(
        topBar = {
            PosTopBar(
                customer = customer,
                onBack = onBack,
                onToggleAutoEntry = { viewModel.toggleCustomerAutoEntry(it) },
                onOpenDefaultQty = { showDefaultQtyDialog = true },
                onOpenCurrentMonthBill = { openBillForMonth(YearMonth.now()) },
                onOpenCustomBill = { showBillDialog = true }
            )
        }
    ) { paddingValues ->
        val density = LocalDensity.current
        val configuration = LocalConfiguration.current
        val isCompactScreen = configuration.screenWidthDp < 360
        val screenPadding = if (isCompactScreen) 10.dp else 16.dp
        val swipeThreshold = remember(density) { with(density) { 60.dp.toPx() } }
        var totalDragX by remember { mutableFloatStateOf(0f) }
        val scrollState = rememberScrollState()

        LaunchedEffect(customer?.id) {
            scrollState.scrollTo(0)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { totalDragX = 0f },
                        onDragEnd = {
                            handleCustomerRouteSwipe(totalDragX, swipeThreshold, viewModel, context)
                            totalDragX = 0f
                        },
                        onDragCancel = { totalDragX = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            totalDragX += dragAmount
                        }
                    )
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(screenPadding),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CustomerBalanceCard(
                    customer = customer,
                    lastMonthDue = lastMonthDue,
                    isCompactScreen = isCompactScreen,
                    onOpenBill = { openBillForMonth(YearMonth.now()) },
                    onPayClick = { showPaymentDialog = true }
                )

                // Session Segmented Buttons
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SessionButton(
                        text = stringResource(R.string.morning),
                        isSelected = session == "Morning",
                        onClick = { viewModel.setSession("Morning") },
                        modifier = Modifier.weight(1f)
                    )
                    SessionButton(
                        text = stringResource(R.string.evening),
                        isSelected = session == "Evening",
                        onClick = { viewModel.setSession("Evening") },
                        modifier = Modifier.weight(1f)
                    )
                }

                AddMilkEntryCard(
                    currentDate = currentDate,
                    milkRate = milkRate,
                    onQuickEntrySelected = { key, label ->
                        viewModel.addQuickEntry(key)
                        Toast.makeText(context, context.getString(R.string.added_entry, label), Toast.LENGTH_SHORT).show()
                    },
                    onManualEntryClick = { showManualEntrySheet = true }
                )

                TodayHistoryCard(
                    currentMonthBill = currentMonthBill,
                    lastMonthDue = lastMonthDue,
                    currentDue = customer?.currentDue ?: BigDecimal.ZERO,
                    todayTransactions = todayTransactions,
                    todayPayments = todayPayments,
                    onDeleteItem = { itemToDelete = it }
                )
            }
        }
    }

    // Manual Entry Bottom Sheet (Slided-up Animated Dialog)
    if (showManualEntrySheet) {
        ManualEntryBottomSheet(
            initialDate = currentDate,
            initialSession = session,
            milkRate = milkRate,
            onDismiss = { showManualEntrySheet = false },
            onSave = { date, entrySession, entryType, value ->
                viewModel.addManualEntry(date, entrySession, entryType, value)
                Toast.makeText(context, context.getString(R.string.manual_entry_saved), Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Record Payment Dialog
    if (showPaymentDialog) {
        val paymentPrefill = if (lastMonthDue > BigDecimal.ZERO) {
            lastMonthDue
        } else {
            customer?.currentDue?.takeIf { it > BigDecimal.ZERO }
        }
        RecordPaymentDialog(
            initialDate = currentDate,
            initialAmount = paymentPrefill,
            onDismiss = { showPaymentDialog = false },
            onSave = { amount, mode, date ->
                viewModel.addPayment(amount, mode, date)
                Toast.makeText(context, context.getString(R.string.payment_recorded, amount.toPlainString()), Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Delete Confirmation Dialog
    itemToDelete?.let { pendingItem ->
        DeleteHistoryItemDialog(
            item = pendingItem,
            onDismiss = { itemToDelete = null },
            onConfirm = { item ->
                deleteHistoryItem(item, viewModel, context)
                itemToDelete = null
            }
        )
    }

    // Default Quantity Dialog
    val activeCustomer = customer
    if (showDefaultQtyDialog && activeCustomer != null) {
        DefaultQuantityDialog(
            customer = activeCustomer,
            milkRate = milkRate,
            onDismiss = { showDefaultQtyDialog = false },
            onUpdate = { morningQty, eveningQty ->
                viewModel.updateDefaultQuantities(morningQty, eveningQty)
                showDefaultQtyDialog = false
                Toast.makeText(context, context.getString(R.string.default_quantities_updated), Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Bill Generation Dialog
    if (showBillDialog && activeCustomer != null) {
        BillDialog(
            customer = activeCustomer,
            onDismiss = { showBillDialog = false },
            onGenerateReport = { startDate, endDate, reportTitle, isLastMonth, action ->
                coroutineScope.launch {
                    val reportData = viewModel.generateBillReport(startDate, endDate, reportTitle, isLastMonth)
                    handleBillReportAction(context, reportData, action) { data ->
                        currentViewingMonth = null
                        statementPreviewData = data
                    }
                }
            }
        )
    }

    // Statement In-App Preview Dialog
    statementPreviewData?.let { previewData ->
        val monthNavCallback: ((Boolean) -> Unit)? = currentViewingMonth?.let { month ->
            { isNext ->
                openBillForMonth(if (isNext) month.plusMonths(1) else month.minusMonths(1))
            }
        }
        StatementPreviewDialog(
            reportData = previewData,
            onDismiss = {
                statementPreviewData = null
                currentViewingMonth = null
            },
            onShare = {
                val file = PDFGenerator.generateCustomerMonthlyPDF(context, previewData)
                PDFGenerator.shareFile(context, file)
            },
            onSave = {
                val file = PDFGenerator.generateCustomerMonthlyPDF(context, previewData)
                Toast.makeText(context, context.getString(R.string.saved_to_file, file.name), Toast.LENGTH_LONG).show()
            },
            onOpenPdf = {
                val file = PDFGenerator.generateCustomerMonthlyPDF(context, previewData)
                PDFGenerator.openFile(context, file)
            },
            onNavigateMonth = monthNavCallback
        )
    }
}

private fun handleCustomerRouteSwipe(
    totalDragX: Float,
    swipeThreshold: Float,
    viewModel: PointOfSaleViewModel,
    context: Context
) {
    val isNext = when {
        totalDragX < -swipeThreshold -> true
        totalDragX > swipeThreshold -> false
        else -> return
    }
    val msgResId = viewModel.navigateCustomer(isNext = isNext)
    if (msgResId != null) {
        Toast.makeText(context, context.getString(msgResId), Toast.LENGTH_SHORT).show()
    }
}

private fun deleteHistoryItem(
    item: TodayHistoryItem,
    viewModel: PointOfSaleViewModel,
    context: Context
) {
    when (item) {
        is TodayHistoryItem.Milk -> {
            viewModel.deleteMilkTransaction(item.transaction)
            Toast.makeText(context, context.getString(R.string.milk_entry_deleted), Toast.LENGTH_SHORT).show()
        }
        is TodayHistoryItem.Pay -> {
            viewModel.deletePayment(item.payment)
            Toast.makeText(context, context.getString(R.string.payment_entry_deleted), Toast.LENGTH_SHORT).show()
        }
    }
}

private fun handleBillReportAction(
    context: Context,
    reportData: BillReportData?,
    action: BillAction,
    onView: (BillReportData) -> Unit
) {
    if (reportData == null) {
        Toast.makeText(context, context.getString(R.string.no_records_found), Toast.LENGTH_SHORT).show()
        return
    }
    when (action) {
        BillAction.VIEW -> onView(reportData)
        BillAction.SHARE -> {
            val file = PDFGenerator.generateCustomerMonthlyPDF(context, reportData)
            PDFGenerator.shareFile(context, file)
        }
        BillAction.SAVE -> {
            val file = PDFGenerator.generateCustomerMonthlyPDF(context, reportData)
            Toast.makeText(context, context.getString(R.string.saved_to_file, file.name), Toast.LENGTH_LONG).show()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PosTopBar(
    customer: Customer?,
    onBack: () -> Unit,
    onToggleAutoEntry: (Boolean) -> Unit,
    onOpenDefaultQty: () -> Unit,
    onOpenCurrentMonthBill: () -> Unit,
    onOpenCustomBill: () -> Unit
) {
    var showOverflowMenu by remember { mutableStateOf(false) }
    val positiveDue = customer?.currentDue?.takeIf { it > BigDecimal.ZERO }

    TopAppBar(
        modifier = Modifier.padding(vertical = 4.dp),
        title = {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                Text(
                    text = customer?.name ?: "Loading...",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                if (positiveDue != null) {
                    Text(
                        text = "Due: ₹${positiveDue.toCleanString()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.errorContainer
                    )
                }
            }
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
            }
        },
        actions = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 4.dp)
            ) {
                Text(
                    text = "Auto",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(modifier = Modifier.width(4.dp))
                Switch(
                    checked = customer?.autoEntryEnabled == true,
                    onCheckedChange = onToggleAutoEntry,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.primary,
                        checkedTrackColor = MaterialTheme.colorScheme.onPrimary,
                        checkedBorderColor = MaterialTheme.colorScheme.onPrimary,
                        uncheckedThumbColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f),
                        uncheckedTrackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.2f),
                        uncheckedBorderColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.5f)
                    )
                )
            }

            // Three dots overflow menu
            Box {
                IconButton(onClick = { showOverflowMenu = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.options),
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.default_quantity), fontWeight = FontWeight.Medium) },
                        onClick = {
                            showOverflowMenu = false
                            onOpenDefaultQty()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.bill_current_month), fontWeight = FontWeight.Medium) },
                        onClick = {
                            showOverflowMenu = false
                            onOpenCurrentMonthBill()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.custom_statement_reports), fontWeight = FontWeight.Medium) },
                        onClick = {
                            showOverflowMenu = false
                            onOpenCustomBill()
                        }
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primary,
            titleContentColor = MaterialTheme.colorScheme.onPrimary,
            navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
        )
    )
}

@Composable
private fun CustomerBalanceCard(
    customer: Customer?,
    lastMonthDue: BigDecimal,
    isCompactScreen: Boolean,
    onOpenBill: () -> Unit,
    onPayClick: () -> Unit
) {
    val currentDue = customer?.currentDue ?: BigDecimal.ZERO
    val totalDueColor = if (currentDue > BigDecimal.ZERO) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val hasLastMonthDue = lastMonthDue > BigDecimal.ZERO
    val lastMonthDueText = if (hasLastMonthDue) "₹${lastMonthDue.toCleanString()}" else "₹0"
    val lastMonthDueColor = if (hasLastMonthDue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val cardPadding = if (isCompactScreen) 12.dp else 16.dp
    val billHorizontalPad = if (isCompactScreen) 10.dp else 12.dp
    val payHorizontalPad = if (isCompactScreen) 12.dp else 16.dp

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(cardPadding)) {
            // Mobile No & Total Due Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        stringResource(R.string.mobile_no),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = customer?.mobile?.takeIf { it.isNotBlank() } ?: "-",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        stringResource(R.string.total_due),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "₹${currentDue.toCleanString()}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = totalDueColor
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 10.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )

            // Last Month Due, Bill Button & Pay Button Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        stringResource(R.string.last_month_due),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = lastMonthDueText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = lastMonthDueColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        onClick = onOpenBill,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = billHorizontalPad, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DateRange,
                            contentDescription = stringResource(R.string.bill),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.bill), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    Button(
                        onClick = onPayClick,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = payHorizontalPad, vertical = 6.dp)
                    ) {
                        Text(stringResource(R.string.pay), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddMilkEntryCard(
    currentDate: String,
    milkRate: BigDecimal,
    onQuickEntrySelected: (key: String, label: String) -> Unit,
    onManualEntryClick: () -> Unit
) {
    var showQuickMenu by remember { mutableStateOf(false) }
    var buttonWidthPx by remember { mutableIntStateOf(0) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Add Milk Entry",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))

            // Date & Rate Info Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Date: ",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = currentDate,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Rate: ",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "₹${milkRate.toCleanString()}/L",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Row with Quick Extras Dropdown and Manual Entry Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .onSizeChanged { buttonWidthPx = it.width }
                ) {
                    OutlinedButton(
                        onClick = { showQuickMenu = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = stringResource(R.string.quick_qty),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (showQuickMenu) {
                        QuickQuantityPopup(
                            buttonWidthPx = buttonWidthPx,
                            onDismiss = { showQuickMenu = false },
                            onSelect = { key, label ->
                                showQuickMenu = false
                                onQuickEntrySelected(key, label)
                            }
                        )
                    }
                }

                // Manual Entry Button
                Button(
                    onClick = onManualEntryClick,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.manual_entry),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private val QUICK_QUANTITY_OPTIONS = listOf(
    "10rs" to "₹10",
    "20rs" to "₹20",
    "30rs" to "₹30",
    "50rs" to "₹50",
    "250ml" to "250 ml",
    "500ml" to "500 ml",
    "750ml" to "750 ml",
    "1l" to "1 Litre",
    "2l" to "2 Litre"
)

@Composable
private fun QuickQuantityPopup(
    buttonWidthPx: Int,
    onDismiss: () -> Unit,
    onSelect: (key: String, label: String) -> Unit
) {
    val density = LocalDensity.current
    val menuWidthDp = with(density) { buttonWidthPx.toDp() }
    val resolvedWidth = if (menuWidthDp > 100.dp) menuWidthDp else 180.dp

    Popup(
        onDismissRequest = onDismiss,
        popupPositionProvider = remember(density) {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize
                ): IntOffset {
                    // Always open strictly below anchor (never flip upwards)
                    val x = anchorBounds.left.coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
                    val y = anchorBounds.bottom + with(density) { 4.dp.roundToPx() }
                    return IntOffset(x, y)
                }
            }
        },
        properties = PopupProperties(focusable = true)
    ) {
        Surface(
            modifier = Modifier
                .width(resolvedWidth)
                .heightIn(max = 300.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                QUICK_QUANTITY_OPTIONS.forEach { (key, label) ->
                    DropdownMenuItem(
                        text = { Text(label, fontWeight = FontWeight.Medium) },
                        onClick = { onSelect(key, label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TodayHistoryCard(
    currentMonthBill: BigDecimal,
    lastMonthDue: BigDecimal,
    currentDue: BigDecimal,
    todayTransactions: List<DailyTransaction>,
    todayPayments: List<Payment>,
    onDeleteItem: (TodayHistoryItem) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Current Month Bill:",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "₹${currentMonthBill.toCleanString()}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (lastMonthDue < BigDecimal.ZERO) {
                AdvanceDueSummary(lastMonthDue = lastMonthDue, remainingDue = currentDue)
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (todayTransactions.isEmpty() && todayPayments.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No entries recorded for today.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    todayTransactions.forEach { trans ->
                        MilkTransactionRow(
                            trans = trans,
                            onLongClick = { onDeleteItem(TodayHistoryItem.Milk(trans)) }
                        )
                    }
                    todayPayments.forEach { pay ->
                        PaymentHistoryRow(
                            pay = pay,
                            onLongClick = { onDeleteItem(TodayHistoryItem.Pay(pay)) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AdvanceDueSummary(
    lastMonthDue: BigDecimal,
    remainingDue: BigDecimal
) {
    val remainingText = if (remainingDue < BigDecimal.ZERO) {
        "- ₹${remainingDue.abs().toCleanString()}"
    } else {
        "₹${remainingDue.toCleanString()}"
    }
    val remainingColor = when {
        remainingDue > BigDecimal.ZERO -> MaterialTheme.colorScheme.error
        remainingDue < BigDecimal.ZERO -> Color(0xFF10B981)
        else -> MaterialTheme.colorScheme.primary
    }

    Spacer(modifier = Modifier.height(6.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Extra Paid / Advance:",
            style = MaterialTheme.typography.bodyMedium,
            color = Color(0xFF10B981)
        )
        Text(
            text = "- ₹${lastMonthDue.abs().toCleanString()}",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF10B981)
        )
    }

    HorizontalDivider(
        modifier = Modifier.padding(vertical = 8.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Remaining Due:",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = remainingText,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = remainingColor
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MilkTransactionRow(
    trans: DailyTransaction,
    onLongClick: () -> Unit
) {
    val isMorning = trans.session == "Morning"
    val sessionBg = if (isMorning) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
    val sessionFg = if (isMorning) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
    val milkTypeTag = trans.milkType?.take(1)?.uppercase() ?: "R"
    val isRegular = milkTypeTag == "R"
    val tagBg = if (isRegular) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.tertiaryContainer
    val tagFg = if (isRegular) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onTertiaryContainer

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = onLongClick),
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
    ) {
        Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(shape = RoundedCornerShape(4.dp), color = sessionBg) {
                        Text(
                            text = trans.session ?: "Milk",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = sessionFg
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Surface(shape = RoundedCornerShape(4.dp), color = tagBg) {
                        Text(
                            text = milkTypeTag,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = tagFg
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${(trans.quantity ?: BigDecimal.ZERO).toCleanString()} Litres",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (!trans.timestamp.isNullOrBlank()) {
                    Text(
                        text = trans.timestamp,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = "+ ₹${(trans.amount ?: BigDecimal.ZERO).toCleanString()}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaymentHistoryRow(
    pay: Payment,
    onLongClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = {}, onLongClick = onLongClick),
        shape = RoundedCornerShape(8.dp),
        color = Color(0xFF10B981).copy(alpha = 0.12f)
    ) {
        Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "Payment (${pay.paymentMode ?: "Cash"})",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF10B981)
                )
                Text(
                    text = "Received",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "- ₹${pay.amount.toCleanString()}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF10B981)
            )
        }
    }
}

@Composable
private fun DeleteHistoryItemDialog(
    item: TodayHistoryItem,
    onDismiss: () -> Unit,
    onConfirm: (TodayHistoryItem) -> Unit
) {
    val message = when (item) {
        is TodayHistoryItem.Milk -> "Are you sure you want to delete this milk transaction of ${item.transaction.quantity}L (₹${item.transaction.amount})? Customer due balance will be reduced by ₹${item.transaction.amount}."
        is TodayHistoryItem.Pay -> "Are you sure you want to delete this payment of ₹${item.payment.amount}? Customer due balance will be restored by ₹${item.payment.amount}."
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_entry_title), fontWeight = FontWeight.Bold) },
        text = { Text(message) },
        confirmButton = {
            Button(
                onClick = { onConfirm(item) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(R.string.delete), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/**
 * Modal bottom sheet for entering ad-hoc custom milk deliveries in Litres, Millilitres, or Rupee equivalents.
 *
 * @param initialDate Preselected transaction date (YYYY-MM-DD).
 * @param initialSession Preselected delivery shift session ("Morning" or "Evening").
 * @param milkRate Active price per litre for conversion.
 * @param onDismiss Callback when dismissing the sheet.
 * @param onSave Callback returning date, session, measurement unit, and numeric value.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualEntryBottomSheet(
    initialDate: String,
    initialSession: String,
    milkRate: BigDecimal,
    onDismiss: () -> Unit,
    onSave: (date: String, session: String, entryType: String, value: BigDecimal) -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedDate by remember { mutableStateOf(initialDate) }
    var selectedSession by remember { mutableStateOf(initialSession) }
    var selectedEntryType by remember { mutableStateOf("Litres") } // "Litres", "ml", "Rupee"
    var inputValue by remember { mutableStateOf("") }

    val calendar = Calendar.getInstance()
    val datePickerDialog = remember {
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                selectedDate = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, dayOfMonth)
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun performSave() {
        val dec = inputValue.toBigDecimalOrNull()
        if (dec != null && dec > BigDecimal.ZERO) {
            keyboardController?.hide()
            onSave(selectedDate, selectedSession, selectedEntryType, dec)
            onDismiss()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "Manual Milk Entry",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            // Date Change
            OutlinedCard(
                onClick = { datePickerDialog.show() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.DateRange, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(stringResource(R.string.date_label, selectedDate), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Text(stringResource(R.string.change_date), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }

            // Session Selection
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SessionButton(
                    text = stringResource(R.string.morning),
                    isSelected = selectedSession == "Morning",
                    onClick = { selectedSession = "Morning" },
                    modifier = Modifier.weight(1f)
                )
                SessionButton(
                    text = stringResource(R.string.evening),
                    isSelected = selectedSession == "Evening",
                    onClick = { selectedSession = "Evening" },
                    modifier = Modifier.weight(1f)
                )
            }

            // Entry Type Selection (Only one can be selected)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.entry_type), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedEntryType == "Litres",
                        onClick = { selectedEntryType = "Litres" },
                        label = { Text(stringResource(R.string.litres)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedEntryType == "ml",
                        onClick = { selectedEntryType = "ml" },
                        label = { Text(stringResource(R.string.ml)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = selectedEntryType == "Rupee",
                        onClick = { selectedEntryType = "Rupee" },
                        label = { Text(stringResource(R.string.rupee_symbol)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Quantity Input Box
            val labelText = when (selectedEntryType) {
                "Litres" -> "Quantity (in Litres)"
                "ml" -> "Quantity (in Millilitres)"
                else -> "Amount (in Rupees)"
            }
            val suffixText = when (selectedEntryType) {
                "Litres" -> "L"
                "ml" -> "ml"
                else -> "₹"
            }

            OutlinedTextField(
                value = inputValue,
                onValueChange = { inputValue = it },
                label = { Text(labelText) },
                suffix = { Text(suffixText, fontWeight = FontWeight.Bold) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { performSave() }),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            // Live Calculation Preview
            val numValue = inputValue.toDoubleOrNull()
            if (numValue != null && numValue > 0) {
                val previewText = when (selectedEntryType) {
                    "Litres" -> {
                        val amt = numValue * milkRate.toDouble()
                        "Qty: $numValue L • Rate: ₹$milkRate/L • Total: ₹%.2f".format(amt)
                    }
                    "ml" -> {
                        val ltr = numValue / 1000.0
                        val amt = ltr * milkRate.toDouble()
                        "Qty: %.3f L ($numValue ml) • Total: ₹%.2f".format(ltr, amt)
                    }
                    else -> {
                        val ltr = if (milkRate.toDouble() > 0) numValue / milkRate.toDouble() else 0.0
                        "Amount: ₹$numValue • Qty: %.2f L (at ₹$milkRate/L)".format(ltr)
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = previewText,
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }

            // Save Entry Button
            Button(
                onClick = { performSave() },
                enabled = numValue != null && numValue > 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(stringResource(R.string.save_entry), fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * Dialog for collecting customer payments and choosing payment method (Cash or UPI).
 *
 * @param initialDate Date of payment collection.
 * @param initialAmount Suggested prefilled payment amount.
 * @param onDismiss Callback when dismissing the dialog.
 * @param onSave Callback providing payment amount, mode, and date.
 */
@Composable
fun RecordPaymentDialog(
    initialDate: String,
    initialAmount: BigDecimal? = null,
    onDismiss: () -> Unit,
    onSave: (amount: BigDecimal, mode: String, date: String) -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    var amountText by remember {
        mutableStateOf(initialAmount?.takeIf { it > BigDecimal.ZERO }?.stripTrailingZeros()?.toPlainString() ?: "")
    }
    var paymentMode by remember { mutableStateOf("Cash") }

    fun performSave() {
        val amt = amountText.toBigDecimalOrNull()
        if (amt != null && amt > BigDecimal.ZERO) {
            keyboardController?.hide()
            onSave(amt, paymentMode, initialDate)
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.record_payment), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text(stringResource(R.string.payment_amount)) },
                    prefix = { Text("₹ ") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { performSave() }),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = paymentMode == "Cash",
                        onClick = { paymentMode = "Cash" },
                        label = { Text(stringResource(R.string.cash)) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = paymentMode == "UPI",
                        onClick = { paymentMode = "UPI" },
                        label = { Text(stringResource(R.string.upi)) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { performSave() },
                enabled = amountText.toBigDecimalOrNull()?.let { it > BigDecimal.ZERO } == true
            ) {
                Text(stringResource(R.string.save_payment))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/**
 * Toggle button for selecting Morning or Evening delivery sessions.
 *
 * @param text Label text displayed on the button.
 * @param isSelected Whether this session is currently active.
 * @param onClick Callback triggered on click.
 * @param modifier Optional layout modifier.
 */
@Composable
fun SessionButton(text: String, isSelected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val containerColor = if (isSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceVariant
    val contentColor = if (isSelected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant
    Button(
        onClick = onClick,
        modifier = modifier.height(52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = containerColor, contentColor = contentColor),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(text, fontWeight = FontWeight.Bold)
    }
}

/**
 * Action triggered on a customer billing statement: view preview, share PDF, or save to disk.
 */
enum class BillAction {
    VIEW, SHARE, SAVE
}

/**
 * Dialog allowing modification of a customer's scheduled default morning and evening quotas.
 *
 * @param customer Customer entity being configured.
 * @param milkRate Active price per litre for calculating estimated daily expenditure.
 * @param onDismiss Callback when dismissing the dialog.
 * @param onUpdate Callback returning updated morning and evening quota quantities.
 */
@Composable
fun DefaultQuantityDialog(
    customer: Customer,
    milkRate: BigDecimal,
    onDismiss: () -> Unit,
    onUpdate: (morningQty: BigDecimal, eveningQty: BigDecimal) -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val eveningFocusRequester = remember { FocusRequester() }

    var selectedUnit by remember { mutableStateOf("Litres") } // "Litres", "ml", "Rupees"
    var morningText by remember {
        mutableStateOf(
            customer.defaultQtyMorning?.takeIf { it > BigDecimal.ZERO }?.stripTrailingZeros()?.toPlainString() ?: "0"
        )
    }
    var eveningText by remember {
        mutableStateOf(
            customer.defaultQtyEvening?.takeIf { it > BigDecimal.ZERO }?.stripTrailingZeros()?.toPlainString() ?: "0"
        )
    }

    fun switchUnit(newUnit: String) {
        if (newUnit.equals(selectedUnit, ignoreCase = true)) return
        morningText = convertQuantityText(morningText, selectedUnit, newUnit, milkRate)
        eveningText = convertQuantityText(eveningText, selectedUnit, newUnit, milkRate)
        selectedUnit = newUnit
    }

    val (mLabelRes, eLabelRes, prefix) = unitDisplayMeta(selectedUnit)
    val mLabel = stringResource(mLabelRes)
    val eLabel = stringResource(eLabelRes)

    fun performUpdate() {
        keyboardController?.hide()
        val morningVal = morningText.toBigDecimalOrNull() ?: BigDecimal.ZERO
        val eveningVal = eveningText.toBigDecimalOrNull() ?: BigDecimal.ZERO
        val mFinal = toBaseLitres(morningVal, selectedUnit, milkRate, scale = 3)
        val eFinal = toBaseLitres(eveningVal, selectedUnit, milkRate, scale = 3)
        onUpdate(mFinal, eFinal)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.default_milk_quantity), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Customer: ${customer.name ?: "N/A"}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )

                UnitSegmentedButtons(
                    selectedUnit = selectedUnit,
                    onUnitSelected = { switchUnit(it) }
                )

                Text(
                    text = "Current Rate: ₹$milkRate / Litre",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )

                // Morning Field
                OutlinedTextField(
                    value = morningText,
                    onValueChange = { morningText = it },
                    label = { Text(mLabel) },
                    prefix = { Text(prefix) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { eveningFocusRequester.requestFocus() }),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Evening Field
                OutlinedTextField(
                    value = eveningText,
                    onValueChange = { eveningText = it },
                    label = { Text(eLabel) },
                    prefix = { Text(prefix) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { performUpdate() }),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(eveningFocusRequester)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { performUpdate() }
            ) {
                Text(stringResource(R.string.update), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

private fun toBaseLitres(
    value: BigDecimal,
    unit: String,
    milkRate: BigDecimal,
    scale: Int
): BigDecimal = when (unit) {
    "ml" -> value.divide(BigDecimal("1000.0"), scale, RoundingMode.HALF_UP)
    "Rupees" -> if (milkRate > BigDecimal.ZERO) value.divide(milkRate, scale, RoundingMode.HALF_UP) else BigDecimal.ZERO
    else -> value
}

private fun fromBaseLitres(
    baseLiters: BigDecimal,
    targetUnit: String,
    milkRate: BigDecimal
): String = when (targetUnit) {
    "Litres" -> baseLiters.stripTrailingZeros().toPlainString()
    "ml" -> baseLiters.multiply(BigDecimal("1000.0")).stripTrailingZeros().toPlainString()
    "Rupees" -> baseLiters.multiply(milkRate).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    else -> baseLiters.toPlainString()
}

private fun convertQuantityText(
    text: String,
    fromUnit: String,
    toUnit: String,
    milkRate: BigDecimal
): String {
    val parsed = text.toBigDecimalOrNull()
    if (parsed == null || parsed <= BigDecimal.ZERO) return text
    val baseLiters = toBaseLitres(parsed, fromUnit, milkRate, scale = 4)
    return fromBaseLitres(baseLiters, toUnit, milkRate)
}

private fun unitDisplayMeta(unit: String): Triple<Int, Int, String> = when (unit) {
    "Litres" -> Triple(R.string.morning_liters, R.string.evening_liters, "L ")
    "ml" -> Triple(R.string.morning_ml, R.string.evening_ml, "ml ")
    else -> Triple(R.string.morning_rupees, R.string.evening_rupees, "₹ ")
}

/**
 * Dialog enabling custom date range or preset period selection (Current Month, Last Month, All Time)
 * for generating customer account statements and bills.
 *
 * @param customer Customer entity.
 * @param onDismiss Callback when dismissing the dialog.
 * @param onGenerateReport Callback returning start date, end date, title, past-month flag, and requested [BillAction].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillDialog(
    customer: Customer,
    onDismiss: () -> Unit,
    onGenerateReport: (startDate: String, endDate: String, reportTitle: String, isLastMonth: Boolean, action: BillAction) -> Unit
) {
    val context = LocalContext.current
    var isLastMonthSelected by remember { mutableStateOf(true) }

    // Custom options state
    var selectedReportType by remember { mutableStateOf("By Month") }
    var reportTypeExpanded by remember { mutableStateOf(false) }

    val currentYear = remember { LocalDate.now().year }
    val years = remember { (currentYear - 4..currentYear + 1).toList().reversed() }
    var selectedYear by remember { mutableIntStateOf(currentYear) }
    var yearExpanded by remember { mutableStateOf(false) }

    val months = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )
    val currentMonthIdx = remember { LocalDate.now().monthValue - 1 }
    var selectedMonthIdx by remember { mutableIntStateOf(currentMonthIdx) }
    var monthExpanded by remember { mutableStateOf(false) }

    val quarters = listOf("Q1 (Jan - Mar)", "Q2 (Apr - Jun)", "Q3 (Jul - Sep)", "Q4 (Oct - Dec)")
    var selectedQuarterIdx by remember { mutableIntStateOf(0) }
    var quarterExpanded by remember { mutableStateOf(false) }

    var customStartDate by remember {
        mutableStateOf(LocalDate.now().withDayOfMonth(1).toString())
    }
    var customEndDate by remember {
        mutableStateOf(LocalDate.now().toString())
    }

    val lastMonthDate = remember { LocalDate.now().minusMonths(1) }
    val lastMonthTitle = remember { lastMonthDate.format(DateTimeFormatter.ofPattern("MMMM yyyy")) }

    fun pickCustomDate(isStart: Boolean) {
        val cal = Calendar.getInstance()
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                val dateStr = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, dayOfMonth)
                if (isStart) customStartDate = dateStr else customEndDate = dateStr
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    fun submitReport(action: BillAction) {
        if (isLastMonthSelected) {
            val start = lastMonthDate.withDayOfMonth(1).toString()
            val end = lastMonthDate.withDayOfMonth(lastMonthDate.lengthOfMonth()).toString()
            val title = "Last Month ($lastMonthTitle)"
            onGenerateReport(start, end, title, true, action)
        } else {
            when (selectedReportType) {
                "By Month" -> {
                    val mNum = selectedMonthIdx + 1
                    val targetMonth = LocalDate.of(selectedYear, mNum, 1)
                    val start = targetMonth.withDayOfMonth(1).toString()
                    val end = targetMonth.withDayOfMonth(targetMonth.lengthOfMonth()).toString()
                    val title = "${months[selectedMonthIdx]} $selectedYear"
                    onGenerateReport(start, end, title, false, action)
                }
                "By Quarter" -> {
                    val (startMonth, endMonth, endDay) = when (selectedQuarterIdx) {
                        0 -> Triple(1, 3, 31)
                        1 -> Triple(4, 6, 30)
                        2 -> Triple(7, 9, 30)
                        else -> Triple(10, 12, 31)
                    }
                    val start = String.format(Locale.US, "%04d-%02d-01", selectedYear, startMonth)
                    val end = String.format(Locale.US, "%04d-%02d-%02d", selectedYear, endMonth, endDay)
                    val title = "${quarters[selectedQuarterIdx].split(" ").first()} $selectedYear"
                    onGenerateReport(start, end, title, false, action)
                }
                "By Year" -> {
                    val start = "$selectedYear-01-01"
                    val end = "$selectedYear-12-31"
                    val title = "Year $selectedYear"
                    onGenerateReport(start, end, title, false, action)
                }
                "Lifetime" -> {
                    onGenerateReport("", "", "Lifetime Statement", false, action)
                }
                "Custom Date Range" -> {
                    val title = "$customStartDate to $customEndDate"
                    onGenerateReport(customStartDate, customEndDate, title, false, action)
                }
            }
        }
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(R.string.generate_bill_statement), fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Customer Info Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = customer.name ?: stringResource(R.string.customer),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Due: ₹${customer.currentDue ?: BigDecimal.ZERO}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if ((customer.currentDue ?: BigDecimal.ZERO) > BigDecimal.ZERO) MaterialTheme.colorScheme.error else Color(0xFF10B981)
                            )
                        }
                        if (!customer.mobile.isNullOrBlank()) {
                            Text(
                                text = "Mobile: ${customer.mobile}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Radio buttons: Last Month vs Custom
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { isLastMonthSelected = true }
                    ) {
                        RadioButton(
                            selected = isLastMonthSelected,
                            onClick = { isLastMonthSelected = true }
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.last_month), fontWeight = FontWeight.SemiBold)
                    }

                    Spacer(modifier = Modifier.width(20.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { isLastMonthSelected = false }
                    ) {
                        RadioButton(
                            selected = !isLastMonthSelected,
                            onClick = { isLastMonthSelected = false }
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.custom), fontWeight = FontWeight.SemiBold)
                    }
                }

                if (isLastMonthSelected) {
                    // Last Month Info Box
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "Month: $lastMonthTitle",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Includes all milk deliveries in $lastMonthTitle and accounts for settlements paid in the following month.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    // Custom Configuration Box
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Report Type Dropdown
                        Text(stringResource(R.string.report_type), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { reportTypeExpanded = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(selectedReportType)
                                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                                }
                            }
                            DropdownMenu(
                                expanded = reportTypeExpanded,
                                onDismissRequest = { reportTypeExpanded = false }
                            ) {
                                val reportTypes = listOf("By Month", "By Quarter", "By Year", "Lifetime", "Custom Date Range")
                                reportTypes.forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(type) },
                                        onClick = {
                                            selectedReportType = type
                                            reportTypeExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        when (selectedReportType) {
                            "By Month" -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    // Year Selector
                                    Box(modifier = Modifier.weight(1f)) {
                                        OutlinedButton(
                                            onClick = { yearExpanded = true },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("$selectedYear")
                                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                                        }
                                        DropdownMenu(
                                            expanded = yearExpanded,
                                            onDismissRequest = { yearExpanded = false }
                                        ) {
                                            years.forEach { y ->
                                                DropdownMenuItem(
                                                    text = { Text("$y") },
                                                    onClick = {
                                                        selectedYear = y
                                                        yearExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    // Month Selector
                                    Box(modifier = Modifier.weight(1.4f)) {
                                        OutlinedButton(
                                            onClick = { monthExpanded = true },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(months[selectedMonthIdx])
                                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                                        }
                                        DropdownMenu(
                                            expanded = monthExpanded,
                                            onDismissRequest = { monthExpanded = false }
                                        ) {
                                            months.forEachIndexed { index, mName ->
                                                DropdownMenuItem(
                                                    text = { Text(mName) },
                                                    onClick = {
                                                        selectedMonthIdx = index
                                                        monthExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            "By Quarter" -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    // Year Selector
                                    Box(modifier = Modifier.weight(1f)) {
                                        OutlinedButton(
                                            onClick = { yearExpanded = true },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("$selectedYear")
                                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                                        }
                                        DropdownMenu(
                                            expanded = yearExpanded,
                                            onDismissRequest = { yearExpanded = false }
                                        ) {
                                            years.forEach { y ->
                                                DropdownMenuItem(
                                                    text = { Text("$y") },
                                                    onClick = {
                                                        selectedYear = y
                                                        yearExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }

                                    // Quarter Selector
                                    Box(modifier = Modifier.weight(1.5f)) {
                                        OutlinedButton(
                                            onClick = { quarterExpanded = true },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(quarters[selectedQuarterIdx])
                                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                                        }
                                        DropdownMenu(
                                            expanded = quarterExpanded,
                                            onDismissRequest = { quarterExpanded = false }
                                        ) {
                                            quarters.forEachIndexed { index, qName ->
                                                DropdownMenuItem(
                                                    text = { Text(qName) },
                                                    onClick = {
                                                        selectedQuarterIdx = index
                                                        quarterExpanded = false
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            "By Year" -> {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = { yearExpanded = true },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Year: $selectedYear")
                                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
                                    }
                                    DropdownMenu(
                                        expanded = yearExpanded,
                                        onDismissRequest = { yearExpanded = false }
                                    ) {
                                        years.forEach { y ->
                                            DropdownMenuItem(
                                                text = { Text("$y") },
                                                onClick = {
                                                    selectedYear = y
                                                    yearExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            "Lifetime" -> {
                                Text(
                                    text = "Generates complete statement of all records since customer registration.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            "Custom Date Range" -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { pickCustomDate(true) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(stringResource(R.string.from_date), style = MaterialTheme.typography.labelSmall)
                                            Text(customStartDate, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { pickCustomDate(false) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(stringResource(R.string.to_date), style = MaterialTheme.typography.labelSmall)
                                            Text(customEndDate, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                // Three Action Buttons (View, Share, Save)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { submitReport(BillAction.VIEW) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text(stringResource(R.string.view), fontWeight = FontWeight.Bold)
                    }

                    FilledTonalButton(
                        onClick = { submitReport(BillAction.SHARE) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text(stringResource(R.string.share), fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = { submitReport(BillAction.SAVE) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Text(stringResource(R.string.save), fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/**
 * Full-screen statement preview dialog rendering the calendar-grid ledger of milk deliveries and payments.
 *
 * @param reportData Aggregated billing data transfer object.
 * @param onDismiss Callback when closing the preview.
 * @param onShare Callback to trigger PDF generation and share via system share sheet.
 * @param onSave Callback to export PDF directly to storage.
 * @param onOpenPdf Callback to generate and open the PDF in a viewer.
 * @param onNavigateMonth Optional callback to switch between months.
 */
@Composable
fun StatementPreviewDialog(
    reportData: BillReportData,
    onDismiss: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onOpenPdf: () -> Unit,
    onNavigateMonth: ((Boolean) -> Unit)? = null
) {
    var selectedMonthIndex by remember(reportData) { mutableIntStateOf(0) }
    val currentMonthData = reportData.months.getOrNull(selectedMonthIndex) ?: reportData.months.firstOrNull()

    val density = LocalDensity.current
    val swipeThreshold = remember(density) { with(density) { 50.dp.toPx() } }
    var dialogDragX by remember { mutableFloatStateOf(0f) }
    val isDark = isSystemInDarkTheme()

    val navigateMonth: (Boolean) -> Unit = { isNext ->
        if (onNavigateMonth != null) {
            onNavigateMonth(isNext)
        } else {
            val targetIndex = if (isNext) selectedMonthIndex + 1 else selectedMonthIndex - 1
            if (targetIndex in reportData.months.indices) {
                selectedMonthIndex = targetIndex
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.99f)
                .fillMaxHeight(0.97f)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dialogDragX = 0f },
                        onDragEnd = {
                            if (dialogDragX < -swipeThreshold) {
                                navigateMonth(true)
                            } else if (dialogDragX > swipeThreshold) {
                                navigateMonth(false)
                            }
                            dialogDragX = 0f
                        },
                        onDragCancel = { dialogDragX = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            dialogDragX += dragAmount
                        }
                    )
                },
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWideScreen = maxWidth >= 520.dp
                val horizontalPad = if (isWideScreen) 12.dp else 5.dp
                val verticalPad = if (isWideScreen) 10.dp else 6.dp
                val canGoPrev = onNavigateMonth != null || selectedMonthIndex > 0
                val canGoNext = onNavigateMonth != null || selectedMonthIndex < reportData.months.size - 1

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = horizontalPad, vertical = verticalPad)
                ) {
                    StatementTopBar(
                        customerName = reportData.customer.name ?: "Customer",
                        reportTitle = reportData.title,
                        selectedMonthIndex = selectedMonthIndex,
                        totalMonths = reportData.months.size,
                        onDismiss = onDismiss
                    )

                    StatementMonthSwitcher(
                        monthTitle = currentMonthData?.monthTitle ?: reportData.title,
                        canGoPrev = canGoPrev,
                        canGoNext = canGoNext,
                        onPrev = { navigateMonth(false) },
                        onNext = { navigateMonth(true) }
                    )

                    if (currentMonthData != null) {
                        StatementSummaryGrid(monthData = currentMonthData, isDark = isDark)
                    }

                    Spacer(modifier = Modifier.height(3.dp))

                    StatementLedgerTable(
                        currentMonthData = currentMonthData,
                        isWideScreen = isWideScreen,
                        isDark = isDark,
                        modifier = Modifier.weight(1f)
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 3.dp))

                    StatementActionButtons(
                        onOpenPdf = onOpenPdf,
                        onShare = onShare,
                        onSave = onSave
                    )
                }
            }
        }
    }
}

@Composable
private fun StatementTopBar(
    customerName: String,
    reportTitle: String,
    selectedMonthIndex: Int,
    totalMonths: Int,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = customerName,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (totalMonths > 1) {
                Text(
                    text = "${selectedMonthIndex + 1} of $totalMonths ($reportTitle)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(
            onClick = onDismiss,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(Icons.Filled.Close, contentDescription = "Close")
        }
    }
}

@Composable
private fun StatementMonthSwitcher(
    monthTitle: String,
    canGoPrev: Boolean,
    canGoNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        MonthNavButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Previous Month",
            enabled = canGoPrev,
            onClick = onPrev
        )

        Text(
            text = monthTitle,
            fontSize = 18.sp,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f)
        )

        MonthNavButton(
            icon = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = "Next Month",
            enabled = canGoNext,
            onClick = onNext
        )
    }
}

@Composable
private fun MonthNavButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val bgColor = if (enabled) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
    }
    val tintColor = if (enabled) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
    }

    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(32.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = bgColor,
            modifier = Modifier.size(28.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(16.dp),
                    tint = tintColor
                )
            }
        }
    }
}

private data class SummaryCardPalette(
    val background: Color,
    val border: Color,
    val label: Color,
    val value: Color
)

private fun openingDuePalette(hasOpeningDue: Boolean, isDark: Boolean, neutralValueColor: Color): SummaryCardPalette {
    val dueValueColor = if (isDark) Color(0xFFFDBA74) else Color(0xFFEA580C)
    return SummaryCardPalette(
        background = if (isDark) Color(0xFF431407).copy(alpha = 0.45f) else Color(0xFFFFF7ED),
        border = if (isDark) Color(0xFF9A3412).copy(alpha = 0.5f) else Color(0xFFFED7AA),
        label = if (isDark) Color(0xFFFB923C) else Color(0xFFC2410C),
        value = if (hasOpeningDue) dueValueColor else neutralValueColor
    )
}

private fun milkBillPalette(isDark: Boolean): SummaryCardPalette = SummaryCardPalette(
    background = if (isDark) Color(0xFF1E3A8A).copy(alpha = 0.35f) else Color(0xFFEFF6FF),
    border = if (isDark) Color(0xFF2563EB).copy(alpha = 0.45f) else Color(0xFFBFDBFE),
    label = if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8),
    value = if (isDark) Color(0xFF93C5FD) else Color(0xFF1E40AF)
)

private fun paidInMonthPalette(isDark: Boolean): SummaryCardPalette = SummaryCardPalette(
    background = if (isDark) Color(0xFF064E3B).copy(alpha = 0.4f) else Color(0xFFECFDF5),
    border = if (isDark) Color(0xFF059669).copy(alpha = 0.45f) else Color(0xFFA7F3D0),
    label = if (isDark) Color(0xFF34D399) else Color(0xFF047857),
    value = if (isDark) Color(0xFF6EE7B7) else Color(0xFF059669)
)

private fun finalDuePalette(hasDue: Boolean, isDark: Boolean): SummaryCardPalette {
    if (!hasDue) return paidInMonthPalette(isDark)
    return SummaryCardPalette(
        background = if (isDark) Color(0xFF450A0A).copy(alpha = 0.45f) else Color(0xFFFEF2F2),
        border = if (isDark) Color(0xFFDC2626).copy(alpha = 0.45f) else Color(0xFFFECACA),
        label = if (isDark) Color(0xFFF87171) else Color(0xFFB91C1C),
        value = if (isDark) Color(0xFFFCA5A5) else Color(0xFFDC2626)
    )
}

@Composable
private fun StatementSummaryGrid(
    monthData: MonthStatementData,
    isDark: Boolean
) {
    val openingPalette = openingDuePalette(
        hasOpeningDue = monthData.openingBalance > BigDecimal.ZERO,
        isDark = isDark,
        neutralValueColor = MaterialTheme.colorScheme.onSurface
    )
    val billPalette = milkBillPalette(isDark)
    val paidPalette = paidInMonthPalette(isDark)

    val openingLabel = stringResource(R.string.opening_due_format, "").replace(":", "").replace("₹", "").trim().ifBlank { "Opening Due" }
    val billLabel = stringResource(R.string.milk_bill_format, "", "").substringBefore(":").trim().takeIf { it.isNotBlank() } ?: "Milk Bill"
    val paidLabel = stringResource(R.string.month_paid_format, "").replace(":", "").replace("₹", "").trim().ifBlank { "Paid in Month" }

    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Row 1: Opening Due & Milk Bill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            StatementSummaryCard(
                label = openingLabel,
                value = "₹${monthData.openingBalance.toCleanString()}",
                palette = openingPalette,
                valueFontSize = 14.5.sp,
                modifier = Modifier.weight(1f)
            )
            StatementSummaryCard(
                label = billLabel,
                value = "${monthData.totalMilk.toCleanString()}L (₹${monthData.totalBill.toCleanString()})",
                palette = billPalette,
                valueFontSize = 14.sp,
                modifier = Modifier.weight(1f)
            )
        }

        // Row 2: Paid in Month & Final Due + Status Badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            StatementSummaryCard(
                label = paidLabel,
                value = "₹${monthData.paidInMonth.toCleanString()}",
                palette = paidPalette,
                valueFontSize = 14.5.sp,
                modifier = Modifier.weight(1f)
            )
            StatementFinalDueCard(
                monthData = monthData,
                isDark = isDark,
                modifier = Modifier.weight(1f)
            )
        }

        if (monthData.postMonthPayments.isNotEmpty()) {
            StatementSettlementBanner(
                postMonthPayments = monthData.postMonthPayments,
                isDark = isDark
            )
        }
    }
}

@Composable
private fun StatementSummaryCard(
    label: String,
    value: String,
    palette: SummaryCardPalette,
    valueFontSize: TextUnit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = palette.background,
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = label,
                fontSize = 11.5.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = palette.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                fontSize = valueFontSize,
                lineHeight = 16.5.sp,
                fontWeight = FontWeight.Black,
                color = palette.value,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatementFinalDueCard(
    monthData: MonthStatementData,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = finalDuePalette(hasDue = monthData.finalDue > BigDecimal.ZERO, isDark = isDark)
    val badgeColor = if (monthData.isPaid) Color(0xFF10B981) else Color(0xFFEF4444)
    val badgeText = if (monthData.isPaid) "PAID" else "PENDING"
    val finalDueLabel = stringResource(R.string.final_due).replace(":", "").trim().ifBlank { "Final Due" }

    Surface(
        modifier = modifier,
        color = palette.background,
        border = BorderStroke(1.dp, palette.border),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = finalDueLabel,
                fontSize = 11.5.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = palette.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "₹${monthData.finalDue.toCleanString()}",
                    fontSize = 14.5.sp,
                    lineHeight = 16.5.sp,
                    fontWeight = FontWeight.Black,
                    color = palette.value,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = badgeColor
                ) {
                    Text(
                        text = badgeText,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun StatementSettlementBanner(
    postMonthPayments: List<Payment>,
    isDark: Boolean
) {
    val postPaidTotal = postMonthPayments.sumOf { it.amount }
    val bgColor = if (isDark) Color(0xFF064E3B).copy(alpha = 0.35f) else Color(0xFFF0FDF4)
    val borderColor = if (isDark) Color(0xFF059669).copy(alpha = 0.4f) else Color(0xFF86EFAC)
    val textColor = if (isDark) Color(0xFF6EE7B7) else Color(0xFF065F46)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = "Settlement: -₹$postPaidTotal paid in subsequent month",
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            fontSize = 12.sp,
            color = textColor,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StatementLedgerTable(
    currentMonthData: MonthStatementData?,
    isWideScreen: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val tableHeaderColor = if (isDark) Color(0xFF1E293B) else MaterialTheme.colorScheme.primary
    val tableScrollState = rememberScrollState()
    val daysMap = remember(currentMonthData) {
        currentMonthData?.days?.associateBy { it.day } ?: emptyMap()
    }
    val daysInMonth = remember(currentMonthData) {
        currentMonthData?.days?.size ?: 31
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // 16 * 16 Table Header (Date, Morning, Evening, Payment on Left & Right)
        Surface(
            color = tableHeaderColor,
            shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 1.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DayHalfHeader(isWide = isWideScreen, isDark = isDark, modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .height(16.dp)
                        .background(Color.White.copy(alpha = 0.45f))
                )
                DayHalfHeader(isWide = isWideScreen, isDark = isDark, modifier = Modifier.weight(1f))
            }
        }

        // 16 * 16 Table Rows
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(tableScrollState)
        ) {
            for (i in 1..16) {
                val rightDay = i + 16
                val validRightDay = if (rightDay <= daysInMonth) rightDay else null
                StatementLedgerPairRow(
                    rowIndex = i,
                    leftDay = i,
                    leftItem = daysMap[i],
                    rightDay = validRightDay,
                    rightItem = validRightDay?.let { daysMap[it] },
                    isDark = isDark
                )
            }
        }
    }
}

@Composable
private fun StatementLedgerPairRow(
    rowIndex: Int,
    leftDay: Int,
    leftItem: DayStatementItem?,
    rightDay: Int?,
    rightItem: DayStatementItem?,
    isDark: Boolean
) {
    val altBg = if (isDark) Color(0xFF1E293B).copy(alpha = 0.55f) else Color(0xFFF1F5F9)
    val rowBg = if (rowIndex % 2 == 0) MaterialTheme.colorScheme.surface else altBg

    Surface(
        color = rowBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = 1.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DayHalfRow(
                dayNum = leftDay,
                dayItem = leftItem,
                isDark = isDark,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(1.5.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            )
            DayHalfRow(
                dayNum = rightDay,
                dayItem = rightItem,
                isDark = isDark,
                modifier = Modifier.weight(1f)
            )
        }
    }
    HorizontalDivider(
        thickness = 0.6.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    )
}

@Composable
private fun StatementActionButtons(
    onOpenPdf: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onOpenPdf,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 7.dp),
            shape = RoundedCornerShape(8.dp)
        ) {
            Text(
                text = stringResource(R.string.pdf_view),
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        FilledTonalButton(
            onClick = onShare,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 7.dp),
            shape = RoundedCornerShape(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Share,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.share),
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        Button(
            onClick = onSave,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 7.dp),
            shape = RoundedCornerShape(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.save),
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Header row for a half-month block (days 1-15 or 16-end) in the statement ledger table.
 *
 * @param isCompact Whether rendering in compact layout mode.
 * @param isDark Whether rendering in dark mode.
 * @param modifier Optional layout modifier.
 */
@Composable
private fun DayHalfHeader(isWide: Boolean, isDark: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(horizontal = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = if (isWide) stringResource(R.string.date) else "Dt",
            modifier = Modifier.weight(0.58f),
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFFF1F5F9),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = if (isWide) stringResource(R.string.morning) else "Morn",
            modifier = Modifier.weight(1.22f),
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (isDark) Color(0xFFFDE047) else Color(0xFFFEF08A),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = if (isWide) stringResource(R.string.evening) else "Eve",
            modifier = Modifier.weight(1.22f),
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (isDark) Color(0xFFE9D5FF) else Color(0xFFF5D0FE),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = if (isWide) stringResource(R.string.payment) else "Pay",
            modifier = Modifier.weight(1.13f),
            fontSize = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (isDark) Color(0xFF86EFAC) else Color(0xFFA7F3D0),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Individual daily line-item row within the statement ledger table.
 *
 * @param dayNum Day index number of the month (1-31), or null for padding.
 * @param dayItem Itemized metrics for the day (morning, evening, payment).
 * @param isDark Whether rendering in dark mode.
 * @param modifier Optional layout modifier.
 */
@Composable
private fun DayHalfRow(
    dayNum: Int?,
    dayItem: DayStatementItem?,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val mornQtyColor = if (isDark) Color(0xFF60A5FA) else Color(0xFF1D4ED8)
    val eveQtyColor = if (isDark) Color(0xFFC084FC) else Color(0xFF6D28D9)
    val amtColor = if (isDark) Color(0xFFE2E8F0) else Color(0xFF0F172A)

    Row(
        modifier = modifier.padding(vertical = 2.dp, horizontal = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DayDateCell(
            dayNum = dayNum,
            isDark = isDark,
            modifier = Modifier.weight(0.58f)
        )
        DaySessionCell(
            qty = dayItem?.mornQty ?: BigDecimal.ZERO,
            amt = dayItem?.mornAmt ?: BigDecimal.ZERO,
            qtyColor = mornQtyColor,
            amtColor = amtColor,
            modifier = Modifier.weight(1.22f)
        )
        DaySessionCell(
            qty = dayItem?.eveQty ?: BigDecimal.ZERO,
            amt = dayItem?.eveAmt ?: BigDecimal.ZERO,
            qtyColor = eveQtyColor,
            amtColor = amtColor,
            modifier = Modifier.weight(1.22f)
        )
        DayPaymentCell(
            paymentAmt = dayItem?.paymentAmt ?: BigDecimal.ZERO,
            isDark = isDark,
            modifier = Modifier.weight(1.13f)
        )
    }
}

@Composable
private fun DayDateCell(
    dayNum: Int?,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isDark) Color(0xFF334155).copy(alpha = 0.75f) else Color(0xFFE2E8F0)
    val textColor = if (isDark) Color(0xFFF8FAFC) else Color(0xFF0F172A)

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (dayNum != null) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = bgColor,
                modifier = Modifier.padding(vertical = 1.dp)
            ) {
                Text(
                    text = String.format(Locale.US, "%02d", dayNum),
                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.5.dp),
                    fontSize = 12.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.Black,
                    color = textColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false
                )
            }
        } else {
            Text(
                text = "-",
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DaySessionCell(
    qty: BigDecimal,
    amt: BigDecimal,
    qtyColor: Color,
    amtColor: Color,
    modifier: Modifier = Modifier
) {
    val hasEntry = qty > BigDecimal.ZERO || amt > BigDecimal.ZERO

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (hasEntry) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "${qty.toCleanString()}L",
                    fontSize = 12.5.sp,
                    lineHeight = 13.5.sp,
                    fontWeight = FontWeight.Black,
                    color = qtyColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "₹${amt.toCleanString()}",
                    fontSize = 11.5.sp,
                    lineHeight = 12.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = amtColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false
                )
            }
        } else {
            Text(
                text = "-",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DayPaymentCell(
    paymentAmt: BigDecimal,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isDark) Color(0xFF064E3B).copy(alpha = 0.7f) else Color(0xFFDCFCE7)
    val borderColor = if (isDark) Color(0xFF10B981).copy(alpha = 0.7f) else Color(0xFF4ADE80)
    val textColor = if (isDark) Color(0xFF6EE7B7) else Color(0xFF065F46)

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        if (paymentAmt > BigDecimal.ZERO) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = bgColor,
                border = BorderStroke(0.7.dp, borderColor),
                modifier = Modifier.padding(horizontal = 1.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "₹${paymentAmt.toCleanString()}",
                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.5.dp),
                    fontSize = 11.5.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.Black,
                    color = textColor,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false
                )
            }
        } else {
            Text(
                text = "-",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                textAlign = TextAlign.Center
            )
        }
    }
}
