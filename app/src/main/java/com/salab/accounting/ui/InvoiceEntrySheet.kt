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
import com.salab.accounting.features.whatsapp.ReminderTemplates
import com.salab.accounting.features.whatsapp.WhatsAppMessageSheet
import com.salab.accounting.features.whatsapp.WhatsAppPrefs
import com.salab.accounting.features.attachments.AttachmentPrefs
import com.salab.accounting.features.attachments.AttachmentSectionCard
import com.salab.accounting.features.attachments.TxnAttachmentCodec
import com.salab.accounting.features.billingpack.BillExtraCharge
import com.salab.accounting.features.billingpack.BillingPackPrefs
import com.salab.accounting.features.billingpack.CreditGuardAction
import com.salab.accounting.features.billingpack.CreditGuardLogic
import com.salab.accounting.features.billingpack.CreditGuardResult
import com.salab.accounting.features.billingpack.CreditLimitGuardDialog
import com.salab.accounting.features.billingpack.ExtraChargesCodec
import com.salab.accounting.features.billingpack.ExtraChargesSectionCard
import com.salab.accounting.features.billingpack.MakeRecurringDialog
import com.salab.accounting.features.billingpack.RecurringBillTemplate
import com.salab.accounting.features.thermalprint.EscPosBluetoothPrinter
import com.salab.accounting.features.thermalprint.ThermalPrintPrefs
import com.salab.accounting.features.thermalprint.ThermalPrintResult
import com.salab.accounting.features.gstportal.GstPortalExporter
import com.salab.accounting.features.gstportal.GstPortalPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.round


