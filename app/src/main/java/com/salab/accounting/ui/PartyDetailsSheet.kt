package com.salab.accounting.ui

import android.content.Intent
import com.salab.accounting.data.GodownEntity
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import com.salab.accounting.features.whatsapp.ReminderTemplates
import com.salab.accounting.features.whatsapp.WhatsAppMessageSheet
import com.salab.accounting.features.whatsapp.WhatsAppPrefs
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs


// ---------- PARTY DETAILS SHEET ----------

private data class PartyAgeingStats(
    val b0: Double, val c0: Int,
    val b30: Double, val c30: Int,
    val b60: Double, val c60: Int,
    val b90: Double, val c90: Int,
    val total: Double
)

private data class AgeingChipSpec(
    val key: String,
    val label: String,
    val amount: Double,
    val count: Int,
    val tint: Color
)

@Composable
private fun PartyPendingBillsCard(
    pendingBills: List<AccountingEngine.PendingBillRow>,
    isReceivable: Boolean,
    onOpenBill: ((TxnEntity) -> Unit)?
) {
    var expanded by remember { mutableStateOf(true) }
    var selectedBucket by remember(pendingBills.size, isReceivable) { mutableStateOf("All") }
    var showAllRows by remember(selectedBucket, pendingBills.size) { mutableStateOf(false) }

    val bucketTotals = remember(pendingBills) {
        var s0 = 0.0; var n0 = 0
        var s30 = 0.0; var n30 = 0
        var s60 = 0.0; var n60 = 0
        var s90 = 0.0; var n90 = 0
        pendingBills.forEach { pb ->
            when {
                pb.ageDays <= 30L -> { s0 += pb.remainingDue; n0++ }
                pb.ageDays <= 60L -> { s30 += pb.remainingDue; n30++ }
                pb.ageDays <= 90L -> { s60 += pb.remainingDue; n60++ }
                else -> { s90 += pb.remainingDue; n90++ }
            }
        }
        PartyAgeingStats(
            b0 = AccountingEngine.round2(s0), c0 = n0,
            b30 = AccountingEngine.round2(s30), c30 = n30,
            b60 = AccountingEngine.round2(s60), c60 = n60,
            b90 = AccountingEngine.round2(s90), c90 = n90,
            total = AccountingEngine.round2(s0 + s30 + s60 + s90)
        )
    }

    val filteredBills = remember(pendingBills, selectedBucket) {
        when (selectedBucket) {
            "0-30" -> pendingBills.filter { it.ageDays <= 30L }
            "31-60" -> pendingBills.filter { it.ageDays in 31L..60L }
            "61-90" -> pendingBills.filter { it.ageDays in 61L..90L }
            "90+" -> pendingBills.filter { it.ageDays > 90L }
            else -> pendingBills
        }
    }
    val visibleBills = if (showAllRows) filteredBills else filteredBills.take(5)

    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 1.dp,
        border = BorderStroke(1.dp, BrandBlueLight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                    Text(
                        "Pending Bills (${pendingBills.size})",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = BrandBlue,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        "${if (isReceivable) "Receivable" else "Payable"} • Tap bucket to filter",
                        fontSize = 10.5.sp,
                        color = TextMuted
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "₹${fmtItemNum(bucketTotals.total)}",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (bucketTotals.b90 > 0.005) SaleRed else if (isReceivable) SuccessGreen else WarningOrange,
                        maxLines = 1,
                        softWrap = false
                    )
                    Icon(
                        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Ageing Bucket Chips (0-30d, 31-60d, 61-90d, 90+d)
            val bucketSpecs = listOf(
                AgeingChipSpec("All", "All", bucketTotals.total, pendingBills.size, BrandBlue),
                AgeingChipSpec("0-30", "0–30d", bucketTotals.b0, bucketTotals.c0, SuccessGreen),
                AgeingChipSpec("31-60", "31–60d", bucketTotals.b30, bucketTotals.c30, WarningOrange),
                AgeingChipSpec("61-90", "61–90d", bucketTotals.b60, bucketTotals.c60, Color(0xFFC2410C)),
                AgeingChipSpec("90+", "90+d", bucketTotals.b90, bucketTotals.c90, SaleRed)
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                bucketSpecs.forEach { spec ->
                    val isSel = selectedBucket == spec.key
                    val activeTint = if (spec.amount > 0.005 || spec.key == "All") spec.tint else TextMuted
                    Surface(
                        color = if (isSel) activeTint.copy(alpha = 0.14f) else Color(0xFFF8FAFC),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            if (isSel) 1.3.dp else 0.9.dp,
                            if (isSel) activeTint else Color(0xFFE2E8F0)
                        ),
                        modifier = Modifier.clickable {
                            selectedBucket = if (isSel && spec.key != "All") "All" else spec.key
                            if (!expanded) expanded = true
                        }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                if (spec.count > 0) "${spec.label} (${spec.count})" else spec.label,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = activeTint,
                                maxLines = 1
                            )
                            Text(
                                "₹${fmtItemNum(spec.amount)}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (spec.amount > 0.005) activeTint else TextMuted,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (expanded) {
                HorizontalDivider(color = Color(0xFFF1F5F9))
                if (filteredBills.isEmpty()) {
                    Text(
                        "Is ageing bucket me koi pending bill nahi hai.",
                        fontSize = 11.5.sp,
                        color = TextMuted,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        visibleBills.forEach { pb ->
                            val ageColor = when {
                                pb.ageDays > 90L -> SaleRed
                                pb.ageDays > 60L -> Color(0xFFC2410C)
                                pb.ageDays > 30L -> WarningOrange
                                else -> SuccessGreen
                            }
                            Surface(
                                color = Color(0xFFF8FAFC),
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(0.8.dp, Color(0xFFE2E8F0)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenBill?.invoke(pb.txn) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                "${pb.txn.no.ifBlank { "Bill" }} • ${formatDisplayDateShort(pb.txn.date)}",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = TextDark,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Surface(
                                                color = ageColor.copy(alpha = 0.13f),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    "${pb.ageDays}d",
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = ageColor,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        if (pb.allocatedPaid > 0.005) {
                                            Text(
                                                "Orig ₹${fmtItemNum(pb.originalDue)} • Paid/Adj ₹${fmtItemNum(pb.allocatedPaid)}",
                                                fontSize = 10.sp,
                                                color = TextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Text(
                                        "₹${fmtItemNum(pb.remainingDue)}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (pb.ageDays > 60L) SaleRed else TextDark,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        if (filteredBills.size > 5) {
                            Text(
                                if (showAllRows) "Show less" else "Show all ${filteredBills.size} pending bills",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = BrandBlue,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .clickable { showAllRows = !showAllRows }
                                    .padding(vertical = 4.dp, horizontal = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class PartyEntryOption(
    val key: String,
    val shortLabel: String,
    val fullLabel: String,
    val icon: ImageVector,
    val tint: Color
)

@Composable
private fun PartyEntryGridSection(
    sectionTitle: String,
    options: List<PartyEntryOption>,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(sectionTitle, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = TextMuted)
        options.chunked(2).forEach { rowOpts ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowOpts.forEach { opt ->
                    Surface(
                        color = BgLight,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, opt.tint.copy(alpha = 0.2f)),
                        modifier = Modifier.weight(1f).clickable { onSelect(opt.key) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(opt.tint.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(opt.icon, contentDescription = opt.fullLabel, tint = opt.tint, modifier = Modifier.size(18.dp))
                            }
                            Text(
                                opt.fullLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextDark,
                                maxLines = 2,
                                lineHeight = 14.sp,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                if (rowOpts.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PartyDetailsSheet(
    firm: FirmEntity?,
    party: PartyEntity,
    banks: List<BankEntity> = emptyList(),
    partyTxns: List<TxnEntity>,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onTakePayment: (() -> Unit)? = null,
    onAddSale: (() -> Unit)? = null,
    onOpenTxn: ((TxnEntity) -> Unit)? = null,
    onDeleteTxn: ((TxnEntity) -> Unit)? = null,
    onQuickVoucher: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val printingBank = remember(banks, firm?.id) {
        firm?.let { f -> banks.find { it.id == AppPrefs.getPrintingBankId(context, f.id) } }
    }
    val ptyCfg = AppPrefs.getPartySettings(context)
    val genCfg = AppPrefs.getGeneralSettings(context)
    val partyMeta = AppPrefs.getPartyMeta(context, party.id)
    val liveLoyaltyPts = remember(party.id, partyMeta.openingLoyaltyPoints, partyTxns, ptyCfg.loyaltyPointsPer100) {
        AccountingEngine.computePartyLoyaltyPoints(party.id, partyMeta.openingLoyaltyPoints, ptyCfg.loyaltyPointsPer100, partyTxns)
    }
    val todayStr = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val isPartyReceivable = party.bal >= 0.0
    val pendingBills = remember(party.id, party.bal, partyTxns, todayStr) {
        if (abs(party.bal) > 0.005) {
            AccountingEngine.computePendingBills(party.id, isPartyReceivable, partyTxns, todayStr)
        } else emptyList()
    }
    var confirmDelete by remember { mutableStateOf(false) }
    var deletingTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var showTopMenu by remember { mutableStateOf(false) }
    var showFilterMenu by remember { mutableStateOf(false) }
    var showPartyQuickSheet by remember { mutableStateOf(false) }
    var showWaReminderSheet by remember { mutableStateOf(false) }
    var txnSearch by remember { mutableStateOf("") }
    var txnFilter by remember { mutableStateOf("All") }

    val filteredTxns = remember(partyTxns, txnSearch, txnFilter) {
        partyTxns
            .filter { t ->
                txnSearch.isBlank() ||
                    t.type.contains(txnSearch, ignoreCase = true) ||
                    t.no.contains(txnSearch, ignoreCase = true) ||
                    t.date.contains(txnSearch, ignoreCase = true) ||
                    t.itemsJson.contains(txnSearch, ignoreCase = true)
            }
            .filter { t ->
                when (txnFilter) {
                    "All" -> true
                    "Due Only" -> t.balDue > 0.0
                    else -> t.type == txnFilter
                }
            }
    }

    val partySalesOptions = remember(genCfg) {
        buildList {
            add(PartyEntryOption("Sale", "Sale", "Sale Invoice", Icons.Default.Receipt, SaleRed))
            add(PartyEntryOption("Payment-In", "Pay-In", "Payment-In", Icons.Default.ArrowDownward, SuccessGreen))
            add(PartyEntryOption("Sale Return", "Sale Ret", "Sale Return (Cr Note)", Icons.Default.AssignmentReturn, WarningOrange))
            if (genCfg.enableEstimate) add(PartyEntryOption("Quotation", "Quotation", "Estimate / Quotation", Icons.Default.Description, BrandBlue))
            if (genCfg.enableProformaInvoice) add(PartyEntryOption("Proforma Invoice", "Proforma", "Proforma Invoice", Icons.Default.RequestQuote, BrandBlue))
            if (genCfg.enableSalePurchaseOrder) add(PartyEntryOption("Sale Order", "Sale Order", "Sale Order", Icons.Default.Event, BrandBlue))
            if (genCfg.enableDeliveryChallan) add(PartyEntryOption("Delivery Challan", "Challan", "Delivery Challan", Icons.Default.SwapHoriz, BrandBlue))
        }
    }
    val partyPurchaseOptions = remember(genCfg) {
        buildList {
            add(PartyEntryOption("Purchase", "Purchase", "Purchase Bill", Icons.Default.ShoppingCart, BrandBlue))
            add(PartyEntryOption("Payment-Out", "Pay-Out", "Payment-Out", Icons.Default.ArrowUpward, SaleRed))
            add(PartyEntryOption("Purchase Return", "Purch Ret", "Purchase Return (Dr Note)", Icons.Default.Undo, WarningOrange))
            if (genCfg.enableSalePurchaseOrder) add(PartyEntryOption("Purchase Order", "Purch Order", "Purchase Order", Icons.Default.ReceiptLong, BrandBlue))
        }
    }
    val quickStripOptions = remember(party.bal, partySalesOptions, partyPurchaseOptions) {
        if (party.bal < 0.0) partyPurchaseOptions + partySalesOptions
        else partySalesOptions.take(2) + partyPurchaseOptions.take(2) + partySalesOptions.drop(2) + partyPurchaseOptions.drop(2)
    }

    fun openPartyVoucher(vKey: String) {
        when (vKey) {
            "Sale" -> onAddSale?.invoke()
            "Payment-In" -> onTakePayment?.invoke()
            else -> onQuickVoucher?.invoke(vKey)
        }
    }

    fun sendReminder() {
        if (WhatsAppPrefs.isEnabled(context)) {
            showWaReminderSheet = true
            return
        }
        val firmName = firm?.name ?: "our firm"
        val label = if (party.bal >= 0) "pending balance" else "payable balance"
        val billsHint = if (pendingBills.isNotEmpty()) {
            val oldestAge = pendingBills.maxOfOrNull { it.ageDays } ?: 0L
            " (${pendingBills.size} pending bill(s), oldest ${oldestAge}d)"
        } else ""
        val msg = "Namaste ${party.name}, $firmName ki taraf se reminder: Aapka $label Rs. %.2f$billsHint hai. Kripya jaldi clear karein. Dhanyavaad!".format(abs(party.bal))
        val digits = party.phone.filter { it.isDigit() }
        try {
            if (digits.length >= 10) {
                val phoneWithCode = if (digits.length == 10) "91$digits" else digits
                val uri = Uri.parse("https://wa.me/$phoneWithCode?text=${Uri.encode(msg)}")
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            } else {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, msg)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Send Payment Reminder"))
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Share error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    val partyInitials = remember(party.name) {
        val parts = party.name.trim().split(Regex("\\s+")).mapNotNull { w -> w.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() }
        when {
            parts.size >= 2 -> parts[0] + parts[1]
            parts.size == 1 -> parts[0]
            else -> "P"
        }
    }
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) }
                    },
                    title = {
                        Text("Party Details", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    actions = {
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Party", tint = primaryTone)
                        }
                        Box {
                            IconButton(onClick = { showTopMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More", tint = TextDark)
                            }
                            DropdownMenu(expanded = showTopMenu, onDismissRequest = { showTopMenu = false }) {
                                if (firm != null) {
                                    DropdownMenuItem(
                                        text = { Text("Share Ledger Statement PDF") },
                                        leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = BrandBlue) },
                                        onClick = {
                                            showTopMenu = false
                                            NativeExportUtils.generatePartyLedgerPdf(context, firm, party, partyTxns)
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Edit Party Details") },
                                    leadingIcon = { Icon(Icons.Default.Edit, null, tint = TextDark) },
                                    onClick = { showTopMenu = false; onEdit() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete Party", color = SaleRed) },
                                    leadingIcon = { Icon(Icons.Default.Delete, null, tint = SaleRed) },
                                    onClick = { showTopMenu = false; confirmDelete = true }
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        bottomBar = {
            if (onTakePayment != null || onAddSale != null || onQuickVoucher != null) {
                val isPayableParty = party.bal < 0.0
                Surface(color = CardWhite, shadowElevation = 10.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { openPartyVoucher(if (isPayableParty) "Payment-Out" else "Payment-In") },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (isPayableParty) WarningLight else primarySoft,
                                    contentColor = if (isPayableParty) WarningOrange else primaryTone
                                ),
                                border = BorderStroke(1.dp, (if (isPayableParty) WarningOrange else primaryTone).copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) {
                                Text(
                                    if (isPayableParty) "Payment-Out" else "Take Payment",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                modifier = Modifier
                                    .height(46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { showPartyQuickSheet = true },
                                shape = RoundedCornerShape(14.dp),
                                color = primaryTone
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "All Entries", tint = Color.White, modifier = Modifier.size(18.dp))
                                    Text("All", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, color = CardWhite, maxLines = 1, softWrap = false)
                                }
                            }
                            Button(
                                onClick = { openPartyVoucher(if (isPayableParty) "Purchase" else "Sale") },
                                colors = ButtonDefaults.buttonColors(containerColor = if (isPayableParty) primaryTone else SaleRed, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) {
                                Text(
                                    if (isPayableParty) "Add Purchase" else "Add Sale",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Surface(
                    color = CardWhite,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(end = 10.dp, top = 2.dp)
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(primarySoft),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(partyInitials, fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone, maxLines = 1)
                            }
                            Column(
                                modifier = Modifier.weight(1f).padding(end = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    party.name.uppercase(),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = TextDark,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (party.phone.isNotBlank()) {
                                    Text(
                                        "Ph: ${party.phone}${if (partyMeta.showPhoneOnInv) " (Inv ✓)" else " (Hidden)"}",
                                        fontSize = 12.sp,
                                        color = TextMuted
                                    )
                                } else {
                                    Text(
                                        "Add Phone / PAN / Aadhaar",
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = BrandBlue,
                                        modifier = Modifier.clickable { onEdit() }
                                    )
                                }
                                if (ptyCfg.gstinEnabled && party.gstin.isNotBlank()) {
                                    Text("GSTIN: ${party.gstin}", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (party.state.isNotBlank()) {
                                    val isPartyInter = AccountingEngine.isInterStateGst(
                                        firm?.state.orEmpty(), firm?.gstin.orEmpty(), party.state, party.gstin
                                    )
                                    Text(
                                        "State: ${party.state} • ${if (isPartyInter) "IGST" else "CGST+SGST"}",
                                        fontSize = 11.sp,
                                        color = if (isPartyInter) BrandBlue else SuccessGreen,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.clickable { onEdit() }
                                    )
                                }
                                if (ptyCfg.field1Enabled && partyMeta.aadhar.isNotBlank()) {
                                    Text("${ptyCfg.field1Label}: ${partyMeta.aadhar}${if (partyMeta.showAadharOnInv && ptyCfg.field1ShowInPrint) " (Inv ✓)" else " (Hidden)"}", fontSize = 11.sp, color = TextMuted)
                                }
                                if (ptyCfg.field2Enabled && partyMeta.pan.isNotBlank()) {
                                    Text("${ptyCfg.field2Label}: ${partyMeta.pan}${if (partyMeta.showPanOnInv && ptyCfg.field2ShowInPrint) " (Inv ✓)" else " (Hidden)"}", fontSize = 11.sp, color = TextMuted)
                                }
                                if (ptyCfg.field3Enabled && !partyMeta.extraField3.isNullOrBlank()) {
                                    Text("${ptyCfg.field3Label}: ${partyMeta.extraField3}${if (partyMeta.showExtra3OnInv && ptyCfg.field3ShowInPrint) " (Inv ✓)" else " (Hidden)"}", fontSize = 11.sp, color = TextMuted)
                                }
                                if (ptyCfg.dateFieldEnabled && !partyMeta.extraDate.isNullOrBlank()) {
                                    Text("${ptyCfg.dateFieldLabel}: ${partyMeta.extraDate}${if (partyMeta.showExtraDateOnInv && ptyCfg.dateFieldShowInPrint) " (Inv ✓)" else " (Hidden)"}", fontSize = 11.sp, color = TextMuted)
                                }
                                if (ptyCfg.loyaltyPointsEnabled) {
                                    Text("Loyalty Points: ${fmtItemNum(liveLoyaltyPts)} pts", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Surface(
                                    color = if (party.bal >= 0) SuccessLight else WarningLight,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, (if (party.bal >= 0) SuccessGreen else WarningOrange).copy(alpha = 0.28f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            if (party.bal >= 0) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                                            contentDescription = null,
                                            tint = if (party.bal >= 0) SuccessGreen else WarningOrange,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            "${if (party.bal >= 0) "Get" else "Give"}: ₹ %.0f".format(abs(party.bal)),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (party.bal >= 0) SuccessGreen else WarningOrange,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                                Text(
                                    if (party.creditLimit > 0) "Credit Limit: ₹ %.0f".format(party.creditLimit) else "No Credit Limit Set",
                                    fontSize = 11.sp,
                                    color = TextDark.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }

                        if (party.addr.isNotBlank()) {
                            Text(
                                party.addr,
                                fontSize = 11.sp,
                                color = TextMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp)
                            )
                        }

                        HorizontalDivider(color = Color(0xFFE2E8F0), modifier = Modifier.padding(top = 6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth().height(46.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable { sendReminder() },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Notifications, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send Reminder", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Box(modifier = Modifier.width(1.dp).height(24.dp).background(Color(0xFFE2E8F0)))
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable {
                                        if (firm != null) {
                                            NativeExportUtils.generatePartyLedgerPdf(context, firm, party, partyTxns)
                                        }
                                    },
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Description, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Send Statement", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            if (onTakePayment != null || onAddSale != null || onQuickVoucher != null) {
                item(key = "party_quick_entry_strip") {
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Quick New Entry", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                                Text(
                                    "See All (${partySalesOptions.size + partyPurchaseOptions.size})",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = BrandBlue,
                                    modifier = Modifier.clickable { showPartyQuickSheet = true }
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                quickStripOptions.forEach { opt ->
                                    Surface(
                                        color = opt.tint.copy(alpha = 0.09f),
                                        shape = RoundedCornerShape(20.dp),
                                        border = BorderStroke(1.dp, opt.tint.copy(alpha = 0.3f)),
                                        modifier = Modifier.clickable { openPartyVoucher(opt.key) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(opt.icon, contentDescription = opt.fullLabel, tint = opt.tint, modifier = Modifier.size(15.dp))
                                            Text(
                                                opt.shortLabel,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = opt.tint,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (pendingBills.isNotEmpty()) {
                item(key = "pending_bills_ageing") {
                    PartyPendingBillsCard(
                        pendingBills = pendingBills,
                        isReceivable = isPartyReceivable,
                        onOpenBill = onOpenTxn
                    )
                }
            }

            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.foundation.text.BasicTextField(
                            value = txnSearch,
                            onValueChange = { txnSearch = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = TextDark, fontSize = 14.sp),
                            decorationBox = { inner ->
                                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                    if (txnSearch.isEmpty()) Text("Search Transactions", color = TextMuted, fontSize = 14.sp)
                                    inner()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        Box {
                            IconButton(onClick = { showFilterMenu = true }) {
                                Icon(
                                    Icons.Default.FilterList,
                                    contentDescription = "Filter",
                                    tint = if (txnFilter == "All") BrandBlue else SaleRed
                                )
                            }
                            DropdownMenu(expanded = showFilterMenu, onDismissRequest = { showFilterMenu = false }) {
                                listOf("All", "Sale", "Purchase", "Payment-In", "Payment-Out", "Sale Return", "Purchase Return", "Quotation", "Proforma Invoice", "Sale Order", "Purchase Order", "Delivery Challan", "Opening Adj", "Transfer", "Due Only").forEach { f ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (f == txnFilter) "✓ $f" else f,
                                                fontWeight = if (f == txnFilter) FontWeight.Bold else FontWeight.Normal,
                                                color = if (f == txnFilter) BrandBlue else TextDark
                                            )
                                        },
                                        onClick = { txnFilter = f; showFilterMenu = false }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (txnFilter != "All") {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = true,
                            onClick = { txnFilter = "All" },
                            label = { Text("Filter: $txnFilter  ✕", fontSize = 11.sp) }
                        )
                    }
                }
            }

            if (filteredTxns.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (partyTxns.isEmpty()) "Is party ka abhi koi transaction nahi hai" else "Search/Filter me koi transaction nahi mila",
                            color = TextMuted,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                items(filteredTxns, key = { it.id }) { t ->
                    var rowMenuExpanded by remember { mutableStateOf(false) }
                    val isPayment = t.type == "Payment-In" || t.type == "Payment-Out"
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenTxn?.invoke(t) }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(t.type, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                Column(horizontalAlignment = Alignment.End) {
                                    if (t.no.isNotBlank()) Text("#${t.no}", fontSize = 12.sp, color = TextMuted)
                                    Text(formatDisplayDateShort(t.date), fontSize = 11.5.sp, color = TextMuted)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Bottom
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.weight(1f)) {
                                    Column {
                                        Text("Total", fontSize = 11.sp, color = TextMuted)
                                        Text("₹ %.0f".format(t.total), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, softWrap = false)
                                    }
                                    Column {
                                        Text(if (isPayment) "Mode" else "Balance", fontSize = 11.sp, color = TextMuted)
                                        Text(
                                            if (isPayment) t.payMode else if (t.balDue > 0) "₹ %.0f".format(t.balDue) else "Paid",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isPayment) BrandBlue else if (t.balDue > 0) TextDark else SuccessGreen,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (firm != null) {
                                        IconButton(
                                            modifier = Modifier.size(40.dp),
                                            onClick = { NativeExportUtils.generateThermalReceiptPdf(context, firm, t, printingBank, party) }
                                        ) {
                                            Icon(Icons.Default.Print, contentDescription = "Thermal Print", tint = TextMuted, modifier = Modifier.size(20.dp))
                                        }
                                        IconButton(
                                            modifier = Modifier.size(40.dp),
                                            onClick = { NativeExportUtils.shareOrPrintInvoice(context, firm, t, party, printingBank) }
                                        ) {
                                            Icon(Icons.Default.Share, contentDescription = "Share PDF", tint = TextMuted, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Box {
                                        IconButton(
                                            modifier = Modifier.size(40.dp),
                                            onClick = { rowMenuExpanded = true }
                                        ) {
                                            Icon(Icons.Default.MoreVert, contentDescription = "More", tint = TextMuted, modifier = Modifier.size(20.dp))
                                        }
                                        DropdownMenu(expanded = rowMenuExpanded, onDismissRequest = { rowMenuExpanded = false }) {
                                            DropdownMenuItem(
                                                text = { Text("View / Edit") },
                                                leadingIcon = { Icon(Icons.Default.Edit, null, tint = BrandBlue) },
                                                onClick = { rowMenuExpanded = false; onOpenTxn?.invoke(t) }
                                            )
                                            if (firm != null) {
                                                DropdownMenuItem(
                                                    text = { Text("Share A4 PDF") },
                                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = BrandBlue) },
                                                    onClick = { rowMenuExpanded = false; NativeExportUtils.shareOrPrintInvoice(context, firm, t, party, printingBank) }
                                                )
                                            }
                                            if (onDeleteTxn != null) {
                                                DropdownMenuItem(
                                                    text = { Text("Delete", color = SaleRed) },
                                                    leadingIcon = { Icon(Icons.Default.Delete, null, tint = SaleRed) },
                                                    onClick = { rowMenuExpanded = false; deletingTxn = t }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPartyQuickSheet) {
        val partySheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showPartyQuickSheet = false },
            sheetState = partySheetState,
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
                Text("New Entry for ${party.name}", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)

                val onPickOption: (String) -> Unit = { vKey ->
                    showPartyQuickSheet = false
                    openPartyVoucher(vKey)
                }
                if (party.bal < 0.0) {
                    PartyEntryGridSection("PURCHASE & PAYMENTS", partyPurchaseOptions, onPickOption)
                    PartyEntryGridSection("SALES & RECEIPTS", partySalesOptions, onPickOption)
                } else {
                    PartyEntryGridSection("SALES & RECEIPTS", partySalesOptions, onPickOption)
                    PartyEntryGridSection("PURCHASE & PAYMENTS", partyPurchaseOptions, onPickOption)
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Party?") },
            text = { Text("\"${party.name}\" ko delete karna chahte hain?${if (abs(party.bal) > 0.01 || partyTxns.isNotEmpty()) "\n\nWarning: Balance ₹%.2f aur ${partyTxns.size} linked entries maujood hain!".format(party.bal) else ""}") },
            confirmButton = {
                Button(
                    onClick = { confirmDelete = false; onDelete() },
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }

    if (showWaReminderSheet) {
        val oldestAge = pendingBills.maxOfOrNull { it.ageDays } ?: 0L
        WhatsAppMessageSheet(
            title = "Payment Reminder",
            partyPhone = party.phone,
            buildMessageForLang = { lang ->
                ReminderTemplates.buildDueReminderMessage(
                    lang = lang,
                    firmName = firm?.name ?: "our firm",
                    partyName = party.name,
                    balanceAmt = abs(party.bal),
                    isReceivable = party.bal >= 0.0,
                    pendingBillCount = pendingBills.size,
                    oldestAgeDays = oldestAge,
                    firmUpi = firm?.upi.orEmpty(),
                    curSym = genCfg.businessCurrency.ifBlank { "₹" }
                )
            },
            onDismiss = { showWaReminderSheet = false }
        )
    }

    deletingTxn?.let { target ->
        var delPinOk by remember(target.id) { mutableStateOf(!(AppPrefs.getTransactionSettings(context).passcodeForEditDelete && AppPrefs.getPin(context).isNotBlank())) }
        if (!delPinOk) {
            PinVerifyDialog(expectedPin = AppPrefs.getPin(context), actionLabel = "Delete ${target.type}", onVerified = { delPinOk = true }, onDismiss = { deletingTxn = null })
        } else AlertDialog(
            onDismissRequest = { deletingTxn = null },
            title = { Text("Delete ${target.type} #${target.no}?") },
            text = { Text("Delete karne par party balance aur stock reverse ho jayega.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        val toDel = target
                        deletingTxn = null
                        onDeleteTxn?.invoke(toDel)
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingTxn = null }) { Text("Cancel") } }
        )
    }
}

