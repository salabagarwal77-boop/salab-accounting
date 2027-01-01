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
import com.salab.accounting.features.barcode.BarcodeLogic
import com.salab.accounting.features.barcode.BarcodeScannerSheet
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs


// ---------- FULL-SCREEN ADD / EDIT ITEM EDITOR (MATCHES 1000179880.jpg & 1000179881.jpg!) ----------

private data class EditableVariantRow(
    val id: Long,
    val origName: String,
    val name: String,
    val stockText: String,
    val rateText: String,
    val wholeRate: Double = 0.0,
    val remark: String? = null,
    val barcode: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemEditorScreen(
    firmId: Long,
    existing: ItemEntity?,
    boms: List<BomEntity>,
    onBack: () -> Unit,
    onOpenBomEditor: (savedItem: ItemEntity, variantName: String) -> Unit,
    onDelete: ((ItemEntity) -> Unit)? = null,
    onSave: (item: ItemEntity, renamedVariantMap: Map<String, String>) -> Unit
) {
    val context = LocalContext.current
    val taxCfg = remember { AppPrefs.getTaxGstSettings(context) }
    val itemCfg = remember { AppPrefs.getItemSettings(context) }
    val existingMeta = remember(existing?.id) {
        existing?.let { AppPrefs.getItemMeta(context, it.id) } ?: ItemExtraMeta()
    }

    var isProduct by remember(existing?.id) {
        mutableStateOf(
            when {
                itemCfg.itemType == "Products Only" -> true
                itemCfg.itemType == "Services Only" -> false
                else -> existing?.type != "Service"
            }
        )
    }
    var name by remember(existing?.id) { mutableStateOf(existing?.name ?: "") }
    val draftItemId = remember(existing?.id) { existing?.id ?: AccountingEngine.nextId() }
    var code by remember(existing?.id) { mutableStateOf(existing?.code ?: "") }
    var showItemBarcodeScanner by remember { mutableStateOf(false) }
    var scanningVariantIdx by remember { mutableStateOf<Int?>(null) }
    var hsn by remember(existing?.id) { mutableStateOf(existing?.hsn ?: "") }
    var description by remember(existing?.id) { mutableStateOf(existingMeta.description) }
    var batchTracking by remember(existing?.id) { mutableStateOf(existingMeta.batchTracking) }
    var categoryText by remember(existing?.id) { mutableStateOf(existingMeta.rateRangeGroup.orEmpty()) }
    var packingText by remember(existing?.id) { mutableStateOf(existingMeta.packingLabel.orEmpty()) }
    var mrpText by remember(existing?.id) { mutableStateOf(if (existingMeta.mrp > 0.0) fmtItemNum(existingMeta.mrp) else "") }
    var custom1Text by remember(existing?.id) { mutableStateOf(existingMeta.customField1.orEmpty()) }
    var custom2Text by remember(existing?.id) { mutableStateOf(existingMeta.customField2.orEmpty()) }

    val initUnit = existing?.unit?.ifBlank { "" }
        ?: if (itemCfg.defaultUnitEnabled) itemCfg.defaultUnit.ifBlank { "Box" } else "Box"
    var unit by remember(existing?.id) { mutableStateOf(initUnit.ifBlank { "Box" }) }
    var secUnit by remember(existing?.id) { mutableStateOf(existing?.secUnit ?: "") }
    var convText by remember(existing?.id) { mutableStateOf(existing?.conv?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var showUnitDialog by remember { mutableStateOf(false) }

    var saleRateText by remember(existing?.id) { mutableStateOf(existing?.saleRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var saleTaxIncl by remember(existing?.id) { mutableStateOf(existingMeta.saleTaxIncl) }
    var saleTaxExp by remember { mutableStateOf(false) }
    var discOnSaleText by remember(existing?.id) { mutableStateOf(if (existingMeta.discOnSalePct > 0.0) fmtItemNum(existingMeta.discOnSalePct) else "") }

    var showWholesale by remember(existing?.id) { mutableStateOf(itemCfg.wholesalePriceEnabled || (existing?.wholeRate ?: 0.0) > 0.0) }
    var wholeRateText by remember(existing?.id) { mutableStateOf(existing?.wholeRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }

    var purchRateText by remember(existing?.id) { mutableStateOf(existing?.purchRate?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }
    var purchTaxIncl by remember(existing?.id) { mutableStateOf(existingMeta.purchTaxIncl) }
    var purchTaxExp by remember { mutableStateOf(false) }

    var gstText by remember(existing?.id) { mutableStateOf(if (existing != null) fmtItemNum(existing.gst) else "5") }
    var gstExp by remember { mutableStateOf(false) }

    var stockText by remember(existing?.id) { mutableStateOf(if (existing != null) fmtItemNum(existing.stock) else "") }
    var minStockText by remember(existing?.id) { mutableStateOf(existing?.minStock?.takeIf { it > 0.0 }?.let { fmtItemNum(it) }.orEmpty()) }

    var bulkVariantInput by remember { mutableStateOf("") }
    var activeTab by remember { mutableStateOf("general") } // general, pricing, stock, variants
    var confirmDelete by remember { mutableStateOf(false) }
    var deletingVariantIdx by remember { mutableStateOf<Int?>(null) }

    val variantRows = remember(existing?.id) {
        mutableStateListOf<EditableVariantRow>().apply {
            existing?.let { ex ->
                parseVariants(ex.variantsJson).forEachIndexed { idx, v ->
                    add(
                        EditableVariantRow(
                            id = idx.toLong() + 1L,
                            origName = v.name,
                            name = v.name,
                            stockText = fmtItemNum(v.stock),
                            rateText = if (v.rate > 0.0) fmtItemNum(v.rate) else "",
                            wholeRate = v.wholeRate,
                            remark = v.remark,
                            barcode = v.barcode.orEmpty()
                        )
                    )
                }
            }
        }
    }
    var nextRowId by remember { mutableStateOf(1000L) }

    val hasVariants = variantRows.any { it.name.trim().isNotBlank() }
    val variantTotalStock = variantRows.filter { it.name.trim().isNotBlank() }.sumOf { AccountingEngine.parseFiniteDoubleOrNull(it.stockText) ?: 0.0 }

    fun buildItemAndRenamedMap(): Pair<ItemEntity, Map<String, String>>? {
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            Toast.makeText(context, "Item Name enter karein", Toast.LENGTH_SHORT).show()
            return null
        }
        val itemId = draftItemId
        val parsedSaleR = if (saleRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(saleRateText)
        val parsedWholeR = if (wholeRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(wholeRateText)
        val parsedPurchR = if (purchRateText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(purchRateText)
        val parsedGst = if (gstText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(gstText)
        val parsedConv = if (convText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(convText)
        val parsedMinStk = if (minStockText.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(minStockText)
        if (parsedSaleR == null || parsedSaleR < 0.0 || parsedWholeR == null || parsedWholeR < 0.0 || parsedPurchR == null || parsedPurchR < 0.0) {
            Toast.makeText(context, "Sale / Wholesale / Purchase rate 0 ya usse zyada hona chahiye", Toast.LENGTH_LONG).show()
            return null
        }
        if (parsedGst == null || !AccountingEngine.isValidGstPct(parsedGst)) {
            Toast.makeText(context, "GST % 0 se 100 ke beech hona chahiye", Toast.LENGTH_LONG).show()
            return null
        }
        if (parsedConv == null || parsedConv < 0.0 || parsedMinStk == null || parsedMinStk < 0.0) {
            Toast.makeText(context, "Conversion / Min Stock negative nahi ho sakta", Toast.LENGTH_LONG).show()
            return null
        }
        val dupVarNames = AccountingEngine.findDuplicateVariantNames(variantRows.map { it.name })
        if (dupVarNames.isNotEmpty()) {
            Toast.makeText(context, "Duplicate size/variant naam hatayein: ${dupVarNames.joinToString(", ")}", Toast.LENGTH_LONG).show()
            return null
        }
        val saleR = parsedSaleR
        val wholeR = parsedWholeR
        val purchR = parsedPurchR
        val gstVal = parsedGst
        val convVal = parsedConv
        val minStk = parsedMinStk

        val origVarsAuthoritative = existing?.let { parseVariants(it.variantsJson) } ?: emptyList()
        val renamedMap = linkedMapOf<String, String>()
        val cleanVariants = variantRows
            .filter { it.name.trim().isNotBlank() }
            .map { vr ->
                val vName = vr.name.trim()
                if (vr.origName.isNotBlank() && !vr.origName.equals(vName, ignoreCase = false)) {
                    renamedMap[vr.origName] = vName
                }
                val authoritativeStock = if (existing != null && vr.origName.isNotBlank()) {
                    origVarsAuthoritative.find { it.name.equals(vr.origName, true) }?.stock ?: (AccountingEngine.parseFiniteDoubleOrNull(vr.stockText) ?: 0.0)
                } else {
                    AccountingEngine.parseFiniteDoubleOrNull(vr.stockText) ?: 0.0
                }
                SizeVariant(
                    name = vName,
                    stock = authoritativeStock,
                    rate = AccountingEngine.parseFiniteDoubleOrNull(vr.rateText) ?: saleR,
                    wholeRate = vr.wholeRate,
                    remark = vr.remark,
                    barcode = vr.barcode.trim().ifBlank { null }
                )
            }
        val totalStock = if (cleanVariants.isNotEmpty()) cleanVariants.sumOf { it.stock } else (AccountingEngine.parseFiniteDoubleOrNull(stockText) ?: 0.0)

        AppPrefs.setItemMeta(
            context,
            itemId,
            ItemExtraMeta(
                description = description.trim(),
                batchTracking = batchTracking,
                saleTaxIncl = saleTaxIncl,
                purchTaxIncl = purchTaxIncl,
                discOnSalePct = (AccountingEngine.parseFiniteDoubleOrNull(discOnSaleText) ?: 0.0).coerceIn(0.0, 100.0),
                rateRangeGroup = categoryText.trim().uppercase(Locale.US).takeIf { it.isNotEmpty() },
                packingLabel = packingText.trim().takeIf { it.isNotEmpty() },
                rateRemark = existingMeta.rateRemark,
                mrp = AccountingEngine.parseFiniteDoubleOrNull(mrpText) ?: 0.0,
                customField1 = custom1Text.trim().takeIf { it.isNotEmpty() },
                customField2 = custom2Text.trim().takeIf { it.isNotEmpty() },
                openingPurchRate = if (existing == null) purchR.takeIf { it > 0.0 } else (existingMeta.openingPurchRate ?: purchR.takeIf { it > 0.0 })
            )
        )

        val item = ItemEntity(
            id = itemId,
            firmId = firmId,
            name = cleanName,
            type = if (isProduct) "Goods" else "Service",
            code = code.trim(),
            hsn = hsn.trim(),
            gst = gstVal,
            unit = unit.trim().ifBlank { "Pcs" },
            secUnit = secUnit.trim(),
            conv = convVal,
            saleRate = saleR,
            wholeRate = wholeR,
            purchRate = purchR,
            stock = totalStock,
            minStock = minStk,
            variantsJson = variantsToJson(cleanVariants),
            godownStocksJson = existing?.godownStocksJson ?: "{}"
        )
        return item to renamedMap
    }

    val itemBoms = remember(existing?.id, boms) {
        existing?.let { ex -> boms.filter { it.fgId == ex.id } } ?: emptyList()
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
                    title = { Text(if (existing == null) "Add Item" else "Edit Item", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark) }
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
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { if (existing != null && onDelete != null) confirmDelete = true else onBack() },
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (existing != null && onDelete != null) SaleRedLight else SurfaceTonal,
                                contentColor = if (existing != null && onDelete != null) SaleRed else TextDark
                            ),
                            border = BorderStroke(1.dp, if (existing != null && onDelete != null) SaleRed.copy(alpha = 0.3f) else BorderSubtle),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text(if (existing != null && onDelete != null) "Delete" else "Cancel", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                        Button(
                            onClick = {
                                buildItemAndRenamedMap()?.let { (itm, rMap) ->
                                    onSave(itm, rMap)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SaleRed, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text(if (existing == null) "Save" else "Edit / Save", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .imePadding()
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Product / Services Switch Card
            Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (itemCfg.itemType == "Products and Services") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Product", fontWeight = if (isProduct) FontWeight.Bold else FontWeight.Normal, color = if (isProduct) TextDark else TextMuted, fontSize = 14.sp)
                            Spacer(Modifier.width(10.dp))
                            Switch(checked = !isProduct, onCheckedChange = { isProduct = !it })
                            Spacer(Modifier.width(10.dp))
                            Text("Services", fontWeight = if (!isProduct) FontWeight.Bold else FontWeight.Normal, color = if (!isProduct) TextDark else TextMuted, fontSize = 14.sp)
                        }
                    }

                    // Item Name + Edit Unit pill
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Item Name *") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        if (itemCfg.itemUnitsEnabled) Surface(
                            color = primarySoft,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.22f)),
                            modifier = Modifier.clickable { showUnitDialog = true }
                        ) {
                            Text(
                                "Edit Unit",
                                color = primaryTone,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 15.dp)
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        val uStr = if (secUnit.isNotBlank() && (AccountingEngine.parseFiniteDoubleOrNull(convText) ?: 0.0) > 0.0) {
                            "1 ${unit.uppercase()} = ${convText} ${secUnit.uppercase()}"
                        } else "Unit: ${unit.uppercase()}"
                        Text(uStr, fontSize = 11.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                    }
                }
            }

            // Sub-Tabs: General | Pricing | Stock | Variants
            Surface(
                color = SurfaceTonal,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    buildList {
                        add("general" to "General")
                        add("pricing" to "Pricing")
                        if (itemCfg.stockMaintenance) add("stock" to "Stock")
                        add("variants" to "Variants (${variantRows.count { it.name.isNotBlank() }})")
                    }.forEach { (k, lbl) ->
                        val isSel = activeTab == k
                        Surface(
                            color = if (isSel) Color.White else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            border = if (isSel) BorderStroke(1.dp, primaryTone.copy(alpha = 0.2f)) else null,
                            shadowElevation = if (isSel) 1.dp else 0.dp,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { activeTab = k }
                        ) {
                            Text(
                                lbl,
                                fontSize = 12.5.sp,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSel) primaryTone else TextMuted,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                            )
                        }
                    }
                }
            }

            Surface(color = CardWhite, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (activeTab) {
                        "general" -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = code,
                                    onValueChange = { code = it },
                                    label = { Text("Item Code / Barcode") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { showItemBarcodeScanner = true }) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = "Scan Barcode", tint = BrandBlue)
                                }
                                TextButton(onClick = { code = BarcodeLogic.generateInternalEan13(draftItemId) }) {
                                    Text("Auto EAN", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                                }
                            }
                            if (hasVariants) Text("Har size/variant ka alag EAN barcode set karne ke liye Variants tab kholein.", fontSize = 10.5.sp, color = TextMuted)
                            if (itemCfg.itemCategoryEnabled) {
                                OutlinedTextField(
                                    value = categoryText,
                                    onValueChange = { categoryText = it },
                                    label = { Text("Item Category / Range") },
                                    placeholder = { Text("e.g. BLOOMER RANGE") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (taxCfg.gstEnabled && taxCfg.hsnSacEnabled && !taxCfg.compositeScheme) {
                                OutlinedTextField(
                                    value = hsn,
                                    onValueChange = { hsn = it },
                                    label = { Text("HSN / SAC Code") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (itemCfg.descriptionEnabled) {
                                OutlinedTextField(
                                    value = description,
                                    onValueChange = { description = it },
                                    label = { Text(itemCfg.descriptionLabel.ifBlank { "Description" }) },
                                    minLines = 2,
                                    maxLines = 4,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (itemCfg.showPackingField) {
                                OutlinedTextField(
                                    value = packingText,
                                    onValueChange = { packingText = it },
                                    label = { Text("Packing Label (e.g. 10 Pcs / Box)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (itemCfg.customFieldsEnabled) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedTextField(value = custom1Text, onValueChange = { custom1Text = it }, label = { Text(itemCfg.customField1Label.ifBlank { "Brand" }) }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = custom2Text, onValueChange = { custom2Text = it }, label = { Text(itemCfg.customField2Label.ifBlank { "Material" }) }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                            }
                            if (itemCfg.showBatchField) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable { batchTracking = !batchTracking },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(checked = batchTracking, onCheckedChange = { batchTracking = it })
                                    Text("Batch Tracking (Batch No. / Mfg. Date)", fontSize = 13.sp, color = TextDark)
                                }
                            }
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                            // Edit Manufacturing Details shortcut
                            if (itemCfg.manufacturingEnabled) Surface(
                                color = BrandBlueLight,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        buildItemAndRenamedMap()?.let { (itm, rMap) ->
                                            onSave(itm, rMap)
                                            onOpenBomEditor(itm, variantRows.firstOrNull { it.name.isNotBlank() }?.name?.trim() ?: "")
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(Icons.Default.Edit, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            if (itemBoms.isEmpty()) "Add Manufacturing Details (BOM)" else "Edit Manufacturing Details (${itemBoms.size} BOM)",
                                            color = BrandBlue,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.5.sp
                                        )
                                        if (hasVariants) {
                                            Text("Har variant ke liye alag BOM formula set/edit kar sakte hain", fontSize = 10.5.sp, color = BrandBlue.copy(alpha = 0.8f))
                                        }
                                    }
                                }
                            }
                        }

                        "pricing" -> {
                            Text("Sale Price", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = saleRateText,
                                    onValueChange = { saleRateText = cleanNumericTyping(saleRateText, it) }, placeholder = { Text("0") },
                                    label = { Text("Sale Price (₹)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1.2f)
                                )
                                ExposedDropdownMenuBox(
                                    expanded = saleTaxExp,
                                    onExpandedChange = { saleTaxExp = !saleTaxExp },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    OutlinedTextField(
                                        value = if (saleTaxIncl) "With Tax" else "Without Tax",
                                        onValueChange = {},
                                        readOnly = true,
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = saleTaxExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = saleTaxExp, onDismissRequest = { saleTaxExp = false }) {
                                        DropdownMenuItem(text = { Text("With Tax") }, onClick = { saleTaxIncl = true; saleTaxExp = false })
                                        DropdownMenuItem(text = { Text("Without Tax") }, onClick = { saleTaxIncl = false; saleTaxExp = false })
                                    }
                                }
                            }

                            if (itemCfg.showMrpField || itemCfg.calculateTaxOnMrp) {
                                OutlinedTextField(
                                    value = mrpText,
                                    onValueChange = { mrpText = it },
                                    label = { Text("MRP (₹)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            if (itemCfg.itemWiseDiscount) OutlinedTextField(
                                value = discOnSaleText,
                                onValueChange = { discOnSaleText = cleanNumericTyping(discOnSaleText, it) }, placeholder = { Text("0") },
                                label = { Text("Disc. On Sale Price (%)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (!showWholesale) {
                                TextButton(onClick = { showWholesale = true }) {
                                    Text("+ Add Wholesale Price", color = BrandBlue, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                OutlinedTextField(
                                    value = wholeRateText,
                                    onValueChange = { wholeRateText = cleanNumericTyping(wholeRateText, it) }, placeholder = { Text("0") },
                                    label = { Text("Wholesale Price (₹)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            HorizontalDivider(color = Color(0xFFF1F5F9))
                            Text("Purchase Price", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = purchRateText,
                                    onValueChange = { purchRateText = cleanNumericTyping(purchRateText, it) }, placeholder = { Text("0") },
                                    label = { Text("Purchase Price (₹)") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1.2f)
                                )
                                ExposedDropdownMenuBox(
                                    expanded = purchTaxExp,
                                    onExpandedChange = { purchTaxExp = !purchTaxExp },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    OutlinedTextField(
                                        value = if (purchTaxIncl) "With Tax" else "Without Tax",
                                        onValueChange = {},
                                        readOnly = true,
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = purchTaxExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = purchTaxExp, onDismissRequest = { purchTaxExp = false }) {
                                        DropdownMenuItem(text = { Text("With Tax") }, onClick = { purchTaxIncl = true; purchTaxExp = false })
                                        DropdownMenuItem(text = { Text("Without Tax") }, onClick = { purchTaxIncl = false; purchTaxExp = false })
                                    }
                                }
                            }

                            if (taxCfg.gstEnabled && !taxCfg.compositeScheme) {
                                var showCustomGstBox by remember { mutableStateOf(false) }
                                var customGstInput by remember { mutableStateOf("") }
                                var localSlabs by remember { mutableStateOf(taxCfg.taxSlabs) }
                                HorizontalDivider(color = Color(0xFFF1F5F9))
                                Text("Taxes", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                                ExposedDropdownMenuBox(expanded = gstExp, onExpandedChange = { gstExp = !gstExp }) {
                                    OutlinedTextField(
                                        value = "GST@${gstText}%",
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("Tax Rate") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = gstExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = gstExp, onDismissRequest = { gstExp = false }) {
                                        localSlabs.forEach { sVal ->
                                            val slabLbl = AccountingEngine.formatGstPct(sVal).removeSuffix("%")
                                            DropdownMenuItem(
                                                text = { Text("GST@${slabLbl}%") },
                                                onClick = { gstText = slabLbl; showCustomGstBox = false; gstExp = false }
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("+ Custom Rate %...", fontWeight = FontWeight.Bold, color = BrandBlue) },
                                            onClick = { customGstInput = gstText; showCustomGstBox = true; gstExp = false }
                                        )
                                    }
                                }
                                if (showCustomGstBox) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        OutlinedTextField(
                                            value = customGstInput,
                                            onValueChange = { customGstInput = it },
                                            label = { Text("Custom GST %") },
                                            placeholder = { Text("e.g. 1.5, 3, 7.5, 40") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(onClick = {
                                            val v = AccountingEngine.parseFiniteDoubleOrNull(customGstInput)?.let { AccountingEngine.round2(it) }
                                            if (v != null && v in 0.0..100.0) {
                                                val updatedCfg = AppPrefs.addTaxSlab(context, v)
                                                localSlabs = updatedCfg.taxSlabs
                                                gstText = AccountingEngine.formatGstPct(v).removeSuffix("%")
                                                showCustomGstBox = false
                                                Toast.makeText(context, "GST@${gstText}% set & saved to Tax List", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "0 se 100 ke beech valid GST % dalein", Toast.LENGTH_SHORT).show()
                                            }
                                        }) { Text("Apply") }
                                    }
                                }
                            }
                        }

                        "stock" -> {
                            if (hasVariants) {
                                Surface(color = BrandBlueLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Total Variant Stock: ${fmtItemStock1(variantTotalStock)} $unit", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = BrandBlue)
                                        Text(
                                            "Is item me variants hain, isliye total stock variants ke stock ka sum hota hai. Stock edit karne ke liye Variants tab kholein.",
                                            fontSize = 11.5.sp,
                                            color = TextDark
                                        )
                                        TextButton(onClick = { activeTab = "variants" }, contentPadding = PaddingValues(0.dp)) {
                                            Text("Manage Variants Stock →", fontWeight = FontWeight.Bold, color = BrandBlue)
                                        }
                                    }
                                }
                            } else {
                                OutlinedTextField(
                                    value = stockText,
                                    onValueChange = { if (existing == null) stockText = cleanNumericTyping(stockText, it) }, placeholder = { Text("0") },
                                    readOnly = existing != null,
                                    enabled = existing == null,
                                    label = { Text(if (existing == null) "Opening Stock ($unit)" else "Current Stock (Read-Only)") },
                                    supportingText = if (existing != null) {
                                        { Text("Stock badalne ke liye Item page par Adjust Stock use karein.", fontSize = 10.5.sp, color = TextMuted) }
                                    } else null,
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            OutlinedTextField(
                                value = minStockText,
                                onValueChange = { minStockText = cleanNumericTyping(minStockText, it) }, placeholder = { Text("0") },
                                label = { Text("Low Stock Alert Level ($unit)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        else -> {
                            // Full Variants Editor Tab!
                            Text(
                                "Item Variants / Sizes",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp,
                                color = TextDark
                            )
                            Text(
                                "Agar item me size/variants hain (e.g. 45, 50, 55, 60), to stock aur manufacturing variant-wise maintain hogi.",
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = bulkVariantInput,
                                    onValueChange = { bulkVariantInput = it },
                                    placeholder = { Text("e.g. 45, 50, 55, 60") },
                                    label = { Text("Add Sizes / Variants") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                                    onClick = {
                                        val added = bulkVariantInput.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                                        added.forEach { sz ->
                                            if (variantRows.none { it.name.equals(sz, ignoreCase = true) }) {
                                                nextRowId += 1L
                                                variantRows.add(
                                                    EditableVariantRow(
                                                        id = nextRowId,
                                                        origName = "",
                                                        name = sz,
                                                        stockText = "",
                                                        rateText = saleRateText
                                                    )
                                                )
                                            }
                                        }
                                        bulkVariantInput = ""
                                    }
                                ) { Text("+ Add") }
                            }

                            if (variantRows.isEmpty()) {
                                Surface(color = BgLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        "Abhi koi variant nahi hai. Upar size/variant likh kar '+ Add' dabayein.",
                                        fontSize = 12.sp,
                                        color = TextMuted,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            } else {
                                Surface(color = SuccessLight, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.28f)), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "Total Stock (Sum of ${variantRows.size} variants): ${fmtItemStock1(variantTotalStock)} $unit",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = SuccessGreen
                                        )
                                        if (existing != null) {
                                            Text("Existing variant stock locked hai — badalne ke liye Item Details → Adjust Stock ya Opening Adj Voucher use karein.", fontSize = 10.5.sp, color = TextMuted)
                                        }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Variant-wise Barcode / EAN-13", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    TextButton(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), onClick = {
                                        val used = HashSet<String>()
                                        code.trim().takeIf { it.isNotEmpty() }?.let { used.add(it) }
                                        variantRows.forEach { r -> r.barcode.trim().takeIf { it.isNotEmpty() }?.let { used.add(it) } }
                                        var filled = 0
                                        for (i in variantRows.indices) {
                                            val vrItem = variantRows[i]
                                            if (vrItem.name.trim().isNotEmpty() && vrItem.barcode.trim().isEmpty()) {
                                                val gen = BarcodeLogic.generateVariantEan13(draftItemId, vrItem.name, used); used.add(gen)
                                                variantRows[i] = vrItem.copy(barcode = gen); filled++
                                            }
                                        }
                                        Toast.makeText(context, if (filled > 0) "$filled variant(s) ka Auto EAN ban gaya — Save dabayein" else "Sabhi variants me pehle se barcode hai", Toast.LENGTH_SHORT).show()
                                    }) { Icon(Icons.Default.QrCode2, null, tint = BrandBlue, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text("Auto EAN (All)", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 11.5.sp) }
                                }
                                variantRows.forEachIndexed { idx, vr ->
                                    Surface(
                                        color = SurfaceTonal,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, BorderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                OutlinedTextField(
                                                    value = vr.name,
                                                    onValueChange = { variantRows[idx] = vr.copy(name = it) },
                                                    label = { Text("Size/Name") },
                                                    singleLine = true,
                                                    modifier = Modifier.weight(1.2f)
                                                )
                                                val isLockedVar = existing != null && vr.origName.isNotBlank()
                                                OutlinedTextField(
                                                    value = vr.stockText,
                                                    onValueChange = { if (!isLockedVar) variantRows[idx] = vr.copy(stockText = cleanNumericTyping(vr.stockText, it)) }, placeholder = { Text("0") },
                                                    readOnly = isLockedVar,
                                                    enabled = !isLockedVar,
                                                    label = { Text(if (isLockedVar) "Locked" else "Opening") },
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                    modifier = Modifier.weight(0.9f)
                                                )
                                                OutlinedTextField(
                                                    value = vr.rateText,
                                                    onValueChange = { variantRows[idx] = vr.copy(rateText = it) },
                                                    label = { Text("Rate ₹") },
                                                    singleLine = true,
                                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                    modifier = Modifier.weight(0.95f)
                                                )
                                                IconButton(
                                                    modifier = Modifier.size(40.dp),
                                                    onClick = {
                                                        val sVal = AccountingEngine.parseFiniteDoubleOrNull(vr.stockText) ?: 0.0
                                                        if (abs(sVal) > 0.001) deletingVariantIdx = idx
                                                        else variantRows.removeAt(idx)
                                                    }
                                                ) {
                                                    Icon(Icons.Default.Delete, contentDescription = "Delete Variant", tint = SaleRed, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                OutlinedTextField(value = vr.barcode, onValueChange = { variantRows[idx] = vr.copy(barcode = it) }, label = { Text("Barcode / EAN") }, placeholder = { Text("Auto / Scan", fontSize = 11.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                                                IconButton(modifier = Modifier.size(38.dp), onClick = { scanningVariantIdx = idx }) { Icon(Icons.Default.QrCodeScanner, "Scan Variant Barcode", tint = BrandBlue, modifier = Modifier.size(19.dp)) }
                                                TextButton(contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), onClick = {
                                                    val vNm = vr.name.trim()
                                                    if (vNm.isEmpty()) Toast.makeText(context, "Pehle variant name likhein", Toast.LENGTH_SHORT).show()
                                                    else {
                                                        val used = HashSet<String>()
                                                        code.trim().takeIf { it.isNotEmpty() }?.let { used.add(it) }
                                                        variantRows.forEachIndexed { j, r -> if (j != idx) r.barcode.trim().takeIf { it.isNotEmpty() }?.let { used.add(it) } }
                                                        variantRows[idx] = vr.copy(barcode = BarcodeLogic.generateVariantEan13(draftItemId, vNm, used))
                                                    }
                                                }) { Text("EAN", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 11.sp) }
                                            }
                                            if (existing != null && vr.name.isNotBlank()) {
                                                val vBomCount = itemBoms.count { it.variantName.equals(vr.name.trim(), true) }
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.End
                                                ) {
                                                    TextButton(
                                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                                        modifier = Modifier.heightIn(min = 38.dp),
                                                        onClick = {
                                                            buildItemAndRenamedMap()?.let { (itm, rMap) ->
                                                                onSave(itm, rMap)
                                                                onOpenBomEditor(itm, vr.name.trim())
                                                            }
                                                        }
                                                    ) {
                                                        Text(
                                                            if (vBomCount > 0) "Edit BOM (${vr.name})" else "+ BOM (${vr.name})",
                                                            fontSize = 11.sp,
                                                            color = BrandBlue,
                                                            fontWeight = FontWeight.SemiBold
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
            Spacer(Modifier.height(14.dp))
        }
    }

    if (showUnitDialog) {
        var u1 by remember { mutableStateOf(unit) }
        var u2 by remember { mutableStateOf(secUnit) }
        var cv by remember { mutableStateOf(convText) }
        AlertDialog(
            onDismissRequest = { showUnitDialog = false },
            title = { Text("Edit Unit & Conversion", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = u1, onValueChange = { u1 = it }, label = { Text("Primary Unit (e.g. Box, Dzn)") }, singleLine = true)
                    OutlinedTextField(value = u2, onValueChange = { u2 = it }, label = { Text("Secondary Unit (e.g. Pcs)") }, singleLine = true)
                    OutlinedTextField(value = cv, onValueChange = { cv = it }, label = { Text("1 Primary = ? Secondary") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
            },
            confirmButton = {
                Button(onClick = {
                    unit = u1.trim().ifBlank { "Pcs" }
                    secUnit = u2.trim()
                    convText = cv.trim()
                    showUnitDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showUnitDialog = false }) { Text("Cancel") } }
        )
    }

    deletingVariantIdx?.let { dIdx ->
        val vr = variantRows.getOrNull(dIdx)
        if (vr != null) {
            AlertDialog(
                onDismissRequest = { deletingVariantIdx = null },
                title = { Text("Delete Variant \"${vr.name}\"?", fontWeight = FontWeight.Bold, color = SaleRed) },
                text = { Text("Is variant me ${vr.stockText} $unit stock hai. Delete karne par total stock se itna minus ho jayega.") },
                confirmButton = {
                    Button(colors = ButtonDefaults.buttonColors(containerColor = SaleRed), onClick = {
                        variantRows.removeAt(dIdx)
                        deletingVariantIdx = null
                    }) { Text("Delete Variant") }
                },
                dismissButton = { TextButton(onClick = { deletingVariantIdx = null }) { Text("Cancel") } }
            )
        }
    }

    if (confirmDelete && existing != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete \"${existing.name}\"?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("Ye item master list se permanently hat jayega. Purane saved bills safe rahenge.") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = SaleRed), onClick = {
                    confirmDelete = false
                    onDelete(existing)
                }) { Text("Yes, Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }

    scanningVariantIdx?.let { vIdx ->
        val vrTarget = variantRows.getOrNull(vIdx)
        if (vrTarget != null) BarcodeScannerSheet(title = "Scan Barcode (${vrTarget.name.ifBlank { "Variant" }})", onCodeScanned = { scanned -> variantRows[vIdx] = vrTarget.copy(barcode = scanned); scanningVariantIdx = null; Toast.makeText(context, "Variant barcode captured: $scanned", Toast.LENGTH_SHORT).show() }, onDismiss = { scanningVariantIdx = null })
        else scanningVariantIdx = null
    }
    if (showItemBarcodeScanner) {
        BarcodeScannerSheet(
            title = "Scan Item Barcode",
            onCodeScanned = { scanned ->
                code = scanned
                showItemBarcodeScanner = false
                Toast.makeText(context, "Barcode captured: $scanned", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showItemBarcodeScanner = false }
        )
    }
}
