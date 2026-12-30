package com.salab.accounting.ui

import android.app.DatePickerDialog
import com.salab.accounting.data.GodownEntity
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.BankEntity
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.NativeExportUtils
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.round


// ---------- PAYMENT ENTRY DIALOG ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentEntryDialog(
    firmId: Long,
    type: String,
    parties: List<PartyEntity>,
    banks: List<BankEntity> = emptyList(),
    txns: List<TxnEntity> = emptyList(),
    initialParty: PartyEntity? = null,
    nextVoucherNo: String = "",
    onDismiss: () -> Unit,
    onSave: (txn: TxnEntity, partyUpdate: PartyEntity?) -> Unit
) {
    val context = LocalContext.current
    val txnSettings = remember { AppPrefs.getTransactionSettings(context) }
    val firmPrefixes = remember(firmId) { AppPrefs.getFirmPrefixes(context, firmId) }
    val isNonPartyType = type == "Expense" || type == "Other Income"
    val isPartyPayment = type == "Payment-In" || type == "Payment-Out"
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    val defaultVoucherNo = remember(firmId, type) {
        if (isPartyPayment) {
            val rawNum = nextVoucherNo.trim().ifBlank { AccountingEngine.nextVoucherNumber(txns, type, 1) }
            val pfx = firmPrefixes.prefixFor(type).trim()
            if (pfx.isNotBlank()) "$pfx$rawNum" else rawNum
        } else ""
    }

    var selectedParty by remember(initialParty?.id) { mutableStateOf(initialParty ?: parties.firstOrNull()) }
    var showPartyPicker by remember { mutableStateOf(false) }
    var voucherNo by remember(firmId, type) { mutableStateOf(defaultVoucherNo) }
    var payDate by remember(firmId, type) { mutableStateOf(today) }
    var amountText by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("Cash") }
    var selectedBank by remember { mutableStateOf(banks.firstOrNull()) }
    var bankInitDone by remember { mutableStateOf(banks.isNotEmpty()) }
    LaunchedEffect(banks) {
        val cur = selectedBank
        if (cur != null) {
            selectedBank = banks.find { it.id == cur.id }
        } else if (!bankInitDone && banks.isNotEmpty()) {
            selectedBank = banks.firstOrNull()
            bankInitDone = true
        }
    }
    var bankExpanded by remember { mutableStateOf(false) }
    var splitCashText by remember { mutableStateOf("") }
    var splitBankText by remember { mutableStateOf("") }
    var splitTargetTotal by remember { mutableStateOf(0.0) }
    var note by remember { mutableStateOf("") }
    var payDiscText by remember { mutableStateOf("") }

    val splitCashVal = if (mode == "Split") AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(splitCashText) ?: 0.0).coerceAtLeast(0.0)) else 0.0
    val splitBankVal = if (mode == "Split") AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(splitBankText) ?: 0.0).coerceAtLeast(0.0)) else 0.0

    val selectedBillAllocs = remember(selectedParty?.id, type) { mutableStateMapOf<Long, Double>() }
    val selectedBillAmtTexts = remember(selectedParty?.id, type) { mutableStateMapOf<Long, String>() }

    val pendingBillsForParty = remember(selectedParty?.id, type, txns, payDate, today) {
        val p = selectedParty
        if (p != null && isPartyPayment) {
            AccountingEngine.computePendingBills(p.id, type == "Payment-In", txns, payDate.ifBlank { today })
        } else emptyList()
    }
    val billsListScroll = rememberScrollState()

    fun syncAmountFromSelectedBills() {
        val sumSel = AccountingEngine.round2(selectedBillAllocs.values.sum())
        if (mode == "Split") {
            splitTargetTotal = sumSel
            if (sumSel <= 0.0) {
                splitCashText = ""
                splitBankText = ""
                amountText = ""
            } else if (splitBankText.isBlank()) {
                splitCashText = fmtCleanNum(sumSel)
                amountText = fmtCleanNum(sumSel)
            } else {
                val curSplitSum = AccountingEngine.round2(splitCashVal + splitBankVal)
                amountText = if (curSplitSum > 0.0) fmtCleanNum(curSplitSum) else ""
            }
        } else {
            amountText = if (sumSel > 0.0) fmtCleanNum(sumSel) else ""
        }
    }

    fun togglePendingBill(pb: AccountingEngine.PendingBillRow, select: Boolean) {
        if (select) {
            selectedBillAllocs[pb.txn.id] = pb.remainingDue
            selectedBillAmtTexts[pb.txn.id] = fmtCleanNum(pb.remainingDue)
        } else {
            selectedBillAllocs.remove(pb.txn.id)
            selectedBillAmtTexts.remove(pb.txn.id)
        }
        syncAmountFromSelectedBills()
    }

    fun updatePartialBillAmount(pb: AccountingEngine.PendingBillRow, rawInput: String) {
        val cleaned = rawInput.filter { it.isDigit() || it == '.' }
        if (cleaned.count { it == '.' } > 1) return
        selectedBillAmtTexts[pb.txn.id] = cleaned
        val parsed = AccountingEngine.parseFiniteDoubleOrNull(cleaned)
        if (parsed == null || !parsed.isFinite() || parsed <= 0.0) {
            selectedBillAllocs[pb.txn.id] = 0.0
        } else {
            selectedBillAllocs[pb.txn.id] = AccountingEngine.round2(parsed.coerceAtMost(pb.remainingDue))
        }
        syncAmountFromSelectedBills()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(type, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Voucher No. & Date Row
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = voucherNo,
                        onValueChange = { voucherNo = it },
                        label = { Text(if (isPartyPayment) "Voucher No." else "Ref / No.") },
                        singleLine = true,
                        modifier = Modifier.weight(0.95f)
                    )
                    Box(modifier = Modifier.weight(1.15f)) {
                        OutlinedTextField(
                            value = formatDisplayDateSlash(payDate),
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("Date *") },
                            trailingIcon = {
                                Icon(Icons.Default.CalendarToday, contentDescription = "Pick Date", tint = BrandBlue, modifier = Modifier.size(18.dp))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable { showAndroidDatePicker(context, payDate.ifBlank { today }) { picked -> payDate = picked } }
                        )
                    }
                }

                if (!isNonPartyType) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = selectedParty?.name?.uppercase(Locale.US) ?: "Select Party",
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("Party *") },
                            supportingText = selectedParty?.let { p ->
                                {
                                    Text(
                                        "Bal: ₹${fmtCleanNum(kotlin.math.abs(p.bal))} (${if (p.bal >= 0.0) "To Get" else "To Give"})",
                                        fontSize = 11.sp,
                                        color = if (p.bal >= 0.0) SuccessGreen else WarningOrange,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            },
                            trailingIcon = {
                                Icon(Icons.Default.Search, contentDescription = "Search Party", tint = BrandBlue, modifier = Modifier.size(19.dp))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable { showPartyPicker = true }
                        )
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { raw ->
                        if (mode != "Split") {
                            amountText = cleanNumericTyping(amountText, raw)
                        }
                    },
                    readOnly = mode == "Split",
                    label = { Text(if (mode == "Split") "Total Amount (₹ Auto: Cash + Bank)" else "Amount (₹) *") },
                    placeholder = { Text("0") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (isPartyPayment) {
                    OutlinedTextField(
                        value = payDiscText,
                        onValueChange = { payDiscText = cleanNumericTyping(payDiscText, it) },
                        label = { Text("Discount (₹ Optional)") },
                        placeholder = { Text("0") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    val curAmtPrev = (AccountingEngine.parseFiniteDoubleOrNull(amountText) ?: 0.0).coerceAtLeast(0.0)
                    val curDiscPrev = (AccountingEngine.parseFiniteDoubleOrNull(payDiscText) ?: 0.0).coerceAtLeast(0.0)
                    if (curDiscPrev > 0.0) {
                        Text(
                            "Total Settled: ₹${fmtCleanNum(curAmtPrev + curDiscPrev)} (Paid ₹${fmtCleanNum(curAmtPrev)} + Disc ₹${fmtCleanNum(curDiscPrev)})",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SuccessGreen
                        )
                    }
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Cash", "Bank / UPI", "Split", "Cheque").forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            onClick = {
                                if (m == "Split" && mode != "Split") {
                                    val curAmt = AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(amountText) ?: 0.0).coerceAtLeast(0.0))
                                    val billSum = AccountingEngine.round2(selectedBillAllocs.values.sum())
                                    splitTargetTotal = if (billSum > 0.0) billSum else curAmt
                                    if (splitCashText.isBlank() && splitBankText.isBlank() && curAmt > 0.0) {
                                        if (mode == "Bank / UPI") splitBankText = fmtCleanNum(curAmt)
                                        else splitCashText = fmtCleanNum(curAmt)
                                    }
                                    val nextSum = AccountingEngine.round2(
                                        (AccountingEngine.parseFiniteDoubleOrNull(splitCashText) ?: 0.0).coerceAtLeast(0.0) +
                                            (AccountingEngine.parseFiniteDoubleOrNull(splitBankText) ?: 0.0).coerceAtLeast(0.0)
                                    )
                                    amountText = if (nextSum > 0.0) fmtCleanNum(nextSum) else ""
                                } else if (m != "Split" && mode == "Split") {
                                    val curSplitSum = AccountingEngine.round2(splitCashVal + splitBankVal)
                                    amountText = if (curSplitSum > 0.0) fmtCleanNum(curSplitSum) else if (splitTargetTotal > 0.0) fmtCleanNum(splitTargetTotal) else ""
                                }
                                mode = m
                            },
                            label = { Text(m, fontSize = 11.sp) }
                        )
                    }
                }
                if (mode == "Split") {
                    val splitSum = AccountingEngine.round2(splitCashVal + splitBankVal)
                    val targetAmt = if (selectedBillAllocs.isNotEmpty()) AccountingEngine.round2(selectedBillAllocs.values.sum()) else splitTargetTotal
                    Surface(
                        color = SurfaceTonal,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Split (Cash + Bank/UPI)", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                if (targetAmt > 0.005) {
                                    Text(
                                        "Fill Rest in Bank",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SuccessGreen,
                                        modifier = Modifier.clickable {
                                            val rem = AccountingEngine.round2((targetAmt - splitCashVal).coerceAtLeast(0.0))
                                            splitBankText = if (rem > 0.0) fmtCleanNum(rem) else ""
                                            val tot = AccountingEngine.round2(splitCashVal + rem)
                                            amountText = if (tot > 0.0) fmtCleanNum(tot) else ""
                                        }
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = splitCashText,
                                    onValueChange = { raw ->
                                        val clean = cleanNumericTyping(splitCashText, raw)
                                        splitCashText = clean
                                        val tot = AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0).coerceAtLeast(0.0) + splitBankVal)
                                        amountText = if (tot > 0.0) fmtCleanNum(tot) else ""
                                    },
                                    singleLine = true,
                                    label = { Text("Cash (₹)") },
                                    placeholder = { Text("0") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = splitBankText,
                                    onValueChange = { raw ->
                                        val clean = cleanNumericTyping(splitBankText, raw)
                                        splitBankText = clean
                                        val tot = AccountingEngine.round2(splitCashVal + (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0).coerceAtLeast(0.0))
                                        amountText = if (tot > 0.0) fmtCleanNum(tot) else ""
                                    },
                                    singleLine = true,
                                    label = { Text("Bank / UPI (₹)") },
                                    placeholder = { Text("0") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Text(
                                "Total Paid: ₹%.2f (Cash ₹%.2f + Bank ₹%.2f)".format(Locale.US, splitSum, splitCashVal, splitBankVal),
                                fontSize = 10.8.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextMuted
                            )
                            if (targetAmt > 0.005 && kotlin.math.abs(splitSum - targetAmt) > 0.005) {
                                val diff = AccountingEngine.round2(targetAmt - splitSum)
                                Text(
                                    if (diff > 0.0) "Target: ₹${fmtCleanNum(targetAmt)} • Remaining: ₹${fmtCleanNum(diff)}"
                                    else "Target: ₹${fmtCleanNum(targetAmt)} • Extra: ₹${fmtCleanNum(-diff)}",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (diff > 0.0) WarningOrange else BrandBlue
                                )
                            }
                        }
                    }
                }
                if ((mode == "Bank / UPI" || mode == "Split") && banks.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = bankExpanded,
                        onExpandedChange = { bankExpanded = !bankExpanded }
                    ) {
                        OutlinedTextField(
                            value = selectedBank?.name ?: "Select Bank",
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Bank Account") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = bankExpanded,
                            onDismissRequest = { bankExpanded = false }
                        ) {
                            banks.forEach { b ->
                                DropdownMenuItem(
                                    text = { Text(b.name) },
                                    onClick = { selectedBank = b; bankExpanded = false }
                                )
                            }
                        }
                    }
                } else if (mode == "Bank / UPI" || (mode == "Split" && splitBankVal > 0.005)) {
                    Text(
                        "Abhi koi Bank Account add nahi hai — Drawer → Bank Accounts me Bank add karein ya Cash chunein.",
                        fontSize = 11.sp,
                        color = SaleRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (pendingBillsForParty.isNotEmpty()) {
                    val allSelected = pendingBillsForParty.all { selectedBillAllocs.containsKey(it.txn.id) }
                    Surface(
                        color = SurfaceTonal,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Settle Pending Bills (${pendingBillsForParty.size})",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = BrandBlue,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (allSelected) "Clear" else "Select All",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (allSelected) SaleRed else BrandBlue,
                                    modifier = Modifier
                                        .clickable {
                                            if (allSelected) {
                                                selectedBillAllocs.clear()
                                                selectedBillAmtTexts.clear()
                                                splitTargetTotal = 0.0
                                                splitCashText = ""
                                                splitBankText = ""
                                                amountText = ""
                                            } else {
                                                selectedBillAllocs.clear()
                                                selectedBillAmtTexts.clear()
                                                pendingBillsForParty.forEach { pb ->
                                                    selectedBillAllocs[pb.txn.id] = pb.remainingDue
                                                    selectedBillAmtTexts[pb.txn.id] = fmtCleanNum(pb.remainingDue)
                                                }
                                                syncAmountFromSelectedBills()
                                            }
                                        }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                            if (selectedBillAllocs.isNotEmpty()) {
                                val selSum = AccountingEngine.round2(selectedBillAllocs.values.sum())
                                Text(
                                    "Selected ${selectedBillAllocs.size}/${pendingBillsForParty.size} • ₹${fmtCleanNum(selSum)}",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = SuccessGreen
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .verticalScroll(billsListScroll),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                pendingBillsForParty.forEach { pb ->
                                    val isChecked = selectedBillAllocs.containsKey(pb.txn.id)
                                    val partialStr = selectedBillAmtTexts[pb.txn.id] ?: fmtCleanNum(pb.remainingDue)
                                    val typedNum = AccountingEngine.parseFiniteDoubleOrNull(partialStr) ?: 0.0
                                    val isOverDue = isChecked && typedNum > pb.remainingDue + 0.005
                                    val isPartial = isChecked && (selectedBillAllocs[pb.txn.id] ?: 0.0) + 0.005 < pb.remainingDue
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(if (isChecked) MaterialTheme.colorScheme.primaryContainer else Color.Transparent, RoundedCornerShape(8.dp))
                                            .padding(horizontal = 2.dp, vertical = 2.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { togglePendingBill(pb, !isChecked) }
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                                Checkbox(
                                                    checked = isChecked,
                                                    onCheckedChange = { chk -> togglePendingBill(pb, chk) },
                                                    modifier = Modifier.size(22.dp)
                                                )
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    "${pb.txn.no.ifBlank { "Bill" }} • ${pb.txn.date} (${pb.ageDays}d)",
                                                    fontSize = 11.sp,
                                                    color = TextDark,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                "₹${fmtCleanNum(pb.remainingDue)}",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (pb.ageDays > 60) SaleRed else TextDark,
                                                maxLines = 1
                                            )
                                        }
                                        if (isChecked) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(start = 28.dp, end = 2.dp, bottom = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Text("Settle ₹", fontSize = 10.5.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold)
                                                    Surface(
                                                        color = CardWhite,
                                                        shape = RoundedCornerShape(5.dp),
                                                        border = BorderStroke(1.dp, if (isOverDue) WarningOrange else BrandBlue.copy(alpha = 0.6f)),
                                                        modifier = Modifier.width(88.dp).height(28.dp)
                                                    ) {
                                                        Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(horizontal = 6.dp)) {
                                                            androidx.compose.foundation.text.BasicTextField(
                                                                value = partialStr,
                                                                onValueChange = { txt -> updatePartialBillAmount(pb, txt) },
                                                                singleLine = true,
                                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                                textStyle = androidx.compose.ui.text.TextStyle(
                                                                    color = TextDark,
                                                                    fontSize = 11.5.sp,
                                                                    fontWeight = FontWeight.Bold
                                                                ),
                                                                decorationBox = { inner ->
                                                                    if (partialStr.isEmpty()) Text("0", color = TextMuted, fontSize = 11.sp)
                                                                    inner()
                                                                },
                                                                modifier = Modifier.fillMaxWidth()
                                                            )
                                                        }
                                                    }
                                                }
                                                if (isOverDue) {
                                                    Text("Max ₹${fmtCleanNum(pb.remainingDue)}", fontSize = 9.5.sp, color = WarningOrange, fontWeight = FontWeight.Bold)
                                                } else if (isPartial) {
                                                    Text(
                                                        "Full",
                                                        fontSize = 10.sp,
                                                        color = BrandBlue,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.clickable {
                                                            selectedBillAllocs[pb.txn.id] = pb.remainingDue
                                                            selectedBillAmtTexts[pb.txn.id] = fmtCleanNum(pb.remainingDue)
                                                            syncAmountFromSelectedBills()
                                                        }.padding(horizontal = 4.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (pendingBillsForParty.size > 4) {
                                Text(
                                    "Scroll inside list to view all ${pendingBillsForParty.size} pending bills",
                                    fontSize = 9.5.sp,
                                    color = TextMuted
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(when (type) { "Expense" -> "Expense Category / Note"; "Other Income" -> "Income Source / Note"; else -> "Remarks / Ref No." }) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = if (mode == "Split") AccountingEngine.round2(splitCashVal + splitBankVal) else (AccountingEngine.parseFiniteDoubleOrNull(amountText) ?: 0.0)
                    val pDisc = if (isPartyPayment) (AccountingEngine.parseFiniteDoubleOrNull(payDiscText) ?: 0.0).coerceAtLeast(0.0) else 0.0
                    if (!isNonPartyType && selectedParty == null) {
                        Toast.makeText(context, "Party select karein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (amt < 0.0 || pDisc < 0.0) {
                        Toast.makeText(context, "Amount / Discount negative nahi ho sakta", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (isPartyPayment && amt <= 0.0 && pDisc <= 0.0) {
                        Toast.makeText(context, "Amount ya Discount 0 se zyada dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    } else if (!isPartyPayment && amt <= 0.0) {
                        Toast.makeText(context, "Amount 0 se zyada dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (mode == "Bank / UPI" && amt > 0.005 && selectedBank == null) {
                        Toast.makeText(context, "Bank / UPI ke liye pehle Bank Account add/select karein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (mode == "Split" && splitBankVal > 0.005 && selectedBank == null) {
                        Toast.makeText(context, "Split Bank/UPI amount ke liye pehle Bank Account add/select karein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val effPayMode = if (mode == "Split" && amt <= 0.005 && isPartyPayment && pDisc > 0.0) "Cash" else mode
                    val effSplitCash = if (effPayMode == "Split" && amt > 0.005) splitCashVal else 0.0
                    val effSplitBank = if (effPayMode == "Split" && amt > 0.005) splitBankVal else 0.0
                    val effSplitBankName = if (effPayMode == "Split" && effSplitBank > 0.005) (selectedBank?.name ?: "") else ""
                    val finalDate = payDate.trim().ifBlank { today }
                    val p = selectedParty
                    val updatedParty = if (p != null && !isNonPartyType) {
                        val delta = if (type == "Payment-In") -(amt + pDisc) else (amt + pDisc)
                        p.copy(bal = p.bal + delta, lastDate = finalDate)
                    } else null
                    val basePayNote = if (pDisc > 0.0 || effSplitCash > 0.005 || effSplitBank > 0.005) {
                        encodeTxnNote(
                            TxnMeta(
                                userNote = note.trim(),
                                paymentDiscount = pDisc,
                                splitCashAmt = effSplitCash,
                                splitBankAmt = effSplitBank,
                                splitBankName = effSplitBankName
                            )
                        )
                    } else note.trim()
                    val allocTag = if (!isNonPartyType && selectedBillAllocs.isNotEmpty()) {
                        var budget = AccountingEngine.round2(amt + pDisc)
                        val finalAlloc = linkedMapOf<Long, Double>()
                        pendingBillsForParty.forEach { pb ->
                            val requested = (selectedBillAllocs[pb.txn.id] ?: 0.0).coerceIn(0.0, pb.remainingDue)
                            if (requested > 0.005 && budget > 0.005) {
                                val take = AccountingEngine.round2(minOf(requested, budget))
                                finalAlloc[pb.txn.id] = take
                                budget = AccountingEngine.round2(budget - take)
                            }
                        }
                        AccountingEngine.encodeBillAllocTag(finalAlloc)
                    } else ""
                    val encodedPayNote = listOf(basePayNote, allocTag).filter { it.isNotBlank() }.joinToString(" ")
                    onSave(
                        TxnEntity(
                            id = AccountingEngine.nextId(),
                            firmId = firmId,
                            type = type,
                            no = voucherNo.trim(),
                            date = finalDate,
                            partyId = if (isNonPartyType) 0L else (p?.id ?: 0L),
                            partyName = if (isNonPartyType) note.ifBlank { type } else (p?.name ?: ""),
                            total = amt,
                            paidAmt = amt,
                            balDue = 0.0,
                            payMode = effPayMode,
                            note = encodedPayNote,
                            bankName = when {
                                effPayMode == "Bank / UPI" -> selectedBank?.name ?: ""
                                effPayMode == "Split" && effSplitBank > 0.005 -> effSplitBankName
                                else -> ""
                            }
                        ),
                        updatedParty
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (showPartyPicker) {
        PartySearchPickerDialog(
            title = if (type == "Payment-Out") "Select Supplier / Party" else "Select Customer / Party",
            parties = parties,
            selectedPartyId = selectedParty?.id,
            onSelect = { picked ->
                if (picked.id != selectedParty?.id) {
                    selectedParty = picked
                    amountText = ""
                    payDiscText = ""
                    splitCashText = ""
                    splitBankText = ""
                    splitTargetTotal = 0.0
                }
                showPartyPicker = false
            },
            onDismiss = { showPartyPicker = false }
        )
    }
}

