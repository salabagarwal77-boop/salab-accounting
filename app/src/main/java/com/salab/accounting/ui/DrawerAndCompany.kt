package com.salab.accounting.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import com.salab.accounting.features.pos.PosPrefs
import com.salab.accounting.features.tracking.TrackingPrefs
import com.salab.accounting.features.fieldops.FieldOpsPrefs
import com.salab.accounting.features.projects.ProjectAndRentalPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*


// ---------- EXPANDABLE SIDE DRAWER ----------

@Composable
fun SalabSideDrawerContent(
    activeFirm: FirmEntity?,
    firmsCount: Int,
    lastBackupLabel: String,
    onClose: () -> Unit,
    onChangeCompany: () -> Unit,
    onAction: (String) -> Unit,
    isStaffMode: Boolean = false,
    staffLockSettings: Boolean = false,
    staffHideBanks: Boolean = false,
    hasOwnerPin: Boolean = false
) {
    val context = LocalContext.current
    val genSettings = AppPrefs.getGeneralSettings(context)
    val itemSettingsDrawer = AppPrefs.getItemSettings(context)
    var expParties by remember { mutableStateOf(false) }
    var expItems by remember { mutableStateOf(false) }
    var expSale by remember { mutableStateOf(false) }
    var expPurchase by remember { mutableStateOf(false) }
    var expCashBank by remember { mutableStateOf(false) }
    var expCatalog by remember { mutableStateOf(false) }
    var expBackup by remember { mutableStateOf(false) }
    var expUtilities by remember { mutableStateOf(false) }
    var expUtilHealth by remember { mutableStateOf(true) }
    var expUtilPeriod by remember { mutableStateOf(false) }
    var expUtilExports by remember { mutableStateOf(false) }
    val lastBackupTs = remember(lastBackupLabel) { AppPrefs.getLastBackupTs(context) }
    val isBackupRecent = lastBackupTs > 0L && (System.currentTimeMillis() - lastBackupTs) <= 7L * 24L * 60L * 60L * 1000L

    var firmLogo by remember(activeFirm?.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(activeFirm?.id) {
        val fid = activeFirm?.id
        firmLogo = if (fid != null) {
            withContext(Dispatchers.IO) { FirmMediaStore.loadBitmap(context, fid, "logo") }
        } else null
    }
    val firmInitials = remember(activeFirm?.name) {
        activeFirm?.name?.trim()?.split(" ")
            ?.filter { it.isNotBlank() }
            ?.take(2)
            ?.joinToString("") { it.first().uppercase() }
            ?.ifBlank { "SA" } ?: "SA"
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    ModalDrawerSheet(
        modifier = Modifier.width(300.dp),
        drawerContainerColor = CardWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            // Executive Firm Header with Logo/Initials Squircle + Switcher Pill
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(primaryTone)
                    .clickable { onClose(); onChangeCompany() }
                    .padding(horizontal = 16.dp, vertical = 18.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = CardWhite,
                        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.5f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            val drawerLogo = firmLogo
                            if (drawerLogo != null) {
                                Image(
                                    bitmap = drawerLogo.asImageBitmap(),
                                    contentDescription = "Firm Logo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text(firmInitials, color = primaryTone, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = activeFirm?.name?.uppercase() ?: "ADD YOUR FIRM",
                            color = CardWhite,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.2).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = activeFirm?.let { f ->
                                val baseSub = f.gstin.ifBlank { f.phone.ifBlank { f.state } }
                                val fy = AppPrefs.getFirmActiveFy(context, f.id)
                                if (fy.isNotBlank()) "$baseSub • $fy" else baseSub
                            } ?: "Offline SQLite Accounting",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            color = Color.White.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "Change Company ($firmsCount)",
                                    color = CardWhite,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                                Icon(
                                    Icons.Default.ChevronRight,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            DrawerGroupLabel("CORE BUSINESS")
            DrawerMainRow(Icons.Default.Search, AppStrings.drawerGlobalSearch, subTitle = "Bill, Amount, GSTIN, Phone") {
                onClose(); onAction("global_search")
            }
            // Parties Accordion
            DrawerMainRow(Icons.Default.People, "Parties", expandable = true, expanded = expParties) { expParties = !expParties }
            AnimatedVisibility(visible = expParties) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.People, "All Parties", onRowClick = { onClose(); onAction("parties_all") }, onPlusClick = { onClose(); onAction("add_party") })
                    DrawerSubRow(Icons.Default.ArrowDownward, "Receivables (You'll Get)", onRowClick = { onClose(); onAction("parties_get") })
                    DrawerSubRow(Icons.Default.ArrowUpward, "Payables (You'll Give)", onRowClick = { onClose(); onAction("parties_give") })
                    if (FieldOpsPrefs.isRouteBeatEnabled(context)) DrawerSubRow(Icons.Default.LocalShipping, "Routes & Beat Sync", onRowClick = { onClose(); onAction("route_beat") })
                }
            }

            // Items Accordion
            if (itemSettingsDrawer.enableItem) DrawerMainRow(Icons.Default.Inventory2, "Items", expandable = true, expanded = expItems) { expItems = !expItems }
            AnimatedVisibility(visible = expItems) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.Inventory2, "All Items", onRowClick = { onClose(); onAction("items_all") }, onPlusClick = { onClose(); onAction("add_item") })
                    DrawerSubRow(Icons.Default.PriceChange, "Rate Card Editor", onRowClick = { onClose(); onAction("rate_card") })
                    DrawerSubRow(Icons.Default.Warning, "Low Stock Alerts", onRowClick = { onClose(); onAction("low_stock_report") })
                    DrawerSubRow(Icons.Default.ShoppingCart, "Auto Reorder List", onRowClick = { onClose(); onAction("auto_reorder") })
                    DrawerSubRow(Icons.Default.QrCode2, "Barcode Sticker PDF", onRowClick = { onClose(); onAction("barcode_labels") })
                    if (TrackingPrefs.isBatchExpiryEnabled(context)) DrawerSubRow(Icons.Default.Event, "Batch & Expiry Alerts", onRowClick = { onClose(); onAction("batch_expiry") })
                    if (TrackingPrefs.isSerialImeiEnabled(context)) DrawerSubRow(Icons.Default.QrCodeScanner, "Serial / IMEI Warranty", onRowClick = { onClose(); onAction("serial_imei") })
                }
            }

            DrawerMainRow(Icons.Default.Dashboard, AppStrings.drawerDashboard) { onClose(); onAction("dashboard") }
            DrawerMainRow(Icons.Default.EmojiEvents, AppStrings.drawerPartyPerf, subTitle = AppStrings.drawerPartyPerfSub) { onClose(); onAction("party_performance") }
            DrawerMainRow(Icons.Default.TrendingUp, AppStrings.drawerItemPerf, subTitle = AppStrings.drawerItemPerfSub) { onClose(); onAction("item_performance") }
            DrawerMainRow(Icons.Default.Assessment, AppStrings.drawerReports) { onClose(); onAction("reports") }

            // Sale Accordion
            DrawerMainRow(Icons.Default.Receipt, "Sale", expandable = true, expanded = expSale) { expSale = !expSale }
            AnimatedVisibility(visible = expSale) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.Receipt, "Sale Invoice", onRowClick = { onClose(); onAction("txns_sale") }, onPlusClick = { onClose(); onAction("sale") })
                    if (PosPrefs.isEnabled(context)) DrawerSubRow(Icons.Default.PointOfSale, "Quick POS Counter", onRowClick = { onClose(); onAction("quick_pos") })
                    DrawerSubRow(Icons.Default.ArrowDownward, "Payment-In", onRowClick = { onClose(); onAction("txns_pay_in") }, onPlusClick = { onClose(); onAction("pay_in") })
                    DrawerSubRow(Icons.Default.AssignmentReturn, "Sale Return", subTitle = "Credit Note", onRowClick = { onClose(); onAction("txns_sale_ret") }, onPlusClick = { onClose(); onAction("sale_ret") })
                    if (genSettings.enableEstimate) DrawerSubRow(Icons.Default.Description, "Estimate/Quotation", onRowClick = { onClose(); onAction("txns_quote") }, onPlusClick = { onClose(); onAction("quotation") })
                    if (genSettings.enableProformaInvoice) DrawerSubRow(Icons.Default.RequestQuote, "Proforma Invoice", onRowClick = { onClose(); onAction("txns_proforma") }, onPlusClick = { onClose(); onAction("proforma") })
                    if (genSettings.enableSalePurchaseOrder) DrawerSubRow(Icons.Default.Event, "Sale Order", onRowClick = { onClose(); onAction("txns_sale_order") }, onPlusClick = { onClose(); onAction("sale_order") })
                    if (genSettings.enableDeliveryChallan) DrawerSubRow(Icons.Default.SwapHoriz, "Delivery Challan", onRowClick = { onClose(); onAction("txns_challan") }, onPlusClick = { onClose(); onAction("challan") })
                    DrawerSubRow(Icons.Default.Repeat, "Recurring Bills", onRowClick = { onClose(); onAction("recurring_bills") })
                    if (genSettings.enableFixedAssets) DrawerSubRow(Icons.Default.Business, "Sale FA", onRowClick = { onClose(); onAction("assets") }, onPlusClick = { onClose(); onAction("add_asset") })
                }
            }

            // Purchase Accordion
            DrawerMainRow(Icons.Default.ShoppingCart, "Purchase", expandable = true, expanded = expPurchase) { expPurchase = !expPurchase }
            AnimatedVisibility(visible = expPurchase) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.ShoppingCart, "Purchase Bills", onRowClick = { onClose(); onAction("txns_purchase") }, onPlusClick = { onClose(); onAction("purchase") })
                    DrawerSubRow(Icons.Default.ArrowUpward, "Payment-Out", onRowClick = { onClose(); onAction("txns_pay_out") }, onPlusClick = { onClose(); onAction("pay_out") })
                    DrawerSubRow(Icons.Default.Undo, "Purchase Return", subTitle = "Debit Note", onRowClick = { onClose(); onAction("txns_purch_ret") }, onPlusClick = { onClose(); onAction("purch_ret") })
                    if (genSettings.enableSalePurchaseOrder) DrawerSubRow(Icons.Default.Description, "Purchase Order", onRowClick = { onClose(); onAction("txns_purch_order") }, onPlusClick = { onClose(); onAction("purch_order") })
                    if (genSettings.enableFixedAssets) DrawerSubRow(Icons.Default.Business, "Purchase FA", onRowClick = { onClose(); onAction("assets") }, onPlusClick = { onClose(); onAction("add_asset") })
                }
            }

            DrawerMainRow(Icons.Default.ReceiptLong, AppStrings.drawerExpense, onPlusClick = { onClose(); onAction("expense") }) { onClose(); onAction("txns_expense") }
            if (genSettings.enableOtherIncome) DrawerMainRow(Icons.Default.TrendingUp, AppStrings.drawerOtherIncome, onPlusClick = { onClose(); onAction("other_income") }) { onClose(); onAction("txns_other_income") }
            if (itemSettingsDrawer.manufacturingEnabled) DrawerMainRow(Icons.Default.PrecisionManufacturing, AppStrings.drawerMfgBom) { onClose(); onAction("bom") }
            if (itemSettingsDrawer.manufacturingEnabled && TrackingPrefs.isMfgYieldEnabled(context)) DrawerMainRow(Icons.Default.Assessment, "Wastage & By-Products", subTitle = "Yield % & scrap credit") { onClose(); onAction("mfg_yield") }
            if (itemSettingsDrawer.enableItem && FieldOpsPrefs.isJobWorkEnabled(context)) DrawerMainRow(Icons.Default.Build, "Job-Work / Karigar", subTitle = "Challan, mazdoori & ITC-04") { onClose(); onAction("job_work") }

            DrawerGroupLabel("MONEY & CATALOG")
            // Cash, Bank & Assets Accordion (hidden when Staff Mode restricts balances)
            if (!(isStaffMode && staffHideBanks)) DrawerMainRow(Icons.Default.AccountBalance, "Cash, Bank & Assets", expandable = true, expanded = expCashBank) { expCashBank = !expCashBank }
            AnimatedVisibility(visible = expCashBank) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.AccountBalance, "Bank Accounts", onRowClick = { onClose(); onAction("banks") }, onPlusClick = { onClose(); onAction("add_bank") })
                    DrawerSubRow(Icons.Default.Payments, "Cash In-Hand", onRowClick = { onClose(); onAction("cash") }, onPlusClick = { onClose(); onAction("cash_adjust") })
                    DrawerSubRow(Icons.Default.CreditCard, "Cheques", onRowClick = { onClose(); onAction("cheques") }, onPlusClick = { onClose(); onAction("add_cheque") })
                    DrawerSubRow(Icons.Default.Percent, "Loan Accounts", onRowClick = { onClose(); onAction("loans") }, onPlusClick = { onClose(); onAction("add_loan") })
                    if (genSettings.enableFixedAssets) DrawerSubRow(Icons.Default.Business, "Fixed Assets (FA)", onRowClick = { onClose(); onAction("assets") }, onPlusClick = { onClose(); onAction("add_asset") })
                    if (genSettings.godownManagement) DrawerSubRow(Icons.Default.Warehouse, "Godowns & Stores", onRowClick = { onClose(); onAction("godowns") }, onPlusClick = { onClose(); onAction("add_godown") })
                    if (ProjectAndRentalPrefs.isProjectPnlEnabled(context)) DrawerSubRow(Icons.Default.Assessment, "Project / Site / Vehicle P&L", onRowClick = { onClose(); onAction("project_pnl") })
                    if (ProjectAndRentalPrefs.isRentalLedgerEnabled(context)) DrawerSubRow(Icons.Default.SwapHoriz, "Rental / Returnables", onRowClick = { onClose(); onAction("rental_ledger") })
                }
            }

            // Catalog / Rate Card
            DrawerMainRow(Icons.Default.Storefront, "Rate Card & Catalog", expandable = true, expanded = expCatalog) { expCatalog = !expCatalog }
            AnimatedVisibility(visible = expCatalog) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.PriceChange, "Rate Card Editor", onRowClick = { onClose(); onAction("rate_card") })
                    DrawerSubRow(Icons.Default.PictureAsPdf, "Wholesale PDF List", onRowClick = { onClose(); onAction("pdf_rate_whole") })
                    DrawerSubRow(Icons.Default.PictureAsPdf, "Retail PDF List", onRowClick = { onClose(); onAction("pdf_rate_retail") })
                }
            }

            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = BorderSubtle, thickness = 0.8.dp)
            DrawerGroupLabel("SYSTEM & TOOLS")

            if (isStaffMode) {
                DrawerMainRow(
                    icon = Icons.Default.Badge,
                    title = "Switch to Owner Mode",
                    subTitle = "Owner PIN enter karein"
                ) {
                    onClose(); onAction("switch_owner")
                }
            } else if (hasOwnerPin) {
                DrawerMainRow(
                    icon = Icons.Default.Lock,
                    title = "Lock App Now",
                    subTitle = "PIN / Biometric screen"
                ) {
                    onClose(); onAction("lock_app")
                }
            }

            if (!(isStaffMode && staffLockSettings)) {
                DrawerMainRow(
                    icon = Icons.Default.GridView,
                    title = "Features & Modules",
                    subTitle = "Presets • ON/OFF switches"
                ) {
                    onClose(); onAction("features_hub")
                }

                DrawerMainRow(Icons.Default.Settings, AppStrings.drawerSettings, subTitle = AppStrings.pinLockSub) {
                    onClose(); onAction("settings_hub")
                }
            }

            if (!(isStaffMode && staffLockSettings)) {
            // Backup/Restore Accordion + status pill
            DrawerMainRow(
                icon = Icons.Default.Backup,
                title = "Backup/Restore",
                subTitle = lastBackupLabel,
                expandable = true,
                expanded = expBackup
            ) { expBackup = !expBackup }
            Row(
                modifier = Modifier.padding(start = 52.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (isBackupRecent) SuccessLight else WarningLight,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isBackupRecent) SuccessGreen else WarningOrange)
                        )
                        Text(
                            if (isBackupRecent) "Backup safe" else "Backup recommended",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isBackupRecent) SuccessGreen else WarningOrange
                        )
                    }
                }
            }
            AnimatedVisibility(visible = expBackup) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    SimpleBackupSubRow("Encrypted & Cloud Folder Sync") { onClose(); onAction("drive_backup") }
                    SimpleBackupSubRow("Auto Backup") { onClose(); onAction("auto_backup") }
                    SimpleBackupSubRow("Backup to phone") { onClose(); onAction("backup_phone") }
                    SimpleBackupSubRow("Backup to e-mail") { onClose(); onAction("backup_email") }
                    SimpleBackupSubRow("Restore backup") { onClose(); onAction("import_json") }
                }
            }

            // Utilities Accordion (3 calm groups)
            DrawerMainRow(Icons.Default.Build, "Utilities", expandable = true, expanded = expUtilities) { expUtilities = !expUtilities }
            AnimatedVisibility(visible = expUtilities) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerUtilityGroupHeader("Data Health", expUtilHealth) { expUtilHealth = !expUtilHealth }
                    AnimatedVisibility(visible = expUtilHealth) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            DrawerSubRow(Icons.Default.Verified, "Verify My Data", onRowClick = { onClose(); onAction("verify_data") })
                            DrawerSubRow(Icons.Default.History, "Audit Trail (Edit/Delete Log)", onRowClick = { onClose(); onAction("audit_trail") })
                            DrawerSubRow(Icons.Default.DeleteSweep, "Recycle Bin / Restore", onRowClick = { onClose(); onAction("recycle_bin") })
                        }
                    }
                    DrawerUtilityGroupHeader("Period & Bulk Tools", expUtilPeriod) { expUtilPeriod = !expUtilPeriod }
                    AnimatedVisibility(visible = expUtilPeriod) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            DrawerSubRow(Icons.Default.LockClock, "Date / FY Lock", onRowClick = { onClose(); onAction("date_lock") })
                            DrawerSubRow(Icons.Default.CalendarToday, "Close Financial Year", onRowClick = { onClose(); onAction("close_fy") })
                            DrawerSubRow(Icons.Default.EditNote, "Opening Adj Voucher", onRowClick = { onClose(); onAction("opening_adj") })
                            DrawerSubRow(Icons.Default.UploadFile, AppStrings.drawerBulkImport, onRowClick = { onClose(); onAction("bulk_import") })
                            DrawerSubRow(Icons.Default.Percent, "Bulk Update Tax Slab", onRowClick = { onClose(); onAction("bulk_tax") })
                            DrawerSubRow(Icons.Default.Calculate, "Open Calculator", onRowClick = { onClose(); onAction("calculator") })
                        }
                    }
                    DrawerUtilityGroupHeader("Exports & CA Pack", expUtilExports) { expUtilExports = !expUtilExports }
                    AnimatedVisibility(visible = expUtilExports) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            DrawerSubRow(Icons.Default.Share, "Export Transactions CSV", onRowClick = { onClose(); onAction("export_txns_csv") })
                            DrawerSubRow(Icons.Default.Share, "Export Items CSV", onRowClick = { onClose(); onAction("export_items_csv") })
                            DrawerSubRow(Icons.Default.Assessment, "Export GSTR-1 CSV", onRowClick = { onClose(); onAction("export_gstr1") })
                            DrawerSubRow(Icons.Default.TableChart, "Export GSTR-1 Excel (4 Sheets)", onRowClick = { onClose(); onAction("export_gstr1_xlsx") })
                            DrawerSubRow(Icons.Default.Assessment, "Export GSTR-2 CSV", onRowClick = { onClose(); onAction("export_gstr2") })
                            DrawerSubRow(Icons.Default.TableChart, "Export GSTR-2 Excel (3 Sheets)", onRowClick = { onClose(); onAction("export_gstr2_xlsx") })
                            DrawerSubRow(Icons.Default.Code, "GST Portal JSON & TDS/RCM", onRowClick = { onClose(); onAction("gst_compliance") })
                        }
                    }
                }
            }

            }
            Spacer(Modifier.height(14.dp))
            Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val appVersionLabel = remember(context) {
                    try {
                        context.packageManager.getPackageInfo(context.packageName, 0)
                            .versionName?.takeIf { it.isNotBlank() } ?: "1.0.0-phase136"
                    } catch (_: Exception) {
                        "1.0.0-phase136"
                    }
                }
                Text("Version : $appVersionLabel", fontSize = 12.sp, color = TextMuted)
                Text("Offline SQLite • Multi-Firm Edition", fontSize = 11.sp, color = TextMuted.copy(alpha = 0.75f))
            }
        }
    }
}

