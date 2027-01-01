package com.salab.accounting.features.barcode

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.core.content.FileProvider
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.ui.fmtItemNum
import com.salab.accounting.ui.parseVariants
import com.salab.accounting.ui.theme.*
import com.salab.accounting.ui.variantsToJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class BarcodeLabelRequest(
    val itemName: String, val code: String, val price: Double, val unit: String = "", val copies: Int = 1, val variantName: String = ""
)

object BarcodeLabelPdf {
    fun drawBarcodeBars(canvas: Canvas, modules: BooleanArray, left: Float, top: Float, width: Float, height: Float, quietModules: Int = 6) {
        if (modules.isEmpty() || width <= 0f || height <= 0f) return
        val modW = width / (modules.size + quietModules * 2).toFloat()
        val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
        var x = 0
        while (x < modules.size) {
            if (modules[x]) { val s = x; while (x < modules.size && modules[x]) x++; canvas.drawRect(left + (s + quietModules) * modW, top, left + (x + quietModules) * modW, top + height, paint) }
            else x++
        }
    }
    fun generateAndSharePdf(context: Context, firm: FirmEntity, requests: List<BarcodeLabelRequest>, preset: LabelSheetPreset, showFirmName: Boolean, showPrice: Boolean, curSym: String = "₹"): Boolean {
        val expanded = buildList { requests.forEach { req -> val enc = BarcodeLogic.encodeAuto(req.code) ?: return@forEach; repeat(req.copies.coerceIn(1, 200)) { add(req to enc) } } }
        if (expanded.isEmpty()) return false
        val pdf = PdfDocument()
        return try {
            val cellW = (preset.pageW - preset.marginX * 2f - preset.gapX * (preset.cols - 1)) / preset.cols.toFloat()
            val cellH = (preset.pageH - preset.marginY * 2f - preset.gapY * (preset.rows - 1)) / preset.rows.toFloat()
            val isTiny = preset == LabelSheetPreset.A4_65 || preset == LabelSheetPreset.THERMAL_50X25
            val borderP = Paint().apply { color = Color.rgb(180, 180, 180); style = Paint.Style.STROKE; strokeWidth = 0.5f }
            val firmP = Paint().apply { color = Color.BLACK; textSize = if (isTiny) 5.5f else 6.6f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; isAntiAlias = true }
            val nameP = Paint().apply { color = Color.BLACK; textSize = if (isTiny) 5.8f else 7.2f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; isAntiAlias = true }
            val codeP = Paint().apply { color = Color.BLACK; textSize = if (isTiny) 5.5f else 6.5f; textAlign = Paint.Align.CENTER; isAntiAlias = true }
            val priceP = Paint().apply { color = Color.BLACK; textSize = if (isTiny) 6.3f else 7.6f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; isAntiAlias = true }
            val perPage = preset.perPage
            for (pIdx in 0 until (expanded.size + perPage - 1) / perPage) {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(preset.pageW, preset.pageH, pIdx + 1).create())
                val canvas = page.canvas; canvas.drawColor(Color.WHITE)
                expanded.subList(pIdx * perPage, minOf(expanded.size, (pIdx + 1) * perPage)).forEachIndexed { i, (req, enc) ->
                    val x = preset.marginX + (i % preset.cols) * (cellW + preset.gapX); val y = preset.marginY + (i / preset.cols) * (cellH + preset.gapY)
                    if (preset != LabelSheetPreset.THERMAL_50X25) canvas.drawRect(x, y, x + cellW, y + cellH, borderP)
                    val cx = x + cellW / 2f; var curY = y + (if (isTiny) 8f else 10.5f)
                    if (showFirmName) { canvas.drawText(firm.name.uppercase(Locale.US).take(22), cx, curY, firmP); curY += if (isTiny) 7.0f else 8.8f }
                    val maxC = if (isTiny) 18 else 24
                    val title = if (req.variantName.isNotBlank()) { val s = " (${req.variantName.trim()})"; req.itemName.trim().take((maxC - s.length).coerceAtLeast(6)) + s } else req.itemName.trim().take(maxC)
                    canvas.drawText(title, cx, curY, nameP); curY += 3.0f
                    val reserve = if (showPrice && req.price > 0.0) (if (isTiny) 16.5f else 19.5f) else (if (isTiny) 9.5f else 11.5f)
                    val barH = (y + cellH - curY - reserve).coerceAtLeast(14f)
                    drawBarcodeBars(canvas, enc.modules, x + 5f, curY, cellW - 10f, barH, quietModules = 4); curY += barH + (if (isTiny) 6.5f else 8.0f)
                    canvas.drawText(enc.text, cx, curY, codeP)
                    if (showPrice && req.price > 0.0) {
                        curY += if (isTiny) 7.5f else 9.5f
                        val amt = if (req.price % 1.0 == 0.0) "%.0f".format(Locale.US, req.price) else "%.2f".format(Locale.US, req.price)
                        canvas.drawText("MRP: $curSym$amt${if (req.unit.isNotBlank()) " / ${req.unit}" else ""}", cx, curY, priceP)
                    }
                }
                pdf.finishPage(page)
            }
            val outFile = File(File(context.cacheDir, "barcode_pdfs").apply { mkdirs() }, "Salab_Barcode_Labels_${preset.id}.pdf")
            FileOutputStream(outFile).use { pdf.writeTo(it) }; pdf.close()
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }, "Share / Print Barcode Stickers"))
            true
        } catch (e: Exception) { try { pdf.close() } catch (_: Exception) {}; Toast.makeText(context, "Label PDF error: ${e.message}", Toast.LENGTH_LONG).show(); false }
    }
}

