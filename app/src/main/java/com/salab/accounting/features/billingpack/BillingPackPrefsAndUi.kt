package com.salab.accounting.features.billingpack

import android.content.Context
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.TxnEntity
import com.salab.accounting.features.attachments.TxnAttachmentCodec
import com.salab.accounting.ui.showAndroidDatePicker
import com.salab.accounting.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BillingPackPrefs {
    private const val PREF_NAME = "salab_billing_pack_prefs"
    private const val KEY_CREDIT_GUARD_MODE = "credit_guard_mode"
    private const val KEY_MAX_OVERDUE_DAYS = "credit_max_overdue_days"
    private const val KEY_RECURRING_ENABLED = "recurring_bills_enabled"
    private const val KEY_RECURRING_TEMPLATES = "recurring_templates_json"

    private val gson = Gson()
    private val templateListType = object : TypeToken<List<RecurringBillTemplate>>() {}.type

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getCreditGuardMode(context: Context): CreditGuardMode =
        CreditGuardMode.fromId(prefs(context).getString(KEY_CREDIT_GUARD_MODE, CreditGuardMode.WARN.id))

    fun setCreditGuardMode(context: Context, mode: CreditGuardMode) {
        prefs(context).edit().putString(KEY_CREDIT_GUARD_MODE, mode.id).apply()
    }

    fun getMaxOverdueDays(context: Context): Int =
        prefs(context).getInt(KEY_MAX_OVERDUE_DAYS, 0).coerceIn(0, 365)

    fun setMaxOverdueDays(context: Context, days: Int) {
        prefs(context).edit().putInt(KEY_MAX_OVERDUE_DAYS, days.coerceIn(0, 365)).apply()
    }

    fun isRecurringEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_RECURRING_ENABLED, true)

    fun setRecurringEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_RECURRING_ENABLED, enabled).apply()
    }

    fun getAllTemplates(context: Context): List<RecurringBillTemplate> {
        val raw = prefs(context).getString(KEY_RECURRING_TEMPLATES, "[]") ?: "[]"
        return try {
            gson.fromJson<List<RecurringBillTemplate>>(raw, templateListType) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getTemplatesForFirm(context: Context, firmId: Long): List<RecurringBillTemplate> =
        getAllTemplates(context).filter { it.firmId == firmId }.sortedBy { it.nextDueDate }

    fun getDueCountForFirm(context: Context, firmId: Long, todayIso: String): Int =
        getTemplatesForFirm(context, firmId).count { it.active && RecurringDateHelper.isDueOnOrBefore(it.nextDueDate, todayIso) }

    private fun saveAllTemplates(context: Context, list: List<RecurringBillTemplate>) {
        prefs(context).edit().putString(KEY_RECURRING_TEMPLATES, gson.toJson(list)).apply()
    }

    fun upsertTemplate(context: Context, tpl: RecurringBillTemplate) {
        val cur = getAllTemplates(context).toMutableList()
        val idx = cur.indexOfFirst { it.id == tpl.id }
        if (idx >= 0) cur[idx] = tpl else cur.add(0, tpl)
        saveAllTemplates(context, cur)
    }

    fun deleteTemplate(context: Context, id: Long) {
        saveAllTemplates(context, getAllTemplates(context).filterNot { it.id == id })
    }

    fun deleteTemplatesForFirm(context: Context, firmId: Long) {
        saveAllTemplates(context, getAllTemplates(context).filterNot { it.firmId == firmId })
    }

    fun setTemplatesForFirm(context: Context, firmId: Long, firmTemplates: List<RecurringBillTemplate>) {
        val others = getAllTemplates(context).filterNot { it.firmId == firmId }
        saveAllTemplates(context, firmTemplates + others)
    }

    fun advanceTemplateCycle(context: Context, id: Long, generatedDateIso: String = "") {
        val cur = getAllTemplates(context).map { tpl ->
            if (tpl.id == id) {
                tpl.copy(
                    nextDueDate = RecurringDateHelper.nextDueDateIso(tpl.nextDueDate, tpl.frequency),
                    lastGeneratedDate = generatedDateIso.ifBlank { tpl.lastGeneratedDate }
                )
            } else tpl
        }
        saveAllTemplates(context, cur)
    }

    fun serializeSourceTxn(source: TxnEntity): String {
        val cleanedNote = TxnAttachmentCodec.stripAttachmentTag(source.note)
            .replace(Regex("\\[CONV_TO:[^\\]]*]"), "")
            .replace(Regex("\\[CONV_FROM:[^\\]]*]"), "")
            .replace(Regex("\\[BILL_ALLOC:[^\\]]*]"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        val sanitized = source.copy(
            paidAmt = 0.0,
            balDue = source.total,
            note = cleanedNote
        )
        return gson.toJson(sanitized)
    }

    fun deserializeSourceTxn(json: String): TxnEntity? = try {
        gson.fromJson(json, TxnEntity::class.java)
    } catch (_: Exception) {
        null
    }
}

// ---------- MULTI-LINE EXTRA CHARGES UI ----------

@Composable
fun ExtraChargesSectionCard(
    charges: List<BillExtraCharge>,
    isViewMode: Boolean,
    gstActive: Boolean,
    onChargesChanged: (List<BillExtraCharge>) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var presetLabel by remember { mutableStateOf("") }
    var editingIdx by remember { mutableStateOf<Int?>(null) }

    val baseTotal = ExtraChargesCodec.totalBase(charges)
    val taxTotal = if (gstActive) ExtraChargesCodec.totalTax(charges) else 0.0

    Surface(
        color = SurfaceTonal,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.8.dp, BorderSubtle),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Additional Charges (Itemized)", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                Text(
                    if (taxTotal > 0.005) "₹%.2f (+₹%.2f GST)".format(Locale.US, baseTotal, taxTotal)
                    else "₹%.2f".format(Locale.US, baseTotal),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (charges.isNotEmpty()) {
                charges.forEachIndexed { idx, ch ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(CardWhite)
                            .clickable(enabled = !isViewMode) {
                                editingIdx = idx
                                presetLabel = ch.label
                                showAddDialog = true
                            }
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ch.label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (gstActive && ch.gstPct > 0.0) {
                                Text("GST ${CompoundUnitHelper.fmtCompact(ch.gstPct)}% = ₹%.2f".format(Locale.US, ch.taxAmount()), fontSize = 10.sp, color = TextMuted)
                            }
                        }
                        Text("₹%.2f".format(Locale.US, ch.amount), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                        if (!isViewMode) {
                            IconButton(
                                onClick = {
                                    onChargesChanged(charges.filterIndexed { i, _ -> i != idx })
                                },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Remove Charge", tint = SaleRed, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            if (!isViewMode && charges.size < ExtraChargesCodec.MAX_CHARGES) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ExtraChargesCodec.DEFAULT_CHARGE_PRESETS.forEach { preset ->
                        AssistChip(
                            onClick = {
                                editingIdx = null
                                presetLabel = preset
                                showAddDialog = true
                            },
                            label = { Text("+ ${preset.substringBefore(" /")}", fontSize = 10.5.sp) }
                        )
                    }
                    AssistChip(
                        onClick = {
                            editingIdx = null
                            presetLabel = ""
                            showAddDialog = true
                        },
                        label = { Text("+ Custom", fontSize = 10.5.sp) }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        val existing = editingIdx?.let { charges.getOrNull(it) }
        AddEditExtraChargeItemDialog(
            initialLabel = existing?.label ?: presetLabel,
            initialAmount = existing?.amount ?: 0.0,
            initialGstPct = existing?.gstPct ?: 0.0,
            gstActive = gstActive,
            onSave = { next ->
                val list = charges.toMutableList()
                val idx = editingIdx
                if (idx != null && idx in list.indices) list[idx] = next else list.add(next)
                onChargesChanged(list)
                showAddDialog = false
                editingIdx = null
            },
            onDismiss = {
                showAddDialog = false
                editingIdx = null
            }
        )
    }
}

@Composable
private fun AddEditExtraChargeItemDialog(
    initialLabel: String,
    initialAmount: Double,
    initialGstPct: Double,
    gstActive: Boolean,
    onSave: (BillExtraCharge) -> Unit,
    onDismiss: () -> Unit
) {
    var label by remember { mutableStateOf(initialLabel) }
    var amtText by remember { mutableStateOf(if (initialAmount > 0.0) CompoundUnitHelper.fmtCompact(initialAmount) else "") }
    var gstPct by remember { mutableStateOf(if (initialGstPct > 0.0) initialGstPct else 0.0) }
    var err by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text("Additional Bill Charge", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it; err = "" },
                    label = { Text("Charge Name (e.g. Freight / Hamali)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amtText,
                    onValueChange = { amtText = it.filter { ch -> ch.isDigit() || ch == '.' }; err = "" },
                    label = { Text("Amount (₹)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (gstActive) {
                    Text("GST on this charge (optional):", fontSize = 11.5.sp, color = TextMuted)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0.0, 5.0, 12.0, 18.0, 28.0).forEach { slab ->
                            FilterChip(
                                selected = gstPct == slab,
                                onClick = { gstPct = slab },
                                label = { Text(if (slab == 0.0) "No GST" else "${slab.toInt()}%", fontSize = 11.sp) }
                            )
                        }
                    }
                }
                if (err.isNotBlank()) {
                    Text(err, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val cleanLbl = label.trim()
                val parsedAmt = amtText.toDoubleOrNull() ?: 0.0
                if (cleanLbl.isEmpty()) {
                    err = "Charge ka naam likhein."
                } else if (parsedAmt <= 0.0) {
                    err = "Valid amount enter karein."
                } else {
                    onSave(BillExtraCharge(label = cleanLbl, amount = parsedAmt, gstPct = if (gstActive) gstPct else 0.0))
                }
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

// ---------- CREDIT LIMIT & OVERDUE GUARD DIALOG ----------

@Composable
fun CreditLimitGuardDialog(
    result: CreditGuardResult,
    verifyOwnerPin: ((String) -> Pair<Boolean, Long>)?,
    onOverrideApproved: () -> Unit,
    onDismiss: () -> Unit
) {
    val needsPin = result.action == CreditGuardAction.BLOCK_PIN_OVERRIDE && verifyOwnerPin != null
    var pinInput by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = if (needsPin) SaleRed else WarningOrange)
                Text(
                    if (needsPin) "Owner PIN Required" else "Credit / Overdue Alert",
                    fontWeight = FontWeight.Bold,
                    color = if (needsPin) SaleRed else WarningOrange
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(result.message, fontSize = 13.sp, color = TextDark, lineHeight = 18.sp)
                if (needsPin) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { if (it.length <= 4 && it.all { ch -> ch.isDigit() }) { pinInput = it; errMsg = "" } },
                        label = { Text("Owner 4-Digit PIN Override") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (errMsg.isNotBlank()) {
                        Text(errMsg, color = SaleRed, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = if (needsPin) SaleRed else WarningOrange),
                onClick = {
                    if (needsPin) {
                        val (ok, rem) = verifyOwnerPin!!.invoke(pinInput)
                        if (ok) {
                            onOverrideApproved()
                        } else {
                            pinInput = ""
                            errMsg = if (rem > 0L) "Locked: ${rem}s baad try karein" else "Galat Owner PIN"
                        }
                    } else {
                        onOverrideApproved()
                    }
                }
            ) {
                Text(if (needsPin) "Override & Save" else "Save Anyway")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

// ---------- MAKE RECURRING DIALOG ----------

@Composable
fun MakeRecurringDialog(
    sourceTxn: TxnEntity,
    onSaved: (RecurringBillTemplate) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var title by remember { mutableStateOf("${sourceTxn.partyName.ifBlank { sourceTxn.type }} (${sourceTxn.type})") }
    var freq by remember { mutableStateOf(RecurringFrequency.MONTHLY) }
    var nextDue by remember { mutableStateOf(RecurringDateHelper.nextDueDateIso(sourceTxn.date.ifBlank { today }, RecurringFrequency.MONTHLY)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardWhite,
        title = { Text("Make Recurring / Repeat Bill", fontWeight = FontWeight.Bold, color = TextDark) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Yeh template future me 1-tap se naya ${sourceTxn.type} (fresh bill no. & date) banane ke liye save hoga.",
                    fontSize = 11.5.sp,
                    color = TextMuted
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Schedule Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Repeat Frequency", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RecurringFrequency.values().forEach { f ->
                        FilterChip(
                            selected = freq == f,
                            onClick = {
                                freq = f
                                nextDue = RecurringDateHelper.nextDueDateIso(sourceTxn.date.ifBlank { today }, f)
                            },
                            label = { Text(f.label, fontSize = 11.5.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = nextDue,
                    onValueChange = { nextDue = it },
                    label = { Text("Next Due Date (yyyy-MM-dd)") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { showAndroidDatePicker(context, nextDue.ifBlank { today }) { nextDue = it } }) {
                            Icon(Icons.Default.CalendarToday, contentDescription = "Pick Date", tint = TextMuted)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val cleanTitle = title.trim().ifBlank { "${sourceTxn.partyName} Recurring" }
                val tpl = RecurringBillTemplate(
                    id = System.currentTimeMillis(),
                    firmId = sourceTxn.firmId,
                    title = cleanTitle,
                    frequencyId = freq.id,
                    nextDueDate = nextDue.trim().ifBlank { RecurringDateHelper.nextDueDateIso(today, freq) },
                    voucherType = sourceTxn.type,
                    partyId = sourceTxn.partyId,
                    partyName = sourceTxn.partyName,
                    totalAmt = sourceTxn.total,
                    sourceTxnJson = BillingPackPrefs.serializeSourceTxn(sourceTxn)
                )
                BillingPackPrefs.upsertTemplate(context, tpl)
                Toast.makeText(context, "Recurring schedule saved!", Toast.LENGTH_SHORT).show()
                onSaved(tpl)
            }) { Text("Save Schedule") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

// ---------- RECURRING BILLS MANAGER SHEET ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecurringBillsSheet(
    firmId: Long,
    onGenerateNow: (RecurringBillTemplate, TxnEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var templates by remember(firmId) { mutableStateOf(BillingPackPrefs.getTemplatesForFirm(context, firmId)) }

    fun refresh() {
        templates = BillingPackPrefs.getTemplatesForFirm(context, firmId)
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
                            Text("Recurring / Repeat Bills", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = TextDark)
                            Text("Monthly / Weekly auto-repeat templates", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        if (templates.isEmpty()) {
            Box(
                modifier = Modifier.padding(padding).fillMaxSize().padding(28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Repeat, contentDescription = null, tint = TextMuted, modifier = Modifier.size(40.dp))
                    Text("Abhi koi recurring bill save nahi hai.", fontSize = 14.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                    Text(
                        "Kisi bhi saved Sale / Purchase / Proforma bill ke ⋮ menu me jaakar \"Make Recurring / Repeat Bill\" dabaein.",
                        fontSize = 12.sp,
                        color = TextMuted
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(templates, key = { it.id }) { tpl ->
                    val isDue = tpl.active && RecurringDateHelper.isDueOnOrBefore(tpl.nextDueDate, today)
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(if (isDue) 1.dp else 0.8.dp, if (isDue) WarningOrange.copy(alpha = 0.55f) else BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(tpl.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${tpl.voucherType} • ${tpl.frequency.label} • Next: ${tpl.nextDueDate}", fontSize = 11.5.sp, color = TextMuted)
                                    if (tpl.lastGeneratedDate.isNotBlank()) {
                                        Text("Last generated: ${tpl.lastGeneratedDate}", fontSize = 10.5.sp, color = TextMuted)
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("₹%.0f".format(Locale.US, tpl.totalAmt), fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark)
                                    Surface(
                                        color = if (isDue) WarningLight else SuccessLight,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            if (isDue) "DUE NOW" else "Scheduled",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isDue) WarningOrange else SuccessGreen,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        val src = BillingPackPrefs.deserializeSourceTxn(tpl.sourceTxnJson)
                                        if (src == null) {
                                            Toast.makeText(context, "Template data read error", Toast.LENGTH_SHORT).show()
                                        } else {
                                            onGenerateNow(tpl, src)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = if (isDue) WarningOrange else primaryTone),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.weight(1f).height(42.dp)
                                ) {
                                    Icon(Icons.Default.Receipt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Generate Bill", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = {
                                        BillingPackPrefs.advanceTemplateCycle(context, tpl.id)
                                        refresh()
                                        Toast.makeText(context, "Next date shifted forward", Toast.LENGTH_SHORT).show()
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.height(42.dp)
                                ) {
                                    Text("Skip", fontSize = 12.sp)
                                }
                                IconButton(
                                    onClick = {
                                        BillingPackPrefs.deleteTemplate(context, tpl.id)
                                        refresh()
                                    },
                                    modifier = Modifier.size(42.dp)
                                ) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete Template", tint = SaleRed, modifier = Modifier.size(19.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
