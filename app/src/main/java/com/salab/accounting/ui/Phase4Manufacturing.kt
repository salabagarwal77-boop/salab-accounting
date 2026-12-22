package com.salab.accounting.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.BomEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.ProductionEntity
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

data class BomMaterial(val itemId: Long, val name: String, val unit: String, val qty: Double, val rate: Double)
data class BomExtraCost(val name: String, val amount: Double)

fun parseBomMaterials(json: String): List<BomMaterial> = try {
    val type = object : TypeToken<List<BomMaterial>>() {}.type
    Gson().fromJson<List<BomMaterial>>(json, type) ?: emptyList()
} catch (_: Exception) { emptyList() }

fun parseBomExtras(json: String): List<BomExtraCost> = try {
    val type = object : TypeToken<List<BomExtraCost>>() {}.type
    Gson().fromJson<List<BomExtraCost>>(json, type) ?: emptyList()
} catch (_: Exception) { emptyList() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManufacturingSheet(
    firmId: Long,
    items: List<ItemEntity>,
    boms: List<BomEntity>,
    productions: List<ProductionEntity>,
    onBack: () -> Unit,
    onSaveBom: (BomEntity) -> Unit,
    onDeleteBom: (BomEntity) -> Unit,
    onProduceBatch: (bom: BomEntity, qtyProduced: Double, mats: List<BomMaterial>, extraOverheadBatch: Double, date: String) -> Unit,
    onDeleteProduction: (ProductionEntity) -> Unit
) {
    var showAddBom by remember { mutableStateOf(false) }
    var producingBom by remember { mutableStateOf<BomEntity?>(null) }
    var deletingProd by remember { mutableStateOf<ProductionEntity?>(null) }
    var selectedSubTab by remember { mutableStateOf("boms") }

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
                },
                title = { Text("Manufacturing & BOM", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                actions = {
                    TextButton(onClick = { showAddBom = true }) {
                        Icon(Icons.Default.Add, null, tint = BrandBlue)
                        Text("New Formula", color = BrandBlue, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TabPill("BOM Formulas (${boms.size})", selectedSubTab == "boms", Modifier.weight(1f)) { selectedSubTab = "boms" }
                TabPill("History (${productions.size})", selectedSubTab == "history", Modifier.weight(1f)) { selectedSubTab = "history" }
            }
            Spacer(Modifier.height(10.dp))

            if (selectedSubTab == "boms") {
                if (boms.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Koi BOM formula nahi hai. Upar + New Formula dabayein.", color = TextMuted, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(boms) { b ->
                            val mats = parseBomMaterials(b.materialsJson)
                            val extras = parseBomExtras(b.extraListJson)
                            val batchCost = mats.sumOf { it.qty * it.rate } + extras.sumOf { it.amount }
                            Surface(color = CardWhite, shape = RoundedCornerShape(12.dp), shadowElevation = 1.dp) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            if (b.variantName.isNotBlank()) "${b.fgName} (${b.variantName})" else b.fgName,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp
                                        )
                                        Text(
                                            "Out: ${b.outQty} • ${mats.size} RM • Cost: ₹%.2f".format(batchCost),
                                            fontSize = 11.sp,
                                            color = TextMuted
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = { producingBom = b }) {
                                            Icon(Icons.Default.PlayArrow, contentDescription = "Produce", tint = SuccessGreen)
                                        }
                                        IconButton(onClick = { onDeleteBom(b) }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = SaleRed)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (productions.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Abhi koi production entry nahi hui.", color = TextMuted, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(productions, key = { it.id }) { p ->
                            val oh = AccountingEngine.parseProdOverhead(p)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    ListCard(
                                        title = "${p.fgName} (+${p.qtyProduced})",
                                        sub = "${p.date} • Unit: ₹%.2f${if (oh > 0.01) " • OH: ₹%.0f".format(oh) else ""}".format(p.unitCost),
                                        amount = "₹ %.2f".format(p.totalCost),
                                        tag = "Produced",
                                        amtColor = SuccessGreen
                                    )
                                }
                                IconButton(onClick = { deletingProd = p }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Rollback Production", tint = SaleRed)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddBom && items.isNotEmpty()) {
        AddBomDialog(
            firmId = firmId,
            items = items,
            onDismiss = { showAddBom = false },
            onSave = { bom ->
                onSaveBom(bom)
                showAddBom = false
            }
        )
    }

    producingBom?.let { bom ->
        ProduceDialog(
            bom = bom,
            onDismiss = { producingBom = null },
            onConfirmBatch = { qty, mats, exBatch, dt ->
                onProduceBatch(bom, qty, mats, exBatch, dt)
                producingBom = null
            }
        )
    }

    deletingProd?.let { prod ->
        AlertDialog(
            onDismissRequest = { deletingProd = null },
            title = { Text("Delete & Rollback Batch?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("${prod.fgName} (+${prod.qtyProduced}) reverse hoga: Finished Good stock ghatega aur saare Raw Materials wapas add ho jayenge.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        onDeleteProduction(prod)
                        deletingProd = null
                    }
                ) { Text("Rollback & Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingProd = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddBomDialog(
    firmId: Long,
    items: List<ItemEntity>,
    onDismiss: () -> Unit,
    onSave: (BomEntity) -> Unit
) {
    var fgItem by remember { mutableStateOf(items.first()) }
    var fgExp by remember { mutableStateOf(false) }
    var outQtyText by remember { mutableStateOf("1") }
    var variantText by remember { mutableStateOf("") }
    var rmItem by remember { mutableStateOf(items.first()) }
    var rmExp by remember { mutableStateOf(false) }
    var rmQtyText by remember { mutableStateOf("1") }
    var extraName by remember { mutableStateOf("Labour") }
    var extraAmtText by remember { mutableStateOf("0") }
    val mats = remember { mutableStateListOf<BomMaterial>() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Setup BOM Formula", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExposedDropdownMenuBox(expanded = fgExp, onExpandedChange = { fgExp = !fgExp }) {
                    OutlinedTextField(
                        value = fgItem.name,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Finished Good *") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fgExp) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = fgExp, onDismissRequest = { fgExp = false }) {
                        items.forEach { it ->
                            DropdownMenuItem(text = { Text(it.name) }, onClick = { fgItem = it; fgExp = false })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = outQtyText, onValueChange = { outQtyText = it }, label = { Text("Out Qty") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = variantText, onValueChange = { variantText = it }, label = { Text("Size (Opt)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                HorizontalDivider()
                ExposedDropdownMenuBox(expanded = rmExp, onExpandedChange = { rmExp = !rmExp }) {
                    OutlinedTextField(
                        value = rmItem.name,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Add Raw Material") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = rmExp) },
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = rmExp, onDismissRequest = { rmExp = false }) {
                        items.forEach { it ->
                            DropdownMenuItem(text = { Text("${it.name} (₹${it.purchRate})") }, onClick = { rmItem = it; rmExp = false })
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = rmQtyText, onValueChange = { rmQtyText = it }, label = { Text("RM Qty") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(onClick = {
                        val q = rmQtyText.toDoubleOrNull() ?: 0.0
                        if (q > 0) {
                            mats.add(BomMaterial(rmItem.id, rmItem.name, rmItem.unit, q, rmItem.purchRate))
                            rmQtyText = "1"
                        }
                    }) { Text("+ RM") }
                }
                mats.forEachIndexed { i, m ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${m.name}: ${m.qty} ${m.unit}", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 6.dp))
                        Text("₹%.1f".format(m.qty * m.rate), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = extraName, onValueChange = { extraName = it }, label = { Text("Extra Cost") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = extraAmtText, onValueChange = { extraAmtText = it }, label = { Text("₹") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val outQ = outQtyText.toDoubleOrNull() ?: 1.0
                    val exAmt = extraAmtText.toDoubleOrNull() ?: 0.0
                    val extras = if (exAmt > 0) listOf(BomExtraCost(extraName.ifBlank { "Labour" }, exAmt)) else emptyList()
                    onSave(
                        BomEntity(
                            id = System.currentTimeMillis(),
                            firmId = firmId,
                            fgId = fgItem.id,
                            fgName = fgItem.name,
                            variantName = variantText.trim(),
                            outQty = if (outQ > 0) outQ else 1.0,
                            materialsJson = Gson().toJson(mats),
                            extraListJson = Gson().toJson(extras)
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
            ) { Text("Save Formula") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ProduceDialog(
    bom: BomEntity,
    onDismiss: () -> Unit,
    onConfirmBatch: (qtyProduced: Double, mats: List<BomMaterial>, extraOverheadBatch: Double, date: String) -> Unit
) {
    var qtyText by remember { mutableStateOf(bom.outQty.toString()) }
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    val mats = parseBomMaterials(bom.materialsJson)
    val extras = parseBomExtras(bom.extraListJson)
    val extraBatchSum = extras.sumOf { it.amount }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Produce: ${bom.fgName}", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it },
                    label = { Text("Quantity to Produce") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                val q = qtyText.toDoubleOrNull() ?: 0.0
                val factor = if (bom.outQty > 0) q / bom.outQty else 0.0
                val rmCost = mats.sumOf { (it.qty * factor) * it.rate }
                val exCost = extraBatchSum * factor
                val totalCost = rmCost + exCost
                Text("RM Cost: ₹ %.2f  •  Overhead: ₹ %.2f".format(rmCost, exCost), fontSize = 11.5.sp, color = TextMuted)
                Text("Total Batch Cost: ₹ %.2f".format(totalCost), fontWeight = FontWeight.Bold, color = BrandBlue)
                if (q > 0) {
                    Text("Unit Mfg Cost: ₹ %.2f".format(totalCost / q), fontSize = 12.sp, color = SuccessGreen)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val q = qtyText.toDoubleOrNull() ?: 0.0
                    if (q > 0) {
                        onConfirmBatch(q, mats, extraBatchSum, today)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen)
            ) { Text("Produce & Update Stock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