private data class ResolvedVariantLabel(val name: String, val code: String, val isAutoGenerated: Boolean, val stock: Double, val salePrice: Double, val wholePrice: Double)

@Composable
fun BarcodeLabelDialog(firm: FirmEntity, items: List<ItemEntity>, onDismiss: () -> Unit, onPersistAutoCodes: (suspend (List<ItemEntity>) -> Unit)? = null) {
    val context = LocalContext.current; val scope = rememberCoroutineScope()
    var preset by remember { mutableStateOf(LabelSheetPreset.A4_40) }; var showFirm by remember { mutableStateOf(true) }; var showPrice by remember { mutableStateOf(true) }; var useWholesale by remember { mutableStateOf(false) }
    var saveAutoToDb by remember { mutableStateOf(onPersistAutoCodes != null) }; var searchQuery by remember { mutableStateOf("") }
    val qtyMap = remember { mutableStateMapOf<String, Int>() }; val expandedItems = remember { mutableStateMapOf<Long, Boolean>() }; var busy by remember { mutableStateOf(false) }
    fun itemKey(itemId: Long) = itemId.toString(); fun varKey(itemId: Long, vName: String) = "${itemId}::${vName.trim().lowercase(Locale.US)}"
    val resolvedVariantsByItem = remember(items) {
        items.associate { itm ->
            val vars = parseVariants(itm.variantsJson); val used = HashSet<String>()
            itm.code.trim().takeIf { it.isNotEmpty() }?.let { used.add(it) }
            val list = vars.map { v ->
                val saved = v.barcode?.trim().orEmpty()
                val eff = if (saved.isNotEmpty()) { used.add(saved); saved } else { val gen = BarcodeLogic.generateVariantEan13(itm.id, v.name, used); used.add(gen); gen }
                val sP = when { v.rate > 0.0 -> v.rate; v.wholeRate > 0.0 -> v.wholeRate; itm.saleRate > 0.0 -> itm.saleRate; else -> itm.wholeRate }
                val wP = when { v.wholeRate > 0.0 -> v.wholeRate; itm.wholeRate > 0.0 -> itm.wholeRate; else -> sP }
                ResolvedVariantLabel(v.name, eff, saved.isEmpty(), v.stock, sP, wP)
            }
            itm.id to list
        }
    }
    val filteredItems = remember(items, searchQuery, resolvedVariantsByItem) {
        val q = searchQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) items else items.filter { itm -> itm.name.lowercase(Locale.US).contains(q) || itm.code.lowercase(Locale.US).contains(q) || BarcodeLogic.effectiveItemBarcode(itm.id, itm.code).lowercase(Locale.US).contains(q) || (resolvedVariantsByItem[itm.id]?.any { v -> v.name.lowercase(Locale.US).contains(q) || v.code.lowercase(Locale.US).contains(q) } == true) }
    }
    val totalCopies = qtyMap.values.sum()
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = CardWhite,
        title = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Icon(Icons.Default.QrCode2, null, tint = MaterialTheme.colorScheme.primary); Text("Barcode Sticker Label PDF", fontWeight = FontWeight.Bold, color = TextDark, fontSize = 16.sp) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { LabelSheetPreset.values().forEach { p -> FilterChip(selected = preset == p, onClick = { preset = p }, label = { Text(p.label, fontSize = 10.5.sp) }) } }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = showFirm, onClick = { showFirm = !showFirm }, label = { Text("Firm", fontSize = 10.5.sp) })
                    FilterChip(selected = showPrice, onClick = { showPrice = !showPrice }, label = { Text("Price", fontSize = 10.5.sp) })
                    if (showPrice) FilterChip(selected = useWholesale, onClick = { useWholesale = !useWholesale }, label = { Text(if (useWholesale) "Wholesale" else "MRP / Sale", fontSize = 10.5.sp) })
                    if (onPersistAutoCodes != null) FilterChip(selected = saveAutoToDb, onClick = { saveAutoToDb = !saveAutoToDb }, label = { Text("Save Auto EANs", fontSize = 10.5.sp) })
                }
                OutlinedTextField(value = searchQuery, onValueChange = { searchQuery = it }, placeholder = { Text("Search item, size or EAN...", fontSize = 12.sp, color = TextMuted) }, leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(17.dp)) }, singleLine = true, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth())
                Text("Select items / variants & sticker copies:", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 265.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filteredItems, key = { it.id }) { itm ->
                        val vLabels = resolvedVariantsByItem[itm.id].orEmpty()
                        if (vLabels.isEmpty()) {
                            val k = itemKey(itm.id); val copies = qtyMap[k] ?: 0; val codeEff = BarcodeLogic.effectiveItemBarcode(itm.id, itm.code); val isAuto = itm.code.isBlank()
                            Surface(color = if (copies > 0) BrandBlueLight else SurfaceTonal, shape = RoundedCornerShape(10.dp), border = BorderStroke(0.7.dp, if (copies > 0) BrandBlue else BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) { Text(itm.name, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("$codeEff${if (isAuto) " (Auto)" else ""} • Stk ${fmtItemNum(itm.stock)}", fontSize = 10.sp, color = TextMuted) }
                                    IconButton(onClick = { val n = (copies - 1).coerceAtLeast(0); if (n == 0) qtyMap.remove(k) else qtyMap[k] = n }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Remove, null, modifier = Modifier.size(16.dp)) }
                                    Text("$copies", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    IconButton(onClick = { qtyMap[k] = (copies + 1).coerceAtMost(200) }, modifier = Modifier.size(30.dp)) { Icon(Icons.Default.Add, null, tint = BrandBlue, modifier = Modifier.size(16.dp)) }
                                }
                            }
                        } else {
                            val selCount = vLabels.sumOf { qtyMap[varKey(itm.id, it.name)] ?: 0 }; val isExp = searchQuery.isNotBlank() || (expandedItems[itm.id] == true)
                            Surface(color = if (selCount > 0) BrandBlueLight else SurfaceTonal, shape = RoundedCornerShape(10.dp), border = BorderStroke(0.7.dp, if (selCount > 0) BrandBlue else BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(Modifier.fillMaxWidth().clickable { expandedItems[itm.id] = !isExp }, verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) { Text(itm.name, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${vLabels.size} sizes • Stk ${fmtItemNum(itm.stock)}${if (selCount > 0) " • $selCount sticker(s)" else ""}", fontSize = 10.sp, color = if (selCount > 0) BrandBlue else TextMuted) }
                                        TextButton(contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(30.dp), onClick = { if (selCount > 0) vLabels.forEach { v -> qtyMap.remove(varKey(itm.id, v.name)) } else { vLabels.forEach { v -> qtyMap[varKey(itm.id, v.name)] = 1 }; expandedItems[itm.id] = true } }) { Text(if (selCount > 0) "Clear" else "+1 All", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = if (selCount > 0) SaleRed else BrandBlue) }
                                        Icon(if (isExp) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = TextMuted, modifier = Modifier.size(18.dp))
                                    }
                                    if (isExp) vLabels.forEach { vl ->
                                        val vk = varKey(itm.id, vl.name); val vc = qtyMap[vk] ?: 0
                                        Surface(color = CardWhite, shape = RoundedCornerShape(8.dp), border = BorderStroke(0.6.dp, if (vc > 0) BrandBlue else BorderSubtle), modifier = Modifier.fillMaxWidth()) {
                                            Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Column(Modifier.weight(1f)) { Text("Size ${vl.name}", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextDark); Text("${vl.code}${if (vl.isAutoGenerated) " (Auto)" else ""} • Stk ${fmtItemNum(vl.stock)}", fontSize = 9.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                                IconButton(onClick = { val n = (vc - 1).coerceAtLeast(0); if (n == 0) qtyMap.remove(vk) else qtyMap[vk] = n }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Remove, null, modifier = Modifier.size(15.dp)) }
                                                Text("$vc", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                                IconButton(onClick = { qtyMap[vk] = (vc + 1).coerceAtMost(200) }, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Add, null, tint = BrandBlue, modifier = Modifier.size(15.dp)) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = !busy && totalCopies > 0, onClick = {
                val reqs = mutableListOf<BarcodeLabelRequest>(); val itemsToPersist = mutableListOf<ItemEntity>()
                items.forEach { itm ->
                    val vLabels = resolvedVariantsByItem[itm.id].orEmpty()
                    if (vLabels.isEmpty()) {
                        val c = qtyMap[itemKey(itm.id)] ?: 0
                        if (c > 0) { val eff = BarcodeLogic.effectiveItemBarcode(itm.id, itm.code); reqs.add(BarcodeLabelRequest(itm.name, eff, if (useWholesale && itm.wholeRate > 0.0) itm.wholeRate else itm.saleRate, itm.unit, c)); if (saveAutoToDb && itm.code.isBlank()) itemsToPersist.add(itm.copy(code = eff)) }
                    } else {
                        var anySel = false; var anyAuto = false; val byLower = vLabels.associateBy { it.name.trim().lowercase(Locale.US) }
                        vLabels.forEach { vl -> val c = qtyMap[varKey(itm.id, vl.name)] ?: 0; if (c > 0) { anySel = true; if (vl.isAutoGenerated) anyAuto = true; reqs.add(BarcodeLabelRequest(itm.name, vl.code, if (useWholesale) vl.wholePrice else vl.salePrice, itm.unit, c, vl.name)) } }
                        if (saveAutoToDb && anySel && anyAuto) itemsToPersist.add(itm.copy(variantsJson = variantsToJson(parseVariants(itm.variantsJson).map { v -> val r = byLower[v.name.trim().lowercase(Locale.US)]; if (r != null && v.barcode.isNullOrBlank()) v.copy(barcode = r.code) else v })))
                    }
                }
                busy = true
                scope.launch {
                    withContext(Dispatchers.IO) { if (itemsToPersist.isNotEmpty() && onPersistAutoCodes != null) try { onPersistAutoCodes(itemsToPersist) } catch (_: Exception) {}; BarcodeLabelPdf.generateAndSharePdf(context, firm, reqs, preset, showFirm, showPrice) }
                    if (itemsToPersist.isNotEmpty() && onPersistAutoCodes != null) Toast.makeText(context, "${itemsToPersist.size} item(s) ke Auto EAN database me save ho gaye!", Toast.LENGTH_SHORT).show()
                    busy = false
                }
            }) { Text(if (busy) "Generating..." else "Generate PDF ($totalCopies)") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
