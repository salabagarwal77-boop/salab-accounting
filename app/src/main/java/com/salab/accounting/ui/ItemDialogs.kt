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


// ---------- COMPATIBILITY DIALOG WRAPPER ----------

@Composable
fun AddEditItemDialog(
    firmId: Long,
    existing: ItemEntity?,
    onDismiss: () -> Unit,
    onSave: (ItemEntity) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var hsn by remember { mutableStateOf(existing?.hsn ?: "") }
    var unit by remember { mutableStateOf(existing?.unit ?: "Box") }
    var secUnit by remember { mutableStateOf(existing?.secUnit ?: "") }
    var convText by remember { mutableStateOf(existing?.conv?.takeIf { it > 0.0 }?.toString().orEmpty()) }
    var gstText by remember { mutableStateOf(existing?.gst?.toString() ?: "5") }
    var saleRateText by remember { mutableStateOf(existing?.saleRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var wholeRateText by remember { mutableStateOf(existing?.wholeRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var purchRateText by remember { mutableStateOf(existing?.purchRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var stockText by remember { mutableStateOf(existing?.stock?.takeIf { it != 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var minStockText by remember { mutableStateOf(existing?.minStock?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var variantsText by remember {
        mutableStateOf(
            existing?.let { parseVariants(it.variantsJson).joinToString(", ") { v -> v.name } } ?: ""
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add New Item" else "Edit Item", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Item Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = hsn, onValueChange = { hsn = it }, label = { Text("HSN") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = gstText, onValueChange = { gstText = it }, label = { Text("GST %") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("Primary Unit") }, singleLine = true, modifier = Modifier.weight(1f))
                    val hasVars = existing?.let { parseVariants(it.variantsJson).isNotEmpty() } == true || variantsText.isNotBlank()
                    OutlinedTextField(value = if (hasVars && existing != null) "%.2f".format(parseVariants(existing.variantsJson).sumOf { it.stock }) else stockText, onValueChange = { if (!hasVars) stockText = it }, readOnly = hasVars && existing != null, label = { Text(if (hasVars && existing != null) "Stock (Matrix)" else "Stock") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = secUnit, onValueChange = { secUnit = it }, label = { Text("Sec Unit (e.g. Pcs)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = convText, onValueChange = { convText = it }, label = { Text("1 Primary = ? Sec") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = saleRateText, onValueChange = { saleRateText = cleanNumericTyping(saleRateText, it) }, placeholder = { Text("0") }, label = { Text("Sale Rate") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = wholeRateText, onValueChange = { wholeRateText = cleanNumericTyping(wholeRateText, it) }, placeholder = { Text("0") }, label = { Text("Wholesale") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = purchRateText, onValueChange = { purchRateText = cleanNumericTyping(purchRateText, it) }, placeholder = { Text("0") }, label = { Text("Purch Cost") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = minStockText, onValueChange = { minStockText = cleanNumericTyping(minStockText, it) }, placeholder = { Text("0") }, label = { Text("Min Alert") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = variantsText,
                    onValueChange = { variantsText = it },
                    label = { Text("Sizes (e.g. 45, 50, 55, 60)") },
                    placeholder = { Text("Comma separated") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        val parsedGst = if (gstText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(gstText)
                        val parsedSale = if (saleRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(saleRateText)
                        val parsedWhole = if (wholeRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(wholeRateText)
                        val parsedPurch = if (purchRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(purchRateText)
                        val parsedConv = if (convText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(convText)
                        val parsedMin = if (minStockText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(minStockText)
                        if (parsedGst == null || !AccountingEngine.isValidGstPct(parsedGst)) {
                            Toast.makeText(context, "GST % 0 se 100 ke beech hona chahiye", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        if (parsedSale == null || parsedSale < 0.0 || parsedWhole == null || parsedWhole < 0.0 || parsedPurch == null || parsedPurch < 0.0) {
                            Toast.makeText(context, "Rates negative nahi ho sakte", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        if (parsedConv == null || parsedConv < 0.0 || parsedMin == null || parsedMin < 0.0) {
                            Toast.makeText(context, "Conversion / Min Alert negative nahi ho sakta", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        val rawVarNames = variantsText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        val dupVarNames = AccountingEngine.findDuplicateVariantNames(rawVarNames)
                        if (dupVarNames.isNotEmpty()) {
                            Toast.makeText(context, "Duplicate size naam hatayein: ${dupVarNames.joinToString(", ")}", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        val oldVars = existing?.let { parseVariants(it.variantsJson) } ?: emptyList()
                        val newVars = rawVarNames.map { sz ->
                            val prev = oldVars.find { it.name.equals(sz, ignoreCase = true) }
                            SizeVariant(name = sz, stock = prev?.stock ?: 0.0, rate = prev?.rate ?: parsedSale, wholeRate = prev?.wholeRate ?: 0.0, remark = prev?.remark, barcode = prev?.barcode)
                        }
                        val totalStock = if (newVars.isNotEmpty()) newVars.sumOf { it.stock } else (AccountingEngine.parseFiniteDoubleOrNull(stockText) ?: 0.0)
                        onSave(
                            ItemEntity(
                                id = existing?.id ?: AccountingEngine.nextId(),
                                firmId = firmId,
                                name = name.trim(),
                                type = existing?.type ?: "Goods",
                                code = existing?.code ?: "",
                                hsn = hsn.trim(),
                                gst = parsedGst,
                                unit = unit.trim().ifBlank { "Pcs" },
                                secUnit = secUnit.trim(),
                                conv = parsedConv,
                                saleRate = parsedSale,
                                wholeRate = parsedWhole,
                                purchRate = parsedPurch,
                                stock = totalStock,
                                minStock = parsedMin,
                                variantsJson = variantsToJson(newVars)
                            )
                        )
                    } else {
                        Toast.makeText(context, "Item Name required hai", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ---------- VARIANT-AWARE STOCK ADJUST DIALOG ----------

@Composable
fun StockAdjustDialog(
    item: ItemEntity,
    initialVariantName: String = "",
    godowns: List<GodownEntity> = emptyList(),
    onDismiss: () -> Unit,
    onAdjustVariant: ((variantName: String, signedDelta: Double, reason: String) -> Unit)? = null,
    onAdjustVariantGodown: ((variantName: String, signedDelta: Double, reason: String, godownName: String) -> Unit)? = null,
    onAdjust: (ItemEntity) -> Unit
) {
    val context = LocalContext.current
    val variants = remember(item.variantsJson) { parseVariants(item.variantsJson) }
    val godownMap = remember(item.godownStocksJson) { AccountingEngine.parseGodownMap(item.godownStocksJson) }
    var selectedGodown by remember(item.id, godowns) { mutableStateOf(godowns.firstOrNull()?.name.orEmpty()) }
    var selectedVariant by remember(item.id, initialVariantName) {
        mutableStateOf(
            if (variants.isNotEmpty()) {
                variants.find { it.name.equals(initialVariantName, true) }?.name ?: variants.first().name
            } else ""
        )
    }
    var deltaText by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var isAdd by remember { mutableStateOf(true) }

    val curStock = if (variants.isNotEmpty() && selectedVariant.isNotBlank()) {
        variants.find { it.name.equals(selectedVariant, true) }?.stock ?: 0.0
    } else item.stock

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adjust Stock: ${item.name}", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (variants.isNotEmpty()) {
                    Text("Select Variant / Size", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        variants.forEach { v ->
                            FilterChip(
                                selected = selectedVariant.equals(v.name, true),
                                onClick = { selectedVariant = v.name },
                                label = { Text("${v.name} (${fmtItemNum(v.stock)})", fontSize = 11.5.sp) }
                            )
                        }
                    }
                }
                Text(
                    "Current Stock${if (selectedVariant.isNotBlank()) " ($selectedVariant)" else ""}: ${fmtItemNum(curStock)} ${item.unit}",
                    fontWeight = FontWeight.SemiBold,
                    color = BrandBlue
                )
                if (godowns.isNotEmpty()) {
                    Text("Godown / Store", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        godowns.forEach { g ->
                            val gKey = AccountingEngine.resolveGodownKey(godownMap, g.name)
                            val gQty = godownMap[gKey] ?: 0.0
                            FilterChip(
                                selected = selectedGodown.equals(g.name, ignoreCase = true),
                                onClick = { selectedGodown = g.name },
                                label = { Text("${g.name}${if (godownMap.isNotEmpty()) " (${fmtItemNum(gQty)})" else ""}", fontSize = 11.sp) }
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = isAdd, onClick = { isAdd = true }, label = { Text("+ Add Stock") })
                    FilterChip(selected = !isAdd, onClick = { isAdd = false }, label = { Text("- Reduce") })
                }
                OutlinedTextField(
                    value = deltaText,
                    onValueChange = { deltaText = it },
                    label = { Text("Quantity (${item.unit})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val d = AccountingEngine.parseFiniteDoubleOrNull(deltaText)
                    if (d == null || d <= 0.0) {
                        Toast.makeText(context, "Valid Quantity (> 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val signedDelta = if (isAdd) d else -d
                    val cleanReason = reason.trim().ifBlank { "Manual Stock Adjust" }
                    if (onAdjustVariantGodown != null) {
                        onAdjustVariantGodown(selectedVariant, signedDelta, cleanReason, selectedGodown)
                    } else if (onAdjustVariant != null) {
                        onAdjustVariant(selectedVariant, signedDelta, cleanReason)
                    } else {
                        val newStock = item.stock + signedDelta
                        onAdjust(item.copy(stock = newStock))
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Update") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ItemStockHistoryDialog(
    item: ItemEntity,
    txns: List<TxnEntity>,
    productions: List<ProductionEntity>,
    onDismiss: () -> Unit
) {
    val historyRows = remember(item.id, txns, productions) {
        val list = mutableListOf<Triple<String, String, String>>()
        txns.forEach { t ->
            val lines: List<BillLine> = AccountingEngine.safeParseBillLines(t.itemsJson)
            lines.filter { it.itemId == item.id }.forEach { l ->
                val sign = when (t.type) {
                    "Sale", "Delivery Challan", "Purchase Return" -> "-"
                    "Purchase", "Sale Return" -> "+"
                    else -> ""
                }
                val vqMap = l.variantQtys
                val vStr = when {
                    !vqMap.isNullOrEmpty() -> " [${vqMap.entries.filter { it.value > 0 }.joinToString(",") { "${it.key}:${fmtItemNum(it.value)}" }}]"
                    !l.variantName.isNullOrBlank() -> " [${l.variantName}]"
                    else -> ""
                }
                list.add(Triple(t.date, "${t.type} #${t.no} • ${t.partyName}$vStr", if (l.freeQty > 0.0) "$sign${fmtItemNum(l.qty)} (+${fmtItemNum(l.freeQty)} Free) ${l.unit}" else "$sign${fmtItemNum(l.qty)} ${l.unit}"))
            }
            if (t.type == "Godown Transfer" && AccountingEngine.parseGodownXferLink(t.note)?.itemId == item.id) {
                list.add(Triple(t.date, "Godown: ${t.partyName}", "${fmtItemNum(t.total)} ${item.unit}"))
            }
            if (t.type == "Stock Adjust") {
                AccountingEngine.parseStockAdjLink(t.note)?.takeIf { it.itemId == item.id }?.let { adj ->
                    val sgn = if (adj.signedDelta >= 0) "+" else ""
                    val vTag = if (adj.variantName.isNotBlank()) " (${adj.variantName})" else ""
                    list.add(Triple(t.date, "Stock Adjust$vTag", "$sgn${fmtItemNum(adj.signedDelta)} ${item.unit}"))
                }
            }
        }
        productions.forEach { p ->
            val pv = AccountingEngine.parseProdVariant(p)
            if (p.fgId == item.id) {
                list.add(Triple(p.date, "Produced (BOM)${if (pv.isNotBlank()) " [$pv]" else ""}", "+${fmtItemNum(p.qtyProduced)} ${item.unit}"))
            }
            AccountingEngine.parseProdUsedList(p.note).filter { !it.isFg && it.itemId == item.id }.forEach { rm ->
                list.add(Triple(p.date, "BOM RM Used (${p.fgName}${if (pv.isNotBlank()) " $pv" else ""})", "-${"%.2f".format(rm.qty)} ${item.unit}"))
            }
        }
        list.sortedByDescending { it.first }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stock Ledger: ${item.name}", fontWeight = FontWeight.Bold, fontSize = 15.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Current Stock: ${fmtItemNum(item.stock)} ${item.unit}", fontWeight = FontWeight.SemiBold, color = BrandBlue)
                if (historyRows.isEmpty()) {
                    Text("Abhi is item ka koi movement history nahi hai.", color = TextMuted, fontSize = 12.sp)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(historyRows) { (dt, desc, qtyStr) ->
                            Surface(color = BgLight, shape = RoundedCornerShape(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(desc, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                        Text(dt, fontSize = 10.sp, color = TextMuted)
                                    }
                                    Text(
                                        qtyStr,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (qtyStr.startsWith("-")) SaleRed else SuccessGreen
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
