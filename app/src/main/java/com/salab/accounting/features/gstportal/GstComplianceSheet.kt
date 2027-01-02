package com.salab.accounting.features.gstportal

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.salab.accounting.data.AccountingEngine
import com.salab.accounting.data.FirmEntity
import com.salab.accounting.data.ItemEntity
import com.salab.accounting.data.PartyEntity
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.computeDatePresetRange
import com.salab.accounting.ui.formatDisplayDateSlash
import com.salab.accounting.ui.parseTransportDetails
import com.salab.accounting.ui.parseTxnMeta
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object GstPortalPrefs {
    private const val PREF_NAME = "salab_gst_portal_prefs"
    private const val KEY_ENABLED = "gst_portal_json_enabled"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }
}

object GstPortalExporter {

    fun mapFirm(firm: FirmEntity): GstFirmInput = GstFirmInput(
        name = firm.name,
        gstin = firm.gstin,
        addr = firm.addr,
        state = firm.state,
        phone = firm.phone,
        email = firm.email
    )

    fun mapParty(p: PartyEntity): GstPartyInput = GstPartyInput(
        id = p.id,
        name = p.name,
        gstin = p.gstin,
        addr = p.addr,
        shipAddr = p.shipAddr,
        state = p.state,
        phone = p.phone
    )

    fun mapItem(i: ItemEntity): GstItemInput = GstItemInput(
        id = i.id,
        name = i.name,
        type = i.type,
        hsn = i.hsn,
        unit = i.unit
    )

    fun mapTxn(t: TxnEntity, fallbackState: String): GstTxnInput {
        val meta = parseTxnMeta(t.note, fallbackState)
        val trans = parseTransportDetails(t.transport)
        val partyGstinTag = AccountingEngine.parsePartyGstinTag(t.note)
        val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
        val billLines = AccountingEngine.safeParseBillLines(t.itemsJson).map { bl ->
            GstLineInput(
                itemId = bl.itemId,
                name = bl.name,
                unit = bl.unit,
                qty = bl.qty,
                freeQty = bl.freeQty,
                rate = bl.rate,
                gstPct = bl.gst,
                discountAmt = bl.discountAmt,
                taxable = bl.taxable,
                tax = bl.tax,
                total = bl.total,
                hsn = bl.hsn
            )
        }
        return GstTxnInput(
            id = t.id,
            type = t.type,
            no = t.no,
            date = t.date,
            partyId = t.partyId,
            partyName = t.partyName,
            partyGstin = partyGstinTag,
            supplyState = meta.stateOfSupply,
            isInterState = t.isInterState,
            reverseCharge = meta.reverseCharge,
            total = t.total,
            extraCharge = bd.extraCharge,
            roundOff = t.roundOff,
            billDiscAmt = meta.billDiscAmt,
            tcsPct = meta.tcsPct,
            tcsAmt = meta.tcsAmt,
            tdsPct = meta.tdsPct,
            tdsAmt = meta.tdsAmt,
            ewayBillNo = meta.ewayBillNo,
            transporterName = trans.transportName,
            vehicleNo = trans.vehicle,
            deliveryLocation = trans.deliveryLocation,
            lines = billLines,
            billTaxExtra = bd.billTaxExtra,
            extraChargeTax = AccountingEngine.round2((bd.netTax - bd.billTaxExtra - (bd.grossLinesTax * bd.discFactor)).coerceAtLeast(0.0))
        )
    }