// ---------- TRANSPORTATION DETAILS MODAL SHEET (exact match to screenshot) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransportationDetailsSheet(
    initial: TransportDetails,
    onDismiss: () -> Unit,
    onSave: (TransportDetails) -> Unit
) {
    var tName by remember { mutableStateOf(initial.transportName) }
    var vehicle by remember { mutableStateOf(initial.vehicle) }
    var nag by remember { mutableStateOf(initial.nag.ifBlank { "1" }) }
    var delLoc by remember { mutableStateOf(initial.deliveryLocation) }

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
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Transportation Details", fontSize = 17.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = TextMuted)
                    }
                }
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }

            OutlinedTextField(
                value = tName,
                onValueChange = { tName = it },
                label = { Text("Transport Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = vehicle,
                onValueChange = { vehicle = it },
                label = { Text("Vehicle") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = nag,
                onValueChange = { nag = it },
                label = { Text("NAG") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = delLoc,
                onValueChange = { delLoc = it },
                label = { Text("Delivery location") },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(6.dp))
            Button(
                onClick = { onSave(TransportDetails(tName.trim(), vehicle.trim(), nag.trim().ifBlank { "1" }, delLoc.trim())) },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp)
            ) {
                Text("Save", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

// ---------- REDESIGNED EASY SALE / INVOICE ENTRY & VIEW SHEET ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoiceEntrySheet(
    firm: FirmEntity,
    type: String,
    nextNo: String,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity> = emptyList(),
    banks: List<BankEntity> = emptyList(),
    godowns: List<GodownEntity> = emptyList(),
    editingTxn: TxnEntity? = null,
    initialParty: PartyEntity? = null,
    startInViewMode: Boolean = false,
    onBack: () -> Unit,
    onQuickAddParty: (PartyEntity) -> Unit,
    onDeleteTxn: ((TxnEntity) -> Unit)? = null,
    onConvertTxn: ((TxnEntity, String) -> Unit)? = null,
    onSave: (txn: TxnEntity, partyUpdate: PartyEntity?, itemUpdates: List<ItemEntity>) -> Unit,
    onSaveWithCallback: ((txn: TxnEntity, partyUpdate: PartyEntity?, itemUpdates: List<ItemEntity>, onSaved: (TxnEntity) -> Unit) -> Unit)? = null,
    hideProfit: Boolean = false,
    lockDelete: Boolean = false,
    prefillTxn: TxnEntity? = null,
    recurringSourceTemplate: RecurringBillTemplate? = null,
    onRecurringGenerated: ((RecurringBillTemplate, String) -> Unit)? = null
) {
    val context = LocalContext.current
    val iesScope = rememberCoroutineScope()
    val genSettings = remember { AppPrefs.getGeneralSettings(context) }
    val txnSettings = remember { AppPrefs.getTransactionSettings(context) }
    val printSettings = remember { AppPrefs.getInvoicePrintSettings(context) }
    val taxCfg = remember { AppPrefs.getTaxGstSettings(context) }
    val gstActive = taxCfg.gstEnabled && !taxCfg.compositeScheme
    val firmPrefixes = remember(firm.id) { AppPrefs.getFirmPrefixes(context, firm.id) }
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val nowTimeStr = remember(editingTxn?.id) { SimpleDateFormat("hh:mm a", Locale.US).format(Date()) }

    val seedTxn = editingTxn ?: prefillTxn
    val initialMeta = remember(seedTxn?.id) {
        parseTxnMeta(seedTxn?.note ?: "", initialParty?.state ?: firm.state)
    }
    val initialTransport = remember(seedTxn?.id) {
        parseTransportDetails(seedTxn?.transport ?: "")
    }

    var isViewMode by remember(editingTxn?.id, startInViewMode) {
        mutableStateOf(startInViewMode && editingTxn != null)
    }

    var selectedParty by remember(seedTxn?.id, initialParty?.id) {
        mutableStateOf(
            seedTxn?.let { et -> parties.find { it.id == et.partyId } ?: parties.find { et.partyName.isNotBlank() && it.name.equals(et.partyName, ignoreCase = true) } }
                ?: initialParty
                ?: parties.firstOrNull()
        )
    }

    var showPartyPicker by remember { mutableStateOf(false) }

    var invNo by remember(editingTxn?.id) {
        val customPfx = firmPrefixes.prefixFor(type).trim()
        val effPfx = customPfx.ifBlank { if (type == "Sale") firm.invPrefix else "" }
        mutableStateOf(editingTxn?.no ?: if (effPfx.isNotBlank()) "$effPfx$nextNo" else nextNo)
    }
    var billDate by remember(editingTxn?.id) { mutableStateOf(editingTxn?.date?.ifBlank { today } ?: today) }
    var dueDate by remember(editingTxn?.id) {
        val defaultDue = if (editingTxn == null && txnSettings.defaultPaymentTermsDays > 0) {
            val c = Calendar.getInstance()
            c.add(Calendar.DAY_OF_YEAR, txnSettings.defaultPaymentTermsDays)
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.time)
        } else ""
        mutableStateOf(editingTxn?.dueDate?.ifBlank { defaultDue } ?: defaultDue)
    }
    var ewayBillNo by remember(seedTxn?.id) { mutableStateOf(initialMeta.ewayBillNo) }
    var billingName by remember(seedTxn?.id) { mutableStateOf(initialMeta.billingName) }
    var poNumber by remember(seedTxn?.id) { mutableStateOf(initialMeta.poNumber) }
    var poDate by remember(seedTxn?.id) { mutableStateOf(initialMeta.poDate) }
    var txnTime by remember(editingTxn?.id) { mutableStateOf(initialMeta.txnTime.ifBlank { if (txnSettings.addTimeOnTransactions) nowTimeStr else "" }) }
    var reverseCharge by remember(seedTxn?.id) { mutableStateOf(seedTxn?.let { initialMeta.reverseCharge } ?: txnSettings.reverseCharge) }
    var addField1 by remember(seedTxn?.id) { mutableStateOf(initialMeta.addField1) }
    var addField2 by remember(seedTxn?.id) { mutableStateOf(initialMeta.addField2) }
    var billTaxPctText by remember(seedTxn?.id) { mutableStateOf(if (initialMeta.billTaxPct > 0.0) fmtCleanNum(initialMeta.billTaxPct) else "") }
    val tcsTdsEligibleType = type in setOf("Sale", "Sale Return", "Purchase", "Purchase Return")
    var tcsPctText by remember(seedTxn?.id) {
        val defTcs = if (seedTxn == null && tcsTdsEligibleType && taxCfg.tcsEnabled && taxCfg.tcsDefaultPct > 0.0) fmtCleanNum(taxCfg.tcsDefaultPct) else ""
        mutableStateOf(if (initialMeta.tcsPct > 0.0) fmtCleanNum(initialMeta.tcsPct) else defTcs)
    }
    var tdsPctText by remember(seedTxn?.id) {
        val defTds = if (seedTxn == null && tcsTdsEligibleType && taxCfg.tdsEnabled && taxCfg.tdsDefaultPct > 0.0) fmtCleanNum(taxCfg.tdsDefaultPct) else ""
        mutableStateOf(if (initialMeta.tdsPct > 0.0) fmtCleanNum(initialMeta.tdsPct) else defTds)
    }
    var userNote by remember(seedTxn?.id) { mutableStateOf(AccountingEngine.stripInternalTags(initialMeta.userNote)) }
    val hasExplicitCopiesTag = remember(editingTxn?.id, editingTxn?.note) {
        editingTxn?.note?.contains("[COPIES:") == true
    }
    var copies by remember(editingTxn?.id) {
        mutableStateOf(
            if (editingTxn != null && hasExplicitCopiesTag) initialMeta.copies.ifBlank { printSettings.defaultCopies.ifBlank { "Original" } }
            else printSettings.defaultCopies.ifBlank { "Original" }
        )
    }
    var copiesExpanded by remember { mutableStateOf(false) }
    var stateOfSupply by remember(seedTxn?.id) {
        mutableStateOf(
            initialMeta.stateOfSupply.ifBlank {
                selectedParty?.state?.ifBlank { firm.state } ?: firm.state
            }
        )
    }
    LaunchedEffect(parties, seedTxn?.id) {
        if (selectedParty == null && parties.isNotEmpty()) {
            val chosen = seedTxn?.let { et -> parties.find { it.id == et.partyId } ?: parties.find { et.partyName.isNotBlank() && it.name.equals(et.partyName, ignoreCase = true) } }
                ?: initialParty
                ?: parties.firstOrNull()
            selectedParty = chosen
            if (editingTxn == null && initialMeta.stateOfSupply.isBlank() && chosen != null && chosen.state.isNotBlank()) {
                stateOfSupply = chosen.state
            }
        }
    }
    var stateExpanded by remember { mutableStateOf(false) }
    val isLegacyUntaggedStockTxn = editingTxn != null &&
        editingTxn.type !in AccountingEngine.NON_POSTING_TYPES &&
        initialMeta.godownName.isBlank()
    var selectedGodown by remember(editingTxn?.id, godowns) {
        mutableStateOf(
            when {
                isLegacyUntaggedStockTxn -> ""
                initialMeta.godownName.isNotBlank() -> initialMeta.godownName
                else -> godowns.firstOrNull()?.name.orEmpty()
            }
        )
    }
    var godownExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(godowns, editingTxn?.id) {
        if (editingTxn == null && selectedGodown.isBlank() && godowns.isNotEmpty()) {
            selectedGodown = godowns.first().name
        }
    }

    var transportDetails by remember(seedTxn?.id) { mutableStateOf(initialTransport) }
    var showTransportSheet by remember { mutableStateOf(false) }

    var isGstIncl by remember { mutableStateOf(true) }
    var taxDropdownExpanded by remember { mutableStateOf(false) }
    var isWholesaleRate by remember { mutableStateOf(true) }
    var billedItemsExpanded by remember { mutableStateOf(true) }

    var billDiscPctText by remember(seedTxn?.id) {
        mutableStateOf(if (initialMeta.billDiscPct > 0.0) fmtCleanNum(initialMeta.billDiscPct) else "")
    }
    var billDiscAmtText by remember(seedTxn?.id) {
        mutableStateOf(if (initialMeta.billDiscAmt > 0.0) fmtCleanNum(initialMeta.billDiscAmt) else "")
    }
    var extraChargeText by remember(seedTxn?.id) {
        mutableStateOf(if ((seedTxn?.extraCharge ?: 0.0) != 0.0) seedTxn?.extraCharge?.let { fmtCleanNum(it) } ?: "" else "")
    }
    var itemizedCharges by remember(seedTxn?.id) {
        mutableStateOf(ExtraChargesCodec.parseCharges(seedTxn?.note.orEmpty()))
    }
    var showDiscSection by remember(seedTxn?.id) {
        mutableStateOf(initialMeta.billDiscAmt > 0.0 || initialMeta.billDiscPct > 0.0)
    }
    var showChargesSection by remember(seedTxn?.id) {
        mutableStateOf((seedTxn?.extraCharge ?: 0.0) != 0.0 || ExtraChargesCodec.parseCharges(seedTxn?.note.orEmpty()).isNotEmpty())
    }
    var pendingCreditGuard by remember { mutableStateOf<CreditGuardResult?>(null) }
    var pendingCreditShareMode by remember { mutableStateOf<String?>(null) }
    var showMakeRecurringDialog by remember { mutableStateOf(false) }
    var showExtraMetaCard by remember(seedTxn?.id) {
        mutableStateOf(
            editingTxn?.dueDate?.isNotBlank() == true ||
                AccountingEngine.stripInternalTags(initialMeta.userNote).isNotBlank()
        )
    }
    val photoAttachEnabled = remember { AttachmentPrefs.isEnabled(context) }
    var attachedFiles by remember(editingTxn?.id) {
        mutableStateOf(TxnAttachmentCodec.parseAttachmentNames(editingTxn?.note.orEmpty()))
    }
    var showAttachmentsCard by remember(editingTxn?.id) {
        mutableStateOf(TxnAttachmentCodec.parseAttachmentNames(editingTxn?.note.orEmpty()).isNotEmpty())
    }
    var autoRoundOff by remember(editingTxn?.id) {
        mutableStateOf(editingTxn?.let { it.roundOff != 0.0 } ?: txnSettings.roundOffEnabled)
    }
    var receivedChecked by remember(editingTxn?.id) {
        mutableStateOf(if (editingTxn != null) editingTxn.paidAmt > 0.0 else (txnSettings.cashSaleByDefault && type == "Sale"))
    }
    var paidText by remember(editingTxn?.id) {
        mutableStateOf(if ((editingTxn?.paidAmt ?: 0.0) > 0.0) editingTxn?.paidAmt?.let { fmtCleanNum(it) } ?: "" else "")
    }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var showDupInvConfirm by remember { mutableStateOf(false) }
    var pendingDupShareMode by remember { mutableStateOf<String?>(null) }
    var showSeqWarnConfirm by remember { mutableStateOf(false) }
    var pendingSeqShareMode by remember { mutableStateOf<String?>(null) }
    var showPinGuardFor by remember { mutableStateOf<String?>(null) }
    var showAskShareChooser by remember { mutableStateOf(false) }
    var showWaInvoiceSheet by remember { mutableStateOf(false) }
    val savedAppPin = remember { AppPrefs.getPin(context) }
    var payMode by remember(editingTxn?.id) { mutableStateOf(editingTxn?.payMode ?: "Cash") }
    var payModeExpanded by remember { mutableStateOf(false) }
    val origBankName = remember(editingTxn?.id) {
        editingTxn?.let { et -> initialMeta.splitBankName.ifBlank { et.bankName }.trim() }.orEmpty()
    }
    val origBankMissing = origBankName.isNotBlank() && banks.none { it.name.equals(origBankName, ignoreCase = true) }
    var selectedBank by remember(editingTxn?.id) {
        mutableStateOf(
            if (origBankName.isNotBlank()) banks.find { it.name.equals(origBankName, ignoreCase = true) }
            else banks.firstOrNull()
        )
    }
    LaunchedEffect(banks) {
        val cur = selectedBank
        selectedBank = if (cur != null) {
            banks.find { it.id == cur.id }
        } else if (origBankName.isNotBlank()) {
            banks.find { it.name.equals(origBankName, ignoreCase = true) }
        } else {
            banks.firstOrNull()
        }
    }
    var bankExpanded by remember { mutableStateOf(false) }
    var splitCashText by remember(editingTxn?.id) {
        mutableStateOf(if (initialMeta.splitCashAmt > 0.005) fmtCleanNum(initialMeta.splitCashAmt) else "")
    }
    var splitBankText by remember(editingTxn?.id) {
        mutableStateOf(if (initialMeta.splitBankAmt > 0.005) fmtCleanNum(initialMeta.splitBankAmt) else "")
    }

    var includeBankSign by remember { mutableStateOf(AppPrefs.getDefaultIncludeBankSign(context)) }
    var pdfTemplate by remember { mutableStateOf(AppPrefs.getDefaultInvoiceTemplate(context)) }
    var fitSinglePage by remember { mutableStateOf(AppPrefs.getDefaultFitSinglePage(context)) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showQuickPartyDialog by remember { mutableStateOf(false) }

    val lines = remember(seedTxn?.id) {
        mutableStateListOf<BillLine>().apply {
            if (seedTxn != null) {
                addAll(AccountingEngine.safeParseBillLines(seedTxn.itemsJson))
            }
        }
    }

    var showAddItemScreen by remember { mutableStateOf(false) }
    var editingLineIndex by remember { mutableStateOf<Int?>(null) }

    val isInterState = AccountingEngine.isInterStateGst(
        firmState = firm.state,
        firmGstin = firm.gstin,
        supplyState = stateOfSupply,
        partyGstin = selectedParty?.gstin.orEmpty()
    )

    val itemsTotal = AccountingEngine.round2(lines.sumOf { it.total })
    val billDiscAmtVal = AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(billDiscAmtText) ?: 0.0).coerceIn(0.0, itemsTotal))
    val billDiscPctVal = if (itemsTotal > 0) (billDiscAmtVal / itemsTotal * 100.0) else (AccountingEngine.parseFiniteDoubleOrNull(billDiscPctText) ?: 0.0)
    val afterDisc = AccountingEngine.round2((itemsTotal - billDiscAmtVal).coerceAtLeast(0.0))
    val billTaxPctVal = if (txnSettings.transactionWiseTax) (AccountingEngine.parseFiniteDoubleOrNull(billTaxPctText) ?: 0.0).coerceAtLeast(0.0) else 0.0
    val grossTaxableForBillTax = AccountingEngine.round2(lines.sumOf { it.taxable })
    val discFactorForBillTax = if (itemsTotal > 0.0) (afterDisc / itemsTotal).coerceIn(0.0, 1.0) else 1.0
    val netTaxableForBillTax = AccountingEngine.round2(grossTaxableForBillTax * discFactorForBillTax)
    val billTaxExtra = AccountingEngine.round2(netTaxableForBillTax * (billTaxPctVal / 100.0))
    val extraCharge = if (itemizedCharges.isNotEmpty()) {
        ExtraChargesCodec.totalBase(itemizedCharges)
    } else {
        AccountingEngine.round2(AccountingEngine.parseFiniteDoubleOrNull(extraChargeText) ?: 0.0)
    }
    val extraChargeTax = if (gstActive && itemizedCharges.isNotEmpty()) {
        ExtraChargesCodec.totalTax(itemizedCharges)
    } else {
        0.0
    }
    val tcsPctVal = if (tcsTdsEligibleType && (taxCfg.tcsEnabled || initialMeta.tcsPct > 0.0)) (AccountingEngine.parseFiniteDoubleOrNull(tcsPctText) ?: 0.0).coerceIn(0.0, 50.0) else 0.0
    val tdsPctVal = if (tcsTdsEligibleType && (taxCfg.tdsEnabled || initialMeta.tdsPct > 0.0)) (AccountingEngine.parseFiniteDoubleOrNull(tdsPctText) ?: 0.0).coerceIn(0.0, 50.0) else 0.0
    val taxableBillPlusCharges = afterDisc + billTaxExtra + extraCharge + extraChargeTax
    val tcsAmtVal = AccountingEngine.round2(taxableBillPlusCharges * (tcsPctVal / 100.0))
    val tdsAmtVal = AccountingEngine.round2(taxableBillPlusCharges * (tdsPctVal / 100.0))
    val rawGrandTotal = AccountingEngine.round2((taxableBillPlusCharges + tcsAmtVal - tdsAmtVal).coerceAtLeast(0.0))
    val roundUnit = txnSettings.roundOffTo.coerceAtLeast(1).toDouble()
    val roundedTotal = if (autoRoundOff) {
        AccountingEngine.round2(
            when (txnSettings.roundOffMethod) {
                "Upward" -> kotlin.math.ceil(rawGrandTotal / roundUnit) * roundUnit
                "Downward" -> kotlin.math.floor(rawGrandTotal / roundUnit) * roundUnit
                else -> round(rawGrandTotal / roundUnit) * roundUnit
            }
        )
    } else rawGrandTotal
    val roundOffVal = AccountingEngine.round2(roundedTotal - rawGrandTotal)
    val splitCashVal = if (payMode == "Split") AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(splitCashText) ?: 0.0).coerceAtLeast(0.0)) else 0.0
    val splitBankVal = if (payMode == "Split") AccountingEngine.round2((AccountingEngine.parseFiniteDoubleOrNull(splitBankText) ?: 0.0).coerceAtLeast(0.0)) else 0.0
    val autoCashPaid = payMode != "Split" && editingTxn == null && txnSettings.cashSaleByDefault && type == "Sale" && receivedChecked && (AccountingEngine.parseFiniteDoubleOrNull(paidText) ?: 0.0) == 0.0
    val paidAmt = AccountingEngine.round2(
        when {
            payMode == "Split" -> splitCashVal + splitBankVal
            autoCashPaid -> roundedTotal
            receivedChecked -> (AccountingEngine.parseFiniteDoubleOrNull(paidText) ?: 0.0).coerceAtLeast(0.0)
            else -> 0.0
        }
    )
    val balDue = AccountingEngine.round2((roundedTotal - paidAmt).coerceAtLeast(0.0))

    fun buildCurrentTxnEntity(overrideInvNo: String? = null): TxnEntity {
        val p = selectedParty
        val encodedNote = encodeTxnNote(
            TxnMeta(
                userNote = userNote,
                ewayBillNo = ewayBillNo,
                stateOfSupply = stateOfSupply,
                copies = copies,
                billDiscPct = billDiscPctVal,
                billDiscAmt = billDiscAmtVal,
                billingName = billingName,
                poNumber = poNumber,
                poDate = poDate,
                txnTime = txnTime,
                reverseCharge = reverseCharge,
                addField1 = addField1,
                addField2 = addField2,
                extraChargeLabel = when {
                    itemizedCharges.isNotEmpty() -> {
                        val s = ExtraChargesCodec.summaryLabel(itemizedCharges)
                        if (gstActive && extraChargeTax > 0.005) "$s (+GST)" else s
                    }
                    extraCharge != 0.0 -> txnSettings.additionalChargeLabel
                    else -> ""
                },
                billTaxPct = billTaxPctVal,
                tcsPct = tcsPctVal,
                tcsAmt = tcsAmtVal,
                tdsPct = tdsPctVal,
                tdsAmt = tdsAmtVal,
                godownName = selectedGodown,
                splitCashAmt = if (payMode == "Split") splitCashVal else 0.0,
                splitBankAmt = if (payMode == "Split") splitBankVal else 0.0,
                splitBankName = if (payMode == "Split" && splitBankVal > 0.005) (selectedBank?.name ?: if (origBankMissing) origBankName else "") else ""
            )
        )
        val gstinSnap = if (p != null) p.gstin else AccountingEngine.parsePartyGstinTag(editingTxn?.note.orEmpty())
        val noteWithGstin = if (gstinSnap.isNotBlank()) AccountingEngine.encodePartyGstinTag(encodedNote, gstinSnap) else encodedNote
        val noteWithAtt = TxnAttachmentCodec.encodeAttachmentTag(noteWithGstin, attachedFiles)
        val finalNote = ExtraChargesCodec.encodeChargesTag(noteWithAtt, itemizedCharges)
        val effSavedBank = selectedBank?.name ?: if (origBankMissing) origBankName else ""
        return TxnEntity(
            id = editingTxn?.id ?: AccountingEngine.nextId(),
            firmId = firm.id,
            type = type,
            no = (overrideInvNo ?: invNo).trim(),
            date = billDate.ifBlank { today },
            partyId = p?.id ?: 0L,
            partyName = p?.name ?: "",
            total = roundedTotal,
            paidAmt = paidAmt,
            balDue = balDue,
            payMode = payMode,
            note = finalNote,
            itemsJson = Gson().toJson(lines),
            dueDate = dueDate.trim(),
            transport = formatTransportDetails(transportDetails),
            extraCharge = extraCharge,
            roundOff = roundOffVal,
            isInterState = isInterState,
            bankName = if (payMode == "Bank / UPI" || (payMode == "Split" && splitBankVal > 0.005)) effSavedBank else ""
        )
    }

    val printingBank = remember(banks, firm.id) {
        val pid = AppPrefs.getPrintingBankId(context, firm.id)
        banks.find { it.id == pid }
    }

    val normalizedInvNo = invNo.trim()
    val isSupplierBill = AccountingEngine.isSupplierVoucherType(type)
    val effPrefixForSeq = remember(firmPrefixes, type, firm.invPrefix) {
        firmPrefixes.prefixFor(type).trim().ifBlank { if (type == "Sale") firm.invPrefix.trim() else "" }
    }
    val fyStartForSeq = remember(firm.id) {
        AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, firm.id))
    }
    val duplicateInvTxn = remember(normalizedInvNo, type, editingTxn?.id, txns, selectedParty?.id, selectedParty?.name) {
        if (normalizedInvNo.isBlank() || type !in INVOICE_VOUCHER_TYPES) null
        else AccountingEngine.findDuplicateInvoice(
            txns = txns,
            type = type,
            billNo = normalizedInvNo,
            partyId = selectedParty?.id ?: 0L,
            partyName = selectedParty?.name.orEmpty(),
            excludeTxnId = editingTxn?.id
        )
    }
    // Chronological sequence check strictly applies to Sale invoices only — Purchase / Purchase Return / Purchase Order are exempt.
    val saleSeqConflict = remember(normalizedInvNo, billDate, type, editingTxn?.id, txns, effPrefixForSeq, fyStartForSeq) {
        if (type != "Sale" || normalizedInvNo.isBlank()) null
        else AccountingEngine.checkSaleSequenceConflict(
            txns = txns,
            type = type,
            billNo = normalizedInvNo,
            billDate = billDate,
            prefix = effPrefixForSeq,
            fyStartDate = fyStartForSeq,
            excludeTxnId = editingTxn?.id
        )
    }

    fun commitSave(afterShareMode: String? = null, overrideInvNo: String? = null) {
        val txnToSave = buildCurrentTxnEntity(overrideInvNo)
        val p = selectedParty ?: return
        val bankSnap = printingBank
        val signSnap = includeBankSign
        val tplSnap = pdfTemplate
        val fitSnap = fitSinglePage
        val recTplSnap = if (editingTxn == null) recurringSourceTemplate else null
        val previewOnSnap = txnSettings.enableInvoicePreview
        val nonImpacting = type in listOf("Quotation", "Proforma Invoice", "Sale Order", "Purchase Order")
        val balDelta = if (nonImpacting) 0.0 else AccountingEngine.partyBalanceDelta(txnToSave)
        val updatedParty = if (nonImpacting) null else p.copy(bal = p.bal + balDelta, lastDate = billDate.ifBlank { today })
        val afterSaveConfirmed: (TxnEntity) -> Unit = { savedTxn ->
            if (recTplSnap != null) {
                onRecurringGenerated?.invoke(recTplSnap, savedTxn.date)
            }
            if (afterShareMode == null && previewOnSnap && savedTxn.type in INVOICE_VOUCHER_TYPES) {
                NativeExportUtils.shareOrPrintInvoice(context, firm, savedTxn, p, bankSnap, signSnap, tplSnap, fitSnap)
            }
            if (afterShareMode == "A4") {
                NativeExportUtils.generateInvoicePdf(context, firm, savedTxn, signSnap, p.shipAddr, tplSnap, bankSnap, fitSnap, p)
            } else if (afterShareMode == "80mm") {
                NativeExportUtils.generateThermalReceiptPdf(context, firm, savedTxn, bankSnap, p)
            }
        }
        if (onSaveWithCallback != null) {
            onSaveWithCallback(txnToSave, updatedParty, emptyList(), afterSaveConfirmed)
        } else {
            onSave(txnToSave, updatedParty, emptyList())
            afterSaveConfirmed(txnToSave)
        }
    }

    fun checkCreditGuardAndCommit(afterShareMode: String? = null, overrideInvNo: String? = null) {
        val guardMode = BillingPackPrefs.getCreditGuardMode(context)
        val maxOd = BillingPackPrefs.getMaxOverdueDays(context)
        val pGuard = selectedParty
        if (pGuard != null && type == "Sale" && balDue > 0.005) {
            val prevDueOnParty = if (editingTxn != null && editingTxn.type == "Sale" && editingTxn.partyId == pGuard.id) {
                editingTxn.balDue.coerceAtLeast(0.0)
            } else {
                0.0
            }
            val effectiveBal = pGuard.bal - prevDueOnParty
            val txnsForAging = if (editingTxn != null) txns.filterNot { it.id == editingTxn.id } else txns
            val oldestOdDays = if (maxOd > 0 && effectiveBal > 0.005) {
                AccountingEngine.computePendingBills(pGuard.id, true, txnsForAging, today).maxOfOrNull { it.ageDays } ?: 0L
            } else 0L
            val res = CreditGuardLogic.evaluate(
                mode = guardMode,
                voucherType = type,
                currentPartyBalance = effectiveBal,
                newBillDueAmount = balDue,
                partyCreditLimit = pGuard.creditLimit,
                oldestOverdueDays = oldestOdDays,
                maxOverdueDays = maxOd,
                hasOwnerPin = savedAppPin.isNotBlank()
            )
            if (res.action != CreditGuardAction.ALLOW) {
                pendingCreditGuard = res
                pendingCreditShareMode = afterShareMode
                return
            }
        }
        commitSave(afterShareMode, overrideInvNo)
    }

    fun triggerSave(afterShareMode: String? = null) {
        if (lines.isEmpty()) {
            Toast.makeText(context, "Kam se kam 1 item add karein", Toast.LENGTH_SHORT).show()
            return
        }
        if (selectedParty == null) {
            Toast.makeText(context, "Customer / Party select karein", Toast.LENGTH_SHORT).show()
            return
        }
        val needsInvoiceBank = (payMode == "Bank / UPI" && paidAmt > 0.005) || (payMode == "Split" && splitBankVal > 0.005)
        if (needsInvoiceBank && selectedBank == null && !origBankMissing) {
            Toast.makeText(context, "Bank / UPI ke liye pehle Bank Account add/select karein", Toast.LENGTH_SHORT).show()
            return
        }
        if (duplicateInvTxn != null) {
            pendingDupShareMode = afterShareMode
            showDupInvConfirm = true
            return
        }
        if (saleSeqConflict != null) {
            pendingSeqShareMode = afterShareMode
            showSeqWarnConfirm = true
            return
        }
        checkCreditGuardAndCommit(afterShareMode)
    }

    // FULL-SCREEN "Add Items to Sale" route inside InvoiceEntrySheet!
    if (showAddItemScreen) {
        AddItemToBillScreen(
            type = type,
            items = items,
            selectedParty = selectedParty,
            txns = txns,
            isGstInclDefault = isGstIncl,
            isWholesaleDefault = isWholesaleRate,
            existingLine = editingLineIndex?.let { lines.getOrNull(it) },
            onBack = { showAddItemScreen = false; editingLineIndex = null },
            onCommitLine = { newLine, addAnother ->
                val idx = editingLineIndex
                if (idx != null && idx in lines.indices) {
                    lines[idx] = newLine
                } else {
                    lines.add(newLine)
                }
                if (!addAnother) {
                    showAddItemScreen = false
                    editingLineIndex = null
                } else {
                    editingLineIndex = null
                    Toast.makeText(context, "Item added! Agla item dal sakte hain", Toast.LENGTH_SHORT).show()
                }
            }
        )
        return
    }

    val creditExceeded = selectedParty?.let { sp -> sp.creditLimit > 0 && type == "Sale" && (sp.bal + balDue) > sp.creditLimit } == true
    val titleText = when (type) {
        "Quotation" -> "Estimate / Quotation"
        "Sale Order", "Purchase Order", "Delivery Challan" -> type
        else -> type
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                    navigationIcon = {
                        IconButton(onClick = {
                            if (!isViewMode && genSettings.warnUnsavedChanges && lines.isNotEmpty()) showUnsavedDialog = true
                            else onBack()
                        }) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) }
                    },
                    title = { Text(titleText, fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    if (isViewMode && editingTxn != null) {
                        IconButton(onClick = {
                            if (txnSettings.shareTxnAs == "Ask Every Time") showAskShareChooser = true
                            else NativeExportUtils.shareOrPrintInvoice(context, firm, buildCurrentTxnEntity(), selectedParty, printingBank, includeBankSign, pdfTemplate, fitSinglePage)
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share", tint = TextDark)
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More", tint = TextDark)
                            }
                            DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                if (WhatsAppPrefs.isEnabled(context)) {
                                    DropdownMenuItem(
                                        text = { Text("WhatsApp Message Template") },
                                        leadingIcon = { Icon(Icons.Default.Chat, null, tint = SuccessGreen) },
                                        onClick = {
                                            showMoreMenu = false
                                            showWaInvoiceSheet = true
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Share A4 Invoice PDF") },
                                    leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = BrandBlue) },
                                    onClick = {
                                        showMoreMenu = false
                                        NativeExportUtils.generateInvoicePdf(context, firm, buildCurrentTxnEntity(), includeBankSign, selectedParty?.shipAddr ?: "", pdfTemplate, printingBank, fitSinglePage, selectedParty)
                                    }
                                )
                                if (ThermalPrintPrefs.isFeatureEnabled(context) && ThermalPrintPrefs.getSavedAddress(context).isNotBlank()) {
                                    DropdownMenuItem(
                                        text = { Text("Direct Print (Bluetooth)") },
                                        leadingIcon = { Icon(Icons.Default.Bluetooth, null, tint = BrandBlue) },
                                        onClick = {
                                            showMoreMenu = false
                                            val snapTxn = buildCurrentTxnEntity()
                                            iesScope.launch {
                                                val res = withContext(Dispatchers.IO) {
                                                    EscPosBluetoothPrinter.printTxn(context, firm, snapTxn, selectedParty, printingBank)
                                                }
                                                when (res) {
                                                    is ThermalPrintResult.Success -> Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                                                    is ThermalPrintResult.Failure -> Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Print / Share 80mm Thermal") },
                                    leadingIcon = { Icon(Icons.Default.Print, null, tint = SuccessGreen) },
                                    onClick = {
                                        showMoreMenu = false
                                        NativeExportUtils.generateThermalReceiptPdf(context, firm, buildCurrentTxnEntity(), printingBank, selectedParty)
                                    }
                                )
                                if (onConvertTxn != null && type in listOf("Delivery Challan", "Quotation", "Proforma Invoice", "Sale Order")) {
                                    val convRef = AccountingEngine.parseConvertedToRef(editingTxn.note)
                                    DropdownMenuItem(
                                        text = { Text(if (convRef != null) "Convert Again (Already → $convRef)" else "Convert to Sale Invoice") },
                                        leadingIcon = { Icon(Icons.Default.SwapHoriz, null, tint = SuccessGreen) },
                                        onClick = { showMoreMenu = false; onConvertTxn(editingTxn, "Sale") }
                                    )
                                }
                                if (onConvertTxn != null && type == "Purchase Order") {
                                    DropdownMenuItem(
                                        text = { Text("Convert to Purchase Bill") },
                                        leadingIcon = { Icon(Icons.Default.SwapHoriz, null, tint = BrandBlue) },
                                        onClick = { showMoreMenu = false; onConvertTxn(editingTxn, "Purchase") }
                                    )
                                }
                                if (BillingPackPrefs.isRecurringEnabled(context) && type in setOf("Sale", "Purchase", "Proforma Invoice", "Quotation")) {
                                    DropdownMenuItem(
                                        text = { Text("Make Recurring / Repeat Bill") },
                                        leadingIcon = { Icon(Icons.Default.Repeat, null, tint = BrandBlue) },
                                        onClick = { showMoreMenu = false; showMakeRecurringDialog = true }
                                    )
                                }
                                if (gstActive && GstPortalPrefs.isEnabled(context) && type in setOf("Sale", "Delivery Challan", "Purchase")) {
                                    DropdownMenuItem(
                                        text = { Text("Export e-Way Bill JSON") },
                                        leadingIcon = { Icon(Icons.Default.LocalShipping, null, tint = BrandBlue) },
                                        onClick = {
                                            showMoreMenu = false
                                            GstPortalExporter.exportSingleEwayJson(context, firm, selectedParty, items, buildCurrentTxnEntity())
                                        }
                                    )
                                }
                                if (gstActive && GstPortalPrefs.isEnabled(context) && type in setOf("Sale", "Sale Return")) {
                                    DropdownMenuItem(
                                        text = { Text("Export e-Invoice JSON (B2B)") },
                                        leadingIcon = { Icon(Icons.Default.Code, null, tint = BrandBlue) },
                                        onClick = {
                                            showMoreMenu = false
                                            GstPortalExporter.exportSingleEInvoiceJson(context, firm, selectedParty, items, buildCurrentTxnEntity())
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("PDF Template & Settings") },
                                    leadingIcon = { Icon(Icons.Default.Settings, null, tint = TextMuted) },
                                    onClick = { showMoreMenu = false; showSettingsDialog = true }
                                )
                            }
                        }
                    } else {
                        IconButton(onClick = { showSettingsDialog = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Bill Settings", tint = TextDark)
                        }
                    }
                }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        bottomBar = {
            Surface(color = CardWhite, shadowElevation = 10.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    if (isViewMode) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (!lockDelete) OutlinedButton(
                                onClick = { if (txnSettings.passcodeForEditDelete && savedAppPin.isNotBlank()) showPinGuardFor = "delete" else confirmDelete = true },
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = SaleRedLight, contentColor = SaleRed),
                                border = BorderStroke(1.dp, SaleRed.copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("Delete", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                            Button(
                                onClick = { if (txnSettings.passcodeForEditDelete && savedAppPin.isNotBlank()) showPinGuardFor = "edit" else isViewMode = false },
                                colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) { Text("Edit", fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!(lockDelete && editingTxn != null)) OutlinedButton(
                                onClick = { if (editingTxn != null) confirmDelete = true else onBack() },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (editingTxn != null) SaleRedLight else SurfaceTonal,
                                    contentColor = if (editingTxn != null) SaleRed else TextDark
                                ),
                                border = BorderStroke(1.dp, if (editingTxn != null) SaleRed.copy(alpha = 0.3f) else BorderSubtle),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text(if (editingTxn != null) "Delete" else "Cancel", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            Button(
                                onClick = { triggerSave(null) },
                                colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1.2f).height(48.dp)
                            ) {
                                Text("Save", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            Box {
                                Surface(
                                    color = primarySoft,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.22f)),
                                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clickable { showMoreMenu = true }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "Save Options", tint = primaryTone)
                                    }
                                }
                                DropdownMenu(expanded = showMoreMenu, onDismissRequest = { showMoreMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Save & Share A4 PDF") },
                                        leadingIcon = { Icon(Icons.Default.PictureAsPdf, null, tint = BrandBlue) },
                                        onClick = { showMoreMenu = false; triggerSave("A4") }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Save & Thermal 80mm") },
                                        leadingIcon = { Icon(Icons.Default.Print, null, tint = SuccessGreen) },
                                        onClick = { showMoreMenu = false; triggerSave("80mm") }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Bill & PDF Settings") },
                                        leadingIcon = { Icon(Icons.Default.Settings, null, tint = TextMuted) },
                                        onClick = { showMoreMenu = false; showSettingsDialog = true }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).imePadding().fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // 1. Invoice No. | Date Header Card
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (txnSettings.showInvoiceNumber) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Invoice No.", fontSize = 11.sp, color = TextMuted)
                                    if (isViewMode) {
                                        Text(invNo.ifBlank { "-" }, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    } else {
                                        androidx.compose.foundation.text.BasicTextField(
                                            value = invNo,
                                            onValueChange = { invNo = it },
                                            singleLine = true,
                                            textStyle = androidx.compose.ui.text.TextStyle(color = TextDark, fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                                Box(modifier = Modifier.width(1.dp).height(34.dp).background(Color(0xFFE2E8F0)))
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 14.dp)
                                    .clickable(enabled = !isViewMode) {
                                        showAndroidDatePicker(context, billDate) { picked -> billDate = picked }
                                    }
                            ) {
                                Text("Date", fontSize = 11.sp, color = TextMuted)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(formatDisplayDateSlash(billDate), fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    if (!isViewMode) {
                                        Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        if (!isViewMode) {
                            duplicateInvTxn?.let { dup ->
                                Surface(
                                    color = Color(0xFFFEF3C7),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp)
                                ) {
                                    Text(
                                        if (isSupplierBill) {
                                            "Is supplier (${dup.partyName.ifBlank { "-" }}) ka $type No. \"$normalizedInvNo\" pehle se saved hai (${formatDisplayDateSlash(dup.date)})."
                                        } else {
                                            "Duplicate $type No. \"$normalizedInvNo\" pehle se saved hai (${dup.partyName.ifBlank { dup.date }})."
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF92400E),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            if (duplicateInvTxn == null) {
                                saleSeqConflict?.let { sc ->
                                    Surface(
                                        color = Color(0xFFFEF3C7),
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.6f)),
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp)
                                    ) {
                                        Text(
                                            sc.message,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFF92400E),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. Party Balance + Customer Name * + E-Way Bill No.
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        selectedParty?.let { p ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${stateOfSupply.ifBlank { p.state }.substringAfter("-", p.state)} • ${if (isInterState) "IGST" else "CGST+SGST"}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isInterState) BrandBlue else SuccessGreen,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "Party Balance: ",
                                        fontSize = 11.5.sp,
                                        color = TextMuted
                                    )
                                    Text(
                                        "₹%.0f".format(kotlin.math.abs(p.bal)),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (p.bal >= 0) SuccessGreen else WarningOrange
                                    )
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedTextField(
                                    value = selectedParty?.name?.uppercase(Locale.US) ?: "Select Party",
                                    onValueChange = {},
                                    readOnly = true,
                                    singleLine = true,
                                    label = { Text(if (type.startsWith("Purchase")) "Supplier Name *" else "Customer Name *") },
                                    trailingIcon = {
                                        if (!isViewMode) {
                                            Icon(Icons.Default.Search, contentDescription = "Search Party", tint = BrandBlue, modifier = Modifier.size(19.dp))
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (!isViewMode) {
                                    Spacer(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .clickable { showPartyPicker = true }
                                    )
                                }
                            }
                            if (!isViewMode) {
                                Surface(
                                    color = primarySoft,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.2f)),
                                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clickable { showQuickPartyDialog = true }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.PersonAdd, contentDescription = "Add Party", tint = primaryTone, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }

                        if (creditExceeded && !isViewMode) {
                            Surface(color = SaleRedLight, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, SaleRed.copy(alpha = 0.3f)), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    selectedParty?.let { sp -> "Credit Limit Alert: New balance ₹%.0f exceeds limit ₹%.0f!".format(sp.bal + balDue, sp.creditLimit) } ?: "",
                                    color = SaleRed,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }

                        if (txnSettings.billingNameOfParties) {
                            OutlinedTextField(value = billingName, onValueChange = { if (!isViewMode) billingName = it }, readOnly = isViewMode, label = { Text("Billing Name (Optional Override)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        if (txnSettings.poDetailsOfCustomer) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(value = poNumber, onValueChange = { if (!isViewMode) poNumber = it }, readOnly = isViewMode, label = { Text("Buyer PO No.") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = poDate, onValueChange = { if (!isViewMode) poDate = it }, readOnly = isViewMode, label = { Text("PO Date") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                        }
                        if (gstActive && txnSettings.ewayBillNoEnabled) {
                            OutlinedTextField(value = ewayBillNo, onValueChange = { if (!isViewMode) ewayBillNo = it }, readOnly = isViewMode, label = { Text("E-Way Bill No.") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                        if (txnSettings.addTimeOnTransactions && txnTime.isNotBlank()) {
                            Text("Time: $txnTime", fontSize = 11.sp, color = TextMuted)
                        }
                        if (gstActive && txnSettings.reverseCharge) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(enabled = !isViewMode) { reverseCharge = !reverseCharge }) {
                                Checkbox(checked = reverseCharge, onCheckedChange = { if (!isViewMode) reverseCharge = it }, enabled = !isViewMode)
                                Text("Reverse Charge Applicable (RCM)", fontSize = 12.sp, color = TextDark)
                            }
                        }
                        if (txnSettings.additionalFieldsEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(value = addField1, onValueChange = { if (!isViewMode) addField1 = it }, readOnly = isViewMode, label = { Text(txnSettings.additionalField1Label.ifBlank { "Field 1" }) }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = addField2, onValueChange = { if (!isViewMode) addField2 = it }, readOnly = isViewMode, label = { Text(txnSettings.additionalField2Label.ifBlank { "Field 2" }) }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // 3. Executive "Billed Items | Rate incl. tax v" Banner + Item Cards + "+ Add Items" Button
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Tonal Executive Banner
                        Surface(
                            color = primarySoft,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.22f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable { billedItemsExpanded = !billedItemsExpanded }
                                ) {
                                    Box(
                                        modifier = Modifier.size(22.dp).clip(CircleShape).background(primaryTone),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            if (billedItemsExpanded) Icons.Default.ExpandMore else Icons.Default.ChevronRight,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "Billed Items${if (lines.isNotEmpty()) " (${lines.size})" else ""}",
                                        color = primaryTone,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.5.sp
                                    )
                                }

                                if (txnSettings.allowInclusiveTaxToggle) Box {
                                    Surface(
                                        color = CardWhite,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                                        modifier = Modifier.clickable(enabled = !isViewMode) { taxDropdownExpanded = true }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                if (isGstIncl) "Rate incl. tax" else "Rate excl. tax",
                                                color = primaryTone,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (!isViewMode) {
                                                Icon(Icons.Default.ArrowDropDown, null, tint = primaryTone, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = taxDropdownExpanded,
                                        onDismissRequest = { taxDropdownExpanded = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Rate incl. tax (With GST)") },
                                            onClick = {
                                                isGstIncl = true
                                                taxDropdownExpanded = false
                                                val itCfg = AppPrefs.getItemSettings(context); lines.indices.forEach { i -> val mrp = AppPrefs.getItemMeta(context, lines[i].itemId).mrp; lines[i] = recalculateLineForTaxMode(lines[i], true, mrp, itCfg.calculateTaxOnMrp) }
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Rate excl. tax (Without GST)") },
                                            onClick = {
                                                isGstIncl = false
                                                taxDropdownExpanded = false
                                                val itCfg = AppPrefs.getItemSettings(context); lines.indices.forEach { i -> val mrp = AppPrefs.getItemMeta(context, lines[i].itemId).mrp; lines[i] = recalculateLineForTaxMode(lines[i], false, mrp, itCfg.calculateTaxOnMrp) }
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Item Cards
                        AnimatedVisibility(visible = billedItemsExpanded) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (lines.isEmpty()) {
                                    Surface(color = BgLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        Box(modifier = Modifier.padding(18.dp), contentAlignment = Alignment.Center) {
                                            Text("Abhi koi item add nahi hai — niche '+ Add Items' dabayein", fontSize = 12.sp, color = TextMuted)
                                        }
                                    }
                                } else {
                                    lines.forEachIndexed { idx, l ->
                                        val unitTaxableRate = if (l.qty > 0.0) l.taxable / l.qty else l.rate
                                        val taxTag = if (isInterState) "IGST@${AccountingEngine.formatGstPct(l.gst)}" else "CGST+SGST@${AccountingEngine.formatGstPct(l.gst)}"
                                        Surface(
                                            color = Color(0xFFF8FAFC),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                                            modifier = Modifier.fillMaxWidth().clickable(enabled = !isViewMode) {
                                                editingLineIndex = idx
                                                showAddItemScreen = true
                                            }
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Row(modifier = Modifier.weight(1f).padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                        Surface(color = CardWhite, shape = RoundedCornerShape(4.dp), border = BorderStroke(1.dp, Color(0xFFE2E8F0))) {
                                                            Text(
                                                                "#${idx + 1}",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = TextDark,
                                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                            )
                                                        }
                                                        Spacer(Modifier.width(8.dp))
                                                        Text(
                                                            l.name.uppercase(),
                                                            fontSize = 13.5.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = TextDark,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(
                                                            "₹ %s".format(fmtCleanNum(l.total)),
                                                            fontSize = 14.5.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = TextDark,
                                                            maxLines = 1,
                                                            softWrap = false
                                                        )
                                                        if (!isViewMode) {
                                                            IconButton(modifier = Modifier.size(40.dp), onClick = { lines.removeAt(idx) }) {
                                                                Icon(Icons.Default.Delete, contentDescription = "Remove", tint = SaleRed, modifier = Modifier.size(16.dp))
                                                            }
                                                        }
                                                    }
                                                }

                                                // Show multi-selected sizes / description cleanly right under title!
                                                if (!l.description.isNullOrBlank()) {
                                                    Text(
                                                        l.description,
                                                        fontSize = 11.5.sp,
                                                        fontStyle = FontStyle.Italic,
                                                        color = BrandBlue,
                                                        lineHeight = 15.sp
                                                    )
                                                }
                                                if (l.freeQty > 0.0 || !l.countVal.isNullOrBlank()) {
                                                    Text(buildString {
                                                        if (l.freeQty > 0.0) append("Free Qty: ${fmtCleanNum(l.freeQty)} ${l.unit}${if (!l.freeVariantName.isNullOrBlank()) " (${l.freeVariantName})" else ""}")
                                                        if (l.freeQty > 0.0 && !l.countVal.isNullOrBlank()) append(" • ")
                                                        if (!l.countVal.isNullOrBlank()) append("${txnSettings.countLabel.ifBlank { "Count" }}: ${l.countVal}")
                                                    }, fontSize = 10.5.sp, color = SuccessGreen, fontWeight = FontWeight.Medium)
                                                }
                                                if (!l.batchNo.isNullOrBlank() || !l.mfgDate.isNullOrBlank()) {
                                                    Text(
                                                        buildString {
                                                            if (!l.batchNo.isNullOrBlank()) append("Batch: ${l.batchNo}")
                                                            if (!l.batchNo.isNullOrBlank() && !l.mfgDate.isNullOrBlank()) append(" • ")
                                                            if (!l.mfgDate.isNullOrBlank()) append("Mfg: ${l.mfgDate}")
                                                        },
                                                        fontSize = 10.5.sp,
                                                        color = TextMuted
                                                    )
                                                }

                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("Item Subtotal", fontSize = 12.sp, color = TextMuted)
                                                    Text(
                                                        "${fmtQtyNum(l.qty)} ${l.unit} x %.2f = ₹ %.2f".format(unitTaxableRate, l.taxable),
                                                        fontSize = 12.sp,
                                                        color = TextDark
                                                    )
                                                }
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("Discount (%): ${fmtCleanNum(l.discountPct)}", fontSize = 12.sp, color = WarningOrange)
                                                    Text("₹ ${fmtCleanNum(l.discountAmt)}", fontSize = 12.sp, color = WarningOrange)
                                                }
                                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text("Tax $taxTag: ${fmtCleanNum(l.gst)}%", fontSize = 12.sp, color = TextMuted)
                                                    Text("₹ %.2f".format(l.tax), fontSize = 12.sp, color = TextDark)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Full-Width Outlined "+ Add Items" Button
                        if (!isViewMode) {
                            OutlinedButton(
                                onClick = { editingLineIndex = null; showAddItemScreen = true },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                                border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Box(
                                    modifier = Modifier.size(20.dp).clip(CircleShape).background(primaryTone),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Add, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text("Add Items", color = primaryTone, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                    }
                }
            }

            if (!hideProfit && txnSettings.showProfitWhileMakingSale && type == "Sale" && lines.isNotEmpty()) {
                item {
                    val estProfit = lines.sumOf { l ->
                        val cost = items.find { it.id == l.itemId }?.purchRate ?: 0.0
                        val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                        l.taxable - (cost * qBase)
                    } - billDiscAmtVal
                    Surface(color = if (estProfit >= 0.0) SuccessLight else SaleRedLight, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, (if (estProfit >= 0.0) SuccessGreen else SaleRed).copy(alpha = 0.3f)), modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Est. Profit on this Sale", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = if (estProfit >= 0.0) SuccessGreen else SaleRed)
                            Text("₹ %.2f".format(estProfit), fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold, color = if (estProfit >= 0.0) SuccessGreen else SaleRed)
                        }
                    }
                }
            }

            // 4. Discount & Charges + Total Amount + Received + Balance Due Card
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (!isViewMode) {
                                val hasTransInfo = formatTransportDetails(transportDetails).isNotBlank()
                                val hasDueOrNote = dueDate.isNotBlank() || userNote.isNotBlank()
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (txnSettings.transactionWiseDiscount) {
                                        val activeDisc = showDiscSection || billDiscAmtVal > 0.0
                                        FilterChip(
                                            selected = activeDisc,
                                            onClick = { showDiscSection = !activeDisc },
                                            label = { Text(if (activeDisc) "Discount" else "+ Discount", fontSize = 11.5.sp) },
                                            leadingIcon = if (activeDisc) {
                                                { Icon(Icons.Default.Check, null, modifier = Modifier.size(14.dp)) }
                                            } else null
                                        )
                                    }
                                    if (txnSettings.additionalChargesEnabled) {
                                        val activeChg = showChargesSection || extraCharge != 0.0
                                        FilterChip(
                                            selected = activeChg,
                                            onClick = { showChargesSection = !activeChg },
                                            label = { Text(if (activeChg) "Charges" else "+ Charges", fontSize = 11.5.sp) },
                                            leadingIcon = if (activeChg) {
                                                { Icon(Icons.Default.Check, null, modifier = Modifier.size(14.dp)) }
                                            } else null
                                        )
                                    }
                                    if (txnSettings.transportationDetailsEnabled) {
                                        FilterChip(
                                            selected = hasTransInfo,
                                            onClick = { showTransportSheet = true },
                                            label = { Text(if (hasTransInfo) "Transport" else "+ Transport", fontSize = 11.5.sp) },
                                            leadingIcon = if (hasTransInfo) {
                                                { Icon(Icons.Default.Check, null, modifier = Modifier.size(14.dp)) }
                                            } else null
                                        )
                                    }
                                    val activeMeta = showExtraMetaCard || hasDueOrNote
                                    FilterChip(
                                        selected = activeMeta,
                                        onClick = { showExtraMetaCard = !activeMeta },
                                        label = { Text(if (activeMeta) "Due / Note" else "+ Due / Note", fontSize = 11.5.sp) },
                                        leadingIcon = if (activeMeta) {
                                            { Icon(Icons.Default.Check, null, modifier = Modifier.size(14.dp)) }
                                        } else null
                                    )
                                    if (photoAttachEnabled || attachedFiles.isNotEmpty()) {
                                        val activeAtt = showAttachmentsCard || attachedFiles.isNotEmpty()
                                        FilterChip(
                                            selected = activeAtt,
                                            onClick = { showAttachmentsCard = !activeAtt },
                                            label = {
                                                Text(
                                                    if (attachedFiles.isNotEmpty()) "Photos (${attachedFiles.size})" else if (activeAtt) "Photo" else "+ Photo",
                                                    fontSize = 11.5.sp
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    if (attachedFiles.isNotEmpty()) Icons.Default.Check else Icons.Default.CameraAlt,
                                                    null,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }

                            // Discount % <-> ₹ two-way synced row
                            if ((txnSettings.transactionWiseDiscount && showDiscSection) || billDiscAmtVal > 0.0) Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Discount", fontSize = 13.5.sp, color = TextDark, modifier = Modifier.width(66.dp))
                                // % input box
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.8f)),
                                    color = CardWhite,
                                    modifier = Modifier.weight(1f).height(42.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
                                        Box(modifier = Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterEnd) {
                                            androidx.compose.foundation.text.BasicTextField(
                                                value = billDiscPctText,
                                                onValueChange = { txt ->
                                                    if (!isViewMode) {
                                                        val clean = cleanNumericTyping(billDiscPctText, txt)
                                                        billDiscPctText = clean
                                                        val pct = (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0).coerceIn(0.0, 100.0)
                                                        billDiscAmtText = if (pct > 0.0) fmtCleanNum(itemsTotal * pct / 100.0) else ""
                                                    }
                                                },
                                                readOnly = isViewMode,
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                textStyle = androidx.compose.ui.text.TextStyle(color = TextDark, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                                decorationBox = { inner ->
                                                    if (billDiscPctText.isEmpty()) Text("0", color = TextMuted, fontSize = 13.sp)
                                                    inner()
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                        Box(
                                            modifier = Modifier.fillMaxHeight().background(Color(0xFFFFF7ED)).padding(horizontal = 10.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("%", color = WarningOrange, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        }
                                    }
                                }
                                // ₹ input box
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                                    color = CardWhite,
                                    modifier = Modifier.weight(1f).height(42.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
                                        Box(
                                            modifier = Modifier.fillMaxHeight().background(Color(0xFFF1F5F9)).padding(horizontal = 10.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("₹", color = TextMuted, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        }
                                        Box(modifier = Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterEnd) {
                                            androidx.compose.foundation.text.BasicTextField(
                                                value = billDiscAmtText,
                                                onValueChange = { txt ->
                                                    if (!isViewMode) {
                                                        val clean = cleanNumericTyping(billDiscAmtText, txt)
                                                        billDiscAmtText = clean
                                                        val amt = (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0).coerceAtLeast(0.0)
                                                        billDiscPctText = if (amt > 0.0 && itemsTotal > 0) "%.1f".format(Locale.US, (amt / itemsTotal * 100.0).coerceAtMost(100.0)) else ""
                                                    }
                                                },
                                                readOnly = isViewMode,
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                textStyle = androidx.compose.ui.text.TextStyle(color = TextDark, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                                decorationBox = { inner ->
                                                    if (billDiscAmtText.isEmpty()) Text("0.0", color = TextMuted, fontSize = 13.sp)
                                                    inner()
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                }
                            }

                            if (txnSettings.transactionWiseTax) {
                                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Extra Bill Tax (%)", fontSize = 13.sp, color = TextDark)
                                    OutlinedTextField(value = billTaxPctText, onValueChange = { if (!isViewMode) billTaxPctText = cleanNumericTyping(billTaxPctText, it) }, readOnly = isViewMode, singleLine = true, placeholder = { Text("0%", fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(120.dp))
                                }
                                val gstLinesCount = lines.count { it.gst > 0.005 }
                                if (billTaxPctVal > 0.0 && gstLinesCount > 0) {
                                    Surface(
                                        color = Color(0xFFFEF3C7),
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.6f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            "Note: Extra Bill Tax (${fmtCleanNum(billTaxPctVal)}%) taxable value (₹%.2f) par lag raha hai — $gstLinesCount item par pehle se GST laga hai, double tax check kar lein.".format(Locale.US, netTaxableForBillTax),
                                            fontSize = 11.sp,
                                            color = Color(0xFF92400E),
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                            if ((taxCfg.tcsEnabled && tcsTdsEligibleType && !isViewMode) || tcsAmtVal > 0.0) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("TCS (+₹ %.2f)".format(tcsAmtVal), fontSize = 13.sp, color = TextDark)
                                        OutlinedTextField(value = tcsPctText, onValueChange = { if (!isViewMode) tcsPctText = cleanNumericTyping(tcsPctText, it) }, readOnly = isViewMode, singleLine = true, placeholder = { Text("%", fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(105.dp))
                                    }
                                    Text("On bill value (incl. GST, charges & bill discount)", fontSize = 10.sp, color = TextMuted)
                                }
                            }
                            if ((taxCfg.tdsEnabled && tcsTdsEligibleType && !isViewMode) || tdsAmtVal > 0.0) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("TDS (-₹ %.2f)".format(tdsAmtVal), fontSize = 13.sp, color = WarningOrange)
                                        OutlinedTextField(value = tdsPctText, onValueChange = { if (!isViewMode) tdsPctText = cleanNumericTyping(tdsPctText, it) }, readOnly = isViewMode, singleLine = true, placeholder = { Text("%", fontSize = 12.sp) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.width(105.dp))
                                    }
                                    Text("On bill value (incl. GST, charges & bill discount)", fontSize = 10.sp, color = TextMuted)
                                }
                            }
                            if ((txnSettings.additionalChargesEnabled && !isViewMode && showChargesSection) || extraCharge != 0.0 || itemizedCharges.isNotEmpty()) {
                                ExtraChargesSectionCard(
                                    charges = itemizedCharges,
                                    isViewMode = isViewMode,
                                    gstActive = gstActive,
                                    onChargesChanged = { nextList ->
                                        itemizedCharges = nextList
                                        if (nextList.isNotEmpty()) extraChargeText = ""
                                    }
                                )
                                if (itemizedCharges.isEmpty()) {
                                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(txnSettings.additionalChargeLabel.ifBlank { "Legacy Charge" }, fontSize = 12.sp, color = TextMuted)
                                        OutlinedTextField(
                                            value = extraChargeText,
                                            onValueChange = { if (!isViewMode) extraChargeText = cleanNumericTyping(extraChargeText, it) },
                                            readOnly = isViewMode,
                                            singleLine = true,
                                            placeholder = { Text("0.0", fontSize = 12.sp) },
                                            leadingIcon = { Text("₹", color = TextMuted, fontSize = 12.sp) },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.width(136.dp)
                                        )
                                    }
                                }
                            }

                            // Round Off checkbox + ₹ value
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(enabled = !isViewMode) { autoRoundOff = !autoRoundOff }
                                ) {
                                    Checkbox(
                                        checked = autoRoundOff,
                                        onCheckedChange = { if (!isViewMode) autoRoundOff = it },
                                        enabled = !isViewMode
                                    )
                                    Text("Round Off", fontSize = 13.5.sp, color = TextDark)
                                }
                                Text(
                                    "₹ %.2f".format(roundOffVal),
                                    fontSize = 13.5.sp,
                                    color = TextDark,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        // Highlighted Total Amount + Received + Balance Due strip
                        HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(SurfaceTonal)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Total Amount", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                                Text("₹ %.2f".format(roundedTotal), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = TextDark)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(enabled = !isViewMode) {
                                        receivedChecked = !receivedChecked
                                        if (payMode == "Split") {
                                            if (receivedChecked) {
                                                splitCashText = fmtCleanNum(roundedTotal)
                                                splitBankText = ""
                                                paidText = fmtCleanNum(roundedTotal)
                                            } else {
                                                splitCashText = ""
                                                splitBankText = ""
                                                paidText = ""
                                            }
                                        } else {
                                            paidText = if (receivedChecked) fmtCleanNum(roundedTotal) else ""
                                        }
                                    }
                                ) {
                                    Checkbox(
                                        checked = receivedChecked,
                                        onCheckedChange = { checked ->
                                            if (!isViewMode) {
                                                receivedChecked = checked
                                                if (payMode == "Split") {
                                                    if (checked) {
                                                        splitCashText = fmtCleanNum(roundedTotal)
                                                        splitBankText = ""
                                                        paidText = fmtCleanNum(roundedTotal)
                                                    } else {
                                                        splitCashText = ""
                                                        splitBankText = ""
                                                        paidText = ""
                                                    }
                                                } else {
                                                    paidText = if (checked) fmtCleanNum(roundedTotal) else ""
                                                }
                                            }
                                        },
                                        enabled = !isViewMode
                                    )
                                    Text(when (type) { "Sale Return" -> "Refund Paid"; "Purchase Return" -> "Refund Recv"; "Purchase" -> "Paid"; else -> "Received" }, fontSize = 14.sp, color = TextDark)
                                }
                                OutlinedTextField(
                                    value = paidText,
                                    onValueChange = { txt ->
                                        if (!isViewMode) {
                                            val clean = cleanNumericTyping(paidText, txt)
                                            paidText = clean
                                            receivedChecked = (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0) > 0.0
                                        }
                                    },
                                    readOnly = isViewMode || payMode == "Split",
                                    singleLine = true,
                                    placeholder = { Text("0.0", color = TextMuted, fontSize = 13.sp) },
                                    leadingIcon = { Text("₹", color = TextMuted, fontSize = 13.sp) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.width(140.dp)
                                )
                            }
                            Surface(
                                color = if (balDue > 0.005) WarningLight else SuccessLight,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, (if (balDue > 0.005) WarningOrange else SuccessGreen).copy(alpha = 0.3f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Balance Due", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = if (balDue > 0.005) WarningOrange else SuccessGreen)
                                    Text("₹ %.2f".format(balDue), fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = if (balDue > 0.005) WarningOrange else SuccessGreen)
                                }
                            }
                        }
                    }
                }
            }

            // 5. Payment Type, No. of copies, State of Supply, Transportation Details
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Payment Type Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Payment Type", fontSize = 13.5.sp, color = TextMuted)
                            Box {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(enabled = !isViewMode) { payModeExpanded = true }.padding(vertical = 4.dp)
                                ) {
                                    Icon(
                                        when (payMode) {
                                            "Bank / UPI" -> Icons.Default.AccountBalance
                                            "Cheque" -> Icons.Default.CreditCard
                                            else -> Icons.Default.Payments
                                        },
                                        null,
                                        tint = SuccessGreen,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(payMode, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = TextDark)
                                    if (!isViewMode) Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted)
                                }
                                DropdownMenu(expanded = payModeExpanded, onDismissRequest = { payModeExpanded = false }) {
                                    listOf("Cash", "Bank / UPI", "Split", "Cheque").forEach { m ->
                                        DropdownMenuItem(
                                            text = { Text(if (m == "Split") "Split (Cash + Bank/UPI)" else m) },
                                            onClick = {
                                                if (m == "Split" && payMode != "Split" && splitCashText.isBlank() && splitBankText.isBlank()) {
                                                    val curPaid = AccountingEngine.parseFiniteDoubleOrNull(paidText) ?: 0.0
                                                    if (curPaid > 0.0) {
                                                        if (payMode == "Bank / UPI") splitBankText = fmtCleanNum(curPaid)
                                                        else splitCashText = fmtCleanNum(curPaid)
                                                    }
                                                }
                                                payMode = m
                                                payModeExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        if (payMode == "Split") {
                            Surface(
                                color = SurfaceTonal,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("Split Payment Breakdown", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                        if (!isViewMode && roundedTotal > 0.0) {
                                            Text(
                                                "Fill Rest in Bank",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = SuccessGreen,
                                                modifier = Modifier.clickable {
                                                    val rem = AccountingEngine.round2((roundedTotal - splitCashVal).coerceAtLeast(0.0))
                                                    splitBankText = if (rem > 0.0) fmtCleanNum(rem) else ""
                                                    val nextPaid = AccountingEngine.round2(splitCashVal + rem)
                                                    paidText = if (nextPaid > 0.0) fmtCleanNum(nextPaid) else ""
                                                    receivedChecked = nextPaid > 0.0
                                                }
                                            )
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        OutlinedTextField(
                                            value = splitCashText,
                                            onValueChange = { raw ->
                                                if (!isViewMode) {
                                                    val clean = cleanNumericTyping(splitCashText, raw)
                                                    splitCashText = clean
                                                    val tot = (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0) + splitBankVal
                                                    paidText = if (tot > 0.0) fmtCleanNum(tot) else ""
                                                    receivedChecked = tot > 0.0
                                                }
                                            },
                                            readOnly = isViewMode,
                                            singleLine = true,
                                            label = { Text("Cash (₹)") },
                                            placeholder = { Text("0") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                        OutlinedTextField(
                                            value = splitBankText,
                                            onValueChange = { raw ->
                                                if (!isViewMode) {
                                                    val clean = cleanNumericTyping(splitBankText, raw)
                                                    splitBankText = clean
                                                    val tot = splitCashVal + (AccountingEngine.parseFiniteDoubleOrNull(clean) ?: 0.0)
                                                    paidText = if (tot > 0.0) fmtCleanNum(tot) else ""
                                                    receivedChecked = tot > 0.0
                                                }
                                            },
                                            readOnly = isViewMode,
                                            singleLine = true,
                                            label = { Text("Bank / UPI (₹)") },
                                            placeholder = { Text("0") },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Text(
                                        "Total Paid: ₹ %.2f  (Cash ₹ %.2f + Bank ₹ %.2f)".format(Locale.US, splitCashVal + splitBankVal, splitCashVal, splitBankVal),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextMuted
                                    )
                                }
                            }
                        }

                        if ((payMode == "Bank / UPI" || payMode == "Split") && banks.isNotEmpty()) {
                            ExposedDropdownMenuBox(
                                expanded = !isViewMode && bankExpanded,
                                onExpandedChange = { if (!isViewMode) bankExpanded = !bankExpanded }
                            ) {
                                OutlinedTextField(
                                    value = selectedBank?.name ?: "Select Bank",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Deposit / Paid Bank Account") },
                                    trailingIcon = { if (!isViewMode) ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExpanded) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth()
                                )
                                ExposedDropdownMenu(expanded = !isViewMode && bankExpanded, onDismissRequest = { bankExpanded = false }) {
                                    banks.forEach { b ->
                                        DropdownMenuItem(text = { Text(b.name) }, onClick = { selectedBank = b; bankExpanded = false })
                                    }
                                }
                            }
                            if (selectedBank == null && origBankMissing && (payMode == "Bank / UPI" || (payMode == "Split" && splitBankVal > 0.005))) {
                                Text(
                                    "Purana bank \"$origBankName\" delete ho chuka hai — naya bank chunein (warna \"$origBankName\" preserve rahega).",
                                    fontSize = 11.sp,
                                    color = WarningOrange,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else if (payMode == "Bank / UPI" || (payMode == "Split" && splitBankVal > 0.005)) {
                            Text(
                                if (origBankMissing) "Bank \"$origBankName\" delete ho chuka hai aur abhi koi naya bank add nahi hai — \"$origBankName\" preserve rahega."
                                else "Abhi koi Bank Account add nahi hai — Drawer → Bank Accounts me Bank add karein ya Cash chunein.",
                                fontSize = 11.sp,
                                color = if (origBankMissing) WarningOrange else SaleRed,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        HorizontalDivider(color = Color(0xFFF1F5F9))

                        // No. of copies Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("No. of copies", fontSize = 13.5.sp, color = TextMuted)
                            Box {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(enabled = !isViewMode) { copiesExpanded = true }.padding(vertical = 4.dp)
                                ) {
                                    Text(copies, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (!isViewMode) Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted)
                                }
                                DropdownMenu(expanded = copiesExpanded, onDismissRequest = { copiesExpanded = false }) {
                                    COPY_OPTIONS.forEach { cp ->
                                        DropdownMenuItem(text = { Text(cp) }, onClick = { copies = cp; copiesExpanded = false })
                                    }
                                }
                            }
                        }

                        if (gstActive && txnSettings.stateOfSupplyEnabled) Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("State of Supply", fontSize = 13.5.sp, color = TextMuted)
                                Text(if (isInterState) "IGST Applied" else "CGST + SGST Applied", fontSize = 10.sp, color = BrandBlue)
                            }
                            Box {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(enabled = !isViewMode) { stateExpanded = true }.padding(vertical = 4.dp)
                                ) {
                                    Text(
                                        stateOfSupply.substringAfter("-", stateOfSupply).ifBlank { "Select State" },
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = TextDark
                                    )
                                    if (!isViewMode) Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted)
                                }
                                DropdownMenu(expanded = stateExpanded, onDismissRequest = { stateExpanded = false }) {
                                    INDIAN_GST_STATES.forEach { st ->
                                        DropdownMenuItem(text = { Text(st) }, onClick = { stateOfSupply = st; stateExpanded = false })
                                    }
                                }
                            }
                        }

                        if (godowns.isNotEmpty() || selectedGodown.isNotBlank() || isLegacyUntaggedStockTxn) {
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Godown / Store", fontSize = 13.5.sp, color = TextMuted)
                                if (isLegacyUntaggedStockTxn) {
                                    Text("Legacy (Untracked)", fontSize = 12.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                } else {
                                    Box {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.clickable(enabled = !isViewMode && godowns.isNotEmpty()) { godownExpanded = true }.padding(vertical = 4.dp)
                                        ) {
                                            Text(
                                                selectedGodown.ifBlank { "Select Godown" },
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = TextDark
                                            )
                                            if (!isViewMode && godowns.isNotEmpty()) Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted)
                                        }
                                        DropdownMenu(expanded = godownExpanded, onDismissRequest = { godownExpanded = false }) {
                                            godowns.forEach { g ->
                                                DropdownMenuItem(text = { Text(g.name) }, onClick = { selectedGodown = g.name; godownExpanded = false })
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val tSummaryCard = formatTransportDetails(transportDetails)
                        if (txnSettings.transportationDetailsEnabled && tSummaryCard.isNotBlank()) {
                            HorizontalDivider(color = BorderSubtle, thickness = 0.7.dp)
                            Surface(
                                color = SurfaceTonal,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(0.8.dp, BorderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isViewMode) { showTransportSheet = true }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.LocalShipping, contentDescription = null, tint = primaryTone, modifier = Modifier.size(20.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Transportation Details", color = primaryTone, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                        Text(tSummaryCard, fontSize = 11.sp, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (!isViewMode) {
                                        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 6. Optional Due Date & Note (collapsed until chip toggled or filled)
            if (showExtraMetaCard || dueDate.isNotBlank() || userNote.isNotBlank()) item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(0.8.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = dueDate,
                            onValueChange = { if (!isViewMode) dueDate = it },
                            readOnly = isViewMode,
                            label = { Text("Due Date (Optional)") },
                            singleLine = true,
                            trailingIcon = {
                                if (!isViewMode) {
                                    IconButton(modifier = Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp), onClick = { showAndroidDatePicker(context, dueDate.ifBlank { today }) { picked -> dueDate = picked } }) {
                                        Icon(Icons.Default.CalendarToday, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = userNote,
                            onValueChange = { if (!isViewMode) userNote = it },
                            readOnly = isViewMode,
                            label = { Text("Note / Terms (Optional)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // 7. Offline Bilty (LR) & Bill Photo Attachments (safe hide keeps existing photos visible)
            if (showAttachmentsCard || attachedFiles.isNotEmpty()) item(key = "txn_photo_attachments_card") {
                AttachmentSectionCard(
                    attachments = attachedFiles,
                    isViewMode = isViewMode,
                    onAttachmentsChanged = { attachedFiles = it },
                    labelPrefix = if (type == "Purchase") "pbill" else "bilty"
                )
            }
        }
    }

    if (showTransportSheet) {
        TransportationDetailsSheet(
            initial = transportDetails,
            onDismiss = { showTransportSheet = false },
            onSave = { upd ->
                transportDetails = upd
                showTransportSheet = false
            }
        )
    }

    if (showPartyPicker && !isViewMode) {
        PartySearchPickerDialog(
            title = if (type.startsWith("Purchase")) "Select Supplier / Party" else "Select Customer / Party",
            parties = parties,
            selectedPartyId = selectedParty?.id,
            onSelect = { p ->
                selectedParty = p
                if (p.state.isNotBlank()) stateOfSupply = p.state
                showPartyPicker = false
            },
            onDismiss = { showPartyPicker = false },
            onQuickAddParty = {
                showPartyPicker = false
                showQuickPartyDialog = true
            }
        )
    }

    if (showQuickPartyDialog) {
        AddEditPartyDialog(
            firmId = firm.id,
            existing = null,
            defaultState = firm.state.ifBlank { "09-Uttar Pradesh" },
            firmGstin = firm.gstin,
            onDismiss = { showQuickPartyDialog = false },
            onSave = { newParty ->
                onQuickAddParty(newParty)
                selectedParty = newParty
                if (newParty.state.isNotBlank()) stateOfSupply = newParty.state
                showQuickPartyDialog = false
            }
        )
    }

    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text("Bill & PDF Settings", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Default Rate Type", fontSize = 12.sp, color = TextMuted, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = isWholesaleRate, onClick = { isWholesaleRate = true }, label = { Text("Wholesale") })
                        FilterChip(selected = !isWholesaleRate, onClick = { isWholesaleRate = false }, label = { Text("Retail") })
                    }
                    Text("A4 Invoice PDF Template", fontSize = 12.sp, color = TextMuted, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Boxed", "Traditional", "Tally", "Classic", "Compact").forEach { tpl ->
                            FilterChip(selected = pdfTemplate == tpl, onClick = { pdfTemplate = tpl }, label = { Text(tpl) })
                        }
                    }
                    FilterChip(
                        selected = includeBankSign,
                        onClick = { includeBankSign = !includeBankSign },
                        label = { Text(if (includeBankSign) "PDF: Bank & Sign ON" else "PDF: Clean (No Bank/Sign)") }
                    )
                    FilterChip(
                        selected = fitSinglePage,
                        onClick = { fitSinglePage = !fitSinglePage },
                        label = { Text(if (fitSinglePage) "PDF: Fit 1 A4 Page (Auto)" else "PDF: Multi-Page Normal") }
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showSettingsDialog = false }) { Text("Done") } }
        )
    }

    if (showWaInvoiceSheet) {
        val snapTxn = buildCurrentTxnEntity()
        val waCur = AppPrefs.currencySymbol(context)
        WhatsAppMessageSheet(
            title = "Share ${snapTxn.type} #${snapTxn.no.ifBlank { "-" }}",
            partyPhone = selectedParty?.phone.orEmpty(),
            buildMessageForLang = { lang ->
                ReminderTemplates.buildInvoiceShareMessage(
                    lang = lang,
                    firmName = firm.name,
                    partyName = selectedParty?.name ?: snapTxn.partyName,
                    voucherType = snapTxn.type,
                    billNo = snapTxn.no,
                    dateDisplay = formatDisplayDateSlash(snapTxn.date),
                    totalAmt = snapTxn.total,
                    paidAmt = snapTxn.paidAmt,
                    balDue = snapTxn.balDue,
                    firmUpi = firm.upi,
                    curSym = waCur
                )
            },
            onDismiss = { showWaInvoiceSheet = false }
        )
    }

    if (showAskShareChooser) {
        AlertDialog(
            onDismissRequest = { showAskShareChooser = false },
            title = { Text("Share Invoice As", fontWeight = FontWeight.Bold) },
            text = { Text("Kaunse format me share karna chahte hain?") },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        showAskShareChooser = false
                        NativeExportUtils.shareInvoiceTextSummary(context, firm, buildCurrentTxnEntity(), selectedParty)
                    }) { Text("Text Summary") }
                    Button(onClick = {
                        showAskShareChooser = false
                        NativeExportUtils.generateInvoicePdf(context, firm, buildCurrentTxnEntity(), includeBankSign, selectedParty?.shipAddr ?: "", pdfTemplate, printingBank, fitSinglePage, selectedParty)
                    }) { Text("PDF") }
                }
            },
            dismissButton = { TextButton(onClick = { showAskShareChooser = false }) { Text("Cancel") } }
        )
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            title = { Text("Unsaved Changes", fontWeight = FontWeight.Bold) },
            text = { Text("Is bill me items add kiye gaye hain. Bina save kiye bahar nikalna chahte hain?") },
            confirmButton = { Button(colors = ButtonDefaults.buttonColors(containerColor = SaleRed), onClick = { showUnsavedDialog = false; onBack() }) { Text("Discard & Exit") } },
            dismissButton = { TextButton(onClick = { showUnsavedDialog = false }) { Text("Stay") } }
        )
    }
    val dupInvForDialog = duplicateInvTxn
    if (showDupInvConfirm && dupInvForDialog != null) {
        AlertDialog(
            onDismissRequest = { showDupInvConfirm = false },
            title = { Text("Duplicate Invoice No.?", fontWeight = FontWeight.Bold, color = WarningOrange) },
            text = {
                Text(
                    if (isSupplierBill) {
                        "Supplier \"${dupInvForDialog.partyName.ifBlank { "-" }}\" ka $type No. \"$normalizedInvNo\" pehle se save hai (${formatDisplayDateSlash(dupInvForDialog.date)}). Kya phir bhi save karna chahte hain?"
                    } else {
                        "$type No. \"$normalizedInvNo\" pehle se save hai (${dupInvForDialog.partyName.ifBlank { "-" }}, ${formatDisplayDateSlash(dupInvForDialog.date)}). Kya phir bhi isi number par save karna chahte hain?"
                    }
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = WarningOrange),
                    onClick = {
                        val mode = pendingDupShareMode
                        showDupInvConfirm = false
                        pendingDupShareMode = null
                        checkCreditGuardAndCommit(mode)
                    }
                ) { Text("Save Anyway") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDupInvConfirm = false
                    pendingDupShareMode = null
                }) { Text("Change Number") }
            }
        )
    }
    val seqConflictForDialog = saleSeqConflict
    if (showSeqWarnConfirm && seqConflictForDialog != null) {
        AlertDialog(
            onDismissRequest = { showSeqWarnConfirm = false; pendingSeqShareMode = null },
            title = { Text("Sale Bill Date Order Check", fontWeight = FontWeight.Bold, color = WarningOrange) },
            text = { Text(seqConflictForDialog.message) },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    seqConflictForDialog.suggestedNo?.let { sug ->
                        Button(
                            onClick = {
                                invNo = sug
                                val mode = pendingSeqShareMode
                                showSeqWarnConfirm = false
                                pendingSeqShareMode = null
                                val sugDup = AccountingEngine.findDuplicateInvoice(
                                    txns = txns,
                                    type = type,
                                    billNo = sug.trim(),
                                    partyId = selectedParty?.id ?: 0L,
                                    partyName = selectedParty?.name.orEmpty(),
                                    excludeTxnId = editingTxn?.id
                                )
                                if (sugDup != null) {
                                    pendingDupShareMode = mode
                                    showDupInvConfirm = true
                                } else {
                                    checkCreditGuardAndCommit(mode, overrideInvNo = sug)
                                }
                            }
                        ) { Text("Use #$sug") }
                    }
                    OutlinedButton(
                        onClick = {
                            val mode = pendingSeqShareMode
                            showSeqWarnConfirm = false
                            pendingSeqShareMode = null
                            checkCreditGuardAndCommit(mode)
                        }
                    ) { Text("Save Anyway") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showSeqWarnConfirm = false
                    pendingSeqShareMode = null
                }) { Text("Change Date / No.") }
            }
        )
    }
    showPinGuardFor?.let { action ->
        PinVerifyDialog(
            expectedPin = savedAppPin,
            actionLabel = if (action == "delete") "Invoice Delete" else "Invoice Edit",
            onVerified = { showPinGuardFor = null; if (action == "delete") confirmDelete = true else isViewMode = false },
            onDismiss = { showPinGuardFor = null }
        )
    }
    pendingCreditGuard?.let { gRes ->
        CreditLimitGuardDialog(
            result = gRes,
            verifyOwnerPin = if (savedAppPin.isNotBlank()) ({ candidate ->
                val v = AppPrefs.verifyPinWithLockout(context, candidate, savedAppPin)
                v.ok to v.remainingLockoutSeconds
            }) else null,
            onOverrideApproved = {
                val mode = pendingCreditShareMode
                pendingCreditGuard = null
                pendingCreditShareMode = null
                commitSave(mode)
            },
            onDismiss = {
                pendingCreditGuard = null
                pendingCreditShareMode = null
            }
        )
    }
    if (showMakeRecurringDialog && editingTxn != null) {
        MakeRecurringDialog(
            sourceTxn = buildCurrentTxnEntity(),
            onSaved = { showMakeRecurringDialog = false },
            onDismiss = { showMakeRecurringDialog = false }
        )
    }
    if (confirmDelete && editingTxn != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete & Rollback?", fontWeight = FontWeight.Bold) },
            text = { Text("${editingTxn.type} #${editingTxn.no} ko delete karne par party balance aur stock reverse ho jayega.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        confirmDelete = false
                        onDeleteTxn?.invoke(editingTxn)
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}
