package com.salab.accounting.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import com.salab.accounting.features.billingpack.BillingPackPrefs
import com.salab.accounting.features.pos.PosPrefs
import com.salab.accounting.features.importcsv.CsvImportPrefs
import com.salab.accounting.features.tracking.TrackingPrefs
import com.salab.accounting.features.fieldops.FieldOpsPrefs
import com.salab.accounting.features.projects.ProjectAndRentalPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*


@Composable
fun SummaryCard(title: String, value: String, sub: String, subColor: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = CardWhite,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(0.8.dp, BorderSubtle),
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(subColor.copy(alpha = 0.85f))
                )
                Text(
                    title,
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                value,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                color = TextDark,
                letterSpacing = (-0.3).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Surface(
                color = subColor.copy(alpha = 0.09f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    sub,
                    fontSize = 10.sp,
                    color = subColor,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
fun TabPill(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val primaryTone = MaterialTheme.colorScheme.primary
    Surface(
        modifier = modifier.clip(RoundedCornerShape(11.dp)).clickable(onClick = onClick),
        color = if (active) Color.White else Color.Transparent,
        shape = RoundedCornerShape(11.dp),
        border = if (active) BorderStroke(0.8.dp, primaryTone.copy(alpha = 0.2f)) else null,
        shadowElevation = if (active) 1.dp else 0.dp
    ) {
        Box(modifier = Modifier.heightIn(min = 38.dp).padding(vertical = 8.dp, horizontal = 6.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = 12.5.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                color = if (active) primaryTone else TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ListCard(title: String, sub: String, amount: String, tag: String, amtColor: Color) {
    val monogram = remember(title) {
        val parts = title.trim().split(Regex("\\s+")).mapNotNull { w ->
            w.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString()
        }
        when {
            parts.size >= 2 -> parts[0] + parts[1]
            parts.size == 1 -> parts[0]
            else -> "•"
        }
    }
    Surface(
        color = CardWhite,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(0.8.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(amtColor.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    monogram,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = amtColor,
                    maxLines = 1
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(amount, fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = amtColor, letterSpacing = (-0.2).sp, maxLines = 1, softWrap = false)
                Surface(
                    color = SurfaceTonal,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(0.6.dp, BorderSubtle)
                ) {
                    Text(
                        tag,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextMuted,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

internal fun txnFilterShortLabel(tf: String): String = when (tf) {
    "Payment-In" -> "Pay-In"
    "Payment-Out" -> "Pay-Out"
    "Sale Return" -> "S-Ret"
    "Purchase Return" -> "P-Ret"
    "Proforma Invoice" -> "Proforma"
    "Delivery Challan" -> "Challan"
    "Cash Adjust" -> "Cash Adj"
    "Bank Adjust" -> "Bank Adj"
    "Bank Transfer" -> "B-Xfer"
    "Transfer" -> "P-Xfer"
    "Loan Receipt" -> "Loan In"
    "Asset Purchase" -> "Asset Buy"
    "Asset Sale" -> "Asset Sell"
    "Opening Adj" -> "Op Adj"
    "Stock Adjust" -> "Stk Adj"
    "Godown Transfer" -> "Gdn Xfer"
    "Mfg Overhead" -> "Mfg OH"
    else -> tf
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TxnTypeFilterBottomSheet(
    selectedType: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val groups = listOf(
        "SALES & RECEIVABLES" to listOf("All", "Sale", "Payment-In", "Sale Return", "Quotation", "Proforma Invoice", "Sale Order", "Delivery Challan"),
        "PURCHASES & PAYABLES" to listOf("Purchase", "Payment-Out", "Purchase Return", "Purchase Order"),
        "INCOME & EXPENSE" to listOf("Expense", "Other Income"),
        "CASH, BANK & TRANSFERS" to listOf("Cash Adjust", "Bank Adjust", "Bank Transfer", "Transfer"),
        "LOANS, ASSETS & STOCK" to listOf("Loan Receipt", "Loan EMI", "Asset Purchase", "Asset Sale", "Opening Adj", "Stock Adjust", "Godown Transfer", "Mfg Overhead")
    )
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Filter by Voucher Type", fontSize = 16.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                }
            }
            groups.forEach { (hdr, types) ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(hdr, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = TextMuted, letterSpacing = 0.3.sp)
                    types.chunked(3).forEach { rowItems ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            rowItems.forEach { tf ->
                                val isSel = selectedType == tf
                                Surface(
                                    color = if (isSel) primarySoft else SurfaceTonal,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(if (isSel) 1.3.dp else 1.dp, if (isSel) primaryTone else BorderSubtle),
                                    modifier = Modifier.weight(1f).clickable { onSelect(tf) }
                                ) {
                                    Box(modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            txnFilterShortLabel(tf),
                                            fontSize = 11.5.sp,
                                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSel) primaryTone else TextDark,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            repeat(3 - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}


private data class QuickAction(val key: String, val label: String, val icon: ImageVector, val tint: Color)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuickAddBottomSheet(
    onDismiss: () -> Unit,
    onAction: (String) -> Unit,
    onEditFeatures: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Quick Add", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onEditFeatures != null) {
                        TextButton(
                            onClick = onEditFeatures,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Edit", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                    }
                }
            }

            val qCtx = LocalContext.current
            val gsQuick = AppPrefs.getGeneralSettings(qCtx)
            val itmQuick = AppPrefs.getItemSettings(qCtx)
            val salesActions = buildList {
                add(QuickAction("sale", "Add Sale", Icons.Default.Receipt, SaleRed))
                if (PosPrefs.isEnabled(qCtx)) add(QuickAction("quick_pos", "Quick POS", Icons.Default.PointOfSale, SuccessGreen))
                add(QuickAction("pay_in", "Payment-In", Icons.Default.ArrowDownward, SuccessGreen))
                add(QuickAction("sale_ret", "Sale Return", Icons.Default.AssignmentReturn, WarningOrange))
                if (gsQuick.enableEstimate || gsQuick.enableDeliveryChallan) add(QuickAction("challan", "Quotation / Challan", Icons.Default.Description, BrandBlue))
                if (gsQuick.enableProformaInvoice) add(QuickAction("proforma", "Proforma Invoice", Icons.Default.RequestQuote, BrandBlue))
                if (gsQuick.enableOtherIncome) add(QuickAction("other_income", "Other Income", Icons.Default.TrendingUp, SuccessGreen))
                if (BillingPackPrefs.isRecurringEnabled(qCtx)) add(QuickAction("recurring_bills", "Recurring Bills", Icons.Default.Repeat, BrandBlue))
                if (itmQuick.enableItem) add(QuickAction("rate_card", "Rate Card Editor", Icons.Default.PriceChange, BrandBlue))
            }
            QuickActionSection(title = "SALES & INCOME", actions = salesActions, onAction = onAction)

            QuickActionSection(
                title = "PURCHASE & EXPENSE",
                actions = listOf(
                    QuickAction("purchase", "Add Purchase", Icons.Default.ShoppingCart, BrandBlue),
                    QuickAction("pay_out", "Payment-Out", Icons.Default.ArrowUpward, SaleRed),
                    QuickAction("purch_ret", "Purchase Return", Icons.Default.Undo, WarningOrange),
                    QuickAction("expense", "Add Expense", Icons.Default.ReceiptLong, WarningOrange)
                ),
                onAction = onAction
            )

            QuickActionSection(
                title = "MASTERS, STOCK & DESK",
                actions = buildList {
                    add(QuickAction("add_party", "Add Party", Icons.Default.PersonAdd, BrandBlue))
                    if (itmQuick.enableItem) add(QuickAction("add_item", "Add Item", Icons.Default.Add, SuccessGreen))
                    if (itmQuick.enableItem) add(QuickAction("auto_reorder", "Auto Reorder", Icons.Default.ShoppingCart, WarningOrange))
                    if (itmQuick.enableItem) add(QuickAction("barcode_labels", "Barcode PDF", Icons.Default.QrCode2, BrandBlue))
                    if (itmQuick.enableItem && TrackingPrefs.isBatchExpiryEnabled(qCtx)) add(QuickAction("batch_expiry", "Batch/Expiry", Icons.Default.Event, WarningOrange))
                    if (itmQuick.enableItem && TrackingPrefs.isSerialImeiEnabled(qCtx)) add(QuickAction("serial_imei", "Serial/IMEI", Icons.Default.QrCodeScanner, BrandBlue))
                    if (itmQuick.manufacturingEnabled) add(QuickAction("bom", "Mfg / BOM", Icons.Default.PrecisionManufacturing, BrandBlue))
                    if (itmQuick.manufacturingEnabled && TrackingPrefs.isMfgYieldEnabled(qCtx)) add(QuickAction("mfg_yield", "Wastage/Yield", Icons.Default.Assessment, WarningOrange))
                    if (itmQuick.enableItem && FieldOpsPrefs.isJobWorkEnabled(qCtx)) add(QuickAction("job_work", "Job-Work", Icons.Default.Build, BrandBlue))
                    if (FieldOpsPrefs.isRouteBeatEnabled(qCtx)) add(QuickAction("route_beat", "Routes/Beat", Icons.Default.LocalShipping, SuccessGreen))
                    if (ProjectAndRentalPrefs.isProjectPnlEnabled(qCtx)) add(QuickAction("project_pnl", "Project P&L", Icons.Default.Assessment, BrandBlue))
                    if (ProjectAndRentalPrefs.isRentalLedgerEnabled(qCtx)) add(QuickAction("rental_ledger", "Rental", Icons.Default.SwapHoriz, WarningOrange))
                    add(QuickAction("bank", "Bank Accounts", Icons.Default.AccountBalance, BrandBlue))
                    add(QuickAction("cash_adjust", "Cash Adjust", Icons.Default.Payments, SuccessGreen))
                    add(QuickAction("godown", if (gsQuick.godownManagement) "Cheques / Godown" else "Cheques", Icons.Default.Warehouse, BrandBlue))
                    if (CsvImportPrefs.isEnabled(qCtx)) add(QuickAction("bulk_import", "Bulk CSV", Icons.Default.UploadFile, BrandBlue))
                    add(QuickAction("reports", "Reports / PDF", Icons.Default.Assessment, BrandBlue))
                },
                onAction = onAction
            )
        }
    }
}

@Composable
private fun QuickActionSection(
    title: String,
    actions: List<QuickAction>,
    onAction: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMuted)
        actions.chunked(3).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { act ->
                    Surface(
                        color = SurfaceTonal,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.8.dp, BorderSubtle),
                        modifier = Modifier.weight(1f).heightIn(min = 76.dp).clickable { onAction(act.key) }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(act.tint.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(act.icon, contentDescription = act.label, tint = act.tint, modifier = Modifier.size(20.dp))
                            }
                            Text(
                                act.label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextDark,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                lineHeight = 13.sp,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                repeat(3 - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

internal fun bomBatchCost(bom: BomEntity): Double = AccountingEngine.round2(
    parseBomMaterials(bom.materialsJson).sumOf { it.qty * it.rate } +
        parseBomExtras(bom.extraListJson).sumOf { it.amount }
)