    fun shareJsonFile(context: Context, fileName: String, jsonText: String, chooserTitle: String): Boolean {
        return try {
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_').ifBlank { "gst_export.json" }
            val dir = File(context.cacheDir, "gst_portal_json").apply { if (!exists()) mkdirs() }
            val outFile = File(dir, safeName)
            outFile.writeText(jsonText, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, safeName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, chooserTitle))
            true
        } catch (e: Exception) {
            Toast.makeText(context, "JSON share error: ${e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }

    fun exportSingleEwayJson(
        context: Context,
        firm: FirmEntity,
        party: PartyEntity?,
        items: List<ItemEntity>,
        txn: TxnEntity
    ): Boolean {
        val fIn = mapFirm(firm)
        val pIn = listOfNotNull(party?.let { mapParty(it) })
        val iIn = items.map { mapItem(it) }
        val tIn = listOf(mapTxn(txn, firm.state))
        val json = GstPortalJsonEngine.buildEwayBillJson(fIn, pIn, iIn, tIn)
        val slug = txn.no.replace(Regex("[^A-Za-z0-9]+"), "_").ifBlank { txn.id.toString() }
        return shareJsonFile(context, "EWayBill_$slug.json", json, "Share e-Way Bill JSON")
    }

    fun exportSingleEInvoiceJson(
        context: Context,
        firm: FirmEntity,
        party: PartyEntity?,
        items: List<ItemEntity>,
        txn: TxnEntity
    ): Boolean {
        val fIn = mapFirm(firm)
        val pIn = listOfNotNull(party?.let { mapParty(it) })
        val iIn = items.map { mapItem(it) }
        val tIn = listOf(mapTxn(txn, firm.state))
        val effGstin = party?.gstin?.takeIf { it.isNotBlank() } ?: tIn.first().partyGstin
        if (!GstPortalJsonEngine.isValidGstin(effGstin)) {
            Toast.makeText(context, "e-Invoice ke liye valid 15-digit B2B Party GSTIN zaroori hai.", Toast.LENGTH_LONG).show()
            return false
        }
        val json = GstPortalJsonEngine.buildEInvoiceJson(fIn, pIn, iIn, tIn)
        val slug = txn.no.replace(Regex("[^A-Za-z0-9]+"), "_").ifBlank { txn.id.toString() }
        return shareJsonFile(context, "EInvoice_$slug.json", json, "Share e-Invoice JSON")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GstComplianceSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    onOpenReport: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curSym = remember { AppPrefs.currencySymbol(context) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    val presets = listOf("This Month", "Last Month", "This Quarter", "This FY", "All Time")
    var selectedPreset by remember { mutableStateOf("This Month") }
    val dateRange = remember(selectedPreset) { computeDatePresetRange(selectedPreset) }
    val fromDate = dateRange.first
    val toDate = dateRange.second
    var busy by remember { mutableStateOf(false) }

    val firmInput = remember(firm) { GstPortalExporter.mapFirm(firm) }
    val partyInputs = remember(parties) { parties.map { GstPortalExporter.mapParty(it) } }
    val itemInputs = remember(items) { items.map { GstPortalExporter.mapItem(it) } }
    val rangedTxnInputs = remember(txns, fromDate, toDate, firm.state) {
        txns.filter { t ->
            (fromDate.isBlank() || t.date >= fromDate) &&
                (toDate.isBlank() || t.date <= toDate)
        }.map { GstPortalExporter.mapTxn(it, firm.state) }
    }

    val summary = remember(partyInputs, itemInputs, rangedTxnInputs) {
        GstPortalJsonEngine.computeComplianceSummary(partyInputs, itemInputs, rangedTxnInputs)
    }
    val validation = remember(firmInput, partyInputs, itemInputs, rangedTxnInputs) {
        GstPortalJsonEngine.validateForPortal(firmInput, partyInputs, itemInputs, rangedTxnInputs)
    }

    val periodLabel = remember(fromDate, toDate) {
        if (fromDate.isBlank() && toDate.isBlank()) "All Time"
        else "${if (fromDate.isNotBlank()) formatDisplayDateSlash(fromDate) else "Start"} – ${if (toDate.isNotBlank()) formatDisplayDateSlash(toDate) else "Today"}"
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
                            Text("GST Portal JSON & TDS/RCM", fontWeight = FontWeight.ExtraBold, fontSize = 16.5.sp, color = TextDark)
                            Text("${firm.name} • $periodLabel", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Period filter chips
            item(key = "period_chips") {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { preset ->
                        FilterChip(
                            selected = selectedPreset == preset,
                            onClick = { selectedPreset = preset },
                            label = { Text(preset, fontSize = 11.5.sp) }
                        )
                    }
                }
            }

            // Validation readiness warnings
            if (validation.warnings.isNotEmpty()) {
                item(key = "warnings_card") {
                    Surface(
                        color = WarningLight,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.9.dp, WarningOrange.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = WarningOrange, modifier = Modifier.size(16.dp))
                                Text("Pre-Export Check (${validation.warnings.size})", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = WarningOrange)
                            }
                            validation.warnings.forEach { w ->
                                Text("• $w", fontSize = 11.5.sp, color = TextDark, lineHeight = 16.sp)
                            }
                        }
                    }
                }
            }

            // Offline Portal JSON Exports card
            item(key = "json_exports_card") {
                Surface(
                    color = CardWhite,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(0.8.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("Offline Portal JSON Exports", fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                        Text(
                            "Files standard GSTN / NIC offline schema format me banti hain — upload se pehle official GST Offline Tool / NIC portal me validate kar lein.",
                            fontSize = 11.sp,
                            color = TextMuted,
                            lineHeight = 15.sp
                        )

                        Button(
                            enabled = !busy && rangedTxnInputs.isNotEmpty(),
                            onClick = {
                                busy = true
                                scope.launch {
                                    val json = withContext(Dispatchers.Default) {
                                        GstPortalJsonEngine.buildGstr1PortalJson(
                                            firm = firmInput,
                                            parties = partyInputs,
                                            items = itemInputs,
                                            txns = rangedTxnInputs,
                                            filingPeriodIso = toDate.ifBlank { today }
                                        )
                                    }
                                    busy = false
                                    val fp = GstPortalJsonEngine.formatFilingPeriodMmYyyy(toDate.ifBlank { today })
                                    val gSlug = GstPortalJsonEngine.normalizeGstin(firm.gstin).ifBlank { "FIRM" }
                                    GstPortalExporter.shareJsonFile(context, "GSTR1_${gSlug}_$fp.json", json, "Share GSTR-1 Portal JSON")
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(7.dp))
                            Text("Export GSTR-1 JSON (${summary.b2bSaleCount} B2B • ${summary.b2cSaleCount} B2C)", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = !busy && summary.ewayEligibleCount > 0,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        val eligible = rangedTxnInputs.filter {
                                            it.type in setOf("Sale", "Delivery Challan") &&
                                                (it.total >= 50000.0 || it.ewayBillNo.isNotBlank())
                                        }
                                        val json = withContext(Dispatchers.Default) {
                                            GstPortalJsonEngine.buildEwayBillJson(firmInput, partyInputs, itemInputs, eligible)
                                        }
                                        busy = false
                                        GstPortalExporter.shareJsonFile(context, "EWayBill_Batch_${selectedPreset.replace(" ", "_")}.json", json, "Share e-Way Bill JSON")
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(44.dp)
                            ) {
                                Text("e-Way JSON (${summary.ewayEligibleCount})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            OutlinedButton(
                                enabled = !busy && summary.b2bSaleCount > 0,
                                onClick = {
                                    busy = true
                                    scope.launch {
                                        val json = withContext(Dispatchers.Default) {
                                            GstPortalJsonEngine.buildEInvoiceJson(firmInput, partyInputs, itemInputs, rangedTxnInputs)
                                        }
                                        busy = false
                                        GstPortalExporter.shareJsonFile(context, "EInvoice_Batch_${selectedPreset.replace(" ", "_")}.json", json, "Share e-Invoice JSON")
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).height(44.dp)
                            ) {
                                Text("e-Invoice (${summary.b2bSaleCount})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Summary KPIs
            item(key = "summary_kpis") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ComplianceStatCard("B2B Sales", "$curSym ${"%.0f".format(Locale.US, summary.b2bSaleValue)}", "${summary.b2bSaleCount} bill(s)", primaryTone, Modifier.weight(1f))
                        ComplianceStatCard("B2C Sales", "$curSym ${"%.0f".format(Locale.US, summary.b2cSaleValue)}", "${summary.b2cSaleCount} bill(s)", SuccessGreen, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ComplianceStatCard("RCM Outward", "$curSym ${"%.0f".format(Locale.US, summary.rcmOutwardTaxable)}", "${summary.rcmOutwardCount} bill(s)", WarningOrange, Modifier.weight(1f))
                        ComplianceStatCard("RCM Inward", "$curSym ${"%.0f".format(Locale.US, summary.rcmInwardTaxable)}", "${summary.rcmInwardCount} bill(s)", WarningOrange, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ComplianceStatCard("TDS Payable", "$curSym ${"%.0f".format(Locale.US, summary.tdsPayableAmt)}", "${summary.tdsPayableDocs} doc(s)", SaleRed, Modifier.weight(1f))
                        ComplianceStatCard("TDS Receivable", "$curSym ${"%.0f".format(Locale.US, summary.tdsReceivableAmt)}", "${summary.tdsReceivableDocs} doc(s)", SuccessGreen, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ComplianceStatCard("TCS Total", "$curSym ${"%.0f".format(Locale.US, summary.tcsTotalAmt)}", "${summary.tcsDocs} doc(s)", primaryTone, Modifier.weight(1f))
                        ComplianceStatCard("Service / SAC", "$curSym ${"%.0f".format(Locale.US, summary.serviceSacTaxable)}", "Tax $curSym ${"%.0f".format(Locale.US, summary.serviceSacTax)}", primaryTone, Modifier.weight(1f))
                    }
                }
            }

            // Direct shortcuts to detailed Tax / SAC reports
            item(key = "report_shortcuts") {
                Surface(
                    color = CardWhite,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(0.8.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Detailed Tax & SAC Reports", fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(onClick = { onOpenReport("sac_report") }, label = { Text("SAC Report") })
                            AssistChip(onClick = { onOpenReport("sale_summary_hsn") }, label = { Text("HSN Summary") })
                            AssistChip(onClick = { onOpenReport("tds_payable") }, label = { Text("TDS Payable") })
                            AssistChip(onClick = { onOpenReport("tds_receivable") }, label = { Text("TDS Receivable") })
                            AssistChip(onClick = { onOpenReport("tcs_receivable") }, label = { Text("TCS Receivable") })
                            AssistChip(onClick = { onOpenReport("form_27eq") }, label = { Text("Form 27EQ") })
                        }
                    }
                }
            }

            item(key = "offline_note") {
                Surface(color = primarySoft, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = primaryTone, modifier = Modifier.size(18.dp))
                        Text(
                            "Live Govt API auto-filing offline possible nahi hota — yeh JSON offline export hokar CA ya GST/e-Way portal par upload karne ke liye hai.",
                            fontSize = 11.sp,
                            color = TextMuted,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ComplianceStatCard(
    title: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.8.dp, BorderSubtle),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1)
        }
    }
}
