package com.salab.accounting.features.flags

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salab.accounting.ui.theme.*
import kotlinx.coroutines.launch
import java.util.Locale

private fun categoryIcon(cat: FeatureCategory): ImageVector = when (cat) {
    FeatureCategory.BILLING -> Icons.Default.Receipt
    FeatureCategory.INVENTORY -> Icons.Default.Inventory2
    FeatureCategory.MFG -> Icons.Default.PrecisionManufacturing
    FeatureCategory.WHOLESALE -> Icons.Default.LocalShipping
    FeatureCategory.FINANCE -> Icons.Default.AccountBalance
    FeatureCategory.PRINT_SEC -> Icons.Default.Security
}

private fun featureIcon(id: String): ImageVector = when (id) {
    "link_payments" -> Icons.Default.Link
    "loyalty_points" -> Icons.Default.CardGiftcard
    "show_profit_sale" -> Icons.Default.TrendingUp
    "upi_qr_invoice" -> Icons.Default.QrCode2
    "whatsapp_reminders" -> Icons.Default.Chat
    "quick_pos" -> Icons.Default.PointOfSale
    "enable_items" -> Icons.Default.Category
    "stock_maintenance" -> Icons.Default.Inventory2
    "enable_units" -> Icons.Default.Straighten
    "enable_categories" -> Icons.Default.GridView
    "wholesale_price" -> Icons.Default.PriceChange
    "party_wise_rate" -> Icons.Default.People
    "item_mrp_field" -> Icons.Default.Sell
    "item_batch_field" -> Icons.Default.Event
    "item_packing_field" -> Icons.Default.Inbox
    "godown_mgmt" -> Icons.Default.Warehouse
    "barcode_toggle" -> Icons.Default.QrCodeScanner
    "auto_reorder" -> Icons.Default.ShoppingCart
    "batch_expiry_alerts" -> Icons.Default.Warning
    "serial_imei" -> Icons.Default.QrCodeScanner
    "manufacturing" -> Icons.Default.PrecisionManufacturing
    "mfg_yield_scrap" -> Icons.Default.Assessment
    "job_work_karigar" -> Icons.Default.Build
    "estimate_quote" -> Icons.Default.Description
    "proforma_invoice" -> Icons.Default.RequestQuote
    "sale_purch_order" -> Icons.Default.Event
    "delivery_challan" -> Icons.Default.SwapHoriz
    "free_item_qty" -> Icons.Default.CardGiftcard
    "transport_details" -> Icons.Default.LocalShipping
    "additional_charges" -> Icons.Default.AddCircleOutline
    "eway_bill_no" -> Icons.Default.Description
    "party_grouping" -> Icons.Default.People
    "route_salesman_beat" -> Icons.Default.LocalShipping
    "shipping_addr" -> Icons.Default.LocationOn
    "photo_attachments" -> Icons.Default.CameraAlt
    "credit_limit_guard" -> Icons.Default.Shield
    "recurring_bills" -> Icons.Default.Repeat
    "gst_enabled" -> Icons.Default.Percent
    "hsn_sac" -> Icons.Default.Assessment
    "gst_portal_json" -> Icons.Default.Code
    "tds_enabled" -> Icons.Default.Percent
    "tcs_enabled" -> Icons.Default.Percent
    "fixed_assets" -> Icons.Default.Business
    "other_income" -> Icons.Default.TrendingUp
    "project_pnl" -> Icons.Default.Assessment
    "rental_ledger" -> Icons.Default.SwapHoriz
    "drive_auto_backup" -> Icons.Default.CloudUpload
    "staff_pin_mode" -> Icons.Default.Badge
    "bt_thermal_print" -> Icons.Default.Print
    "bulk_csv_import" -> Icons.Default.UploadFile
    else -> Icons.Default.Tune
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeatureHubScreen(
    onBack: () -> Unit,
    onOpenSettingsSection: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var activePreset by remember { mutableStateOf(BusinessFeatureFlags.getActivePreset(context)) }
    var statesMap by remember { mutableStateOf(BusinessFeatureFlags.getLiveSnapshot(context)) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("all") } // all | on | off | soon
    var expandedCats by remember {
        mutableStateOf(setOf(FeatureCategory.BILLING.id, FeatureCategory.INVENTORY.id))
    }
    var pendingPreset by remember { mutableStateOf<FeaturePreset?>(null) }

    fun refreshFromPrefs() {
        activePreset = BusinessFeatureFlags.getActivePreset(context)
        statesMap = BusinessFeatureFlags.getLiveSnapshot(context)
    }

    fun toggleFeature(spec: FeatureToggleSpec, checked: Boolean) {
        if (!spec.isAvailableNow) return
        val hint = BusinessFeatureFlags.getDependencyHint(context, spec, checked)
        BusinessFeatureFlags.setEnabled(context, spec.id, checked, markCustom = true)
        refreshFromPrefs()
        if (hint != null) {
            scope.launch {
                val res = snackbarHostState.showSnackbar(
                    message = hint,
                    actionLabel = "ON Karein",
                    duration = SnackbarDuration.Short
                )
                if (res == SnackbarResult.ActionPerformed) {
                    BusinessFeatureFlags.setEnabled(context, "enable_items", true, markCustom = true)
                    refreshFromPrefs()
                }
            }
        }
    }

    val liveSpecs = remember { BusinessFeatureFlags.ALL_FEATURES.filter { it.isAvailableNow } }
    val soonSpecs = remember { BusinessFeatureFlags.ALL_FEATURES.filter { !it.isAvailableNow } }
    val totalCount = BusinessFeatureFlags.ALL_FEATURES.size
    val onCount = liveSpecs.count { statesMap[it.id] == true }
    val offCount = liveSpecs.count { statesMap[it.id] != true }

    val q = searchQuery.trim().lowercase(Locale.US)
    val matchingSpecs = BusinessFeatureFlags.ALL_FEATURES.filter { spec ->
        val matchesText = q.isEmpty() ||
            spec.title.lowercase(Locale.US).contains(q) ||
            spec.description.lowercase(Locale.US).contains(q) ||
            spec.category.title.lowercase(Locale.US).contains(q)
        val matchesStatus = when (statusFilter) {
            "on" -> spec.isAvailableNow && statesMap[spec.id] == true
            "off" -> spec.isAvailableNow && statesMap[spec.id] != true
            "soon" -> !spec.isAvailableNow
            else -> true
        }
        matchesText && matchesStatus
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background

    Scaffold(
        containerColor = canvasBg,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(CardWhite)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = CardWhite),
                    navigationIcon = {
                        IconButton(onClick = {
                            if (searchOpen) {
                                searchOpen = false
                                searchQuery = ""
                            } else {
                                onBack()
                            }
                        }) {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark)
                        }
                    },
                    title = {
                        if (searchOpen) {
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                cursorBrush = SolidColor(primaryTone),
                                textStyle = TextStyle(color = TextDark, fontSize = 15.5.sp),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        if (searchQuery.isEmpty()) {
                                            Text("Search: QR, BOM, Batch, TDS...", color = TextMuted, fontSize = 14.5.sp)
                                        }
                                        inner()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "Features & Modules",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 17.sp,
                                    color = TextDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Surface(
                                    color = primarySoft,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        activePreset.label,
                                        color = primaryTone,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (searchOpen && searchQuery.isNotEmpty()) searchQuery = ""
                            else searchOpen = !searchOpen
                        }) {
                            Icon(
                                if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = "Search Features",
                                tint = TextDark
                            )
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Presets card
            item {
                Surface(
                    color = CardWhite,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(0.8.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Quick Presets (1-tap)", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextDark)
                            Text("Full Freedom • Koi lock nahi", fontSize = 10.5.sp, color = TextMuted)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                FeaturePreset.WHOLESALE,
                                FeaturePreset.RETAIL,
                                FeaturePreset.FACTORY,
                                FeaturePreset.SERVICE,
                                FeaturePreset.ALL
                            ).forEach { preset ->
                                val selected = activePreset == preset
                                FilterChip(
                                    selected = selected,
                                    onClick = { pendingPreset = preset },
                                    label = {
                                        Text(
                                            preset.label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    leadingIcon = if (selected) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                    } else null
                                )
                            }
                        }
                        Text(
                            "Kisi bhi category ka koi bhi switch aap alag se ON/OFF kar sakte hain.",
                            fontSize = 11.sp,
                            color = TextMuted
                        )
                    }
                }
            }

            // Status filter row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        "all" to "All ($totalCount)",
                        "on" to "ON ($onCount)",
                        "off" to "OFF ($offCount)",
                        "soon" to "Upcoming (${soonSpecs.size})"
                    ).forEach { (key, label) ->
                        FilterChip(
                            selected = statusFilter == key,
                            onClick = { statusFilter = key },
                            label = { Text(label, fontSize = 11.5.sp) }
                        )
                    }
                }
            }

            if (matchingSpecs.isEmpty()) {
                item {
                    Surface(
                        color = CardWhite,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(0.8.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "Koi feature \"$searchQuery\" se match nahi hua.",
                                color = TextMuted,
                                fontSize = 13.5.sp
                            )
                        }
                    }
                }
            } else {
                val forceExpand = q.isNotEmpty() || statusFilter != "all"
                FeatureCategory.values().forEach { cat ->
                    val catSpecs = matchingSpecs.filter { it.category == cat }
                    if (catSpecs.isNotEmpty()) {
                        val isExpanded = forceExpand || cat.id in expandedCats
                        val catOnCount = BusinessFeatureFlags.ALL_FEATURES
                            .count { it.category == cat && it.isAvailableNow && statesMap[it.id] == true }

                        item(key = "cat_${cat.id}") {
                            Surface(
                                color = CardWhite,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(0.8.dp, BorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                expandedCats = if (cat.id in expandedCats) {
                                                    expandedCats - cat.id
                                                } else {
                                                    expandedCats + cat.id
                                                }
                                            }
                                            .padding(horizontal = 14.dp, vertical = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(primarySoft),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                categoryIcon(cat),
                                                contentDescription = null,
                                                tint = primaryTone,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(cat.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                            Text(cat.subtitle, fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Surface(
                                            color = if (catOnCount > 0) SuccessLight else SurfaceTonal,
                                            shape = RoundedCornerShape(8.dp)
                                        ) {
                                            Text(
                                                "$catOnCount ON",
                                                color = if (catOnCount > 0) SuccessGreen else TextMuted,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(4.dp))
                                        Icon(
                                            if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            tint = TextMuted
                                        )
                                    }

                                    AnimatedVisibility(visible = isExpanded) {
                                        Column(modifier = Modifier.fillMaxWidth()) {
                                            catSpecs.forEach { spec ->
                                                HorizontalDivider(color = BorderSubtle, thickness = 0.6.dp)
                                                val checked = spec.isAvailableNow && (statesMap[spec.id] == true)
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clickable(enabled = spec.isAvailableNow) {
                                                            toggleFeature(spec, !checked)
                                                        }
                                                        .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp)
                                                        .heightIn(min = 48.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(32.dp)
                                                            .clip(RoundedCornerShape(9.dp))
                                                            .background(
                                                                if (checked) primarySoft else SurfaceTonal
                                                            ),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            featureIcon(spec.id),
                                                            contentDescription = null,
                                                            tint = if (checked) primaryTone else TextMuted,
                                                            modifier = Modifier.size(17.dp)
                                                        )
                                                    }
                                                    Spacer(Modifier.width(11.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            spec.title,
                                                            fontSize = 13.5.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = if (spec.isAvailableNow) TextDark else TextMuted,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            spec.description,
                                                            fontSize = 11.sp,
                                                            color = TextMuted,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    if (spec.isAvailableNow) {
                                                        if (spec.settingsSection != null) {
                                                            IconButton(
                                                                onClick = { onOpenSettingsSection(spec.settingsSection) },
                                                                modifier = Modifier.size(36.dp)
                                                            ) {
                                                                Icon(
                                                                    Icons.Default.Settings,
                                                                    contentDescription = "Open Settings",
                                                                    tint = TextMuted,
                                                                    modifier = Modifier.size(17.dp)
                                                                )
                                                            }
                                                        }
                                                        Switch(
                                                            checked = checked,
                                                            onCheckedChange = { toggleFeature(spec, it) }
                                                        )
                                                    } else {
                                                        Surface(
                                                            color = SurfaceTonal,
                                                            shape = RoundedCornerShape(8.dp),
                                                            border = BorderStroke(0.6.dp, BorderSubtle),
                                                            modifier = Modifier.padding(end = 4.dp)
                                                        ) {
                                                            Row(
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                                            ) {
                                                                Icon(
                                                                    Icons.Default.Schedule,
                                                                    contentDescription = null,
                                                                    tint = TextMuted,
                                                                    modifier = Modifier.size(12.dp)
                                                                )
                                                                Text(
                                                                    spec.targetPhase,
                                                                    fontSize = 10.sp,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    color = TextMuted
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
                }
            }

            // Safe hide note
            item {
                Surface(
                    color = SurfaceTonal,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(0.7.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = primaryTone, modifier = Modifier.size(18.dp))
                        Text(
                            "Kisi bhi feature ko OFF karne se purana data delete nahi hota — sirf menus aur extra fields hide hote hain. Dobara ON karte hi sab wapas aa jayega.",
                            fontSize = 11.5.sp,
                            color = TextMuted,
                            lineHeight = 16.sp
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }

    pendingPreset?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingPreset = null },
            containerColor = CardWhite,
            title = {
                Text("Apply ${target.label} Preset?", fontWeight = FontWeight.Bold, color = TextDark)
            },
            text = {
                Text(
                    "${target.shortDesc}\n\nIsse aapke current feature switches update honge (Room DB ka koi bill, party ya item data delete nahi hoga). Baad me koi bhi switch alag se ON/OFF kar sakte hain.",
                    fontSize = 13.sp,
                    color = TextMuted,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(onClick = {
                    BusinessFeatureFlags.applyPreset(context, target)
                    refreshFromPrefs()
                    pendingPreset = null
                    scope.launch {
                        snackbarHostState.showSnackbar("${target.label} preset apply ho gaya.")
                    }
                }) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPreset = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}