@Composable
private fun DrawerGroupLabel(text: String) {
    Text(
        text = text,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.6.sp,
        color = TextMuted.copy(alpha = 0.8f),
        modifier = Modifier.padding(start = 18.dp, end = 16.dp, top = 10.dp, bottom = 3.dp)
    )
}

@Composable
private fun DrawerUtilityGroupHeader(title: String, expanded: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 24.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = TextMuted,
            modifier = Modifier.weight(1f)
        )
        Icon(
            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = TextMuted,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun SimpleBackupSubRow(title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 52.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 14.sp, color = TextDark, fontWeight = FontWeight.Normal)
    }
}

@Composable
private fun DrawerMainRow(
    icon: ImageVector,
    title: String,
    subTitle: String = "",
    expandable: Boolean = false,
    expanded: Boolean = false,
    onPlusClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (expanded) primarySoft.copy(alpha = 0.6f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (expanded) primaryTone else TextMuted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
            Text(
                title,
                fontSize = 13.8.sp,
                fontWeight = if (expanded) FontWeight.Bold else FontWeight.Medium,
                color = if (expanded) primaryTone else TextDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subTitle.isNotBlank()) {
                Text(
                    subTitle,
                    fontSize = 11.sp,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onPlusClick != null) {
            DrawerPlusCircle(onClick = onPlusClick)
        } else if (expandable) {
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = if (expanded) primaryTone else TextMuted,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun DrawerSubRow(
    icon: ImageVector,
    title: String,
    subTitle: String = "",
    onRowClick: () -> Unit,
    onPlusClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick)
            .padding(start = 24.dp, end = 16.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = TextMuted, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
            Text(title, fontSize = 13.5.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subTitle.isNotBlank()) {
                Text(subTitle, fontSize = 10.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (onPlusClick != null) {
            DrawerPlusCircle(onClick = onPlusClick)
        }
    }
}

@Composable
private fun DrawerPlusCircle(onClick: () -> Unit) {
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    Surface(
        modifier = Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(9.dp),
        color = primarySoft,
        border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Add, contentDescription = "Add", tint = primaryTone, modifier = Modifier.size(16.dp))
        }
    }
}

// ---------- MANAGE COMPANIES / COMPANY SWITCHER DIALOG (Switch, Edit Logo/Sign, Backup, Delete!) ----------

@Composable
fun CompanySwitcherDialog(
    firms: List<FirmEntity>,
    activeFirmId: Long?,
    onSelect: (Long) -> Unit,
    onAddNew: () -> Unit,
    onEditActive: () -> Unit,
    onEditFirm: ((FirmEntity) -> Unit)? = null,
    onBackupFirm: ((FirmEntity) -> Unit)? = null,
    onBackupAllFirms: (() -> Unit)? = null,
    onDeleteFirm: ((FirmEntity) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var firmPendingDelete by remember { mutableStateOf<FirmEntity?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage Companies (${firms.size})", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (firms.isEmpty()) {
                    Text("Abhi koi firm add nahi hai.", fontSize = 13.sp, color = TextMuted)
                } else {
                    firms.forEach { f ->
                        val active = f.id == activeFirmId
                        var logo by remember(f.id) { mutableStateOf<android.graphics.Bitmap?>(null) }
                        LaunchedEffect(f.id) {
                            logo = withContext(Dispatchers.IO) { FirmMediaStore.loadBitmap(context, f.id, "logo") }
                        }
                        val initials = f.name.trim().split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifBlank { "F" }
                        Surface(
                            color = if (active) BrandBlueLight else BgLight,
                            shape = RoundedCornerShape(10.dp),
                            border = if (active) BorderStroke(1.2.dp, BrandBlue) else null,
                            modifier = Modifier.fillMaxWidth().clickable { onSelect(f.id) }
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(
                                        modifier = Modifier.size(36.dp).clip(CircleShape).background(CardWhite),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val logoBmp = logo
                                        if (logoBmp != null) {
                                            Image(bitmap = logoBmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        } else {
                                            Text(initials, color = BrandBlue, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(f.name, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = if (active) BrandBlue else TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(f.gstin.ifBlank { f.state }, fontSize = 10.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (active) Icon(Icons.Default.CheckCircle, null, tint = BrandBlue, modifier = Modifier.size(18.dp))
                                }

                                // Quick per-firm actions (Edit / Logo, Backup, Delete)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(
                                        onClick = { if (onEditFirm != null) onEditFirm(f) else onEditActive() },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        modifier = Modifier.heightIn(min = 38.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, null, modifier = Modifier.size(14.dp), tint = BrandBlue)
                                        Spacer(Modifier.width(3.dp))
                                        Text("Edit / Logo", fontSize = 11.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold)
                                    }
                                    if (onBackupFirm != null) {
                                        TextButton(
                                            onClick = { onBackupFirm(f) },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            modifier = Modifier.heightIn(min = 38.dp)
                                        ) {
                                            Icon(Icons.Default.Backup, null, modifier = Modifier.size(14.dp), tint = SuccessGreen)
                                            Spacer(Modifier.width(3.dp))
                                            Text("Backup", fontSize = 11.sp, color = SuccessGreen, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    if (onDeleteFirm != null) {
                                        TextButton(
                                            onClick = { firmPendingDelete = f },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                            modifier = Modifier.heightIn(min = 38.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, null, modifier = Modifier.size(14.dp), tint = SaleRed)
                                            Spacer(Modifier.width(3.dp))
                                            Text("Delete", fontSize = 11.sp, color = SaleRed, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                if (firms.size > 1 && onBackupAllFirms != null) {
                    OutlinedButton(onClick = onBackupAllFirms, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.CloudUpload, null, modifier = Modifier.size(16.dp), tint = SuccessGreen)
                        Spacer(Modifier.width(6.dp))
                        Text("Backup All ${firms.size} Firms Together", color = SuccessGreen, fontSize = 12.5.sp)
                    }
                }
                Button(onClick = onAddNew, colors = ButtonDefaults.buttonColors(containerColor = BrandBlue), modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add New Company")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )

    firmPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { firmPendingDelete = null },
            title = { Text("Delete \"${target.name}\"?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("Is firm ke saare parties, items, bills, banks, logo aur signature permanently delete ho jayenge. Pehle Backup lena behtar rahega.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        val toDel = target
                        firmPendingDelete = null
                        onDeleteFirm?.invoke(toDel)
                    }
                ) { Text("Delete Permanently") }
            },
            dismissButton = { TextButton(onClick = { firmPendingDelete = null }) { Text("Cancel") } }
        )
    }
}

// ---------- MULTI-FIRM BACKUP, AUTO BACKUP & RESTORE PREVIEW DIALOGS ----------

@Composable
fun BackupFirmPickerDialog(
    firms: List<FirmEntity>,
    activeFirmId: Long?,
    destination: String, // "phone" or "email"
    onConfirm: (selectedFirms: List<FirmEntity>) -> Unit,
    onDismiss: () -> Unit
) {
    val destLabel = if (destination == "email") "Backup to E-mail" else "Backup to Phone"
    var mode by remember { mutableStateOf(if (firms.size > 1) "all" else "active") }
    val checkedIds = remember(firms.size) {
        mutableStateListOf<Long>().apply {
            if (activeFirmId != null) add(activeFirmId) else firms.firstOrNull()?.let { add(it.id) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(destLabel, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (destination == "email") "JSON backup email / share app ke zariye bhej sakte hain (logo & signature included)."
                    else "JSON backup seedha Downloads/SalabAccounting folder me save hoga (logo & signature included).",
                    fontSize = 11.5.sp,
                    color = TextMuted
                )
                if (firms.size > 1) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = mode == "active", onClick = { mode = "active" }, label = { Text("Active Firm", fontSize = 11.sp) })
                        FilterChip(selected = mode == "all", onClick = { mode = "all" }, label = { Text("All (${firms.size})", fontSize = 11.sp) })
                        FilterChip(selected = mode == "custom", onClick = { mode = "custom" }, label = { Text("Select Firms", fontSize = 11.sp) })
                    }
                    if (mode == "custom") {
                        firms.forEach { f ->
                            val isChecked = f.id in checkedIds
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (isChecked) checkedIds.remove(f.id) else checkedIds.add(f.id)
                                }.padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = isChecked, onCheckedChange = { c ->
                                    if (c && f.id !in checkedIds) checkedIds.add(f.id)
                                    else if (!c) checkedIds.remove(f.id)
                                })
                                Text(f.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else if (mode == "active") {
                        val af = firms.find { it.id == activeFirmId } ?: firms.first()
                        Surface(color = BrandBlueLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text("Sirf: ${af.name}", fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue, modifier = Modifier.padding(10.dp))
                        }
                    } else {
                        Surface(color = Color(0xFFDCFCE7), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text("Sabhi ${firms.size} firms ek hi backup file me save hongi.", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = SuccessGreen, modifier = Modifier.padding(10.dp))
                        }
                    }
                } else {
                    firms.firstOrNull()?.let { f ->
                        Surface(color = BrandBlueLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text("Firm: ${f.name}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = BrandBlue, modifier = Modifier.padding(10.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    val targets = when {
                        firms.size == 1 -> firms
                        mode == "active" -> listOfNotNull(firms.find { it.id == activeFirmId } ?: firms.firstOrNull())
                        mode == "all" -> firms
                        else -> firms.filter { it.id in checkedIds }
                    }
                    if (targets.isNotEmpty()) onConfirm(targets)
                }
            ) { Text(if (destination == "email") "Send Backup" else "Save Backup") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun AutoBackupSettingsDialog(
    currentMode: String,
    lastBackupLabel: String,
    onSaveMode: (String) -> Unit,
    onRunNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(currentMode) }
    val rollingFiles = remember(lastBackupLabel) { NativeExportUtils.listRollingAutoBackups(context) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Auto Backup", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(lastBackupLabel, fontSize = 12.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold)
                Text(
                    "ON rakhne par app khulte hi selected interval ke baad saare firms ka silent JSON backup Downloads/SalabAccounting me save ho jayega.",
                    fontSize = 11.5.sp,
                    color = TextMuted
                )
                listOf(
                    "off" to "OFF (Manual backup only)",
                    "daily" to "Daily (Har 24 ghante me)",
                    "weekly" to "Weekly (Har 7 din me)"
                ).forEach { (k, label) ->
                    Surface(
                        color = if (mode == k) BrandBlueLight else BgLight,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable { mode = k }
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = mode == k, onClick = { mode = k })
                            Spacer(Modifier.width(4.dp))
                            Text(label, fontSize = 13.sp, color = TextDark, fontWeight = if (mode == k) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                OutlinedButton(onClick = onRunNow, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Backup, null, modifier = Modifier.size(16.dp), tint = SuccessGreen)
                    Spacer(Modifier.width(6.dp))
                    Text("Run Auto Backup Now (Rolling)", color = SuccessGreen, fontWeight = FontWeight.Bold)
                }
                if (rollingFiles.isNotEmpty()) {
                    HorizontalDivider()
                    Text("7-Day Rolling Backups (${rollingFiles.size})", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextDark)
                    rollingFiles.forEach { rf ->
                        val dateTag = rf.name.removePrefix("Salab_AutoBackup_").removeSuffix(".json")
                        val kb = (rf.length() / 1024L).coerceAtLeast(1L)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("$dateTag • ${kb} KB", fontSize = 11.sp, color = TextMuted)
                            TextButton(
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                onClick = { NativeExportUtils.shareRollingBackupFile(context, rf) }
                            ) { Text("Share", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(colors = ButtonDefaults.buttonColors(containerColor = BrandBlue), onClick = { onSaveMode(mode) }) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun RestorePreviewDialog(
    preview: JsonBackupImporter.BackupPreview,
    onConfirmRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore Backup as New Firm", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = Color(0xFFDCFCE7), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Safe Restore: Ye backup naye alag firm(s) ke roop me add hoga. Aapke maujuda active firm ke data me koi badlav nahi hoga!",
                        fontSize = 11.5.sp,
                        color = SuccessGreen,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Text("Backup me mili firms (${preview.firms.size}):", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                preview.firms.forEach { fp ->
                    Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${fp.name}  →  \"${fp.name} (Restored)\"", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = BrandBlue)
                            Text("Parties: ${fp.parties} • Items: ${fp.items} • Bills: ${fp.txns} • Banks: ${fp.banks}", fontSize = 11.sp, color = TextMuted)
                            if (fp.hasLogo || fp.hasSign) {
                                Text(
                                    "Includes: ${listOfNotNull(if (fp.hasLogo) "Logo" else null, if (fp.hasSign) "Signature" else null).joinToString(" & ")}",
                                    fontSize = 10.5.sp,
                                    color = SuccessGreen,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(colors = ButtonDefaults.buttonColors(containerColor = BrandBlue), onClick = onConfirmRestore) {
                Text("Restore as New Firm")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

