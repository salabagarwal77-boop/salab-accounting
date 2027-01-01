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
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs


data class SizeVariant(
    val name: String,
    val stock: Double = 0.0,
    val rate: Double = 0.0,
    val wholeRate: Double = 0.0,
    val remark: String? = null,
    val barcode: String? = null
)

fun parseVariants(json: String): List<SizeVariant> {
    return try {
        val type = object : TypeToken<List<SizeVariant>>() {}.type
        Gson().fromJson<List<SizeVariant>>(json, type) ?: emptyList()
    } catch (_: Exception) {
        emptyList()
    }
}

fun variantsToJson(list: List<SizeVariant>): String = Gson().toJson(list)

internal fun fmtItemNum(v: Double): String =
    if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v)

internal fun fmtItemStock1(v: Double): String =
    if (v % 1.0 == 0.0) "%.1f".format(Locale.US, v) else "%.2f".format(Locale.US, v)


// ---------- ITEM DETAILS SHEET (MATCHES REFERENCE SCREENSHOT 1000179879.jpg!) ----------

private data class ItemLedgerRow(
    val title: String,
    val sub: String,
    val qtyText: String,
    val amtText: String,
    val isNegative: Boolean,
    val sortDate: String,
    val txn: TxnEntity? = null,
    val prod: ProductionEntity? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemDetailsSheet(
    firm: FirmEntity,
    item: ItemEntity,
    boms: List<BomEntity>,
    txns: List<TxnEntity>,
    productions: List<ProductionEntity>,
    liveRmRates: Map<Long, AccountingEngine.LiveRmRate> = emptyMap(),
    onBack: () -> Unit,
    onEditItem: () -> Unit,
    onOpenSizeMatrix: () -> Unit,
    onAdjustStock: (variantName: String) -> Unit,
    onManufacture: (variantName: String) -> Unit,
    onOpenTxn: (TxnEntity) -> Unit,
    onEditProduction: (ProductionEntity) -> Unit,
    onDeleteItem: () -> Unit,
    hidePurchaseCost: Boolean = false,
    lockDelete: Boolean = false
) {
    val context = LocalContext.current
    val variants = remember(item.variantsJson) { parseVariants(item.variantsJson) }
    val itemMeta = AppPrefs.getItemMeta(context, item.id)
    val mfgCostUnit = remember(item.id, item.purchRate, boms, liveRmRates) {
        AccountingEngine.computeItemBomMfgCost(item, boms, "", liveRmRates)
    }
    val effectiveCostRate = if (item.purchRate > 0.0) item.purchRate else if (mfgCostUnit > 0.0) mfgCostUnit else 0.0
    val stockValue = item.stock * effectiveCostRate
    var showMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val ledgerRows = remember(item.id, txns, productions) {
        val list = mutableListOf<ItemLedgerRow>()
        txns.forEach { t ->
            val lines: List<BillLine> = AccountingEngine.safeParseBillLines(t.itemsJson)
            lines.filter { it.itemId == item.id }.forEach { l ->
                val isOut = t.type in listOf("Sale", "Delivery Challan", "Purchase Return")
                val vqMap = l.variantQtys
                val vDesc = when {
                    !vqMap.isNullOrEmpty() -> vqMap.entries.filter { it.value > 0.0 }.joinToString(", ") { "${it.key}:${fmtItemNum(it.value)}" }
                    !l.variantName.isNullOrBlank() -> l.variantName
                    else -> ""
                }
                val titleStr = if (t.type == "Quotation") "Estimate/Quotation" else t.type
                val subStr = buildString {
                    append(formatDisplayDateSlash(t.date))
                    if (t.no.isNotBlank()) append(" • #${t.no}")
                    if (vDesc.isNotBlank()) append(" • [$vDesc]")
                }
                list.add(
                    ItemLedgerRow(
                        title = titleStr,
                        sub = subStr,
                        qtyText = if (l.freeQty > 0.0) "${fmtItemStock1(l.qty)} + ${fmtItemNum(l.freeQty)} Free ${l.unit}" else "${fmtItemStock1(l.qty)} ${l.unit}",
                        amtText = "₹ ${fmtItemNum(l.total)}",
                        isNegative = isOut,
                        sortDate = t.date,
                        txn = t
                    )
                )
            }
            if (t.type == "Godown Transfer" && AccountingEngine.parseGodownXferLink(t.note)?.itemId == item.id) {
                list.add(
                    ItemLedgerRow(
                        title = "Godown Transfer",
                        sub = "${formatDisplayDateSlash(t.date)} • ${t.partyName}",
                        qtyText = "${fmtItemStock1(t.total)} ${item.unit}",
                        amtText = "-",
                        isNegative = false,
                        sortDate = t.date,
                        txn = t
                    )
                )
            }
            if (t.type == "Stock Adjust") {
                AccountingEngine.parseStockAdjLink(t.note)?.takeIf { it.itemId == item.id }?.let { adj ->
                    val sgn = if (adj.signedDelta >= 0) "+" else ""
                    val vTag = if (adj.variantName.isNotBlank()) " • [${adj.variantName}]" else ""
                    list.add(
                        ItemLedgerRow(
                            title = "Stock Adjust",
                            sub = "${formatDisplayDateSlash(t.date)}$vTag",
                            qtyText = "$sgn${fmtItemStock1(adj.signedDelta)} ${item.unit}",
                            amtText = "₹ ${fmtItemNum(t.total)}",
                            isNegative = adj.signedDelta < 0,
                            sortDate = t.date,
                            txn = t
                        )
                    )
                }
            }
        }
        productions.forEach { p ->
            val pv = AccountingEngine.parseProdVariant(p)
            if (p.fgId == item.id) {
                list.add(
                    ItemLedgerRow(
                        title = "Manufactured (BOM)",
                        sub = "${formatDisplayDateSlash(p.date)}${if (pv.isNotBlank()) " • [$pv]" else ""}",
                        qtyText = "+${fmtItemStock1(p.qtyProduced)} ${item.unit}",
                        amtText = "₹ ${fmtItemNum(p.totalCost)}",
                        isNegative = false,
                        sortDate = p.date,
                        prod = p
                    )
                )
            }
            AccountingEngine.parseProdUsedList(p.note).filter { !it.isFg && it.itemId == item.id }.forEach { rm ->
                val pvStr = AccountingEngine.parseProdVariant(p)
                list.add(
                    ItemLedgerRow(
                        title = "Used in ${p.fgName}",
                        sub = "${formatDisplayDateSlash(p.date)}${if (pvStr.isNotBlank()) " • [$pvStr]" else ""}",
                        qtyText = "-${fmtItemStock1(rm.qty)} ${item.unit}",
                        amtText = "₹ ${fmtItemNum(rm.qty * item.purchRate)}",
                        isNegative = true,
                        sortDate = p.date,
                        prod = p
                    )
                )
            }
        }
        list.sortedByDescending { it.sortDate }
    }

    fun exportItemExcel() {
        val ds = ReportDataset(
            reportId = "item_detail_export",
            title = "Item Ledger — ${item.name}",
            category = "Item/Stock reports",
            dateRangeLabel = "All Transactions",
            kpis = listOf(
                ReportKpi("In Stock", "${fmtItemStock1(item.stock)} ${item.unit}"),
                ReportKpi("Stock Value", "Rs. %.2f".format(stockValue)),
                ReportKpi("MFG Cost", "Rs. %.2f".format(mfgCostUnit))
            ),
            headers = listOf("Transaction", "Details", "Quantity", "Amount"),
            rows = ledgerRows.map { listOf(it.title, it.sub, it.qtyText, it.amtText) },
            numericCols = setOf(3)
        )
        NativeExportUtils.exportXlsxReport(context, firm, ds, saveToDownloads = false)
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
                        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) }
                    },
                    title = { Text("Item Details", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark) },
                    actions = {
                        // xls Export Badge
                        Box(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .background(SuccessGreen, RoundedCornerShape(7.dp))
                                .clip(RoundedCornerShape(7.dp))
                                .clickable { exportItemExcel() }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("xls", color = CardWhite, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                        }
                        IconButton(onClick = onEditItem) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Item", tint = primaryTone)
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More", tint = TextDark)
                            }
                            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Edit Item & Variants") },
                                    leadingIcon = { Icon(Icons.Default.Edit, null, tint = BrandBlue) },
                                    onClick = { showMenu = false; onEditItem() }
                                )
                                if (variants.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("Quick Size Stock Matrix") },
                                        leadingIcon = { Icon(Icons.Default.Tune, null, tint = SuccessGreen) },
                                        onClick = { showMenu = false; onOpenSizeMatrix() }
                                    )
                                }
                                if (!lockDelete) DropdownMenuItem(
                                    text = { Text("Delete Item", color = SaleRed) },
                                    leadingIcon = { Icon(Icons.Default.Delete, null, tint = SaleRed) },
                                    onClick = { showMenu = false; confirmDelete = true }
                                )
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onAdjustStock(variants.firstOrNull()?.name ?: "") },
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Adjust Stock", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = { onManufacture(variants.firstOrNull()?.name ?: "") },
                            colors = ButtonDefaults.buttonColors(containerColor = SaleRed, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Manufacture", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, softWrap = false)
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
            // Top Item Summary Card
            item {
                Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(item.name.uppercase(), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                val subMeta = buildList {
                                    add("Unit: ${item.unit}")
                                    if (item.secUnit.isNotBlank() && item.conv > 0) add("1 ${item.unit} = ${fmtItemNum(item.conv)} ${item.secUnit}")
                                    if (item.hsn.isNotBlank()) add("HSN: ${item.hsn}")
                                    add("GST ${fmtItemNum(item.gst)}%")
                                }.joinToString("  •  ")
                                Text(subMeta, fontSize = 11.sp, color = TextMuted)
                            }
                            Surface(color = Color(0xFFF1F5F9), shape = RoundedCornerShape(6.dp)) {
                                Text(
                                    item.type.uppercase(),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF475569),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Surface(
                            color = SurfaceTonal,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Sale Price", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                        Text("₹ ${fmtItemNum(item.saleRate)}", fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Purchase Price", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                        Text(if (hidePurchaseCost) "•••" else "₹ ${fmtItemNum(item.purchRate)}", fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                                    }
                                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                        Text("In Stock", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                        Text(
                                            fmtItemStock1(item.stock),
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (item.stock <= 0 || (item.minStock > 0 && item.stock <= item.minStock)) SaleRed else SuccessGreen
                                        )
                                    }
                                }
                                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Stock Value", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                        Text(if (hidePurchaseCost) "•••" else "₹ %.2f".format(stockValue), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("MFG. Cost", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                        Text(if (hidePurchaseCost) "•••" else "₹ %.2f".format(mfgCostUnit), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    }
                                    if (item.wholeRate > 0.0) {
                                        Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                                            Text("Wholesale", fontSize = 10.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                                            Text("₹ ${fmtItemNum(item.wholeRate)}", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone)
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        if (itemMeta.description.isNotBlank() || item.code.isNotBlank() || itemMeta.batchTracking) {
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (item.code.isNotBlank()) {
                                    Surface(color = BgLight, shape = RoundedCornerShape(6.dp)) {
                                        Text("Code: ${item.code}", fontSize = 10.5.sp, color = TextMuted, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                    }
                                }
                                if (itemMeta.batchTracking) {
                                    Surface(color = BrandBlueLight, shape = RoundedCornerShape(6.dp)) {
                                        Text("Batch Tracking ON", fontSize = 10.5.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                    }
                                }
                            }
                            if (itemMeta.description.isNotBlank()) {
                                Text(itemMeta.description, fontSize = 11.5.sp, color = TextMuted)
                            }
                        }
                    }
                }
            }

            // Variant-wise Stock & Quick Actions Card (ONLY when item has variants!)
            if (variants.isNotEmpty()) {
                item {
                    Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Variant Stock (${variants.size})", fontWeight = FontWeight.Bold, fontSize = 14.5.sp, color = TextDark)
                                TextButton(onClick = onEditItem, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                                    Text("Edit Variants", fontSize = 12.sp, color = BrandBlue, fontWeight = FontWeight.Bold)
                                }
                            }
                            variants.forEach { v ->
                                val vMfg = AccountingEngine.computeItemBomMfgCost(item, boms, v.name, liveRmRates)
                                Surface(color = SurfaceTonal, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(v.name, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = TextDark)
                                            Text(
                                                "Rate: ₹${fmtItemNum(if (v.rate > 0) v.rate else item.saleRate)}${if (vMfg > 0) "  •  MFG: ₹%.2f".format(vMfg) else ""}",
                                                fontSize = 10.5.sp,
                                                color = TextMuted
                                            )
                                        }
                                        Text(
                                            "${fmtItemStock1(v.stock)} ${item.unit}",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 13.5.sp,
                                            color = if (v.stock <= 0) SaleRed else SuccessGreen,
                                            modifier = Modifier.padding(end = 8.dp)
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            OutlinedButton(
                                                onClick = { onAdjustStock(v.name) },
                                                border = BorderStroke(1.dp, BorderSubtle),
                                                shape = RoundedCornerShape(9.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                                modifier = Modifier.height(34.dp)
                                            ) { Text("±", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = primaryTone) }
                                            Button(
                                                onClick = { onManufacture(v.name) },
                                                colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                                                shape = RoundedCornerShape(9.dp),
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                                modifier = Modifier.height(34.dp)
                                            ) { Text("Mfg", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Stock Transactions Header + Rows
            item {
                Text("Stock Transactions", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark, modifier = Modifier.padding(top = 4.dp, start = 2.dp))
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Transactions", fontSize = 12.sp, color = TextMuted, modifier = Modifier.weight(1.6f))
                    Text("Quantity", fontSize = 12.sp, color = TextMuted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    Text("Total Amount", fontSize = 12.sp, color = TextMuted, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }
            }

            if (ledgerRows.isEmpty()) {
                item {
                    Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.padding(28.dp), contentAlignment = Alignment.Center) {
                            Text("Abhi is item ka koi stock movement nahi hai.", color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                items(ledgerRows) { row ->
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val rt = row.txn
                                val rp = row.prod
                                when {
                                    rt != null -> onOpenTxn(rt)
                                    rp != null -> onEditProduction(rp)
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1.6f).padding(end = 6.dp)) {
                                Text(row.title, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(row.sub, fontSize = 11.sp, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                row.qtyText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (row.isNegative) SaleRed else TextDark,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                row.amtText,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextDark,
                                textAlign = TextAlign.End,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    if (confirmDelete) {
        val usedInBoms = boms.count { b -> b.fgId == item.id || parseBomMaterials(b.materialsJson).any { it.itemId == item.id } }
        val usedInTxns = txns.count { t -> AccountingEngine.safeParseBillLines(t.itemsJson).any { it.itemId == item.id } }
        val usedInProds = productions.count { p -> p.fgId == item.id }
        val depWarning = buildString {
            if (abs(item.stock) > 0.001) append("\n• Current Stock: ${fmtItemStock1(item.stock)} ${item.unit}")
            if (usedInBoms > 0) append("\n• Used in $usedInBoms BOM formula(s)")
            if (usedInTxns > 0) append("\n• Referenced in $usedInTxns voucher(s)")
            if (usedInProds > 0) append("\n• Used in $usedInProds production batch(es)")
        }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Move Item to Recycle Bin?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = {
                Text(
                    "\"${item.name}\" Recycle Bin me move hoga (metadata ke saath restore ho sakta hai)." +
                        if (depWarning.isNotEmpty()) "\n\nWarning:$depWarning" else ""
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = { confirmDelete = false; onDeleteItem() }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

