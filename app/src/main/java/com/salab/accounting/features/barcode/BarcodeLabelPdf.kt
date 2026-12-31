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
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class BarcodeLabelRequest(
    val itemName: String,
    val code: String,
    val price: Double,
    val unit: String = "",
    val copies: Int = 1
)

object BarcodeLabelPdf {

    fun drawBarcodeBars(
        canvas: Canvas,
        modules: BooleanArray,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        quietModules: Int = 6
    ) {
        if (modules.isEmpty() || width <= 0f || height <= 0f) return
        val total = modules.size + quietModules * 2
        val modW = width / total.toFloat()
        val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
        var x = 0
        while (x < modules.size) {
            if (modules[x]) {
                val start = x
                while (x < modules.size && modules[x]) x++
                val rx0 = left + (start + quietModules) * modW
                val rx1 = left + (x + quietModules) * modW
                canvas.drawRect(rx0, top, rx1, top + height, paint)
            } else {
                x++
            }
        }
    }

    fun generateAndSharePdf(
        context: Context,
        firm: FirmEntity,
        requests: List<BarcodeLabelRequest>,
        preset: LabelSheetPreset,
        showFirmName: Boolean,
        showPrice: Boolean,
        curSym: String = "₹"
    ): Boolean {
        val expanded = buildList {
            requests.forEach { req ->
                val enc = BarcodeLogic.encodeAuto(req.code) ?: return@forEach
                repeat(req.copies.coerceIn(1, 200)) {
                    add(req to enc)
                }
            }
        }
        if (expanded.isEmpty()) return false

        val pdf = PdfDocument()
        return try {
            val cellW = (preset.pageW - preset.marginX * 2f - preset.gapX * (preset.cols - 1)) / preset.cols.toFloat()
            val cellH = (preset.pageH - preset.marginY * 2f - preset.gapY * (preset.rows - 1)) / preset.rows.toFloat()
            val isTiny = preset == LabelSheetPreset.A4_65 || preset == LabelSheetPreset.THERMAL_50X25

            val borderP = Paint().apply { color = Color.rgb(180, 180, 180); style = Paint.Style.STROKE; strokeWidth = 0.5f }
            val firmP = Paint().apply { color = Color.BLACK; textSize = if (isTiny) 5.5f else 6.6f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; isAntiAlias = true }
            val nameP = Paint().apply { color = Color.BLACK; textSize = if (isTiny) 6.0f else 7.4f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; isAntiAlias = true }
            val codeP = Paint().apply { color = Color.BLACK; textSize = if (isTiny) 5.5f else 6.5f; textAlign = Paint.Align.CENTER; isAntiAlias = true }
            val priceP = Paint().apply { color = Color.BLACK; textSize = if (isTiny) 6.4f else 7.8f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); textAlign = Paint.Align.CENTER; isAntiAlias = true }

            val perPage = preset.perPage
            val pageCount = (expanded.size + perPage - 1) / perPage
            for (pIdx in 0 until pageCount) {
                val info = PdfDocument.PageInfo.Builder(preset.pageW, preset.pageH, pIdx + 1).create()
                val page = pdf.startPage(info)
                val canvas = page.canvas
                canvas.drawColor(Color.WHITE)

                val slice = expanded.subList(pIdx * perPage, minOf(expanded.size, (pIdx + 1) * perPage))
                slice.forEachIndexed { i, (req, enc) ->
                    val r = i / preset.cols
                    val c = i % preset.cols
                    val x = preset.marginX + c * (cellW + preset.gapX)
                    val y = preset.marginY + r * (cellH + preset.gapY)
                    if (preset != LabelSheetPreset.THERMAL_50X25) {
                        canvas.drawRect(x, y, x + cellW, y + cellH, borderP)
                    }

                    val cx = x + cellW / 2f
                    var curY = y + (if (isTiny) 8f else 10.5f)
                    if (showFirmName) {
                        canvas.drawText(firm.name.uppercase(Locale.US).take(22), cx, curY, firmP)
                        curY += if (isTiny) 7.2f else 9.0f
                    }
                    canvas.drawText(req.itemName.take(if (isTiny) 18 else 24), cx, curY, nameP)
                    curY += 3.0f

                    val bottomReserve = (if (showPrice && req.price > 0.0) (if (isTiny) 16.5f else 19.5f) else (if (isTiny) 9.5f else 11.5f))
                    val barH = (y + cellH - curY - bottomReserve).coerceAtLeast(14f)
                    drawBarcodeBars(canvas, enc.modules, x + 5f, curY, cellW - 10f, barH, quietModules = 4)
                    curY += barH + (if (isTiny) 6.5f else 8.0f)

                    canvas.drawText(enc.text, cx, curY, codeP)
                    if (showPrice && req.price > 0.0) {
                        curY += if (isTiny) 7.5f else 9.5f
                        val amtStr = if (req.price % 1.0 == 0.0) "%.0f".format(Locale.US, req.price) else "%.2f".format(Locale.US, req.price)
                        val unitStr = if (req.unit.isNotBlank()) " / ${req.unit}" else ""
                        canvas.drawText("MRP: $curSym$amtStr$unitStr", cx, curY, priceP)
                    }
                }
                pdf.finishPage(page)
            }

            val dir = File(context.cacheDir, "barcode_pdfs").apply { if (!exists()) mkdirs() }
            val outFile = File(dir, "Salab_Barcode_Labels_${preset.id}.pdf")
            FileOutputStream(outFile).use { fos -> pdf.writeTo(fos) }
            pdf.close()

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share / Print Barcode Stickers"))
            true
        } catch (e: Exception) {
            try { pdf.close() } catch (_: Exception) {}
            Toast.makeText(context, "Label PDF error: ${e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }
}

@Composable
fun BarcodeLabelDialog(
    firm: FirmEntity,
    items: List<ItemEntity>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preset by remember { mutableStateOf(LabelSheetPreset.A4_40) }
    var showFirm by remember { mutableStateOf(true) }
    var showPrice by remember { mutableStateOf(true) }
    var useWholesale by remember { mutableStateOf(false) }
    val qtyMap = remember { mutableStateMapOf<Long, Int>() }
    var busy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Barcode Sticker Label PDF", fontWeight = FontWeight.Bold, color = TextDark)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LabelSheetPreset.values().forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = { preset = p },
                            label = { Text(p.label, fontSize = 10.5.sp) }
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = showFirm, onClick = { showFirm = !showFirm }, label = { Text("Firm Name", fontSize = 11.sp) })
                    FilterChip(selected = showPrice, onClick = { showPrice = !showPrice }, label = { Text("Price", fontSize = 11.sp) })
                    if (showPrice) {
                        FilterChip(
                            selected = useWholesale,
                            onClick = { useWholesale = !useWholesale },
                            label = { Text(if (useWholesale) "Wholesale" else "MRP / Sale", fontSize = 11.sp) }
                        )
                    }
                }
                Text("Select items & sticker copies:", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(items, key = { it.id }) { itm ->
                        val copies = qtyMap[itm.id] ?: 0
                        val codeEff = itm.code.trim().ifBlank { BarcodeLogic.generateInternalEan13(itm.id) }
                        Surface(
                            color = if (copies > 0) BrandBlueLight else SurfaceTonal,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.7.dp, if (copies > 0) BrandBlue else BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(itm.name, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("$codeEff • Stk ${fmtItemNum(itm.stock)}", fontSize = 10.sp, color = TextMuted)
                                }
                                IconButton(
                                    onClick = {
                                        val next = (copies - 1).coerceAtLeast(0)
                                        if (next == 0) qtyMap.remove(itm.id) else qtyMap[itm.id] = next
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) { Icon(Icons.Default.Remove, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                Text("$copies", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                IconButton(
                                    onClick = { qtyMap[itm.id] = (copies + 1).coerceAtMost(200) },
                                    modifier = Modifier.size(30.dp)
                                ) { Icon(Icons.Default.Add, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(16.dp)) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && qtyMap.isNotEmpty(),
                onClick = {
                    val reqs = items.mapNotNull { itm ->
                        val c = qtyMap[itm.id] ?: 0
                        if (c <= 0) null
                        else BarcodeLabelRequest(
                            itemName = itm.name,
                            code = itm.code.trim().ifBlank { BarcodeLogic.generateInternalEan13(itm.id) },
                            price = if (useWholesale && itm.wholeRate > 0.0) itm.wholeRate else itm.saleRate,
                            unit = itm.unit,
                            copies = c
                        )
                    }
                    busy = true
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            BarcodeLabelPdf.generateAndSharePdf(context, firm, reqs, preset, showFirm, showPrice)
                        }
                        busy = false
                    }
                }
            ) {
                Text(if (busy) "Generating..." else "Generate PDF (${qtyMap.values.sum()})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
