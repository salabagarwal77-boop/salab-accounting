package com.salab.accounting.features.fieldops

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.JobWorkChallanEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.fmtItemNum
import com.salab.accounting.ui.parseVariants
import com.salab.accounting.ui.showAndroidDatePicker
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FieldOpsPrefs {
    private const val PREF_NAME = "salab_field_ops_prefs"
    private const val KEY_JOB_WORK = "job_work_karigar_enabled"
    private const val KEY_ROUTE_BEAT = "route_salesman_beat_enabled"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isJobWorkEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_JOB_WORK, false)

    fun setJobWorkEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_JOB_WORK, enabled).apply()
    }

    fun isRouteBeatEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ROUTE_BEAT, false)

    fun setRouteBeatEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ROUTE_BEAT, enabled).apply()
    }
}

private fun showFieldToastMain(context: Context, message: String, longDuration: Boolean = true) {
    val dur = if (longDuration) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
    if (Looper.myLooper() == Looper.getMainLooper()) {
        Toast.makeText(context, message, dur).show()
    } else {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, dur).show()
        }
    }
}

internal fun shareCachedFile(context: Context, file: File, mimeType: String, chooserTitle: String): Boolean {
    return try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            if (context !is android.app.Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            context.startActivity(chooser)
        } else {
            Handler(Looper.getMainLooper()).post {
                try {
                    context.startActivity(chooser)
                } catch (ae: Exception) {
                    Toast.makeText(context, "Share error: ${ae.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
        true
    } catch (e: Exception) {
        showFieldToastMain(context, "Share error: ${e.message}", longDuration = true)
        false
    }
}

object JobWorkChallanPdf {

    fun generateAndSharePdf(
        context: Context,
        firm: FirmEntity,
        challan: JobWorkChallanEntity,
        curSym: String = "₹"
    ): Boolean {
        val pdf = PdfDocument()
        return try {
            val parsedLines = JobWorkLinesCodec.parseLines(challan.note)
            val lines = if (parsedLines.isNotEmpty()) {
                parsedLines
            } else {
                listOf(
                    JobWorkLineItem(
                        itemId = challan.itemId,
                        itemName = challan.itemName,
                        variantName = "",
                        hsn = challan.hsn,
                        unit = challan.unit.ifBlank { "Pcs" },
                        qty = challan.qty,
                        wastageQty = challan.wastageQty,
                        itemValue = challan.itemValue,
                        pieceRate = challan.pieceRate,
                        jobCharges = challan.jobCharges
                    )
                )
            }
            val cleanRemarks = JobWorkLinesCodec.stripLinesTag(challan.note)
            val black = Paint().apply {
                color = AndroidColor.BLACK
                isAntiAlias = true
            }
            val bold = Paint().apply {
                color = AndroidColor.BLACK
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                isAntiAlias = true
            }
            val lineP = Paint().apply {
                color = AndroidColor.BLACK
                strokeWidth = 1.0f
                style = Paint.Style.STROKE
            }
            val rowsPerPage = 16
            val totalPages = ((lines.size + rowsPerPage - 1) / rowsPerPage).coerceAtLeast(1)
            val docTitle = if (challan.direction.equals("Receive", true)) {
                "JOB-WORK RECEIVE CHALLAN"
            } else {
                "JOB-WORK ISSUE CHALLAN (SEC 143)"
            }

            for (pIdx in 0 until totalPages) {
                val pageInfo = PdfDocument.PageInfo.Builder(595, 842, pIdx + 1).create()
                val page = pdf.startPage(pageInfo)
                val c = page.canvas
                c.drawColor(AndroidColor.WHITE)
                c.drawRect(28f, 28f, 567f, 814f, lineP)

                bold.textSize = 16f
                bold.textAlign = Paint.Align.CENTER
                c.drawText(firm.name.uppercase(Locale.US), 297.5f, 58f, bold)

                black.textSize = 9.5f
                black.textAlign = Paint.Align.CENTER
                if (firm.addr.isNotBlank()) {
                    c.drawText(firm.addr.replace("\n", ", ").take(85), 297.5f, 74f, black)
                }
                val metaLine = listOfNotNull(
                    firm.gstin.takeIf { it.isNotBlank() }?.let { "GSTIN: $it" },
                    firm.phone.takeIf { it.isNotBlank() }?.let { "Ph: $it" }
                ).joinToString("  |  ")
                if (metaLine.isNotBlank()) {
                    c.drawText(metaLine, 297.5f, 88f, black)
                }

                c.drawLine(28f, 100f, 567f, 100f, lineP)
                bold.textSize = 13f
                val pageSuffix = if (totalPages > 1) " (${pIdx + 1}/$totalPages)" else ""
                c.drawText("$docTitle$pageSuffix", 297.5f, 120f, bold)
                c.drawLine(28f, 130f, 567f, 130f, lineP)

                bold.textAlign = Paint.Align.LEFT
                black.textAlign = Paint.Align.LEFT
                bold.textSize = 10.5f
                black.textSize = 10f
                c.drawText("Challan No: ${challan.challanNo}", 42f, 152f, bold)
                c.drawText("Date: ${FieldOpsDateMath.formatDisplaySlash(challan.challanDate)}", 370f, 152f, bold)
                c.drawText("Karigar / Job Worker: ${challan.karigarName}", 42f, 174f, bold)
                if (challan.karigarGstin.isNotBlank()) {
                    c.drawText("GSTIN: ${challan.karigarGstin}", 370f, 174f, black)
                }
                c.drawText("Goods Type: ${challan.assetType}", 42f, 194f, black)
                if (challan.natureOfWork.isNotBlank()) {
                    c.drawText("Nature of Work: ${challan.natureOfWork}", 370f, 194f, black)
                }

                val tblTop = 218f
                c.drawRect(40f, tblTop, 555f, tblTop + 26f, lineP)
                bold.textSize = 9.0f
                c.drawText("Item / Size", 46f, tblTop + 17f, bold)
                c.drawText("HSN", 242f, tblTop + 17f, bold)
                c.drawText("Qty", 292f, tblTop + 17f, bold)
                c.drawText("Waste", 355f, tblTop + 17f, bold)
                c.drawText("Value ($curSym)", 412f, tblTop + 17f, bold)
                c.drawText("Rate ($curSym)", 492f, tblTop + 17f, bold)

                var y = tblTop + 26f
                val slice = lines.subList(pIdx * rowsPerPage, minOf(lines.size, (pIdx + 1) * rowsPerPage))
                slice.forEach { ln ->
                    c.drawRect(40f, y, 555f, y + 26f, lineP)
                    black.textSize = 9.0f
                    val dispNm = JobWorkLinesCodec.formatLineDisplayName(ln.itemName, ln.variantName).take(34)
                    c.drawText(dispNm, 46f, y + 17f, black)
                    c.drawText(ln.hsn.ifBlank { "-" }, 242f, y + 17f, black)
                    c.drawText("${fmtItemNum(ln.qty)} ${ln.unit}", 292f, y + 17f, black)
                    c.drawText(fmtItemNum(ln.wastageQty), 355f, y + 17f, black)
                    c.drawText("%.2f".format(Locale.US, ln.itemValue), 412f, y + 17f, black)
                    c.drawText("%.2f".format(Locale.US, ln.pieceRate), 492f, y + 17f, black)
                    y += 26f
                }

                if (pIdx == totalPages - 1) {
                    val totChg = lines.sumOf {
                        JobWorkBalanceCalculator.computeEffectiveCharges(it.qty, it.pieceRate, it.jobCharges)
                    }
                    val totVal = lines.sumOf { it.itemValue }
                    bold.textSize = 10.5f
                    c.drawText(
                        "Total Value: $curSym ${"%.2f".format(Locale.US, totVal)}   |   Mazdoori: $curSym ${"%.2f".format(Locale.US, totChg)}",
                        42f,
                        y + 26f,
                        bold
                    )
                    if (challan.dueDate.isNotBlank()) {
                        black.textSize = 10f
                        c.drawText(
                            "Expected Return Date: ${FieldOpsDateMath.formatDisplaySlash(challan.dueDate)}",
                            42f,
                            y + 46f,
                            black
                        )
                    }
                    if (cleanRemarks.isNotBlank()) {
                        black.textSize = 9.5f
                        c.drawText("Remarks: ${cleanRemarks.take(82)}", 42f, y + 66f, black)
                    }
                } else {
                    black.textSize = 9.5f
                    c.drawText("Continued on page ${pIdx + 2}...", 42f, y + 24f, black)
                }

                c.drawLine(40f, 740f, 220f, 740f, lineP)
                c.drawLine(375f, 740f, 555f, 740f, lineP)
                black.textSize = 9.5f
                c.drawText("Karigar / Receiver Signature", 55f, 756f, black)
                c.drawText("For ${firm.name.take(28)}", 385f, 756f, black)

                pdf.finishPage(page)
            }

            val dir = File(context.cacheDir, "job_work_pdfs").apply { mkdirs() }
            val slug = challan.challanNo.replace(Regex("[^A-Za-z0-9]+"), "_").ifBlank { challan.id.toString() }
            val outFile = File(dir, "JobWork_Challan_$slug.pdf")
            FileOutputStream(outFile).use { fos -> pdf.writeTo(fos) }
            pdf.close()
            shareCachedFile(context, outFile, "application/pdf", "Share Job-Work Challan PDF")
        } catch (e: Exception) {
            try {
                pdf.close()
            } catch (_: Exception) {
            }
            showFieldToastMain(context, "Challan PDF error: ${e.message}", longDuration = true)
            false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobWorkKarigarSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    challans: List<JobWorkChallanEntity>,
    hidePurchaseCost: Boolean = false,
    lockDelete: Boolean = false,
    onSaveChallan: suspend (JobWorkChallanEntity) -> Unit,
    onDeleteChallan: suspend (JobWorkChallanEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    var activeTab by remember { mutableStateOf("balances") }
    var dirFilter by remember { mutableStateOf("All") }
    var searchQuery by remember { mutableStateOf("") }
    var showEditor by remember { mutableStateOf(false) }
    var editingChallan by remember { mutableStateOf<JobWorkChallanEntity?>(null) }
    var prefillReceiveFrom by remember { mutableStateOf<JobWorkChallanEntity?>(null) }

    val inputs = remember(challans) {
        challans.map { c ->
            JobWorkChallanInput(
                id = c.id,
                challanNo = c.challanNo,
                karigarId = c.karigarId,
                karigarName = c.karigarName,
                karigarGstin = c.karigarGstin,
                direction = c.direction,
                natureOfWork = c.natureOfWork,
                itemId = c.itemId,
                itemName = c.itemName,
                hsn = c.hsn,
                unit = c.unit,
                qty = c.qty,
                wastageQty = c.wastageQty,
                itemValue = c.itemValue,
                pieceRate = c.pieceRate,
                jobCharges = c.jobCharges,
                challanDate = c.challanDate,
                dueDate = c.dueDate,
                assetType = c.assetType,
                linkedIssueId = c.linkedIssueId,
                lines = JobWorkLinesCodec.parseLines(c.note)
            )
        }
    }
    val summaries = remember(inputs, today) { JobWorkBalanceCalculator.computeKarigarBalances(inputs, today) }
    val itc04 = remember(inputs, today) { JobWorkBalanceCalculator.computeItc04Summary(inputs, today) }
    val totalPending = summaries.sumOf { it.totalPendingQty }

    val filteredChallans = remember(challans, dirFilter, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        challans.filter { c ->
            val dOk = dirFilter == "All" || c.direction.equals(dirFilter, ignoreCase = true)
            val lNames = JobWorkLinesCodec.parseLines(c.note)
                .joinToString(" ") { "${it.itemName} ${it.variantName}" }
                .lowercase(Locale.US)
            dOk && (
                q.isEmpty() ||
                    c.karigarName.lowercase(Locale.US).contains(q) ||
                    c.itemName.lowercase(Locale.US).contains(q) ||
                    lNames.contains(q) ||
                    c.challanNo.lowercase(Locale.US).contains(q) ||
                    c.natureOfWork.lowercase(Locale.US).contains(q)
                )
        }
    }

    val canvasBg = MaterialTheme.colorScheme.background
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer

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
                            Text(
                                "Job-Work / Karigar Challan",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.5.sp,
                                color = TextDark
                            )
                            Text(
                                "Multi-item, variant stock, mazdoori & ITC-04",
                                fontSize = 11.sp,
                                color = TextMuted
                            )
                        }
                    }
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "balances" to "Balances",
                        "challans" to "Challans (${challans.size})",
                        "itc04" to "ITC-04"
                    ).forEach { (k, lbl) ->
                        FilterChip(
                            selected = activeTab == k,
                            onClick = { activeTab = k },
                            label = { Text(lbl, fontSize = 11.5.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingChallan = null
                    prefillReceiveFrom = null
                    showEditor = true
                },
                containerColor = primaryTone,
                contentColor = Color.White
            ) {
                Icon(Icons.Default.Add, contentDescription = "New Job-Work Challan")
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FieldKpiTile(
                    "Pending Qty",
                    fmtItemNum(totalPending),
                    "${summaries.size} karigar(s)",
                    primaryTone,
                    primarySoft,
                    Modifier.weight(1f)
                )
                FieldKpiTile(
                    "Mazdoori",
                    if (hidePurchaseCost) "•••" else "$curSym ${"%.0f".format(Locale.US, itc04.totalMazdoori)}",
                    "Total payable",
                    SuccessGreen,
                    SuccessLight,
                    Modifier.weight(1f)
                )
                FieldKpiTile(
                    "ITC-04 Due",
                    "${itc04.overdueIssues.size}",
                    if (itc04.overdueIssues.isNotEmpty()) "Overdue" else "Clear",
                    if (itc04.overdueIssues.isNotEmpty()) SaleRed else SuccessGreen,
                    if (itc04.overdueIssues.isNotEmpty()) SaleRedLight else SuccessLight,
                    Modifier.weight(1f)
                )
            }
            HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)

            when (activeTab) {
                "balances" -> {
                    if (summaries.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "Abhi koi Job-Work challan nahi hai. + button se karigar ko material issue karein.",
                                color = TextMuted,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(summaries, key = { it.karigarName.lowercase(Locale.US) }) { ks ->
                                Surface(
                                    color = CardWhite,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(
                                        if (ks.overdueCount > 0) 1.dp else 0.8.dp,
                                        if (ks.overdueCount > 0) SaleRed.copy(alpha = 0.45f) else BorderSubtle
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(13.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(ks.karigarName, fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                                                if (ks.karigarGstin.isNotBlank()) {
                                                    Text("GSTIN: ${ks.karigarGstin}", fontSize = 10.5.sp, color = TextMuted)
                                                }
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    "Bal: ${fmtItemNum(ks.totalPendingQty)}",
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (ks.totalPendingQty > 0.0) WarningOrange else SuccessGreen
                                                )
                                                if (!hidePurchaseCost && ks.totalMazdooriPayable > 0.0) {
                                                    Text(
                                                        "Wages: $curSym ${"%.0f".format(Locale.US, ks.totalMazdooriPayable)}",
                                                        fontSize = 10.5.sp,
                                                        color = SuccessGreen,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                        }
                                        ks.itemBalances.forEach { ib ->
                                            Surface(
                                                color = SurfaceTonal,
                                                shape = RoundedCornerShape(9.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            JobWorkLinesCodec.formatLineDisplayName(ib.itemName, ib.variantName),
                                                            fontSize = 12.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = TextDark,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            "Iss: ${fmtItemNum(ib.issuedQty)} • Rec: ${fmtItemNum(ib.receivedQty)} • Wst: ${fmtItemNum(ib.wastageQty)} ${ib.unit}",
                                                            fontSize = 10.sp,
                                                            color = TextMuted
                                                        )
                                                    }
                                                    when {
                                                        ib.isItc04Overdue -> {
                                                            Surface(color = SaleRedLight, shape = RoundedCornerShape(6.dp)) {
                                                                Text(
                                                                    "OVERDUE",
                                                                    fontSize = 9.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = SaleRed,
                                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                                                )
                                                            }
                                                        }
                                                        ib.pendingQty > 0.0 -> {
                                                            Text(
                                                                "${fmtItemNum(ib.pendingQty)} ${ib.unit}",
                                                                fontSize = 11.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = WarningOrange
                                                            )
                                                        }
                                                        else -> {
                                                            Text(
                                                                "Settled",
                                                                fontSize = 10.5.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = SuccessGreen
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

                "challans" -> {
                    Column(
                        modifier = Modifier.fillMaxWidth().background(CardWhite).padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search karigar, item, size, challan no...", fontSize = 13.sp, color = TextMuted) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("All", "Issue", "Receive").forEach { d ->
                                FilterChip(
                                    selected = dirFilter == d,
                                    onClick = { dirFilter = d },
                                    label = { Text(d, fontSize = 11.5.sp) }
                                )
                            }
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 88.dp),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        items(filteredChallans, key = { it.id }) { ch ->
                            val isRec = ch.direction.equals("Receive", true)
                            val parsed = JobWorkLinesCodec.parseLines(ch.note)
                            val effLines = if (parsed.isNotEmpty()) {
                                parsed
                            } else {
                                listOf(
                                    JobWorkLineItem(
                                        ch.itemId,
                                        ch.itemName,
                                        "",
                                        ch.hsn,
                                        ch.unit,
                                        ch.qty,
                                        ch.wastageQty,
                                        ch.itemValue,
                                        ch.pieceRate,
                                        ch.jobCharges
                                    )
                                )
                            }
                            val effChg = effLines.sumOf {
                                JobWorkBalanceCalculator.computeEffectiveCharges(it.qty, it.pieceRate, it.jobCharges)
                            }
                            val effVal = effLines.sumOf { it.itemValue }
                            val firstLine = effLines.first()
                            val lineSummary = if (effLines.size == 1) {
                                "${JobWorkLinesCodec.formatLineDisplayName(firstLine.itemName, firstLine.variantName)} • ${fmtItemNum(firstLine.qty)} ${firstLine.unit}"
                            } else {
                                "${effLines.size} items • Total ${fmtItemNum(effLines.sumOf { it.qty })} ${firstLine.unit}"
                            }
                            Surface(
                                color = CardWhite,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(0.8.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    editingChallan = ch
                                    prefillReceiveFrom = null
                                    showEditor = true
                                }
                            ) {
                                Column(
                                    modifier = Modifier.padding(13.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(
                                                "${ch.challanNo} • ${ch.karigarName}",
                                                fontSize = 13.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = TextDark,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(lineSummary, fontSize = 11.5.sp, color = TextMuted)
                                            if (effLines.size > 1) {
                                                Text(
                                                    effLines.joinToString(", ") {
                                                        JobWorkLinesCodec.formatLineDisplayName(it.itemName, it.variantName)
                                                    },
                                                    fontSize = 10.5.sp,
                                                    color = TextDark,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            val workPart = if (ch.natureOfWork.isNotBlank()) " • ${ch.natureOfWork}" else ""
                                            Text(
                                                "${FieldOpsDateMath.formatDisplaySlash(ch.challanDate)} • ${ch.assetType}$workPart",
                                                fontSize = 10.5.sp,
                                                color = TextMuted
                                            )
                                        }
                                        Surface(
                                            color = if (isRec) SuccessLight else WarningLight,
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                ch.direction.uppercase(Locale.US),
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isRec) SuccessGreen else WarningOrange,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val bottomMetric = when {
                                            isRec && !hidePurchaseCost && effChg > 0.0 -> "Mazdoori: $curSym ${"%.2f".format(Locale.US, effChg)}"
                                            effVal > 0.0 && !hidePurchaseCost -> "Val: $curSym ${"%.0f".format(Locale.US, effVal)}"
                                            else -> ""
                                        }
                                        Text(
                                            bottomMetric,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = primaryTone
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            if (!isRec) {
                                                TextButton(
                                                    onClick = {
                                                        editingChallan = null
                                                        prefillReceiveFrom = ch
                                                        showEditor = true
                                                    }
                                                ) {
                                                    Text("Receive Back", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            IconButton(
                                                onClick = {
                                                    scope.launch(Dispatchers.IO) {
                                                        JobWorkChallanPdf.generateAndSharePdf(context, firm, ch, curSym)
                                                    }
                                                },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.PictureAsPdf,
                                                    contentDescription = "Challan PDF",
                                                    tint = primaryTone,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(14.dp, 12.dp, 14.dp, 88.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "itc_t4") {
                            Surface(
                                color = CardWhite,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(0.8.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "Table 4 — Goods Sent to Job Worker",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = TextDark
                                    )
                                    Text(
                                        "Challans: ${itc04.sentCount} • Qty: ${fmtItemNum(itc04.sentQty)}",
                                        fontSize = 12.sp,
                                        color = TextMuted
                                    )
                                    Text(
                                        "Value: ${if (hidePurchaseCost) "•••" else "$curSym ${"%.2f".format(Locale.US, itc04.sentValue)}"}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = primaryTone
                                    )
                                }
                            }
                        }
                        item(key = "itc_t5a") {
                            Surface(
                                color = CardWhite,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(0.8.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "Table 5A — Goods Received Back",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = TextDark
                                    )
                                    Text(
                                        "Challans: ${itc04.receivedCount} • Good: ${fmtItemNum(itc04.receivedQty)} • Waste: ${fmtItemNum(itc04.receivedWastageQty)}",
                                        fontSize = 12.sp,
                                        color = TextMuted
                                    )
                                    Text(
                                        "Value: ${if (hidePurchaseCost) "•••" else "$curSym ${"%.2f".format(Locale.US, itc04.receivedValue)}"}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = SuccessGreen
                                    )
                                }
                            }
                        }
                        item(key = "itc_exp") {
                            Button(
                                enabled = challans.isNotEmpty(),
                                onClick = {
                                    val dir = File(context.cacheDir, "itc04_exports").apply { mkdirs() }
                                    val f = File(dir, "Salab_ITC04_Summary.csv")
                                    f.writeText("\uFEFF${JobWorkBalanceCalculator.buildItc04Csv(inputs)}", Charsets.UTF_8)
                                    shareCachedFile(context, f, "text/csv", "Share ITC-04 Summary CSV")
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(7.dp))
                                Text("Export ITC-04 Summary CSV", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                        item(key = "itc_note") {
                            Surface(color = primarySoft, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "GST Sec 143 rule guide: Inputs aam taur par 1 saal (365 din) aur Capital Goods 3 saal (1095 din) ke andar wapas aane chahiye. Filing se pehle apne CA se confirm kar lein.",
                                    fontSize = 11.sp,
                                    color = TextMuted,
                                    lineHeight = 15.sp,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        JobWorkChallanDialog(
            firmId = firm.id,
            parties = parties,
            items = items,
            existing = editingChallan,
            prefillReceiveFrom = prefillReceiveFrom,
            nextSeq = challans.size + 1,
            todayIso = today,
            canDelete = !lockDelete && editingChallan != null,
            onSave = { entity ->
                val prevDate = editingChallan?.challanDate.orEmpty()
                if (AppPrefs.isDateLocked(context, firm.id, entity.challanDate) ||
                    (prevDate.isNotBlank() && AppPrefs.isDateLocked(context, firm.id, prevDate))
                ) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Save blocked.", Toast.LENGTH_LONG).show()
                    return@JobWorkChallanDialog
                }
                showEditor = false
                editingChallan = null
                prefillReceiveFrom = null
                scope.launch {
                    withContext(Dispatchers.IO) { onSaveChallan(entity) }
                    Toast.makeText(context, "Challan saved!", Toast.LENGTH_SHORT).show()
                }
            },
            onDelete = { entity ->
                if (AppPrefs.isDateLocked(context, firm.id, entity.challanDate)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Delete blocked.", Toast.LENGTH_LONG).show()
                    return@JobWorkChallanDialog
                }
                showEditor = false
                editingChallan = null
                prefillReceiveFrom = null
                scope.launch {
                    withContext(Dispatchers.IO) { onDeleteChallan(entity) }
                    Toast.makeText(context, "Challan deleted", Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = {
                showEditor = false
                editingChallan = null
                prefillReceiveFrom = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun JobWorkChallanDialog(
    firmId: Long,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    existing: JobWorkChallanEntity?,
    prefillReceiveFrom: JobWorkChallanEntity?,
    nextSeq: Int,
    todayIso: String,
    canDelete: Boolean,
    onSave: (JobWorkChallanEntity) -> Unit,
    onDelete: (JobWorkChallanEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val seed = existing ?: prefillReceiveFrom

    var direction by remember(existing?.id, prefillReceiveFrom?.id) {
        mutableStateOf(existing?.direction ?: if (prefillReceiveFrom != null) "Receive" else "Issue")
    }
    var challanNo by remember(existing?.id, prefillReceiveFrom?.id) {
        mutableStateOf(existing?.challanNo ?: if (prefillReceiveFrom != null) "JWR-$nextSeq" else "JWI-$nextSeq")
    }
    var karigarExpanded by remember { mutableStateOf(false) }
    var karigarId by remember(existing?.id, prefillReceiveFrom?.id) { mutableStateOf(seed?.karigarId ?: 0L) }
    var karigarName by remember(existing?.id, prefillReceiveFrom?.id) { mutableStateOf(seed?.karigarName ?: "") }
    var karigarGstin by remember(existing?.id, prefillReceiveFrom?.id) { mutableStateOf(seed?.karigarGstin ?: "") }

    val draftLines = remember(existing?.id, prefillReceiveFrom?.id) {
        mutableStateListOf<JobWorkLineItem>().apply {
            val src = seed
            if (src != null) {
                val parsed = JobWorkLinesCodec.parseLines(src.note)
                if (parsed.isNotEmpty()) {
                    addAll(
                        parsed.map { ln ->
                            if (prefillReceiveFrom != null && existing == null) {
                                ln.copy(wastageQty = 0.0, jobCharges = 0.0)
                            } else {
                                ln
                            }
                        }
                    )
                } else {
                    add(
                        JobWorkLineItem(
                            itemId = src.itemId,
                            itemName = src.itemName,
                            variantName = "",
                            hsn = src.hsn,
                            unit = src.unit.ifBlank { "Pcs" },
                            qty = src.qty,
                            wastageQty = if (prefillReceiveFrom != null && existing == null) 0.0 else src.wastageQty,
                            itemValue = src.itemValue,
                            pieceRate = src.pieceRate,
                            jobCharges = if (prefillReceiveFrom != null && existing == null) 0.0 else src.jobCharges
                        )
                    )
                }
            }
        }
    }

    var itemExpanded by remember { mutableStateOf(false) }
    var itemId by remember { mutableStateOf(0L) }
    var itemName by remember { mutableStateOf("") }
    var variantName by remember { mutableStateOf("") }
    var hsn by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("Pcs") }
    var qtyText by remember { mutableStateOf("1") }
    var wasteText by remember { mutableStateOf("0") }
    var valueText by remember { mutableStateOf("") }
    var pieceRateText by remember { mutableStateOf("") }
    var editingLineIdx by remember { mutableStateOf<Int?>(null) }

    var workNature by remember(existing?.id, prefillReceiveFrom?.id) { mutableStateOf(seed?.natureOfWork ?: "") }
    var assetType by remember(existing?.id, prefillReceiveFrom?.id) { mutableStateOf(seed?.assetType ?: "Inputs") }
    var challanDate by remember(existing?.id) { mutableStateOf(existing?.challanDate ?: todayIso) }
    val dueDate = existing?.dueDate ?: ""
    var note by remember(existing?.id) {
        mutableStateOf(existing?.let { JobWorkLinesCodec.stripLinesTag(it.note) } ?: "")
    }
    var err by remember { mutableStateOf("") }

    val selectedItemObj = remember(itemId, itemName, items) {
        items.find { it.id == itemId && itemId > 0L }
            ?: items.find { it.name.equals(itemName.trim(), true) }
    }
    val itemVariants = remember(selectedItemObj?.id, selectedItemObj?.variantsJson) {
        selectedItemObj?.let { parseVariants(it.variantsJson) } ?: emptyList()
    }

    fun clearLineForm() {
        itemId = 0L
        itemName = ""
        variantName = ""
        hsn = ""
        unit = "Pcs"
        qtyText = "1"
        wasteText = "0"
        valueText = ""
        pieceRateText = ""
        editingLineIdx = null
    }

    fun addOrUpdateLine() {
        val nm = itemName.trim()
        val q = qtyText.toDoubleOrNull() ?: 0.0
        if (nm.isEmpty() || q <= 0.0) {
            err = "Line ke liye Item Name aur Qty (>0) zaroori hain."
            return
        }
        val pr = (pieceRateText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val wst = if (direction == "Receive") (wasteText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) else 0.0
        val lineObj = JobWorkLineItem(
            itemId = selectedItemObj?.id ?: itemId,
            itemName = nm,
            variantName = variantName.trim(),
            hsn = hsn.trim().ifBlank { selectedItemObj?.hsn.orEmpty() },
            unit = unit.trim().ifBlank { "Pcs" },
            qty = q,
            wastageQty = wst,
            itemValue = (valueText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            pieceRate = pr,
            jobCharges = JobWorkBalanceCalculator.computeEffectiveCharges(q, pr, 0.0)
        )
        val eIdx = editingLineIdx
        if (eIdx != null && eIdx in draftLines.indices) {
            draftLines[eIdx] = lineObj
        } else {
            draftLines.add(lineObj)
        }
        err = ""
        clearLineForm()
    }

    val totalValuePreview = draftLines.sumOf { it.itemValue }
    val totalChargesPreview = draftLines.sumOf {
        JobWorkBalanceCalculator.computeEffectiveCharges(it.qty, it.pieceRate, it.jobCharges)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = {
            Text(
                if (existing == null) "Job-Work Challan" else "Edit Challan",
                fontWeight = FontWeight.Bold,
                color = TextDark
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Issue", "Receive").forEach { d ->
                        FilterChip(
                            selected = direction == d,
                            onClick = { direction = d },
                            label = { Text(if (d == "Issue") "Issue Out" else "Receive Back", fontSize = 11.5.sp) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = challanNo,
                        onValueChange = { challanNo = it },
                        label = { Text("Challan No.") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = challanDate,
                        onValueChange = { challanDate = it },
                        label = { Text("Date") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    showAndroidDatePicker(context, challanDate.ifBlank { todayIso }) { picked ->
                                        challanDate = picked
                                    }
                                }
                            ) {
                                Icon(Icons.Default.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                ExposedDropdownMenuBox(
                    expanded = karigarExpanded,
                    onExpandedChange = { karigarExpanded = !karigarExpanded }
                ) {
                    OutlinedTextField(
                        value = karigarName,
                        onValueChange = {
                            karigarName = it
                            karigarExpanded = true
                            err = ""
                        },
                        label = { Text("Karigar / Job Worker *") },
                        singleLine = true,
                        modifier = Modifier.menuAnchor().fillMaxWidth()
                    )
                    val pMatches = parties.filter { karigarName.isBlank() || it.name.contains(karigarName, true) }.take(6)
                    if (pMatches.isNotEmpty()) {
                        ExposedDropdownMenu(
                            expanded = karigarExpanded,
                            onDismissRequest = { karigarExpanded = false }
                        ) {
                            pMatches.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = {
                                        karigarId = p.id
                                        karigarName = p.name
                                        karigarGstin = p.gstin
                                        karigarExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = karigarGstin,
                    onValueChange = { karigarGstin = it.uppercase(Locale.US) },
                    label = { Text("Karigar GSTIN (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(
                    color = SurfaceTonal,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.8.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        val curEditIdx = editingLineIdx
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (curEditIdx != null) "Edit Line #${curEditIdx + 1}" else "Add Item / Size Line",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = BrandBlue
                            )
                            if (curEditIdx != null) {
                                TextButton(
                                    onClick = { clearLineForm() },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                ) {
                                    Text("Cancel Edit", fontSize = 11.sp)
                                }
                            }
                        }
                        ExposedDropdownMenuBox(
                            expanded = itemExpanded,
                            onExpandedChange = { itemExpanded = !itemExpanded }
                        ) {
                            OutlinedTextField(
                                value = itemName,
                                onValueChange = {
                                    itemName = it
                                    itemExpanded = true
                                    err = ""
                                },
                                label = { Text("Item / Material Name *") },
                                singleLine = true,
                                modifier = Modifier.menuAnchor().fillMaxWidth()
                            )
                            val iMatches = items.filter { itemName.isBlank() || it.name.contains(itemName, true) }.take(6)
                            if (iMatches.isNotEmpty()) {
                                ExposedDropdownMenu(
                                    expanded = itemExpanded,
                                    onDismissRequest = { itemExpanded = false }
                                ) {
                                    iMatches.forEach { itm ->
                                        DropdownMenuItem(
                                            text = { Text(itm.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            onClick = {
                                                itemId = itm.id
                                                itemName = itm.name
                                                hsn = itm.hsn
                                                unit = itm.unit.ifBlank { "Pcs" }
                                                variantName = ""
                                                if (valueText.isBlank() && itm.purchRate > 0.0) {
                                                    valueText = fmtItemNum((qtyText.toDoubleOrNull() ?: 1.0) * itm.purchRate)
                                                }
                                                itemExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        if (itemVariants.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Sizes (${itemVariants.size}):",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextMuted
                                )
                                TextButton(
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp),
                                    onClick = {
                                        val q = (qtyText.toDoubleOrNull() ?: 1.0).coerceAtLeast(0.01)
                                        val pr = (pieceRateText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                                        val costRate = selectedItemObj?.purchRate?.takeIf { it > 0.0 } ?: 0.0
                                        var added = 0
                                        itemVariants.forEach { v ->
                                            val existsRow = draftLines.any {
                                                it.itemName.equals(itemName.trim(), true) &&
                                                    it.variantName.equals(v.name, true)
                                            }
                                            if (!existsRow) {
                                                draftLines.add(
                                                    JobWorkLineItem(
                                                        itemId = selectedItemObj?.id ?: itemId,
                                                        itemName = itemName.trim(),
                                                        variantName = v.name,
                                                        hsn = hsn.trim().ifBlank { selectedItemObj?.hsn.orEmpty() },
                                                        unit = unit.trim().ifBlank { "Pcs" },
                                                        qty = q,
                                                        wastageQty = 0.0,
                                                        itemValue = q * costRate,
                                                        pieceRate = pr,
                                                        jobCharges = JobWorkBalanceCalculator.computeEffectiveCharges(q, pr, 0.0)
                                                    )
                                                )
                                                added++
                                            }
                                        }
                                        if (added > 0) {
                                            Toast.makeText(context, "$added size lines added", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                ) {
                                    Text("+ All Sizes", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                itemVariants.forEach { v ->
                                    FilterChip(
                                        selected = variantName.equals(v.name, true),
                                        onClick = {
                                            variantName = if (variantName.equals(v.name, true)) "" else v.name
                                        },
                                        label = { Text(v.name, fontSize = 10.5.sp) }
                                    )
                                }
                            }
                        } else {
                            OutlinedTextField(
                                value = variantName,
                                onValueChange = { variantName = it },
                                label = { Text("Size / Variant (Optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = qtyText,
                                onValueChange = { qtyText = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("Qty *") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = unit,
                                onValueChange = { unit = it },
                                label = { Text("Unit") },
                                singleLine = true,
                                modifier = Modifier.weight(0.7f)
                            )
                            if (direction == "Receive") {
                                OutlinedTextField(
                                    value = wasteText,
                                    onValueChange = { wasteText = it.filter { c -> c.isDigit() || c == '.' } },
                                    label = { Text("Waste") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(0.8f)
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = valueText,
                                onValueChange = { valueText = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("Value (₹)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = pieceRateText,
                                onValueChange = { pieceRateText = it.filter { c -> c.isDigit() || c == '.' } },
                                label = { Text("Rate (₹)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedButton(
                            onClick = { addOrUpdateLine() },
                            shape = RoundedCornerShape(9.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                if (curEditIdx != null) Icons.Default.Check else Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                if (curEditIdx != null) "Update Line" else "Add Line to Challan",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (draftLines.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "Challan Lines (${draftLines.size} • Total Qty ${fmtItemNum(draftLines.sumOf { it.qty })})",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextDark
                        )
                        draftLines.forEachIndexed { idx, ln ->
                            Surface(
                                color = CardWhite,
                                shape = RoundedCornerShape(9.dp),
                                border = BorderStroke(0.7.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            "${idx + 1}. ${JobWorkLinesCodec.formatLineDisplayName(ln.itemName, ln.variantName)}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = TextDark,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val wstPart = if (ln.wastageQty > 0.0) " • Wst ${fmtItemNum(ln.wastageQty)}" else ""
                                        Text(
                                            "${fmtItemNum(ln.qty)} ${ln.unit}$wstPart • Val ₹${fmtItemNum(ln.itemValue)}",
                                            fontSize = 10.sp,
                                            color = TextMuted
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            editingLineIdx = idx
                                            itemId = ln.itemId
                                            itemName = ln.itemName
                                            variantName = ln.variantName
                                            hsn = ln.hsn
                                            unit = ln.unit
                                            qtyText = fmtItemNum(ln.qty)
                                            wasteText = fmtItemNum(ln.wastageQty)
                                            valueText = if (ln.itemValue > 0.0) fmtItemNum(ln.itemValue) else ""
                                            pieceRateText = if (ln.pieceRate > 0.0) fmtItemNum(ln.pieceRate) else ""
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit Line", tint = BrandBlue, modifier = Modifier.size(15.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            draftLines.removeAt(idx)
                                            if (editingLineIdx == idx) clearLineForm()
                                        },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Remove Line", tint = SaleRed, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                        }
                        if (totalChargesPreview > 0.0 || totalValuePreview > 0.0) {
                            Text(
                                "Total Value: ₹${"%.2f".format(Locale.US, totalValuePreview)}  •  Mazdoori: ₹${"%.2f".format(Locale.US, totalChargesPreview)}",
                                fontSize = 11.5.sp,
                                color = SuccessGreen,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = workNature,
                    onValueChange = { workNature = it },
                    label = { Text("Nature of Work (e.g. Stitching, Polishing)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Inputs", "Capital Goods").forEach { at ->
                        FilterChip(
                            selected = assetType == at,
                            onClick = { assetType = at },
                            label = { Text(at, fontSize = 11.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Remarks") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (err.isNotBlank()) {
                    Text(err, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (canDelete && existing != null) {
                    OutlinedButton(onClick = { onDelete(existing) }) {
                        Text("Delete", color = SaleRed)
                    }
                }
                Button(
                    onClick = {
                        if (karigarName.trim().isEmpty()) {
                            err = "Karigar ka naam zaroori hai."
                            return@Button
                        }
                        val effectiveLines = if (draftLines.isNotEmpty()) {
                            draftLines.toList()
                        } else {
                            val nm = itemName.trim()
                            val q = qtyText.toDoubleOrNull() ?: 0.0
                            if (nm.isEmpty() || q <= 0.0) {
                                err = "Kam se kam 1 Item aur Qty (>0) add karein."
                                return@Button
                            }
                            val pr = (pieceRateText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                            listOf(
                                JobWorkLineItem(
                                    itemId = selectedItemObj?.id ?: itemId,
                                    itemName = nm,
                                    variantName = variantName.trim(),
                                    hsn = hsn.trim().ifBlank { selectedItemObj?.hsn.orEmpty() },
                                    unit = unit.trim().ifBlank { "Pcs" },
                                    qty = q,
                                    wastageQty = if (direction == "Receive") (wasteText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) else 0.0,
                                    itemValue = (valueText.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                                    pieceRate = pr,
                                    jobCharges = JobWorkBalanceCalculator.computeEffectiveCharges(q, pr, 0.0)
                                )
                            )
                        }
                        val first = effectiveLines.first()
                        val displayItemName = if (effectiveLines.size == 1) {
                            JobWorkLinesCodec.formatLineDisplayName(first.itemName, first.variantName)
                        } else {
                            "${first.itemName} (+${effectiveLines.size - 1} more)"
                        }
                        onSave(
                            JobWorkChallanEntity(
                                id = existing?.id ?: AccountingEngine.nextId(),
                                firmId = firmId,
                                challanNo = challanNo.trim().ifBlank { "JW-$nextSeq" },
                                karigarId = karigarId,
                                karigarName = karigarName.trim(),
                                karigarGstin = karigarGstin.trim(),
                                direction = direction,
                                natureOfWork = workNature.trim(),
                                itemId = first.itemId,
                                itemName = displayItemName,
                                hsn = first.hsn,
                                unit = first.unit.ifBlank { "Pcs" },
                                qty = effectiveLines.sumOf { it.qty },
                                wastageQty = if (direction == "Receive") effectiveLines.sumOf { it.wastageQty } else 0.0,
                                itemValue = effectiveLines.sumOf { it.itemValue },
                                pieceRate = if (effectiveLines.size == 1) first.pieceRate else 0.0,
                                jobCharges = effectiveLines.sumOf {
                                    JobWorkBalanceCalculator.computeEffectiveCharges(it.qty, it.pieceRate, it.jobCharges)
                                },
                                challanDate = challanDate.trim().ifBlank { todayIso },
                                dueDate = dueDate.trim(),
                                assetType = assetType,
                                linkedIssueId = existing?.linkedIssueId ?: prefillReceiveFrom?.id ?: 0L,
                                note = JobWorkLinesCodec.encodeNoteWithLines(note, effectiveLines)
                            )
                        )
                    }
                ) {
                    Text("Save")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
internal fun FieldKpiTile(
    title: String,
    mainValue: String,
    subValue: String,
    accent: Color,
    bgTint: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = bgTint,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.7.dp, accent.copy(alpha = 0.25f)),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(title, fontSize = 10.sp, color = accent, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                mainValue,
                fontSize = 13.5.sp,
                color = TextDark,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subValue.isNotBlank()) {
                Text(
                    subValue,
                    fontSize = 10.sp,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
