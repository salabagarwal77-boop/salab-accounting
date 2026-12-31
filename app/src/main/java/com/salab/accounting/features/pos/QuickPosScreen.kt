package com.salab.accounting.features.pos

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.BankEntity
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.NativeExportUtils
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.features.thermalprint.BluetoothPrinterPickerDialog
import com.salab.accounting.features.thermalprint.EscPosBluetoothPrinter
import com.salab.accounting.features.thermalprint.ThermalPrintPrefs
import com.salab.accounting.features.thermalprint.ThermalPrintResult
import com.salab.accounting.features.upi.QrEccLevel
import com.salab.accounting.features.upi.UpiQrGenerator
import com.salab.accounting.features.upi.UpiQrPdfRenderer
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.BillLine
import com.salab.accounting.ui.TxnMeta
import com.salab.accounting.ui.encodeTxnNote
import com.salab.accounting.ui.fmtItemNum
import com.salab.accounting.ui.parseVariants
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PosPrefs {
    private const val PREF_NAME = "salab_quick_pos_prefs"
    private const val KEY_ENABLED = "quick_pos_enabled"
    private const val KEY_INCL_GST = "quick_pos_incl_gst"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun isInclusiveGstDefault(context: Context): Boolean =
        prefs(context).getBoolean(KEY_INCL_GST, true)

    fun setInclusiveGstDefault(context: Context, incl: Boolean) {
        prefs(context).edit().putBoolean(KEY_INCL_GST, incl).apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickPosScreen(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    banks: List<BankEntity>,
    nextBillNo: String,
    onBack: () -> Unit,
    onSavePosTxn: suspend (TxnEntity) -> Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val taxCfg = remember { AppPrefs.getTaxGstSettings(context) }
    val gstActive = taxCfg.gstEnabled && !taxCfg.compositeScheme
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    val printingBank = remember(banks, firm.id) {
        val pid = AppPrefs.getPrintingBankId(context, firm.id)
        banks.find { it.id == pid } ?: banks.firstOrNull()
    }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var isInclusiveGst by remember { mutableStateOf(PosPrefs.isInclusiveGstDefault(context)) }
    var selectedParty by remember(parties) {
        mutableStateOf<PartyEntity?>(parties.find { it.name.equals("Cash", true) || it.name.equals("Walk-in Customer", true) })
    }
    var cart by remember { mutableStateOf<List<PosCartItem>>(emptyList()) }
    var payMode by remember { mutableStateOf(PosPayMode.CASH) }
    var billDiscPct by remember { mutableStateOf(0.0) }
    var customDiscText by remember { mutableStateOf("") }
    var cashTenderText by remember { mutableStateOf("") }
    var splitCashText by remember { mutableStateOf("") }
    var splitUpiText by remember { mutableStateOf("") }
    var selectedBank by remember(banks) { mutableStateOf(printingBank) }

    var showCartSheet by remember { mutableStateOf(false) }
    var showPartyDialog by remember { mutableStateOf(false) }
    var showPrinterDialog by remember { mutableStateOf(false) }
    var variantPickItem by remember { mutableStateOf<ItemEntity?>(null) }
    var saving by remember { mutableStateOf(false) }

    val itemCatMap = remember(items) {
        items.associate { it.id to AppPrefs.getItemMeta(context, it.id).rateRangeGroup?.trim()?.uppercase(Locale.US).orEmpty() }
    }
    val categories = remember(itemCatMap) {
        listOf("All") + itemCatMap.values.filter { it.isNotEmpty() }.distinct().sorted()
    }

    val filteredItems = remember(items, searchQuery, selectedCategory, itemCatMap) {
        val q = searchQuery.trim().lowercase(Locale.US)
        items.filter { itm ->
            val catOk = selectedCategory == "All" || itemCatMap[itm.id] == selectedCategory
            val qOk = q.isEmpty() ||
                itm.name.lowercase(Locale.US).contains(q) ||
                itm.code.lowercase(Locale.US).contains(q) ||
                itm.hsn.lowercase(Locale.US).contains(q)
            catOk && qOk
        }
    }

    val rawLinesSum = remember(cart, isInclusiveGst, gstActive) {
        cart.sumOf { ci ->
            QuickPosLogic.computeLineAmounts(ci.qty, ci.unitRate, ci.gstPct, ci.discountPct, isInclusiveGst, gstActive).total
        }
    }
    val effectiveBillDisc = remember(customDiscText, billDiscPct, rawLinesSum) {
        val custom = customDiscText.toDoubleOrNull()
        if (custom != null && custom >= 0.0) custom else rawLinesSum * (billDiscPct / 100.0)
    }

    val summary = remember(cart, isInclusiveGst, gstActive, effectiveBillDisc, payMode, cashTenderText, splitCashText, splitUpiText) {
        QuickPosLogic.computeCartSummary(
            cart = cart,
            isInclusiveGst = isInclusiveGst,
            gstActive = gstActive,
            billDiscAmt = effectiveBillDisc,
            roundToNearestRupee = true,
            payMode = payMode,
            cashTendered = cashTenderText.toDoubleOrNull() ?: 0.0,
            splitCash = splitCashText.toDoubleOrNull() ?: 0.0,
            splitUpi = splitUpiText.toDoubleOrNull() ?: 0.0
        )
    }

    fun addItemQuick(itm: ItemEntity, variantName: String = "", customRate: Double? = null) {
        val rate = customRate ?: if (itm.saleRate > 0.0) itm.saleRate else itm.wholeRate
        val key = QuickPosLogic.makeCartKey(itm.id, variantName)
        cart = QuickPosLogic.addOrIncrementItem(
            cart,
            PosCartItem(
                cartKey = key,
                itemId = itm.id,
                name = itm.name,
                variantName = variantName,
                unit = itm.unit.ifBlank { "Pcs" },
                hsn = itm.hsn,
                gstPct = itm.gst,
                unitRate = rate.coerceAtLeast(0.0),
                qty = 1.0
            )
        )
    }

    fun buildTxnEntity(): TxnEntity {
        val billLines = cart.map { ci ->
            val calc = QuickPosLogic.computeLineAmounts(ci.qty, ci.unitRate, ci.gstPct, ci.discountPct, isInclusiveGst, gstActive)
            val fullName = if (ci.variantName.isNotBlank()) "${ci.name} (${ci.variantName})" else ci.name
            BillLine(
                itemId = ci.itemId,
                name = fullName,
                unit = ci.unit,
                qty = ci.qty,
                rate = ci.unitRate,
                gst = if (gstActive) ci.gstPct else 0.0,
                taxable = calc.taxable,
                tax = calc.tax,
                total = calc.total,
                variantName = ci.variantName,
                discountPct = ci.discountPct,
                discountAmt = calc.discountAmt,
                hsn = ci.hsn,
                baseQty = ci.qty
            )
        }
        val bankNameToSave = if (payMode == PosPayMode.UPI || (payMode == PosPayMode.SPLIT && (splitUpiText.toDoubleOrNull() ?: 0.0) > 0.005)) {
            selectedBank?.name.orEmpty()
        } else ""
        val effParty = selectedParty
        val splitCashVal = if (payMode == PosPayMode.SPLIT) (splitCashText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) else 0.0
        val splitUpiVal = if (payMode == PosPayMode.SPLIT) (splitUpiText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) else 0.0
        val metaNote = encodeTxnNote(
            TxnMeta(
                userNote = "Quick POS",
                stateOfSupply = effParty?.state?.ifBlank { firm.state } ?: firm.state,
                billDiscPct = if (summary.linesTotal > 0.0) summary.billDiscAmt / summary.linesTotal * 100.0 else 0.0,
                billDiscAmt = summary.billDiscAmt,
                splitCashAmt = splitCashVal,
                splitBankAmt = splitUpiVal,
                splitBankName = if (payMode == PosPayMode.SPLIT && splitUpiVal > 0.005) bankNameToSave else ""
            )
        )
        val effGstNote = if (effParty != null && effParty.gstin.isNotBlank()) {
            AccountingEngine.encodePartyGstinTag(metaNote, effParty.gstin)
        } else metaNote

        val isInter = AccountingEngine.isInterStateGst(
            firmState = firm.state,
            firmGstin = firm.gstin,
            supplyState = effParty?.state?.ifBlank { firm.state } ?: firm.state,
            partyGstin = effParty?.gstin.orEmpty()
        )
        return TxnEntity(
            id = AccountingEngine.nextId(),
            firmId = firm.id,
            type = "Sale",
            no = nextBillNo,
            date = today,
            partyId = effParty?.id ?: 0L,
            partyName = effParty?.name ?: "Walk-in Customer",
            total = summary.grandTotal,
            paidAmt = summary.paidAmt,
            balDue = summary.balanceDue,
            payMode = if (payMode == PosPayMode.CREDIT) "Cash" else payMode.id,
            note = effGstNote,
            itemsJson = Gson().toJson(billLines),
            roundOff = summary.roundOff,
            isInterState = isInter,
            bankName = bankNameToSave
        )
    }

    fun checkout(afterMode: String) {
        if (cart.isEmpty()) {
            Toast.makeText(context, "Pehle item add karein", Toast.LENGTH_SHORT).show()
            return
        }
        if (payMode == PosPayMode.CREDIT && selectedParty == null) {
            Toast.makeText(context, "Udhar bill ke liye Party select karein", Toast.LENGTH_SHORT).show()
            return
        }
        if ((payMode == PosPayMode.UPI || (payMode == PosPayMode.SPLIT && (splitUpiText.toDoubleOrNull() ?: 0.0) > 0.005)) && selectedBank == null && banks.isNotEmpty()) {
            Toast.makeText(context, "Bank / UPI account select karein", Toast.LENGTH_SHORT).show()
            return
        }
        val txn = buildTxnEntity()
        val pSnap = selectedParty
        val bSnap = selectedBank ?: printingBank
        saving = true
        scope.launch {
            val saved = onSavePosTxn(txn)
            saving = false
            if (saved) {
                cart = emptyList()
                billDiscPct = 0.0
                customDiscText = ""
                cashTenderText = ""
                splitCashText = ""
                splitUpiText = ""
                showCartSheet = false

                when (afterMode) {
                    "bt_print" -> {
                        val savedAddr = ThermalPrintPrefs.getSavedAddress(context)
                        if (savedAddr.isNotBlank()) {
                            val res = withContext(Dispatchers.IO) {
                                EscPosBluetoothPrinter.printTxn(context, firm, txn, pSnap, bSnap)
                            }
                            when (res) {
                                is ThermalPrintResult.Success -> Toast.makeText(context, "Saved & Printed!", Toast.LENGTH_SHORT).show()
                                is ThermalPrintResult.Failure -> {
                                    Toast.makeText(context, "${res.message} — Thermal PDF opening...", Toast.LENGTH_LONG).show()
                                    NativeExportUtils.generateThermalReceiptPdf(context, firm, txn, bSnap, pSnap)
                                }
                            }
                        } else {
                            NativeExportUtils.generateThermalReceiptPdf(context, firm, txn, bSnap, pSnap)
                        }
                    }
                    "pdf" -> NativeExportUtils.generateInvoicePdf(context, firm, txn, true, pSnap?.shipAddr ?: "", "Boxed", bSnap, true, pSnap)
                    else -> Toast.makeText(context, "Bill #${txn.no} saved!", Toast.LENGTH_SHORT).show()
                }
            }
        }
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
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark)
                        }
                    },
                    title = {
                        Column {
                            Text("Quick POS", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                            Text("Bill #$nextBillNo • ${selectedParty?.name ?: "Walk-in"}", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    actions = {
                        IconButton(onClick = { showPartyDialog = true }) {
                            Icon(Icons.Default.Person, contentDescription = "Select Customer", tint = primaryTone)
                        }
                        IconButton(onClick = { showPrinterDialog = true }) {
                            Icon(Icons.Default.Print, contentDescription = "Printer Settings", tint = TextDark)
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${summary.itemCount} item(s) • ${fmtItemNum(summary.totalQty)} qty", fontSize = 11.sp, color = TextMuted)
                            Text("$curSym ${"%.2f".format(Locale.US, summary.grandTotal)}", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                        }
                        Button(
                            enabled = cart.isNotEmpty() && !saving,
                            onClick = { showCartSheet = true },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = if (cart.isNotEmpty()) SuccessGreen else TextMuted),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(Icons.Default.ShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Charge", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            // Search & category filter bar
            Column(
                modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search item, code, HSN...", fontSize = 13.5.sp, color = TextMuted) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = primaryTone, modifier = Modifier.size(20.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = TextMuted)
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (gstActive) {
                        FilterChip(
                            selected = isInclusiveGst,
                            onClick = {
                                isInclusiveGst = !isInclusiveGst
                                PosPrefs.setInclusiveGstDefault(context, isInclusiveGst)
                            },
                            label = { Text(if (isInclusiveGst) "GST Incl." else "GST Excl.", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        )
                    }
                    categories.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat, fontSize = 11.sp) }
                        )
                    }
                }
            }
            HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)

            if (filteredItems.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Koi item match nahi hua.", color = TextMuted, fontSize = 13.5.sp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredItems.chunked(2), key = { row -> row.joinToString("-") { it.id.toString() } }) { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { itm ->
                                val variants = remember(itm.variantsJson) { parseVariants(itm.variantsJson) }
                                val qtyInCart = cart.filter { it.itemId == itm.id }.sumOf { it.qty }
                                val dispRate = if (itm.saleRate > 0.0) itm.saleRate else itm.wholeRate
                                Surface(
                                    color = CardWhite,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(if (qtyInCart > 0.0) 1.2.dp else 0.8.dp, if (qtyInCart > 0.0) primaryTone else BorderSubtle),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 96.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            if (variants.isNotEmpty()) variantPickItem = itm else addItemQuick(itm)
                                        }
                                ) {
                                    Column(
                                        modifier = Modifier.padding(11.dp),
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                            Text(
                                                itm.name,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = TextDark,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f).padding(end = 4.dp)
                                            )
                                            if (qtyInCart > 0.0) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(22.dp)
                                                        .clip(CircleShape)
                                                        .background(primaryTone),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(fmtItemNum(qtyInCart), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                                            Column {
                                                Text("$curSym ${fmtItemNum(dispRate)}", fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone)
                                                Text(
                                                    if (variants.isNotEmpty()) "${variants.size} sizes • tap" else "Stk: ${fmtItemNum(itm.stock)} ${itm.unit}",
                                                    fontSize = 10.sp,
                                                    color = if (itm.stock <= 0.0 && variants.isEmpty()) SaleRed else TextMuted
                                                )
                                            }
                                            Box(
                                                modifier = Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(primarySoft),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Default.Add, contentDescription = "Add", tint = primaryTone, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                            if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    // Variant picker dialog
    variantPickItem?.let { itm ->
        val vars = remember(itm.variantsJson) { parseVariants(itm.variantsJson) }
        AlertDialog(
            onDismissRequest = { variantPickItem = null },
            containerColor = CardWhite,
            title = { Text("Select Size / Variant", fontWeight = FontWeight.Bold, color = TextDark) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    vars.forEach { v ->
                        val vRate = if (v.rate > 0.0) v.rate else itm.saleRate
                        Surface(
                            color = SurfaceTonal,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.7.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable {
                                addItemQuick(itm, variantName = v.name, customRate = vRate)
                                variantPickItem = null
                            }
                        ) {
                            Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(v.name, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                Text("$curSym ${fmtItemNum(vRate)}  (Stk ${fmtItemNum(v.stock)})", fontSize = 12.sp, color = TextMuted)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { variantPickItem = null }) { Text("Close") } }
        )
    }

    // Customer picker dialog
    if (showPartyDialog) {
        AlertDialog(
            onDismissRequest = { showPartyDialog = false },
            containerColor = CardWhite,
            title = { Text("Select Customer", fontWeight = FontWeight.Bold, color = TextDark) },
            text = {
                Column(modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        color = if (selectedParty == null) primarySoft else SurfaceTonal,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable { selectedParty = null; showPartyDialog = false }
                    ) {
                        Text("Walk-in Customer (Cash)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextDark, modifier = Modifier.padding(12.dp))
                    }
                    parties.forEach { p ->
                        Surface(
                            color = if (selectedParty?.id == p.id) primarySoft else SurfaceTonal,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clickable { selectedParty = p; showPartyDialog = false }
                        ) {
                            Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(p.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextDark, modifier = Modifier.weight(1f))
                                if (p.bal != 0.0) Text("$curSym ${"%.0f".format(p.bal)}", fontSize = 11.5.sp, color = TextMuted)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPartyDialog = false }) { Text("Close") } }
        )
    }

    // Checkout Cart Bottom Sheet
    if (showCartSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val upiBitmap: Bitmap? = remember(payMode, summary.grandTotal, firm.upi, nextBillNo) {
            if (payMode == PosPayMode.UPI && UpiQrGenerator.isValidUpiId(firm.upi) && summary.grandTotal > 0.005) {
                try {
                    val uri = UpiQrGenerator.buildUpiUri(firm.upi, firm.name, summary.grandTotal, "POS $nextBillNo")
                    val mat = UpiQrGenerator.encodeQrMatrix(uri, QrEccLevel.M)
                    UpiQrPdfRenderer.renderQrBitmap(mat, modulePx = 6, quietZoneModules = 3)
                } catch (_: Exception) {
                    null
                }
            } else null
        }

        ModalBottomSheet(
            onDismissRequest = { showCartSheet = false },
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
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Checkout (${summary.itemCount})", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                    TextButton(onClick = { cart = emptyList(); showCartSheet = false }) {
                        Text("Clear", color = SaleRed, fontSize = 12.sp)
                    }
                }

                // Cart Lines
                cart.forEach { ci ->
                    val lc = QuickPosLogic.computeLineAmounts(ci.qty, ci.unitRate, ci.gstPct, ci.discountPct, isInclusiveGst, gstActive)
                    Surface(
                        color = SurfaceTonal,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(0.7.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (ci.variantName.isNotBlank()) "${ci.name} (${ci.variantName})" else ci.name,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text("$curSym ${fmtItemNum(ci.unitRate)} / ${ci.unit}", fontSize = 10.5.sp, color = TextMuted)
                            }
                            IconButton(
                                onClick = { cart = QuickPosLogic.updateItemQty(cart, ci.cartKey, ci.qty - 1.0) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Decrease", tint = TextDark, modifier = Modifier.size(16.dp))
                            }
                            Text(fmtItemNum(ci.qty), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextDark)
                            IconButton(
                                onClick = { cart = QuickPosLogic.updateItemQty(cart, ci.cartKey, ci.qty + 1.0) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Increase", tint = primaryTone, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                            Text("$curSym ${"%.0f".format(lc.total)}", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                        }
                    }
                }

                // Discount quick chips
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Disc:", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                    listOf(0.0, 5.0, 10.0, 15.0).forEach { pct ->
                        FilterChip(
                            selected = customDiscText.isBlank() && billDiscPct == pct,
                            onClick = { customDiscText = ""; billDiscPct = pct },
                            label = { Text(if (pct == 0.0) "0%" else "${pct.toInt()}%", fontSize = 11.sp) }
                        )
                    }
                }

                // Totals summary card
                Surface(
                    color = primarySoft,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (summary.billDiscAmt > 0.005) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Discount", fontSize = 12.sp, color = TextMuted)
                                Text("-$curSym ${"%.2f".format(Locale.US, summary.billDiscAmt)}", fontSize = 12.sp, color = WarningOrange, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (gstActive && summary.taxTotal > 0.005) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("GST (${if (isInclusiveGst) "Incl." else "Excl."})", fontSize = 12.sp, color = TextMuted)
                                Text("$curSym ${"%.2f".format(Locale.US, summary.taxTotal)}", fontSize = 12.sp, color = TextDark)
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Grand Total", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                            Text("$curSym ${"%.2f".format(Locale.US, summary.grandTotal)}", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone)
                        }
                    }
                }

                // Payment Mode pills
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PosPayMode.values().forEach { pm ->
                        FilterChip(
                            selected = payMode == pm,
                            onClick = { payMode = pm },
                            label = { Text(pm.label, fontSize = 11.5.sp, fontWeight = if (payMode == pm) FontWeight.Bold else FontWeight.Medium) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Cash Tender + Change calculator
                if (payMode == PosPayMode.CASH) {
                    OutlinedTextField(
                        value = cashTenderText,
                        onValueChange = { cashTenderText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        label = { Text("Cash Received ($curSym) — Optional") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Exact" to summary.grandTotal, "100" to 100.0, "200" to 200.0, "500" to 500.0, "2000" to 2000.0).forEach { (lbl, amt) ->
                            AssistChip(
                                onClick = { cashTenderText = fmtItemNum(amt) },
                                label = { Text(if (lbl == "Exact") "Exact" else "$curSym$lbl", fontSize = 11.sp) }
                            )
                        }
                    }
                    if (summary.changeReturn > 0.005) {
                        Text(
                            "Change Return: $curSym ${"%.2f".format(Locale.US, summary.changeReturn)}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = SuccessGreen
                        )
                    }
                }

                // Live UPI Counter QR
                if (payMode == PosPayMode.UPI) {
                    if (upiBitmap != null) {
                        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Image(
                                bitmap = upiBitmap.asImageBitmap(),
                                contentDescription = "Counter UPI QR",
                                modifier = Modifier.size(160.dp).clip(RoundedCornerShape(10.dp))
                            )
                            Text("Customer scan karke $curSym ${"%.2f".format(Locale.US, summary.grandTotal)} pay karein", fontSize = 11.5.sp, color = TextMuted)
                        }
                    } else {
                        Text("Firm Settings me valid UPI ID add karein counter QR dikhane ke liye.", fontSize = 11.5.sp, color = WarningOrange)
                    }
                }

                // Split Cash + UPI
                if (payMode == PosPayMode.SPLIT) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = splitCashText,
                            onValueChange = { splitCashText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("Cash ($curSym)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = splitUpiText,
                            onValueChange = { splitUpiText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                            label = { Text("UPI / Bank ($curSym)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if ((payMode == PosPayMode.UPI || payMode == PosPayMode.SPLIT) && banks.isNotEmpty()) {
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        banks.forEach { b ->
                            FilterChip(
                                selected = selectedBank?.id == b.id,
                                onClick = { selectedBank = b },
                                label = { Text(b.name, fontSize = 11.sp) }
                            )
                        }
                    }
                }

                // Save Action Buttons
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !saving,
                        onClick = { checkout("save") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Text("Save", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        enabled = !saving,
                        onClick = { checkout("pdf") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("PDF", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
                Button(
                    enabled = !saving,
                    onClick = { checkout("bt_print") },
                    colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(if (saving) "Saving..." else "Save & Thermal Print", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }

    if (showPrinterDialog) {
        BluetoothPrinterPickerDialog(
            firmName = firm.name,
            onDismiss = { showPrinterDialog = false }
        )
    }
}
