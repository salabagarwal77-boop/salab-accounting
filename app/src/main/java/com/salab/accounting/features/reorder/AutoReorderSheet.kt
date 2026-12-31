package com.salab.accounting.features.reorder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.features.whatsapp.WhatsAppShareHelper
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.BillLine
import com.salab.accounting.ui.fmtItemNum
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoReorderSheet(
    firm: FirmEntity,
    items: List<ItemEntity>,
    parties: List<PartyEntity>,
    txns: List<TxnEntity>,
    onCreatePurchaseOrder: (TxnEntity, PartyEntity?) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var filterMode by remember { mutableStateOf("all") } // all | out | min
    val qtyOverrides = remember { mutableStateMapOf<Long, Double>() }

    val groups = remember(items, txns, filterMode) {
        val inputs = items.map { itm ->
            ReorderItemInput(
                itemId = itm.id,
                name = itm.name,
                unit = itm.unit,
                hsn = itm.hsn,
                gstPct = itm.gst,
                currentStock = itm.stock,
                minStock = itm.minStock,
                purchRate = itm.purchRate,
                saleRate = itm.saleRate,
                type = itm.type
            )
        }
        val hist = txns.flatMap { t ->
            if (t.type != "Purchase") emptyList()
            else AccountingEngine.safeParseBillLines(t.itemsJson).map { bl ->
                PurchaseHistoryLine(
                    txnId = t.id,
                    date = t.date,
                    supplierId = t.partyId,
                    supplierName = t.partyName,
                    itemId = bl.itemId,
                    rate = bl.rate
                )
            }
        }
        val raw = ReorderEngine.buildLowStockGroups(
            items = inputs,
            purchaseHistory = hist,
            includeOutWithoutMinStock = (filterMode != "min")
        )
        if (filterMode == "out") {
            raw.mapNotNull { g ->
                val onlyOut = g.rows.filter { it.isOutOfStock }
                if (onlyOut.isEmpty()) null else g.copy(rows = onlyOut)
            }
        } else raw
    }

    val totalLowItems = groups.sumOf { it.rows.size }
    val totalEstValue = groups.sumOf { g ->
        g.rows.sumOf { r ->
            val q = qtyOverrides[r.itemId]?.takeIf { it > 0.0 } ?: r.suggestedQty
            q * r.unitCost
        }
    }

    val canvasBg = MaterialTheme.colorScheme.background
    val primaryTone = MaterialTheme.colorScheme.primary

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
                            Text("Auto Reorder List", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = TextDark)
                            Text("Supplier-wise low stock purchase list", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            // Summary + Filter chips
            Column(
                modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("$totalLowItems item(s) to reorder", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = SaleRed)
                    Text("Est. $curSym ${"%.0f".format(Locale.US, totalEstValue)}", fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("all" to "All Low", "out" to "Out of Stock", "min" to "Below Min").forEach { (k, lbl) ->
                        FilterChip(selected = filterMode == k, onClick = { filterMode = k }, label = { Text(lbl, fontSize = 11.5.sp) })
                    }
                }
            }
            HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)

            if (groups.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(44.dp))
                        Text("Sabhi items sufficient stock me hain!", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(groups, key = { "${it.supplierId}_${it.supplierName}" }) { group ->
                        val supParty = parties.find { it.id == group.supplierId }
                            ?: parties.find { group.supplierName != ReorderEngine.UNASSIGNED_SUPPLIER && it.name.equals(group.supplierName, true) }
                        val grpEst = group.rows.sumOf { r ->
                            val q = qtyOverrides[r.itemId]?.takeIf { it > 0.0 } ?: r.suggestedQty
                            q * r.unitCost
                        }

                        Surface(
                            color = CardWhite,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(0.8.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(group.supplierName, fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${group.rows.size} item(s) • Est. $curSym ${"%.0f".format(Locale.US, grpEst)}", fontSize = 11.sp, color = TextMuted)
                                    }
                                    Surface(color = WarningLight, shape = RoundedCornerShape(8.dp)) {
                                        Text(
                                            if (group.supplierName == ReorderEngine.UNASSIGNED_SUPPLIER) "No History" else "Last Supplier",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = WarningOrange,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                group.rows.forEach { row ->
                                    val ordQty = qtyOverrides[row.itemId]?.takeIf { it > 0.0 } ?: row.suggestedQty
                                    Surface(
                                        color = SurfaceTonal,
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(0.6.dp, BorderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(row.name, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    "Stk: ${fmtItemNum(row.currentStock)} / Min: ${fmtItemNum(row.minStock)} ${row.unit}",
                                                    fontSize = 10.sp,
                                                    color = if (row.isOutOfStock) SaleRed else WarningOrange,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                            IconButton(
                                                onClick = { qtyOverrides[row.itemId] = (ordQty - 1.0).coerceAtLeast(1.0) },
                                                modifier = Modifier.size(30.dp)
                                            ) { Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                            Text(fmtItemNum(ordQty), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                            IconButton(
                                                onClick = { qtyOverrides[row.itemId] = ordQty + 1.0 },
                                                modifier = Modifier.size(30.dp)
                                            ) { Icon(Icons.Default.Add, contentDescription = null, tint = primaryTone, modifier = Modifier.size(15.dp)) }
                                        }
                                    }
                                }

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            val msg = ReorderEngine.buildSupplierOrderText(firm.name, group, qtyOverrides)
                                            WhatsAppShareHelper.sendToWhatsApp(context, supParty?.phone.orEmpty(), msg, "Send Order to ${group.supplierName}")
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.Chat, contentDescription = null, tint = SuccessGreen, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("WhatsApp", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Button(
                                        onClick = {
                                            val billLines = group.rows.map { r ->
                                                val q = qtyOverrides[r.itemId]?.takeIf { it > 0.0 } ?: r.suggestedQty
                                                val taxable = AccountingEngine.round2(q * r.unitCost)
                                                val tax = AccountingEngine.round2(taxable * (r.gstPct / 100.0))
                                                val tot = AccountingEngine.round2(taxable + tax)
                                                BillLine(
                                                    itemId = r.itemId,
                                                    name = r.name,
                                                    unit = r.unit,
                                                    qty = q,
                                                    rate = r.unitCost,
                                                    gst = r.gstPct,
                                                    taxable = taxable,
                                                    tax = tax,
                                                    total = tot,
                                                    hsn = r.hsn,
                                                    baseQty = q
                                                )
                                            }
                                            val totSum = AccountingEngine.round2(billLines.sumOf { it.total })
                                            val draftPo = TxnEntity(
                                                id = AccountingEngine.nextId(),
                                                firmId = firm.id,
                                                type = "Purchase Order",
                                                no = "",
                                                date = today,
                                                partyId = supParty?.id ?: 0L,
                                                partyName = supParty?.name ?: if (group.supplierName == ReorderEngine.UNASSIGNED_SUPPLIER) "" else group.supplierName,
                                                total = totSum,
                                                paidAmt = 0.0,
                                                balDue = totSum,
                                                payMode = "Cash",
                                                note = "Auto Reorder PO",
                                                itemsJson = Gson().toJson(billLines)
                                            )
                                            onCreatePurchaseOrder(draftPo, supParty)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.weight(1.2f).height(42.dp)
                                    ) {
                                        Icon(Icons.Default.ShoppingCart, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text("Create PO", fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
