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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

// ---------- SHARED BALANCE HELPERS ----------

fun isCashAdjustTxn(t: TxnEntity): Boolean {
    return t.type == "Cash Adjust" ||
        (t.type == "Payment-In" && t.partyName.startsWith("Cash Adjust")) ||
        (t.type == "Expense" && t.partyName.startsWith("Cash Adjust"))
}

fun isBankAdjustTxn(t: TxnEntity): Boolean = t.type == "Bank Adjust"

fun calcCashImpact(t: TxnEntity): Double = AccountingEngine.cashImpactOf(t)

fun calcBankImpact(t: TxnEntity, bankName: String): Double = AccountingEngine.bankImpactOf(t, bankName)

fun calcUnassignedBankNet(txns: List<TxnEntity>, knownBankNamesLower: Set<String> = emptySet()): Pair<Int, Double> {
    val list = txns.filter { AccountingEngine.isUnassignedBankTxn(it, knownBankNamesLower) }
    val net = list.sumOf { AccountingEngine.unassignedBankImpactOf(it, knownBankNamesLower) }
    return list.size to net
}

fun calcTotalCashBalance(txns: List<TxnEntity>): Double = txns.sumOf { calcCashImpact(it) }

fun calcBankLiveBalance(bank: BankEntity, txns: List<TxnEntity>): Double =
    bank.opening + txns.sumOf { calcBankImpact(it, bank.name) }

fun calcTotalBanksLiveBalance(banks: List<BankEntity>, txns: List<TxnEntity>): Double =
    banks.sumOf { calcBankLiveBalance(it, txns) }

private fun fmtTxnAmountClean(v: Double): String {
    val a = kotlin.math.abs(v)
    return if (a % 1.0 == 0.0) "₹ %.0f".format(Locale.US, a) else "₹ %.2f".format(Locale.US, a)
}

private fun formatTxnDateLong(iso: String): String {
    return try {
        val inp = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val out = SimpleDateFormat("dd MMM yyyy", Locale.US)
        val d = inp.parse(iso)
        if (d != null) out.format(d) else iso
    } catch (_: Exception) { iso }
}

private fun moneyRowTitle(t: TxnEntity): String = when {
    t.type == "Bank Transfer" -> {
        val link = AccountingEngine.parseBankTransferLink(t)
        if (link != null) {
            when {
                link.first.equals("Cash", true) -> "Cash Deposit (${link.second})"
                link.second.equals("Cash", true) -> "Bank Withdrawal (${link.first})"
                else -> "Transfer (${link.first} → ${link.second})"
            }
        } else t.partyName.ifBlank { "Bank Transfer" }
    }
    t.type == "Cash Adjust" || isCashAdjustTxn(t) -> t.partyName.ifBlank { "Cash Adjust" }
    t.type == "Bank Adjust" -> t.partyName.ifBlank { "Bank Adjust" }
    t.partyName.isNotBlank() -> "${t.type} - ${t.partyName}"
    else -> t.type
}

private fun moneyAuditDiff(oldT: TxnEntity, newT: TxnEntity): String = buildString {
    if (oldT.date != newT.date) append("Date ${oldT.date}→${newT.date} ")
    if (oldT.partyName != newT.partyName) append("${oldT.partyName}→${newT.partyName} ")
    if (oldT.bankName != newT.bankName && (oldT.bankName.isNotBlank() || newT.bankName.isNotBlank())) {
        append("Bank ${oldT.bankName.ifBlank { "-" }}→${newT.bankName.ifBlank { "-" }} ")
    }
    if (isEmpty()) {
        append("Date: ${newT.date}")
        if (newT.bankName.isNotBlank()) append(" • Bank: ${newT.bankName}")
    }
    val cleanNote = AccountingEngine.stripInternalTags(newT.note).trim()
    if (cleanNote.isNotBlank()) append(" • ${cleanNote.take(40)}")
}.trim()

// ---------- EXPANDABLE SIDE DRAWER ----------

@Composable
fun SalabSideDrawerContent(
    activeFirm: FirmEntity?,
    firmsCount: Int,
    lastBackupLabel: String,
    onClose: () -> Unit,
    onChangeCompany: () -> Unit,
    onAction: (String) -> Unit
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
        drawerContainerColor = Color.White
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
                        color = Color.White,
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
                            color = Color.White,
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
                                    color = Color.White,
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

            // Parties Accordion
            DrawerMainRow(Icons.Default.People, "Parties", expandable = true, expanded = expParties) { expParties = !expParties }
            AnimatedVisibility(visible = expParties) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.People, "All Parties", onRowClick = { onClose(); onAction("parties_all") }, onPlusClick = { onClose(); onAction("add_party") })
                    DrawerSubRow(Icons.Default.ArrowDownward, "Receivables (You'll Get)", onRowClick = { onClose(); onAction("parties_get") })
                    DrawerSubRow(Icons.Default.ArrowUpward, "Payables (You'll Give)", onRowClick = { onClose(); onAction("parties_give") })
                    DrawerSubRow(Icons.Default.EmojiEvents, "Party Performance", subTitle = "Best buyers, profit & score", onRowClick = { onClose(); onAction("party_performance") })
                }
            }

            // Items Accordion
            if (itemSettingsDrawer.enableItem) DrawerMainRow(Icons.Default.Inventory2, "Items", expandable = true, expanded = expItems) { expItems = !expItems }
            AnimatedVisibility(visible = expItems) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.Inventory2, "All Items", onRowClick = { onClose(); onAction("items_all") }, onPlusClick = { onClose(); onAction("add_item") })
                    DrawerSubRow(Icons.Default.PriceChange, "Rate Card Editor", onRowClick = { onClose(); onAction("rate_card") })
                    DrawerSubRow(Icons.Default.Warning, "Low Stock Alerts", onRowClick = { onClose(); onAction("low_stock_report") })
                    DrawerSubRow(Icons.Default.TrendingUp, "Item Performance", subTitle = "Best sellers, margin & dead stock", onRowClick = { onClose(); onAction("item_performance") })
                }
            }

            DrawerMainRow(Icons.Default.Dashboard, "Business Dashboard") { onClose(); onAction("dashboard") }
            DrawerMainRow(Icons.Default.Assessment, "Reports") { onClose(); onAction("reports") }

            // Sale Accordion
            DrawerMainRow(Icons.Default.Receipt, "Sale", expandable = true, expanded = expSale) { expSale = !expSale }
            AnimatedVisibility(visible = expSale) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.Receipt, "Sale Invoice", onRowClick = { onClose(); onAction("txns_sale") }, onPlusClick = { onClose(); onAction("sale") })
                    DrawerSubRow(Icons.Default.ArrowDownward, "Payment-In", onRowClick = { onClose(); onAction("txns_pay_in") }, onPlusClick = { onClose(); onAction("pay_in") })
                    DrawerSubRow(Icons.Default.AssignmentReturn, "Sale Return", subTitle = "Credit Note", onRowClick = { onClose(); onAction("txns_sale_ret") }, onPlusClick = { onClose(); onAction("sale_ret") })
                    if (genSettings.enableEstimate) DrawerSubRow(Icons.Default.Description, "Estimate/Quotation", onRowClick = { onClose(); onAction("txns_quote") }, onPlusClick = { onClose(); onAction("quotation") })
                    if (genSettings.enableProformaInvoice) DrawerSubRow(Icons.Default.RequestQuote, "Proforma Invoice", onRowClick = { onClose(); onAction("txns_proforma") }, onPlusClick = { onClose(); onAction("proforma") })
                    if (genSettings.enableSalePurchaseOrder) DrawerSubRow(Icons.Default.Event, "Sale Order", onRowClick = { onClose(); onAction("txns_sale_order") }, onPlusClick = { onClose(); onAction("sale_order") })
                    if (genSettings.enableDeliveryChallan) DrawerSubRow(Icons.Default.SwapHoriz, "Delivery Challan", onRowClick = { onClose(); onAction("txns_challan") }, onPlusClick = { onClose(); onAction("challan") })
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

            DrawerMainRow(Icons.Default.ReceiptLong, "Expense", onPlusClick = { onClose(); onAction("expense") }) { onClose(); onAction("txns_expense") }
            if (genSettings.enableOtherIncome) DrawerMainRow(Icons.Default.TrendingUp, "Other Income", onPlusClick = { onClose(); onAction("other_income") }) { onClose(); onAction("txns_other_income") }
            if (itemSettingsDrawer.manufacturingEnabled) DrawerMainRow(Icons.Default.PrecisionManufacturing, "Manufacturing & BOM") { onClose(); onAction("bom") }

            // Cash, Bank & Assets Accordion
            DrawerMainRow(Icons.Default.AccountBalance, "Cash, Bank & Assets", expandable = true, expanded = expCashBank) { expCashBank = !expCashBank }
            AnimatedVisibility(visible = expCashBank) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.AccountBalance, "Bank Accounts", onRowClick = { onClose(); onAction("banks") }, onPlusClick = { onClose(); onAction("add_bank") })
                    DrawerSubRow(Icons.Default.Payments, "Cash In-Hand", onRowClick = { onClose(); onAction("cash") }, onPlusClick = { onClose(); onAction("cash_adjust") })
                    DrawerSubRow(Icons.Default.CreditCard, "Cheques", onRowClick = { onClose(); onAction("cheques") }, onPlusClick = { onClose(); onAction("add_cheque") })
                    DrawerSubRow(Icons.Default.Percent, "Loan Accounts", onRowClick = { onClose(); onAction("loans") }, onPlusClick = { onClose(); onAction("add_loan") })
                    if (genSettings.enableFixedAssets) DrawerSubRow(Icons.Default.Business, "Fixed Assets (FA)", onRowClick = { onClose(); onAction("assets") }, onPlusClick = { onClose(); onAction("add_asset") })
                    if (genSettings.godownManagement) DrawerSubRow(Icons.Default.Warehouse, "Godowns & Stores", onRowClick = { onClose(); onAction("godowns") }, onPlusClick = { onClose(); onAction("add_godown") })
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

            DrawerMainRow(Icons.Default.Settings, "Settings", subTitle = "Firm logo, signature & App Lock") {
                onClose(); onAction("settings_hub")
            }

            // Backup/Restore Accordion (matches screenshot 1000179708.jpg!)
            DrawerMainRow(
                icon = Icons.Default.Backup,
                title = "Backup/Restore",
                subTitle = lastBackupLabel,
                expandable = true,
                expanded = expBackup
            ) { expBackup = !expBackup }
            AnimatedVisibility(visible = expBackup) {
                Column(modifier = Modifier.fillMaxWidth().background(Color(0xFFF3F6FA))) {
                    SimpleBackupSubRow("Auto Backup") { onClose(); onAction("auto_backup") }
                    SimpleBackupSubRow("Backup to phone") { onClose(); onAction("backup_phone") }
                    SimpleBackupSubRow("Backup to e-mail") { onClose(); onAction("backup_email") }
                    SimpleBackupSubRow("Restore backup") { onClose(); onAction("import_json") }
                }
            }

            // Utilities Accordion
            DrawerMainRow(Icons.Default.Build, "Utilities", expandable = true, expanded = expUtilities) { expUtilities = !expUtilities }
            AnimatedVisibility(visible = expUtilities) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.Verified, "Verify My Data", onRowClick = { onClose(); onAction("verify_data") })
                    DrawerSubRow(Icons.Default.EditNote, "Opening Adj Voucher", onRowClick = { onClose(); onAction("opening_adj") })
                    DrawerSubRow(Icons.Default.LockClock, "Date / FY Lock", onRowClick = { onClose(); onAction("date_lock") })
                    DrawerSubRow(Icons.Default.DeleteSweep, "Recycle Bin / Restore", onRowClick = { onClose(); onAction("recycle_bin") })
                        DrawerSubRow(Icons.Default.History, "Audit Trail (Edit/Delete Log)", onRowClick = { onClose(); onAction("audit_trail") })
                    DrawerSubRow(Icons.Default.Calculate, "Open Calculator", onRowClick = { onClose(); onAction("calculator") })
                    DrawerSubRow(Icons.Default.Percent, "Bulk Update Tax Slab", onRowClick = { onClose(); onAction("bulk_tax") })
                    DrawerSubRow(Icons.Default.Share, "Export Transactions CSV", onRowClick = { onClose(); onAction("export_txns_csv") })
                    DrawerSubRow(Icons.Default.Share, "Export Items CSV", onRowClick = { onClose(); onAction("export_items_csv") })
                    DrawerSubRow(Icons.Default.Assessment, "Export GSTR-1 CSV", onRowClick = { onClose(); onAction("export_gstr1") })
                    DrawerSubRow(Icons.Default.TableChart, "Export GSTR-1 Excel (4 Sheets)", onRowClick = { onClose(); onAction("export_gstr1_xlsx") })
                    DrawerSubRow(Icons.Default.Assessment, "Export GSTR-2 CSV", onRowClick = { onClose(); onAction("export_gstr2") })
                    DrawerSubRow(Icons.Default.TableChart, "Export GSTR-2 Excel (3 Sheets)", onRowClick = { onClose(); onAction("export_gstr2_xlsx") })
                    DrawerSubRow(Icons.Default.CalendarToday, "Close Financial Year", onRowClick = { onClose(); onAction("close_fy") })
                }
            }

            Spacer(Modifier.height(14.dp))
            Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val appVersionLabel = remember(context) {
                    try {
                        context.packageManager.getPackageInfo(context.packageName, 0)
                            .versionName?.takeIf { it.isNotBlank() } ?: "1.0.0-phase108"
                    } catch (_: Exception) {
                        "1.0.0-phase108"
                    }
                }
                Text("Version : $appVersionLabel", fontSize = 12.sp, color = TextMuted)
                Text("Offline SQLite • Multi-Firm Edition", fontSize = 11.sp, color = TextMuted.copy(alpha = 0.75f))
            }
        }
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
                                        modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.White),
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

// ---------- BUSINESS DASHBOARD SHEET ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BusinessDashboardSheet(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    banks: List<BankEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    productions: List<ProductionEntity> = emptyList(),
    onBack: () -> Unit,
    onOpenCash: () -> Unit,
    onOpenBanks: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenBom: () -> Unit,
    onOpenPartyPerformance: () -> Unit = {},
    onOpenItemPerformance: () -> Unit = {}
) {
    val dashCtx = LocalContext.current
    val curSym = remember { AppPrefs.currencySymbol(dashCtx) }
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()) }
    val curMonth = remember { SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date()) }

    val todaySale = txns.filter { it.type == "Sale" && it.date == today }.sumOf { it.total }
    val monthSale = txns.filter { it.type == "Sale" && it.date.startsWith(curMonth) }.sumOf { it.total }
    val pnl = remember(items, txns, productions) {
        AccountingEngine.computePnLSummary("", "", items, txns, productions)
    }
    val totalSale = pnl.netSalesTaxable
    val totalPurch = pnl.netPurchTaxable
    val totalExp = pnl.operatingExpenses + pnl.loanInterestExpense
    val netProfit = pnl.netProfit

    val bankNamesLower = remember(banks) { banks.map { it.name.trim().lowercase() }.toSet() }
    val unassignedBankNet = remember(txns, bankNamesLower) { txns.sumOf { AccountingEngine.unassignedBankImpactOf(it, bankNamesLower) } }
    val cashBal = calcTotalCashBalance(txns)
    val banksBal = calcTotalBanksLiveBalance(banks, txns) + unassignedBankNet
    val totGet = parties.filter { it.bal > 0 }.sumOf { it.bal }
    val totGive = parties.filter { it.bal < 0 }.sumOf { kotlin.math.abs(it.bal) }
    val stockVal = items.sumOf { it.stock * (if (it.purchRate > 0) it.purchRate else it.saleRate) }
    val lowStockCount = items.count { it.minStock > 0 && it.stock <= it.minStock }
    val pendingCheques = cheques.count { it.status == "Pending" }
    val loanBal = loans.sumOf { it.balance }
    val assetsVal = assets.sumOf { it.value }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) } },
                    title = { Text("Business Dashboard", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                color = primarySoft,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.2f))
            ) {
                Text(
                    firm.name.uppercase(),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = primaryTone,
                    letterSpacing = 0.3.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Sale (Today)", "$curSym %.0f".format(todaySale), "Month: $curSym %.0f".format(monthSale), SuccessGreen, Modifier.weight(1f))
                SummaryCard("Net Profit (P&L)", "$curSym %.0f".format(netProfit), "Excl. GST • Trading P&L", if (netProfit >= 0) SuccessGreen else SaleRed, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Cash In-Hand", "$curSym %.0f".format(cashBal), "Tap to view / edit", if (cashBal >= 0) SuccessGreen else SaleRed, Modifier.weight(1f).clickable { onOpenCash() })
                SummaryCard("All Banks (${banks.size})", "$curSym %.0f".format(banksBal), "Tap to view / edit", BrandBlue, Modifier.weight(1f).clickable { onOpenBanks() })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("You'll Get", "$curSym %.0f".format(totGet), "${parties.count { it.bal > 0 }} parties", SuccessGreen, Modifier.weight(1f))
                SummaryCard("You'll Give", "$curSym %.0f".format(totGive), "${parties.count { it.bal < 0 }} parties", WarningOrange, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Stock Value", "$curSym %.0f".format(stockVal), "$lowStockCount low stock", if (lowStockCount > 0) SaleRed else BrandBlue, Modifier.weight(1f))
                SummaryCard("Loans / Assets", "$curSym %.0f".format(loanBal), "Assets: $curSym %.0f".format(assetsVal), TextMuted, Modifier.weight(1f))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = Color(0xFFFFFBEB),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, Color(0xFFFCD34D)),
                    modifier = Modifier.weight(1f).clickable { onOpenPartyPerformance() }
                ) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.EmojiEvents, null, tint = Color(0xFFB45309), modifier = Modifier.size(20.dp))
                        Column {
                            Text("Party Perf.", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1)
                            Text("Best buyers", fontSize = 10.sp, color = Color(0xFF92400E), maxLines = 1)
                        }
                    }
                }
                Surface(
                    color = SuccessLight,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.35f)),
                    modifier = Modifier.weight(1f).clickable { onOpenItemPerformance() }
                ) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.TrendingUp, null, tint = SuccessGreen, modifier = Modifier.size(20.dp))
                        Column {
                            Text("Item Perf.", fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, maxLines = 1)
                            Text("Best sellers", fontSize = 10.sp, color = SuccessGreen, maxLines = 1)
                        }
                    }
                }
            }

            ReportCard("Quick Business Overview") {
                ReportRow("Net Sales (Excl. GST)", "$curSym %.2f".format(totalSale), SuccessGreen)
                ReportRow("Net Purchases (Excl. GST)", "$curSym %.2f".format(totalPurch), TextDark)
                ReportRow("Expenses + Loan Int.", "$curSym %.2f".format(totalExp), WarningOrange)
                ReportRow("Pending Cheques", "$pendingCheques", BrandBlue)
                ReportRow("Total Items", "${items.size}", TextDark)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onOpenReports,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White)
                ) {
                    Text("Full Reports", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onOpenBom,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                    border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Text("Mfg / BOM", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------- REDESIGNED CASH IN-HAND SHEET (Matches Screenshot 1000179707.jpg) ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CashInHandSheet(
    firm: FirmEntity,
    txns: List<TxnEntity>,
    banks: List<BankEntity>,
    dao: AppDao,
    openAdjustOnStart: Boolean = false,
    onBack: () -> Unit,
    onEditNormalTxn: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.get(context) }

    var showCashAdjust by remember { mutableStateOf(openAdjustOnStart) }
    var editingCashAdjust by remember { mutableStateOf<TxnEntity?>(null) }
    var showTransfer by remember { mutableStateOf(false) }
    var editingTransfer by remember { mutableStateOf<TxnEntity?>(null) }
    var deletingTxn by remember { mutableStateOf<TxnEntity?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var recFilter by remember { mutableStateOf("all") } // all, cleared, pending
    var recRefreshTick by remember { mutableStateOf(0) }
    val reconciledIds = remember(firm.id, recRefreshTick) { AppPrefs.getReconciledTxnIds(context, firm.id) }

    val cashEntries = remember(txns) {
        txns.mapNotNull { t ->
            val imp = calcCashImpact(t)
            if (imp != 0.0 || isCashAdjustTxn(t)) t to imp else null
        }
    }
    val cashBalance = cashEntries.sumOf { it.second }
    val clearedCashBalance = remember(cashEntries, reconciledIds) { cashEntries.filter { it.first.id in reconciledIds }.sumOf { it.second } }
    val clearedCashCount = remember(cashEntries, reconciledIds) { cashEntries.count { it.first.id in reconciledIds } }
    val pendingCashCount = cashEntries.size - clearedCashCount
    val shown = remember(cashEntries, searchQuery, recFilter, reconciledIds) {
        cashEntries.filter { (t, _) ->
            val matchRec = when (recFilter) {
                "cleared" -> t.id in reconciledIds
                "pending" -> t.id !in reconciledIds
                else -> true
            }
            val matchSearch = searchQuery.isBlank() ||
                moneyRowTitle(t).contains(searchQuery, true) || t.date.contains(searchQuery, true) || t.note.contains(searchQuery, true)
            matchRec && matchSearch
        }
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) } },
                    title = {
                        if (searchOpen) {
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = TextDark, fontSize = 15.sp),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        if (searchQuery.isEmpty()) Text("Search cash entries...", color = TextMuted, fontSize = 14.5.sp)
                                        inner()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text("Cash In-Hand", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark)
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (searchOpen && searchQuery.isNotEmpty()) searchQuery = "" else searchOpen = !searchOpen
                        }) {
                            Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, contentDescription = "Search", tint = TextDark)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        bottomBar = {
            Surface(color = Color.White, shadowElevation = 10.dp) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                    Row(
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (banks.isNotEmpty()) {
                                    editingTransfer = null
                                    showTransfer = true
                                } else {
                                    Toast.makeText(context, "Pehle ek Bank Account add karein", Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Bank Transfer", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = { editingCashAdjust = null; showCashAdjust = true },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SaleRed, contentColor = Color.White),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Adjust Cash", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Soft Mint Current Cash Balance Card (exact screenshot vibe!)
            item {
                Surface(
                    color = SuccessLight,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.26f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Current Cash Balance", fontSize = 13.5.sp, color = Color(0xFF334155))
                            Text(
                                "₹ %.2f".format(Locale.US, cashBalance),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (cashBalance >= 0) SuccessGreen else SaleRed,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "Cleared: ₹ %.2f  •  Pending: ₹ %.2f".format(Locale.US, clearedCashBalance, cashBalance - clearedCashBalance),
                                fontSize = 11.sp,
                                color = Color(0xFF475569),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SuccessGreen.copy(alpha = 0.28f)),
                            modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).clickable {
                                NativeExportUtils.generateCashStatementPdf(context, firm, cashEntries, cashBalance)
                            }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = "Cash Statement PDF", tint = SuccessGreen, modifier = Modifier.size(21.dp))
                            }
                        }
                    }
                }
            }

            // Reconciliation Filter Chips
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selected = recFilter == "all", onClick = { recFilter = "all" }, label = { Text("All (${cashEntries.size})", fontSize = 11.sp) })
                    FilterChip(selected = recFilter == "cleared", onClick = { recFilter = "cleared" }, label = { Text("Cleared ($clearedCashCount)", fontSize = 11.sp) })
                    FilterChip(selected = recFilter == "pending", onClick = { recFilter = "pending" }, label = { Text("Pending ($pendingCashCount)", fontSize = 11.sp) })
                }
            }

            // Column Headers
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Transaction Details (Tap icon to Clear)", fontSize = 12.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                    Text("Amount", fontSize = 13.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                }
            }

            if (shown.isEmpty()) {
                item {
                    Surface(color = Color.White, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Box(modifier = Modifier.padding(32.dp), contentAlignment = Alignment.Center) {
                            Text("Abhi koi cash entry nahi hai", color = TextMuted, fontSize = 13.5.sp)
                        }
                    }
                }
            } else {
                items(shown, key = { it.first.id }) { (t, impact) ->
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth().clickable {
                            when {
                                isCashAdjustTxn(t) -> { editingCashAdjust = t; showCashAdjust = true }
                                t.type == "Bank Transfer" -> { editingTransfer = t; showTransfer = true }
                                else -> onEditNormalTxn(t)
                            }
                        }
                    ) {
                        val isRec = t.id in reconciledIds
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    val nowClr = AppPrefs.toggleTxnReconciled(context, firm.id, t.id)
                                    recRefreshTick++
                                    Toast.makeText(context, if (nowClr) "Marked Cleared" else "Marked Pending", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    if (isRec) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                    contentDescription = "Toggle Cleared",
                                    tint = if (isRec) SuccessGreen else TextMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    moneyRowTitle(t),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${formatTxnDateLong(t.date)}  •  ${if (isRec) "Cleared" else "Pending"}",
                                    fontSize = 11.5.sp,
                                    color = if (isRec) SuccessGreen else TextMuted
                                )
                            }
                            Text(
                                fmtTxnAmountClean(impact),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (impact >= 0) SuccessGreen else SaleRed,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCashAdjust) {
        CashAdjustDialog(
            firmId = firm.id,
            currentBalance = cashBalance,
            existing = editingCashAdjust,
            onDismiss = { showCashAdjust = false; editingCashAdjust = null },
            onDelete = editingCashAdjust?.let { target -> { showCashAdjust = false; editingCashAdjust = null; deletingTxn = target } },
            onSave = { updatedTxn ->
                val prevCash = editingCashAdjust
                if (AppPrefs.isDateLocked(context, firm.id, updatedTxn.date) || (prevCash != null && AppPrefs.isDateLocked(context, firm.id, prevCash.date))) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                    return@CashAdjustDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        if (prevCash == null) AccountingEngine.saveNewTransaction(db, updatedTxn)
                        else {
                            AccountingEngine.replaceTransaction(db, prevCash, updatedTxn)
                            AppPrefs.recordAuditLog(
                                context, firm.id, "EDIT", updatedTxn.type, updatedTxn.no,
                                updatedTxn.partyName, prevCash.total, updatedTxn.total,
                                moneyAuditDiff(prevCash, updatedTxn)
                            )
                        }
                        withContext(Dispatchers.Main) {
                            showCashAdjust = false
                            editingCashAdjust = null
                            Toast.makeText(context, if (prevCash == null) "Cash Adjusted!" else "Cash Entry Updated!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    if (showTransfer && banks.isNotEmpty()) {
        BankTransferDialog(
            firmId = firm.id,
            banks = banks,
            existing = editingTransfer,
            initialMode = "cash_to_bank",
            onDismiss = { showTransfer = false; editingTransfer = null },
            onDelete = editingTransfer?.let { target -> { showTransfer = false; editingTransfer = null; deletingTxn = target } },
            onSave = { updatedTxn ->
                val prevTransfer = editingTransfer
                if (AppPrefs.isDateLocked(context, firm.id, updatedTxn.date) || (prevTransfer != null && AppPrefs.isDateLocked(context, firm.id, prevTransfer.date))) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                    return@BankTransferDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        if (prevTransfer == null) AccountingEngine.saveNewTransaction(db, updatedTxn)
                        else {
                            AccountingEngine.replaceTransaction(db, prevTransfer, updatedTxn)
                            AppPrefs.recordAuditLog(
                                context, firm.id, "EDIT", updatedTxn.type, updatedTxn.no,
                                updatedTxn.partyName, prevTransfer.total, updatedTxn.total,
                                moneyAuditDiff(prevTransfer, updatedTxn)
                            )
                        }
                        withContext(Dispatchers.Main) {
                            showTransfer = false
                            editingTransfer = null
                            Toast.makeText(context, "Transfer Saved!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Transfer save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    deletingTxn?.let { target ->
        var cashPinOk by remember(target.id) { mutableStateOf(!(AppPrefs.getTransactionSettings(context).passcodeForEditDelete && AppPrefs.getPin(context).isNotBlank())) }
        if (!cashPinOk) {
            PinVerifyDialog(expectedPin = AppPrefs.getPin(context), actionLabel = "Delete Cash Entry", onVerified = { cashPinOk = true }, onDismiss = { deletingTxn = null })
        } else AlertDialog(
            onDismissRequest = { deletingTxn = null },
            title = { Text("Delete Cash Entry?", fontWeight = FontWeight.Bold) },
            text = {
                Text("\"${moneyRowTitle(target)}\" (₹ %.2f) delete karna chahte hain?".format(target.total))
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        if (AppPrefs.isDateLocked(context, firm.id, target.date)) {
                            Toast.makeText(context, "Locked entry (<= ${AppPrefs.getFirmLockDate(context, firm.id)}) delete nahi ho sakti.", Toast.LENGTH_LONG).show()
                            deletingTxn = null
                            return@Button
                        }
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        deletingTxn = null
                        scope.launch(Dispatchers.IO) {
                            try {
                                AccountingEngine.deleteTransaction(db, target)
                                AppPrefs.addTrashEntry(
                                    context,
                                    TrashEntry(
                                        id = target.id,
                                        firmId = firm.id,
                                        kind = "TXN",
                                        title = "${target.type} #${target.no.ifBlank { "-" }}",
                                        subtitle = target.partyName.ifBlank { target.date },
                                        amount = target.total,
                                        deletedAt = delTime,
                                        payloadJson = Gson().toJson(target)
                                    )
                                )
                                AppPrefs.removeReconciledTxnId(context, firm.id, target.id)
                                val sum = buildString {
                                    append("Date: ${target.date}")
                                    if (target.bankName.isNotBlank()) append(" • Bank: ${target.bankName}")
                                    val cn = AccountingEngine.stripInternalTags(target.note).trim()
                                    if (cn.isNotBlank()) append(" • ${cn.take(40)}")
                                }
                                AppPrefs.recordAuditLog(context, firm.id, "DELETE", target.type, target.no, target.partyName, target.total, 0.0, sum)
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Moved to Recycle Bin & Adjusted", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingTxn = null }) { Text("Cancel") } }
        )
    }
}

// ---------- REDESIGNED BANK ACCOUNTS LIST + BANK DETAILS + 2x2 DEPOSIT/WITHDRAW SHEET ----------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankAccountsSheet(
    firm: FirmEntity,
    banks: List<BankEntity>,
    txns: List<TxnEntity>,
    dao: AppDao,
    openAddOnStart: Boolean = false,
    onBack: () -> Unit,
    onEditNormalTxn: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.get(context) }

    var selectedBankId by remember { mutableStateOf<Long?>(null) }
    var printingBankId by remember(firm.id) { mutableStateOf(AppPrefs.getPrintingBankId(context, firm.id)) }
    var showAddEditBank by remember { mutableStateOf(openAddOnStart) }
    var editingBank by remember { mutableStateOf<BankEntity?>(null) }
    var showActionSheet by remember { mutableStateOf(false) }
    var actionTargetBank by remember { mutableStateOf<BankEntity?>(null) }
    var adjustingBank by remember { mutableStateOf<BankEntity?>(null) }
    var transferMode by remember { mutableStateOf<String?>(null) }
    var deletingBank by remember { mutableStateOf<BankEntity?>(null) }
    var deleteLinkedEntries by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    fun togglePrintingBank(bankId: Long) {
        val next = if (printingBankId == bankId) 0L else bankId
        printingBankId = next
        AppPrefs.setPrintingBankId(context, firm.id, next)
        Toast.makeText(
            context,
            if (next != 0L) "Ye bank ab invoice par print hoga!" else "Invoice bank print off kiya",
            Toast.LENGTH_SHORT
        ).show()
    }

    val selectedBank = banks.find { it.id == selectedBankId }
    if (selectedBank != null) {
        BankDetailLedgerSheet(
            firm = firm,
            bank = selectedBank,
            banks = banks,
            txns = txns,
            dao = dao,
            isPrinting = printingBankId == selectedBank.id,
            onTogglePrinting = { togglePrintingBank(selectedBank.id) },
            onBack = { selectedBankId = null },
            onEditBank = { editingBank = selectedBank; showAddEditBank = true },
            onOpenDepositWithdraw = { actionTargetBank = selectedBank; showActionSheet = true },
            onEditNormalTxn = onEditNormalTxn
        )
    } else {
        val filteredBanks = remember(banks, searchQuery) {
            if (searchQuery.isBlank()) banks
            else banks.filter { it.name.contains(searchQuery, true) || it.ac.contains(searchQuery, true) }
        }

        val primaryTone = MaterialTheme.colorScheme.primary
        val primarySoft = MaterialTheme.colorScheme.primaryContainer
        val canvasBg = MaterialTheme.colorScheme.background
        Scaffold(
            containerColor = canvasBg,
            topBar = {
                Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) } },
                        title = {
                            if (searchOpen) {
                                BasicTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    singleLine = true,
                                    textStyle = TextStyle(color = TextDark, fontSize = 15.sp),
                                    decorationBox = { inner ->
                                        Box(modifier = Modifier.fillMaxWidth()) {
                                            if (searchQuery.isEmpty()) Text("Search banks...", color = TextMuted, fontSize = 14.5.sp)
                                            inner()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                Text("Bank Accounts", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark)
                            }
                        },
                        actions = {
                            IconButton(onClick = {
                                if (searchOpen && searchQuery.isNotEmpty()) searchQuery = "" else searchOpen = !searchOpen
                            }) {
                                Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, contentDescription = "Search", tint = TextDark)
                            }
                        }
                    )
                    HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                }
            },
            bottomBar = {
                Surface(color = Color.White, shadowElevation = 10.dp) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
                        Row(
                            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { editingBank = null; showAddEditBank = true },
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.25f)),
                                colors = ButtonDefaults.outlinedButtonColors(containerColor = primarySoft, contentColor = primaryTone),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Add Bank", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, softWrap = false)
                            }
                            Button(
                                onClick = {
                                    if (banks.isNotEmpty()) {
                                        actionTargetBank = banks.first()
                                        showActionSheet = true
                                    } else {
                                        Toast.makeText(context, "Pehle ek Bank Account add karein", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Text("Deposit / Withdraw", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (filteredBanks.isEmpty()) {
                    item {
                        Surface(color = Color.White, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.padding(36.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    if (banks.isEmpty()) "Koi bank account add nahi hai.\nNeeche 'Add Bank' button dabayein."
                                    else "Search me koi bank nahi mila.",
                                    color = TextMuted,
                                    fontSize = 13.5.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    items(filteredBanks, key = { it.id }) { b ->
                        val liveBal = calcBankLiveBalance(b, txns)
                        val isPrint = printingBankId == b.id
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable { selectedBankId = b.id }
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Text(
                                        b.name.uppercase(),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = TextDark,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Text(
                                        "₹ %.2f".format(Locale.US, liveBal),
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.5.sp,
                                        color = if (liveBal >= 0) SuccessGreen else SaleRed,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                if (b.ac.isNotBlank()) {
                                    Text(b.ac, fontSize = 14.sp, color = Color(0xFF334155))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    PrintingBadgePill(isPrinting = isPrint, onClick = { togglePrintingBank(b.id) })
                                    IconButton(
                                        modifier = Modifier.size(40.dp),
                                        onClick = { NativeExportUtils.shareBankDetailsText(context, firm, b, liveBal) }
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = "Share Bank Details", tint = TextMuted, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 2x2 Deposit / Withdraw Action Bottom Sheet (Matches screenshot 1000179706.jpg!)
    if (showActionSheet && banks.isNotEmpty()) {
        val tBank = actionTargetBank ?: banks.first()
        DepositWithdrawBottomSheet(
            onDismiss = { showActionSheet = false },
            onSelect = { action ->
                showActionSheet = false
                when (action) {
                    "bank_to_cash" -> transferMode = "bank_to_cash"
                    "cash_to_bank" -> transferMode = "cash_to_bank"
                    "bank_to_bank" -> {
                        if (banks.size < 2) Toast.makeText(context, "Bank to Bank ke liye kam se kam 2 bank add karein", Toast.LENGTH_SHORT).show()
                        else transferMode = "bank_to_bank"
                    }
                    "adjust" -> adjustingBank = tBank
                }
            }
        )
    }

    if (showAddEditBank) {
        AddEditBankDialog(
            firmId = firm.id,
            existing = editingBank,
            onDismiss = { showAddEditBank = false; editingBank = null },
            onDelete = editingBank?.let { target ->
                {
                    showAddEditBank = false
                    editingBank = null
                    deleteLinkedEntries = false
                    deletingBank = target
                }
            },
            onSave = { updated ->
                val isNew = editingBank == null
                val oldName = editingBank?.name
                val shouldSetPrint = isNew && printingBankId == 0L
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveBankWithRenameSync(db, updated, oldName)
                        if (shouldSetPrint) {
                            AppPrefs.setPrintingBankId(context, firm.id, updated.id)
                        }
                        withContext(Dispatchers.Main) {
                            if (shouldSetPrint) printingBankId = updated.id
                            showAddEditBank = false
                            editingBank = null
                            Toast.makeText(context, if (isNew) "Bank Added!" else "Bank Updated!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Bank save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    adjustingBank?.let { b ->
        BankAdjustDialog(
            firmId = firm.id,
            banks = banks,
            initialBank = b,
            currentBankBal = calcBankLiveBalance(b, txns),
            existing = null,
            onDismiss = { adjustingBank = null },
            onSave = { txn ->
                if (AppPrefs.isDateLocked(context, firm.id, txn.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}).", Toast.LENGTH_LONG).show()
                    return@BankAdjustDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveNewTransaction(db, txn)
                        withContext(Dispatchers.Main) {
                            adjustingBank = null
                            Toast.makeText(context, "Bank Balance Adjusted!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Bank adjust failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    transferMode?.let { mode ->
        BankTransferDialog(
            firmId = firm.id,
            banks = banks,
            existing = null,
            initialMode = mode,
            initialBank = actionTargetBank ?: banks.firstOrNull(),
            onDismiss = { transferMode = null },
            onSave = { txn ->
                if (AppPrefs.isDateLocked(context, firm.id, txn.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}).", Toast.LENGTH_LONG).show()
                    return@BankTransferDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveNewTransaction(db, txn)
                        withContext(Dispatchers.Main) {
                            transferMode = null
                            Toast.makeText(context, "Transfer Saved!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Transfer save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    deletingBank?.let { target ->
        var refCounts by remember(target.id) { mutableStateOf<AccountingEngine.BankRefCounts?>(null) }
        LaunchedEffect(target.id, txns) {
            refCounts = withContext(Dispatchers.IO) {
                val chqs = dao.getChequesForFirm(firm.id)
                val bomsAll = dao.getBomsForFirm(firm.id)
                val prodsAll = dao.getProductionsForFirm(firm.id)
                AccountingEngine.countBankReferences(target.name, txns, chqs, bomsAll, prodsAll)
            }
        }
        AlertDialog(
            onDismissRequest = { deletingBank = null },
            title = { Text("Delete Bank: ${target.name}?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Yeh bank account list se delete ho jayega.")
                    refCounts?.takeIf { it.totalAllRefs > 0 }?.let { rc ->
                        Surface(
                            color = WarningOrange.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, WarningOrange.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Found ${rc.totalAllRefs} linked reference(s):", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = WarningOrange)
                                if (rc.directAdjustTransferCount > 0) Text("• Bank Adjust / Transfer: ${rc.directAdjustTransferCount}", fontSize = 11.sp, color = TextDark)
                                if (rc.otherTxnCount > 0) Text("• Other Vouchers (Sale/Pay/Exp/Mfg/Split): ${rc.otherTxnCount}", fontSize = 11.sp, color = TextDark)
                                if (rc.chequeCount > 0) Text("• Cheques: ${rc.chequeCount}", fontSize = 11.sp, color = TextDark)
                                if (rc.bomCount > 0) Text("• BOM Formulas: ${rc.bomCount}", fontSize = 11.sp, color = TextDark)
                                if (rc.productionCount > 0) Text("• Production Batches: ${rc.productionCount}", fontSize = 11.sp, color = TextDark)
                                if (rc.totalOtherRefs > 0) {
                                    Text(
                                        "Note: Other vouchers/cheques/BOM refs delete nahi honge — Verify Data me 'Deleted-Bank Refs' dikhenge.",
                                        fontSize = 10.sp,
                                        color = TextMuted
                                    )
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { deleteLinkedEntries = !deleteLinkedEntries }) {
                        Checkbox(checked = deleteLinkedEntries, onCheckedChange = { deleteLinkedEntries = it })
                        Text("Saath me iske Bank Adjust / Transfer entries bhi delete karein", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        val delLinked = deleteLinkedEntries
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        deletingBank = null
                        scope.launch(Dispatchers.IO) {
                            try {
                                val liveTxns = dao.getTxnsForFirm(firm.id)
                                val linkedToDelete = if (delLinked) {
                                    liveTxns.filter {
                                        (it.type == "Bank Adjust" && it.bankName.equals(target.name, ignoreCase = true)) ||
                                            (it.type == "Bank Transfer" && AccountingEngine.parseBankTransferLink(it)?.let { (f, to) -> f.equals(target.name, ignoreCase = true) || to.equals(target.name, ignoreCase = true) } == true)
                                    }
                                } else emptyList()
                                if (delLinked && linkedToDelete.any { AppPrefs.isDateLocked(context, firm.id, it.date) }) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Linked bank entries locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}) hain. Delete blocked.", Toast.LENGTH_LONG).show()
                                    }
                                    return@launch
                                }
                                if (delLinked) {
                                    val gsonTrash = Gson()
                                    linkedToDelete.forEach {
                                        AccountingEngine.deleteTransaction(db, it)
                                        AppPrefs.addTrashEntry(
                                            context,
                                            TrashEntry(
                                                id = it.id,
                                                firmId = firm.id,
                                                kind = "TXN",
                                                title = "${it.type} #${it.no.ifBlank { "-" }}",
                                                subtitle = it.partyName.ifBlank { it.date },
                                                amount = it.total,
                                                deletedAt = delTime,
                                                payloadJson = gsonTrash.toJson(it)
                                            )
                                        )
                                        AppPrefs.removeReconciledTxnId(context, firm.id, it.id)
                                        AppPrefs.recordAuditLog(
                                            context, firm.id, "DELETE", it.type, it.no, it.partyName,
                                            it.total, 0.0, "Bank deleted (${target.name}) • Date: ${it.date}"
                                        )
                                    }
                                }
                                dao.deleteBank(target)
                                AppPrefs.recordAuditLog(
                                    context, firm.id, "DELETE", "Bank Account", target.ac, target.name,
                                    target.opening, 0.0, "IFSC: ${target.ifsc.ifBlank { "-" }} • LinkedDel: ${linkedToDelete.size}"
                                )
                                val clearedPrint = printingBankId == target.id
                                if (clearedPrint) AppPrefs.setPrintingBankId(context, firm.id, 0L)
                                withContext(Dispatchers.Main) {
                                    if (clearedPrint) printingBankId = 0L
                                    if (selectedBankId == target.id) selectedBankId = null
                                    Toast.makeText(context, "Bank Deleted", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Bank delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingBank = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PrintingBadgePill(isPrinting: Boolean, onClick: () -> Unit) {
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isPrinting) primarySoft else SurfaceTonal,
        border = BorderStroke(1.dp, if (isPrinting) primaryTone.copy(alpha = 0.35f) else BorderSubtle),
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                if (isPrinting) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isPrinting) primaryTone else TextMuted,
                modifier = Modifier.size(14.dp)
            )
            Text(
                if (isPrinting) "PRINTING" else "SET PRINT",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp,
                color = if (isPrinting) primaryTone else TextMuted
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DepositWithdrawBottomSheet(
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color.White) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CircularSheetAction(Icons.Default.Payments, "Bank to Cash\nTransfer", Modifier.weight(1f)) { onSelect("bank_to_cash") }
                CircularSheetAction(Icons.Default.AccountBalance, "Cash to Bank\nTransfer", Modifier.weight(1f)) { onSelect("cash_to_bank") }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CircularSheetAction(Icons.Default.SwapHoriz, "Bank to Bank\nTransfer", Modifier.weight(1f)) { onSelect("bank_to_bank") }
                CircularSheetAction(Icons.Default.Tune, "Adjust Bank\nBalance", Modifier.weight(1f)) { onSelect("adjust") }
            }
        }
    }
}

@Composable
private fun CircularSheetAction(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    Column(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            modifier = Modifier.size(58.dp),
            shape = CircleShape,
            color = primarySoft,
            border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.2f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = primaryTone, modifier = Modifier.size(26.dp))
            }
        }
        Text(label, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark, textAlign = TextAlign.Center, lineHeight = 16.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BankDetailLedgerSheet(
    firm: FirmEntity,
    bank: BankEntity,
    banks: List<BankEntity>,
    txns: List<TxnEntity>,
    dao: AppDao,
    isPrinting: Boolean,
    onTogglePrinting: () -> Unit,
    onBack: () -> Unit,
    onEditBank: () -> Unit,
    onOpenDepositWithdraw: () -> Unit,
    onEditNormalTxn: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { AppDatabase.get(context) }

    var editingAdjust by remember { mutableStateOf<TxnEntity?>(null) }
    var editingTransfer by remember { mutableStateOf<TxnEntity?>(null) }
    var deletingTxn by remember { mutableStateOf<TxnEntity?>(null) }

    var recFilter by remember { mutableStateOf("all") }
    var recRefreshTick by remember { mutableStateOf(0) }
    val reconciledIds = remember(firm.id, recRefreshTick) { AppPrefs.getReconciledTxnIds(context, firm.id) }

    val entries = remember(txns, bank.name) {
        txns.mapNotNull { t ->
            val imp = calcBankImpact(t, bank.name)
            if (imp != 0.0) t to imp else null
        }
    }
    val liveBal = calcBankLiveBalance(bank, txns)
    val clearedBal = remember(bank.opening, entries, reconciledIds) {
        bank.opening + entries.filter { it.first.id in reconciledIds }.sumOf { it.second }
    }
    val clearedCount = remember(entries, reconciledIds) { entries.count { it.first.id in reconciledIds } }
    val pendingCount = entries.size - clearedCount
    val shownEntries = remember(entries, recFilter, reconciledIds) {
        when (recFilter) {
            "cleared" -> entries.filter { it.first.id in reconciledIds }
            "pending" -> entries.filter { it.first.id !in reconciledIds }
            else -> entries
        }
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = canvasBg,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextDark) } },
                    title = { Text("Bank Details", fontWeight = FontWeight.ExtraBold, fontSize = 17.5.sp, letterSpacing = (-0.2).sp, color = TextDark) },
                    actions = {
                        IconButton(onClick = onEditBank) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit Bank", tint = primaryTone)
                        }
                        IconButton(onClick = { NativeExportUtils.generateBankStatementPdf(context, firm, bank, entries, liveBal) }) {
                            Icon(Icons.Default.Share, contentDescription = "Share Statement PDF", tint = TextDark)
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        },
        floatingActionButtonPosition = FabPosition.Center,
        floatingActionButton = {
            Button(
                onClick = onOpenDepositWithdraw,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = primaryTone, contentColor = Color.White),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp)
            ) {
                Text("Deposit / Withdraw", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(bottom = 84.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Bank Name Header Strip
            item {
                Surface(color = Color.White, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        bank.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextDark,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }
            }

            // Soft Tonal Balance Card with PRINTING Badge
            item {
                Surface(
                    color = primarySoft,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, primaryTone.copy(alpha = 0.22f)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Balance", fontSize = 13.5.sp, color = TextMuted)
                            PrintingBadgePill(isPrinting = isPrinting, onClick = onTogglePrinting)
                        }
                        Text(
                            "₹ %.2f".format(Locale.US, liveBal),
                            fontSize = 23.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (liveBal >= 0) SuccessGreen else SaleRed,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "Cleared Bal: ₹ %.2f  •  Unreconciled Diff: ₹ %.2f".format(Locale.US, clearedBal, liveBal - clearedBal),
                            fontSize = 11.sp,
                            color = Color(0xFF334155),
                            fontWeight = FontWeight.SemiBold
                        )
                        if (bank.ac.isNotBlank() || bank.ifsc.isNotBlank()) {
                            Text(
                                "A/C: ${bank.ac.ifBlank { "-" }}  |  IFSC: ${bank.ifsc.ifBlank { "-" }}",
                                fontSize = 11.5.sp,
                                color = TextMuted
                            )
                        }
                    }
                }
            }

            // Reconciliation Filter Chips
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selected = recFilter == "all", onClick = { recFilter = "all" }, label = { Text("All (${entries.size})", fontSize = 11.sp) })
                    FilterChip(selected = recFilter == "cleared", onClick = { recFilter = "cleared" }, label = { Text("Cleared ($clearedCount)", fontSize = 11.sp) })
                    FilterChip(selected = recFilter == "pending", onClick = { recFilter = "pending" }, label = { Text("Pending ($pendingCount)", fontSize = 11.sp) })
                }
            }

            // White Transactions Header & Rows
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Transactions (Tap icon to Clear)", fontSize = 12.5.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                    Text("Amount", fontSize = 13.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                }
            }

            if (shownEntries.isEmpty()) {
                item {
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                    ) {
                        Box(modifier = Modifier.padding(28.dp), contentAlignment = Alignment.Center) {
                            Text("Abhi is bank me koi transaction nahi hai", color = TextMuted, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                items(shownEntries, key = { it.first.id }) { (t, imp) ->
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .clickable {
                                when (t.type) {
                                    "Bank Adjust" -> editingAdjust = t
                                    "Bank Transfer" -> editingTransfer = t
                                    else -> onEditNormalTxn(t)
                                }
                            }
                    ) {
                        val isRec = t.id in reconciledIds
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    val nowClr = AppPrefs.toggleTxnReconciled(context, firm.id, t.id)
                                    recRefreshTick++
                                    Toast.makeText(context, if (nowClr) "Marked Cleared" else "Marked Pending", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    if (isRec) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                    contentDescription = "Toggle Cleared",
                                    tint = if (isRec) SuccessGreen else TextMuted,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f).padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    moneyRowTitle(t),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${formatDisplayDateSlash(t.date)}  •  ${if (isRec) "Cleared" else "Pending"}",
                                    fontSize = 11.5.sp,
                                    color = if (isRec) SuccessGreen else TextMuted
                                )
                            }
                            Text(
                                fmtTxnAmountClean(imp),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (imp >= 0) SuccessGreen else SaleRed,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }

    editingAdjust?.let { target ->
        BankAdjustDialog(
            firmId = firm.id,
            banks = banks,
            initialBank = bank,
            currentBankBal = liveBal,
            existing = target,
            onDismiss = { editingAdjust = null },
            onDelete = { editingAdjust = null; deletingTxn = target },
            onSave = { upd ->
                if (AppPrefs.isDateLocked(context, firm.id, target.date) || AppPrefs.isDateLocked(context, firm.id, upd.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                    return@BankAdjustDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.replaceTransaction(db, target, upd)
                        AppPrefs.recordAuditLog(
                            context, firm.id, "EDIT", upd.type, upd.no,
                            upd.partyName, target.total, upd.total,
                            moneyAuditDiff(target, upd)
                        )
                        withContext(Dispatchers.Main) {
                            editingAdjust = null
                            Toast.makeText(context, "Bank Entry Updated!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    editingTransfer?.let { target ->
        BankTransferDialog(
            firmId = firm.id,
            banks = banks,
            existing = target,
            onDismiss = { editingTransfer = null },
            onDelete = { editingTransfer = null; deletingTxn = target },
            onSave = { upd ->
                if (AppPrefs.isDateLocked(context, firm.id, target.date) || AppPrefs.isDateLocked(context, firm.id, upd.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                    return@BankTransferDialog
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.replaceTransaction(db, target, upd)
                        AppPrefs.recordAuditLog(
                            context, firm.id, "EDIT", upd.type, upd.no,
                            upd.partyName, target.total, upd.total,
                            moneyAuditDiff(target, upd)
                        )
                        withContext(Dispatchers.Main) {
                            editingTransfer = null
                            Toast.makeText(context, "Transfer Updated!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Transfer update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    deletingTxn?.let { target ->
        var bankPinOk by remember(target.id) { mutableStateOf(!(AppPrefs.getTransactionSettings(context).passcodeForEditDelete && AppPrefs.getPin(context).isNotBlank())) }
        if (!bankPinOk) {
            PinVerifyDialog(expectedPin = AppPrefs.getPin(context), actionLabel = "Delete Bank Entry", onVerified = { bankPinOk = true }, onDismiss = { deletingTxn = null })
        } else AlertDialog(
            onDismissRequest = { deletingTxn = null },
            title = { Text("Delete Bank Entry?", fontWeight = FontWeight.Bold) },
            text = { Text("\"${moneyRowTitle(target)}\" (₹ %.2f) delete karna chahte hain?".format(target.total)) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        if (AppPrefs.isDateLocked(context, firm.id, target.date)) {
                            Toast.makeText(context, "Locked entry (<= ${AppPrefs.getFirmLockDate(context, firm.id)}) delete nahi ho sakti.", Toast.LENGTH_LONG).show()
                            deletingTxn = null
                            return@Button
                        }
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        deletingTxn = null
                        scope.launch(Dispatchers.IO) {
                            try {
                                AccountingEngine.deleteTransaction(db, target)
                                AppPrefs.addTrashEntry(
                                    context,
                                    TrashEntry(
                                        id = target.id,
                                        firmId = firm.id,
                                        kind = "TXN",
                                        title = "${target.type} #${target.no.ifBlank { "-" }}",
                                        subtitle = target.partyName.ifBlank { target.date },
                                        amount = target.total,
                                        deletedAt = delTime,
                                        payloadJson = Gson().toJson(target)
                                    )
                                )
                                AppPrefs.removeReconciledTxnId(context, firm.id, target.id)
                                val sum = buildString {
                                    append("Date: ${target.date}")
                                    if (target.bankName.isNotBlank()) append(" • Bank: ${target.bankName}")
                                    val cn = AccountingEngine.stripInternalTags(target.note).trim()
                                    if (cn.isNotBlank()) append(" • ${cn.take(40)}")
                                }
                                AppPrefs.recordAuditLog(context, firm.id, "DELETE", target.type, target.no, target.partyName, target.total, 0.0, sum)
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Bank Entry Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingTxn = null }) { Text("Cancel") } }
        )
    }
}

// ---------- ADD / EDIT BANK, CASH ADJUST, BANK ADJUST, TRANSFER DIALOGS (WITH DIRECT DELETE!) ----------

@Composable
fun AddEditBankDialog(
    firmId: Long,
    existing: BankEntity?,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (BankEntity) -> Unit
) {
    val context = LocalContext.current
    var bName by remember { mutableStateOf(existing?.name ?: "") }
    var ac by remember { mutableStateOf(existing?.ac ?: "") }
    var ifsc by remember { mutableStateOf(existing?.ifsc ?: "") }
    val initOpening = existing?.opening ?: 0.0
    var opening by remember { mutableStateOf(if (initOpening != 0.0) initOpening.toString() else "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Bank Account" else "Edit Bank Account", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = bName, onValueChange = { bName = it }, label = { Text("Bank Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = ac, onValueChange = { ac = it }, label = { Text("Account Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = ifsc, onValueChange = { ifsc = it.uppercase() }, label = { Text("IFSC Code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = opening, onValueChange = { opening = cleanNumericTyping(opening, it) }, label = { Text("Opening Balance (₹)") }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                if (existing != null && onDelete != null) {
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = onDelete, border = BorderStroke(1.dp, SaleRed), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Bank Account", color = SaleRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    if (bName.isBlank()) {
                        Toast.makeText(context, "Bank Name required hai", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val opBal = if (opening.isBlank()) 0.0 else AccountingEngine.parseFiniteDoubleOrNull(opening)
                    if (opBal == null) {
                        Toast.makeText(context, "Valid Opening Balance dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onSave(
                        BankEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            name = bName.trim(),
                            ac = ac.trim(),
                            ifsc = ifsc.trim().uppercase(),
                            opening = opBal
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun CashAdjustDialog(
    firmId: Long,
    currentBalance: Double,
    existing: TxnEntity?,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    var isAdd by remember(existing?.id) {
        mutableStateOf(
            if (existing == null) true
            else !AccountingEngine.isNegativeAdjust(existing) && existing.type != "Expense"
        )
    }
    var amtText by remember(existing?.id) { mutableStateOf(existing?.total?.let { v -> if (v <= 0.0) "" else if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v) } ?: "") }
    var date by remember(existing?.id) { mutableStateOf(existing?.date?.ifBlank { today } ?: today) }
    var note by remember(existing?.id) { mutableStateOf(existing?.let { AccountingEngine.stripInternalTags(it.note).removePrefix("[-]").trim() } ?: "") }

    val amt = AccountingEngine.parseFiniteDoubleOrNull(amtText) ?: 0.0
    val baseForPreview = if (existing == null) currentBalance else currentBalance - calcCashImpact(existing)
    val newPreview = baseForPreview + (if (isAdd) amt else -amt)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Adjust Cash In-Hand" else "Edit Cash Entry", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = isAdd, onClick = { isAdd = true }, label = { Text("+ Add Cash") })
                    FilterChip(selected = !isAdd, onClick = { isAdd = false }, label = { Text("- Reduce Cash") })
                }
                OutlinedTextField(value = amtText, onValueChange = { amtText = cleanNumericTyping(amtText, it) }, label = { Text("Amount (₹) *") }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { showAndroidDatePicker(context, date) { picked -> date = picked } }) {
                            Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(18.dp), tint = TextMuted)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Reason / Description") }, modifier = Modifier.fillMaxWidth())
                Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("Current Cash: ₹ %.2f".format(baseForPreview), fontSize = 11.sp, color = TextMuted)
                        Text("New Cash: ₹ %.2f".format(newPreview), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (newPreview >= 0) SuccessGreen else SaleRed)
                    }
                }
                if (existing != null && onDelete != null) {
                    OutlinedButton(onClick = onDelete, border = BorderStroke(1.dp, SaleRed), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Entry", color = SaleRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    if (amt <= 0.0) {
                        Toast.makeText(context, "Valid Amount (> 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onSave(
                        TxnEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            type = "Cash Adjust",
                                date = date.trim().ifBlank { today },
                                partyName = if (isAdd) "Cash Adjust (+)" else "Cash Adjust (-)",
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = "Cash",
                            note = AccountingEngine.encodeAdjustDirTag(note.trim(), isAdd)
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankAdjustDialog(
    firmId: Long,
    banks: List<BankEntity>,
    initialBank: BankEntity,
    currentBankBal: Double,
    existing: TxnEntity?,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    var selectedBank by remember(existing?.id) {
        mutableStateOf(
            existing?.let { ex -> banks.find { it.name.equals(ex.bankName, ignoreCase = true) } } ?: initialBank
        )
    }
    var bankExp by remember { mutableStateOf(false) }
    var isAdd by remember(existing?.id) {
        mutableStateOf(if (existing == null) true else !AccountingEngine.isNegativeAdjust(existing))
    }
    var amtText by remember(existing?.id) { mutableStateOf(existing?.total?.let { v -> if (v <= 0.0) "" else if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v) } ?: "") }
    var date by remember(existing?.id) { mutableStateOf(existing?.date?.ifBlank { today } ?: today) }
    var note by remember(existing?.id) { mutableStateOf(existing?.let { AccountingEngine.stripInternalTags(it.note).removePrefix("[-]").trim() } ?: "") }

    val amt = AccountingEngine.parseFiniteDoubleOrNull(amtText) ?: 0.0
    val baseForPreview = if (existing == null || !existing.bankName.equals(selectedBank.name, ignoreCase = true)) currentBankBal else currentBankBal - calcBankImpact(existing, selectedBank.name)
    val newPreview = baseForPreview + (if (isAdd) amt else -amt)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Adjust Bank Balance" else "Edit Bank Entry", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (banks.size > 1) {
                    ExposedDropdownMenuBox(expanded = bankExp, onExpandedChange = { bankExp = !bankExp }) {
                        OutlinedTextField(
                            value = selectedBank.name,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Select Bank") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankExp) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = bankExp, onDismissRequest = { bankExp = false }) {
                            banks.forEach { b ->
                                DropdownMenuItem(text = { Text(b.name) }, onClick = { selectedBank = b; bankExp = false })
                            }
                        }
                    }
                } else {
                    Text("Bank: ${selectedBank.name}", fontWeight = FontWeight.Bold, color = BrandBlue, fontSize = 13.sp)
                }
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = isAdd, onClick = { isAdd = true }, label = { Text("+ Deposit / Add") })
                    FilterChip(selected = !isAdd, onClick = { isAdd = false }, label = { Text("- Withdraw / Less") })
                }
                OutlinedTextField(value = amtText, onValueChange = { amtText = cleanNumericTyping(amtText, it) }, label = { Text("Amount (₹) *") }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { showAndroidDatePicker(context, date) { picked -> date = picked } }) {
                            Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(18.dp), tint = TextMuted)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Reason / Bank Charges / Ref") }, modifier = Modifier.fillMaxWidth())
                Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("Selected Bank: ${selectedBank.name}", fontSize = 11.sp, color = TextMuted)
                        Text("New Balance (Est.): ₹ %.2f".format(newPreview), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (newPreview >= 0) SuccessGreen else SaleRed)
                    }
                }
                if (existing != null && onDelete != null) {
                    OutlinedButton(onClick = onDelete, border = BorderStroke(1.dp, SaleRed), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Entry", color = SaleRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    if (amt <= 0.0) {
                        Toast.makeText(context, "Valid Amount (> 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onSave(
                        TxnEntity(
                            id = existing?.id ?: AccountingEngine.nextId(),
                            firmId = firmId,
                            type = "Bank Adjust",
                                date = date.trim().ifBlank { today },
                                partyName = if (isAdd) "Bank Adjust (+)" else "Bank Adjust (-)",
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = "Bank / UPI",
                                note = AccountingEngine.encodeAdjustDirTag(note.trim(), isAdd),
                            bankName = selectedBank.name
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankTransferDialog(
    firmId: Long,
    banks: List<BankEntity>,
    existing: TxnEntity?,
    initialMode: String = "cash_to_bank",
    initialBank: BankEntity? = null,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onSave: (TxnEntity) -> Unit
) {
    val context = LocalContext.current
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    val initLink = existing?.let { AccountingEngine.parseBankTransferLink(it) }
    val initMode = when {
        initLink != null && initLink.first.equals("Cash", ignoreCase = true) -> "cash_to_bank"
        initLink != null && initLink.second.equals("Cash", ignoreCase = true) -> "bank_to_cash"
        initLink != null -> "bank_to_bank"
        else -> initialMode
    }

    var mode by remember(existing?.id, initialMode) { mutableStateOf(initMode) }
    var fromBank by remember(existing?.id, initialBank?.id) {
        mutableStateOf(
            if (initLink != null) banks.find { it.name.equals(initLink.first, ignoreCase = true) } ?: initialBank ?: banks.first()
            else initialBank ?: banks.first()
        )
    }
    var toBank by remember(existing?.id, initialBank?.id) {
        mutableStateOf(
            if (initLink != null) banks.find { it.name.equals(initLink.second, ignoreCase = true) } ?: banks.last()
            else if (initialMode == "cash_to_bank" && initialBank != null) initialBank
            else banks.firstOrNull { it.id != fromBank.id } ?: banks.last()
        )
    }
    var fromExp by remember { mutableStateOf(false) }
    var toExp by remember { mutableStateOf(false) }
    var amtText by remember(existing?.id) { mutableStateOf(existing?.total?.let { v -> if (v <= 0.0) "" else if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v) } ?: "") }
    var date by remember(existing?.id) { mutableStateOf(existing?.date?.ifBlank { today } ?: today) }
    var note by remember(existing?.id) { mutableStateOf(existing?.let { AccountingEngine.stripInternalTags(it.note) } ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    existing != null -> "Edit Transfer"
                    mode == "bank_to_cash" -> "Bank to Cash Transfer"
                    mode == "bank_to_bank" -> "Bank to Bank Transfer"
                    else -> "Cash to Bank Transfer"
                },
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = mode == "cash_to_bank", onClick = { mode = "cash_to_bank" }, label = { Text("Cash → Bank", fontSize = 11.sp) })
                    FilterChip(selected = mode == "bank_to_cash", onClick = { mode = "bank_to_cash" }, label = { Text("Bank → Cash", fontSize = 11.sp) })
                    if (banks.size >= 2) {
                        FilterChip(selected = mode == "bank_to_bank", onClick = { mode = "bank_to_bank" }, label = { Text("Bank → Bank", fontSize = 11.sp) })
                    }
                }
                if (mode != "cash_to_bank") {
                    ExposedDropdownMenuBox(expanded = fromExp, onExpandedChange = { fromExp = !fromExp }) {
                        OutlinedTextField(
                            value = fromBank.name,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("From Bank") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = fromExp) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = fromExp, onDismissRequest = { fromExp = false }) {
                            banks.forEach { b ->
                                DropdownMenuItem(text = { Text(b.name) }, onClick = { fromBank = b; fromExp = false })
                            }
                        }
                    }
                }
                if (mode != "bank_to_cash") {
                    ExposedDropdownMenuBox(expanded = toExp, onExpandedChange = { toExp = !toExp }) {
                        OutlinedTextField(
                            value = toBank.name,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("To Bank") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = toExp) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = toExp, onDismissRequest = { toExp = false }) {
                            banks.forEach { b ->
                                DropdownMenuItem(text = { Text(b.name) }, onClick = { toBank = b; toExp = false })
                            }
                        }
                    }
                }
                OutlinedTextField(value = amtText, onValueChange = { amtText = cleanNumericTyping(amtText, it) }, label = { Text("Amount (₹) *") }, placeholder = { Text("0") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = date,
                    onValueChange = { date = it },
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = { showAndroidDatePicker(context, date) { picked -> date = picked } }) {
                            Icon(Icons.Default.CalendarToday, null, modifier = Modifier.size(18.dp), tint = TextMuted)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note / Ref No.") }, modifier = Modifier.fillMaxWidth())
                if (existing != null && onDelete != null) {
                    OutlinedButton(onClick = onDelete, border = BorderStroke(1.dp, SaleRed), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Delete, null, tint = SaleRed, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delete Transfer", color = SaleRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    val amt = AccountingEngine.parseFiniteDoubleOrNull(amtText) ?: 0.0
                    if (amt <= 0.0) {
                        Toast.makeText(context, "Valid Transfer Amount (> 0) dalein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    if (mode == "bank_to_bank" && fromBank.id == toBank.id) {
                        Toast.makeText(context, "From aur To Bank alag select karein", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    run {
                        val (fromLbl, toLbl) = when (mode) {
                            "cash_to_bank" -> "Cash" to toBank.name
                            "bank_to_cash" -> fromBank.name to "Cash"
                            else -> fromBank.name to toBank.name
                        }
                        val label = "$fromLbl → $toLbl"
                        val primaryBank = if (mode == "cash_to_bank") toBank.name else fromBank.name
                        val encodedNote = listOf(note.trim(), AccountingEngine.encodeBankTransferTag(fromLbl, toLbl))
                            .filter { it.isNotBlank() }
                            .joinToString(" ")
                        onSave(
                            TxnEntity(
                                id = existing?.id ?: AccountingEngine.nextId(),
                                firmId = firmId,
                                type = "Bank Transfer",
                                date = date.trim().ifBlank { today },
                                partyName = label,
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = if (mode == "bank_to_bank") "Bank / UPI" else "Cash",
                                note = encodedNote,
                                bankName = primaryBank
                            )
                        )
                    }
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// ---------- SETTINGS HUB & UTILITIES DIALOGS ----------

private data class SettingsMenuEntry(
    val key: String,
    val title: String,
    val icon: ImageVector
)

private val SETTINGS_MAIN_ITEMS = listOf(
    SettingsMenuEntry("general", "General", Icons.Default.Settings),
    SettingsMenuEntry("transaction", "Transaction", Icons.Default.SwapVert),
    SettingsMenuEntry("invoice_print", "Invoice Print", Icons.Default.Print),
    SettingsMenuEntry("taxes_gst", "Taxes & GST", Icons.Default.Percent),
    SettingsMenuEntry("party", "Party", Icons.Default.People),
    SettingsMenuEntry("item", "Item", Icons.Default.Category)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHubScreen(
    firms: List<FirmEntity>,
    activeFirmId: Long?,
    pinEnabled: Boolean,
    onBack: () -> Unit,
    onFirmSettings: () -> Unit,
    onManageCompanies: () -> Unit,
    onBackupSettings: () -> Unit,
    onPinSettings: () -> Unit,
    onBulkTaxUpdate: () -> Unit,
    onThemeChanged: (String) -> Unit
) {
    val context = LocalContext.current
    var activeSection by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var gen by remember { mutableStateOf(AppPrefs.getGeneralSettings(context)) }
    var txn by remember { mutableStateOf(AppPrefs.getTransactionSettings(context)) }
    var prn by remember { mutableStateOf(AppPrefs.getInvoicePrintSettings(context)) }
    var taxGst by remember { mutableStateOf(AppPrefs.getTaxGstSettings(context)) }
    var itmCfg by remember { mutableStateOf(AppPrefs.getItemSettings(context)) }
    var ptyCfg by remember { mutableStateOf(AppPrefs.getPartySettings(context)) }
    var prefixFirmId by remember(firms.size, activeFirmId) { mutableStateOf(activeFirmId ?: firms.firstOrNull()?.id ?: 0L) }
    var prefixes by remember(prefixFirmId) { mutableStateOf(if (prefixFirmId != 0L) AppPrefs.getFirmPrefixes(context, prefixFirmId) else FirmPrefixes()) }

    fun updGen(next: GeneralSettings) {
        gen = next
        AppPrefs.setGeneralSettings(context, next)
    }
    fun updTxn(next: TransactionSettings) {
        txn = next
        AppPrefs.setTransactionSettings(context, next)
    }
    fun updPrn(next: InvoicePrintSettings) {
        prn = next
        AppPrefs.setInvoicePrintSettings(context, next)
    }
    fun updTax(next: TaxGstSettings) {
        taxGst = next
        AppPrefs.setTaxGstSettings(context, next)
    }
    fun updItm(next: ItemSettings) {
        itmCfg = next
        AppPrefs.setItemSettings(context, next)
    }
    fun updPty(next: PartySettings) {
        ptyCfg = next
        AppPrefs.setPartySettings(context, next)
    }
    fun updPfx(next: FirmPrefixes) {
        prefixes = next
        if (prefixFirmId != 0L) AppPrefs.setFirmPrefixes(context, prefixFirmId, next)
    }

    // Dialog states
    var showTermsDialog by remember { mutableStateOf(false) }
    var showAddFieldsDialog by remember { mutableStateOf(false) }
    var showAddChargeDialog by remember { mutableStateOf(false) }
    var showCountLabelDialog by remember { mutableStateOf(false) }
    var showPayTermsDialog by remember { mutableStateOf(false) }
    var showThemeColorDialog by remember { mutableStateOf(false) }
    var showDefaultCopiesDialog by remember { mutableStateOf(false) }
    var showTxnNamesDialog by remember { mutableStateOf(false) }
    var showTableColsDialog by remember { mutableStateOf(false) }
    var showSignTextDialog by remember { mutableStateOf(false) }
    var showThermalFooterDialog by remember { mutableStateOf(false) }
    var showTaxListDialog by remember { mutableStateOf(false) }
    var showTcsTdsDialog by remember { mutableStateOf<String?>(null) }
    var showAddItemFieldsDialog by remember { mutableStateOf(false) }
    var showItemCustomFieldsDialog by remember { mutableStateOf(false) }
    var showDescLabelDialog by remember { mutableStateOf(false) }
    var showPartyAddFieldsDialog by remember { mutableStateOf(false) }
    var showLoyaltyRateDialog by remember { mutableStateOf(false) }

    val selectedEntry = SETTINGS_MAIN_ITEMS.find { it.key == activeSection }
    val filteredItems = remember(searchQuery) {
        if (searchQuery.isBlank()) SETTINGS_MAIN_ITEMS
        else SETTINGS_MAIN_ITEMS.filter { it.title.contains(searchQuery.trim(), ignoreCase = true) }
    }
    val q = searchQuery.trim().lowercase(Locale.US)
    fun matches(label: String): Boolean = q.isEmpty() || label.lowercase(Locale.US).contains(q)

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val canvasBg = MaterialTheme.colorScheme.background
    Scaffold(
        containerColor = if (selectedEntry == null) canvasBg else Color.White,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth().background(Color.White)) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = {
                        IconButton(onClick = {
                            if (selectedEntry != null) {
                                activeSection = null
                                searchOpen = false
                                searchQuery = ""
                            } else onBack()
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
                                textStyle = TextStyle(color = TextDark, fontSize = 15.5.sp),
                                decorationBox = { inner ->
                                    Box(modifier = Modifier.fillMaxWidth()) {
                                        if (searchQuery.isEmpty()) Text("Search settings...", color = TextMuted, fontSize = 15.sp)
                                        inner()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            Text(
                                selectedEntry?.title ?: "Settings",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 17.5.sp,
                                letterSpacing = (-0.2).sp,
                                color = TextDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (searchOpen && searchQuery.isNotEmpty()) searchQuery = ""
                            else searchOpen = !searchOpen
                        }) {
                            Icon(
                                if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = "Search Settings",
                                tint = TextDark
                            )
                        }
                    }
                )
                HorizontalDivider(color = BorderSubtle, thickness = 0.8.dp)
            }
        }
    ) { padding ->
        if (selectedEntry == null) {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize().background(canvasBg),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (filteredItems.isEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                            Text("Koi setting \"$searchQuery\" se match nahi hui.", color = TextMuted, fontSize = 14.sp)
                        }
                    }
                } else {
                    items(filteredItems, key = { it.key }) { entry ->
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth().clickable { activeSection = entry.key; searchOpen = false; searchQuery = "" }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(primarySoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(entry.icon, contentDescription = null, tint = primaryTone, modifier = Modifier.size(21.dp))
                                }
                                Spacer(Modifier.width(14.dp))
                                Text(entry.title, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark, modifier = Modifier.weight(1f))
                                Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextMuted, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier.padding(padding).imePadding().fillMaxSize().background(Color.White).verticalScroll(rememberScrollState()).padding(bottom = 28.dp)
            ) {
                when (selectedEntry.key) {
                    "general" -> {
                        SettingsSectionHeader("Application")
                        if (matches("App Language")) {
                            SettingsDropdownRow("App Language (Beta)", gen.appLanguage, listOf("English", "Hinglish")) { updGen(gen.copy(appLanguage = it)) }
                            Text(
                                "Note: Full screen-wide translation expand ho raha hai — abhi kuch labels mixed English/Hinglish me dikhenge.",
                                fontSize = 11.sp,
                                color = TextMuted,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp)
                            )
                        }
                        if (matches("Business Currency")) SettingsDropdownRow("Business Currency", gen.businessCurrency, listOf("₹", "Rs.", "$", "€", "£", "AED")) { updGen(gen.copy(businessCurrency = it)) }
                        if (matches("Decimal Places")) SettingsStepperRow("Decimal Places", gen.decimalPlaces, 0, 4) { updGen(gen.copy(decimalPlaces = it)) }
                        if (matches("Date Format")) SettingsDropdownRow("Date Format", gen.dateFormat, listOf("dd/MM/yyyy", "dd-MM-yyyy", "dd-MMM-yy", "yyyy-MM-dd")) { updGen(gen.copy(dateFormat = it)) }
                        if (matches("Show warning for unsaved changes")) SettingsSwitchRow("Show warning for unsaved changes", gen.warnUnsavedChanges) { updGen(gen.copy(warnUnsavedChanges = it)) }
                        if (matches("App Theme")) SettingsDropdownRow("App Theme", gen.appTheme, APP_THEME_OPTIONS) { updGen(gen.copy(appTheme = it)); onThemeChanged(it) }

                        SettingsSectionHeader("Security")
                        if (matches("App Lock 4-Digit PIN Passcode Security")) {
                            SettingsSwitchRow(
                                label = "App Lock (4-Digit PIN)",
                                checked = pinEnabled,
                                onCheckedChange = {
                                    if (gen.fingerprintEnabled) updGen(gen.copy(fingerprintEnabled = false))
                                    onPinSettings()
                                }
                            )
                            SettingsNavRow("Manage 4-Digit PIN Lock", if (pinEnabled) "PIN Lock ON" else "PIN Lock OFF", onPinSettings)
                        }

                        SettingsSectionHeader("Multifirm")
                        if (matches("Multifirm Settings Firm Logo Sign")) {
                            SettingsNavRow("Multifirm Settings", "${firms.size} firm(s) configured", onManageCompanies)
                            SettingsNavRow("Firm Settings & Logo/Sign", "Edit Logo, Signature, Bank & UPI", onFirmSettings)
                        }

                        SettingsSectionHeader("Stock Transfer Between Godowns")
                        if (matches("Godown management Stock transfer")) {
                            SettingsSwitchRow("Godown management & Stock transfer", gen.godownManagement) { updGen(gen.copy(godownManagement = it)) }
                        }

                        SettingsSectionHeader("Backup")
                        if (matches("Backup Settings Auto Backup")) {
                            SettingsNavRow("Backup Settings", AppPrefs.getAutoBackupLabel(context), onBackupSettings)
                        }

                        SettingsSectionHeader("More Transactions")
                        if (matches("Estimate Quotation")) SettingsSwitchRow("Estimate/Quotation", gen.enableEstimate) { updGen(gen.copy(enableEstimate = it)) }
                        if (matches("Proforma Invoice")) SettingsSwitchRow("Proforma Invoice", gen.enableProformaInvoice) { updGen(gen.copy(enableProformaInvoice = it)) }
                        if (matches("Other Income")) SettingsSwitchRow("Other Income", gen.enableOtherIncome) { updGen(gen.copy(enableOtherIncome = it)) }
                        if (matches("Sale Purchase Order")) SettingsSwitchRow("Sale/Purchase Order", gen.enableSalePurchaseOrder) { updGen(gen.copy(enableSalePurchaseOrder = it)) }
                        if (matches("Fixed Assets FA")) SettingsSwitchRow("Fixed Assets (FA)", gen.enableFixedAssets) { updGen(gen.copy(enableFixedAssets = it)) }
                        if (matches("Delivery Challan")) SettingsSwitchRow("Delivery Challan", gen.enableDeliveryChallan) { updGen(gen.copy(enableDeliveryChallan = it)) }
                        if (matches("Goods Return on Delivery Challan")) SettingsSwitchRow("Goods Return on Delivery Challan", gen.enableGoodsReturnOnChallan) { updGen(gen.copy(enableGoodsReturnOnChallan = it)) }
                        if (matches("Print Amount on Challan")) SettingsSwitchRow("Print Amount on Challan", gen.printAmountOnChallan) { updGen(gen.copy(printAmountOnChallan = it)) }
                    }

                    "transaction" -> {
                        SettingsSectionHeader("Transaction Header")
                        if (matches("Invoice Bill Number")) SettingsSwitchRow("Invoice/Bill Number", txn.showInvoiceNumber) { updTxn(txn.copy(showInvoiceNumber = it)) }
                        if (matches("Cash Sale by default")) SettingsSwitchRow("Cash Sale by default", txn.cashSaleByDefault) { updTxn(txn.copy(cashSaleByDefault = it)) }
                        if (matches("Billing name of Parties")) SettingsSwitchRow("Billing name of Parties", txn.billingNameOfParties) { updTxn(txn.copy(billingNameOfParties = it)) }
                        if (matches("PO Details of customer")) SettingsSwitchRow("PO Details (of customer)", txn.poDetailsOfCustomer) { updTxn(txn.copy(poDetailsOfCustomer = it)) }
                        if (matches("Add Time On Transactions")) SettingsSwitchRow("Add Time On Transactions", txn.addTimeOnTransactions) { updTxn(txn.copy(addTimeOnTransactions = it)) }

                        SettingsSectionHeader("Items Table")
                        if (matches("Allow Inclusive Exclusive tax on Rate")) SettingsSwitchRow("Allow Inclusive/Exclusive tax on Rate (Price/unit)", txn.allowInclusiveTaxToggle) { updTxn(txn.copy(allowInclusiveTaxToggle = it)) }
                        if (matches("Display Purchase Price")) SettingsSwitchRow("Display Purchase Price", txn.displayPurchasePrice) { updTxn(txn.copy(displayPurchasePrice = it)) }
                        if (matches("Show Last 5 Sale Price of Items")) SettingsSwitchRow("Show Last 5 Sale Price of Items", txn.showLast5SalePrices) { updTxn(txn.copy(showLast5SalePrices = it)) }
                        if (matches("Free Item quantity")) SettingsSwitchRow("Free Item quantity", txn.freeItemQty) { updTxn(txn.copy(freeItemQty = it)) }
                        if (matches("Count")) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(txn.countLabel.ifBlank { "Count" }, fontSize = 15.sp, color = TextDark, modifier = Modifier.weight(1f))
                                IconButton(onClick = { showCountLabelDialog = true }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Rename Count", tint = TextMuted, modifier = Modifier.size(19.dp))
                                }
                                Switch(checked = txn.enableCountColumn, onCheckedChange = { updTxn(txn.copy(enableCountColumn = it)) })
                            }
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                        }
                        if (matches("Barcode scanning for items")) SettingsSwitchRow("Barcode scanning for items", txn.barcodeScanning) { updTxn(txn.copy(barcodeScanning = it)) }

                        SettingsSectionHeader("Taxes, Discount & Total")
                        if (matches("Transaction wise Tax")) SettingsSwitchRow("Transaction wise Tax", txn.transactionWiseTax) { updTxn(txn.copy(transactionWiseTax = it)) }
                        if (matches("Transaction wise Discount")) SettingsSwitchRow("Transaction wise Discount", txn.transactionWiseDiscount) { updTxn(txn.copy(transactionWiseDiscount = it)) }
                        if (matches("Round Off Transaction amount")) {
                            SettingsSwitchRow("Round Off Transaction amount", txn.roundOffEnabled) { updTxn(txn.copy(roundOffEnabled = it)) }
                            if (txn.roundOffEnabled) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().background(Color(0xFFF8FAFC)).padding(horizontal = 18.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CompactInlineDropdown(txn.roundOffMethod, listOf("Nearest", "Upward", "Downward"), Modifier.weight(1f)) { updTxn(txn.copy(roundOffMethod = it)) }
                                    Text("To", fontSize = 14.sp, color = TextMuted)
                                    CompactInlineDropdown(txn.roundOffTo.toString(), listOf("1", "10", "50", "100"), Modifier.weight(0.75f)) { updTxn(txn.copy(roundOffTo = it.toIntOrNull() ?: 1)) }
                                }
                                HorizontalDivider(color = Color(0xFFE5E7EB))
                            }
                        }

                        SettingsSectionHeader("More Transaction Features")
                        if (matches("Share Transaction as")) SettingsDropdownRow("Share Transaction as", txn.shareTxnAs, listOf("Share as PDF", "Share as Text Summary", "Ask Every Time")) { updTxn(txn.copy(shareTxnAs = it)) }
                        if (matches("Passcode for edit delete")) {
                            SettingsSwitchRow("Passcode for edit/delete", txn.passcodeForEditDelete) { on ->
                                if (on && !pinEnabled) {
                                    Toast.makeText(context, "Pehle 4-digit PIN set karein", Toast.LENGTH_SHORT).show()
                                    onPinSettings()
                                }
                                updTxn(txn.copy(passcodeForEditDelete = on))
                            }
                        }
                        if (matches("Discount during Payment")) SettingsSwitchRow("Discount during Payment", txn.discountDuringPayment) { updTxn(txn.copy(discountDuringPayment = it)) }
                        if (matches("Link Payments to Invoices")) SettingsSwitchRow("Link Payments to Invoices", txn.linkPaymentsToInvoices) { updTxn(txn.copy(linkPaymentsToInvoices = it)) }
                        if (matches("Due Dates and Payment terms")) SettingsNavRow("Due Dates and Payment terms", if (txn.defaultPaymentTermsDays > 0) "Default: ${txn.defaultPaymentTermsDays} days" else "None") { showPayTermsDialog = true }
                        if (matches("Enable Invoice Preview")) SettingsSwitchRow("Enable Invoice Preview", txn.enableInvoicePreview) { updTxn(txn.copy(enableInvoicePreview = it)) }
                        if (matches("Terms & Conditions")) SettingsSwitchRow("Terms & Conditions", txn.termsAndConditionsEnabled) { updTxn(txn.copy(termsAndConditionsEnabled = it)) }
                        if (matches("Set Terms & Conditions")) SettingsNavRow("Set Terms & Conditions", txn.termsText.lines().firstOrNull().orEmpty().take(34)) { showTermsDialog = true }
                        if (matches("Additional Fields")) SettingsNavRow("Additional Fields", if (txn.additionalFieldsEnabled) "${txn.additionalField1Label}, ${txn.additionalField2Label}" else "OFF") { showAddFieldsDialog = true }
                        if (matches("Transportation Details")) SettingsSwitchRow("Transportation Details", txn.transportationDetailsEnabled) { updTxn(txn.copy(transportationDetailsEnabled = it)) }
                        if (matches("Additional Charges")) SettingsNavRow("Additional Charges", if (txn.additionalChargesEnabled) txn.additionalChargeLabel else "OFF") { showAddChargeDialog = true }
                        if (matches("Show Profit while making Sale Invoice")) SettingsSwitchRow("Show Profit while making Sale Invoice", txn.showProfitWhileMakingSale) { updTxn(txn.copy(showProfitWhileMakingSale = it)) }

                        SettingsSectionHeader("GST")
                        if (matches("Reverse Charge")) SettingsSwitchRow("Reverse Charge", txn.reverseCharge) { updTxn(txn.copy(reverseCharge = it)) }
                        if (matches("State of Supply")) SettingsSwitchRow("State of Supply", txn.stateOfSupplyEnabled) { updTxn(txn.copy(stateOfSupplyEnabled = it)) }
                        if (matches("E-Way Bill No.")) SettingsSwitchRow("E-Way Bill No.", txn.ewayBillNoEnabled) { updTxn(txn.copy(ewayBillNoEnabled = it)) }

                        if (firms.isNotEmpty()) {
                            SettingsSectionHeader("Transaction Prefixes")
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                var firmExp by remember { mutableStateOf(false) }
                                val selFirmName = firms.find { it.id == prefixFirmId }?.name ?: firms.first().name
                                ExposedDropdownMenuBox(expanded = firmExp, onExpandedChange = { firmExp = !firmExp }) {
                                    OutlinedTextField(
                                        value = selFirmName,
                                        onValueChange = {},
                                        readOnly = true,
                                        label = { Text("Firm") },
                                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = firmExp) },
                                        modifier = Modifier.menuAnchor().fillMaxWidth()
                                    )
                                    ExposedDropdownMenu(expanded = firmExp, onDismissRequest = { firmExp = false }) {
                                        firms.forEach { f ->
                                            DropdownMenuItem(text = { Text(f.name) }, onClick = { prefixFirmId = f.id; firmExp = false })
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = prefixes.saleInvoice, onValueChange = { updPfx(prefixes.copy(saleInvoice = it)) }, label = { Text("Sale invoices") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = prefixes.creditNote, onValueChange = { updPfx(prefixes.copy(creditNote = it)) }, label = { Text("Credit Note") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = prefixes.saleOrder, onValueChange = { updPfx(prefixes.copy(saleOrder = it)) }, label = { Text("Sale Order") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = prefixes.purchaseOrder, onValueChange = { updPfx(prefixes.copy(purchaseOrder = it)) }, label = { Text("Purchase Order") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = prefixes.estimate, onValueChange = { updPfx(prefixes.copy(estimate = it)) }, label = { Text("Estimate") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = prefixes.deliveryChallan, onValueChange = { updPfx(prefixes.copy(deliveryChallan = it)) }, label = { Text("Delivery Challan") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = prefixes.paymentIn, onValueChange = { updPfx(prefixes.copy(paymentIn = it)) }, label = { Text("Payment-In") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = prefixes.saleFa, onValueChange = { updPfx(prefixes.copy(saleFa = it)) }, label = { Text("Sale FA") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(value = prefixes.proformaInvoice, onValueChange = { updPfx(prefixes.copy(proformaInvoice = it)) }, label = { Text("Proforma Inv") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                    OutlinedTextField(value = prefixes.purchase, onValueChange = { updPfx(prefixes.copy(purchase = it)) }, label = { Text("Purchase Bill") }, placeholder = { Text("None") }, singleLine = true, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    "invoice_print" -> {
                        var printerTab by remember { mutableStateOf(prn.defaultPrinter) }
                        // Regular | Thermal segmented toggle
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, primaryTone, RoundedCornerShape(10.dp))
                        ) {
                            listOf("Regular", "Thermal").forEach { tab ->
                                val active = printerTab == tab
                                Box(
                                    modifier = Modifier.weight(1f).background(if (active) primaryTone else Color.White).clickable { printerTab = tab }.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(tab, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, color = if (active) Color.White else primaryTone)
                                }
                            }
                        }

                        if (printerTab == "Regular") {
                            SettingsSwitchRow("Make Regular Printer Default", prn.defaultPrinter == "Regular") {
                                updPrn(prn.copy(defaultPrinter = if (it) "Regular" else "Thermal"))
                            }

                            SettingsSectionHeader("Themes")
                            if (matches("Change Theme and Colors Invoice Theme B&W")) SettingsNavRow("Invoice Theme (Print-Ready B&W)", "${prn.template} • Pure-Black Monochrome") { showThemeColorDialog = true }
                            if (matches("Alternate Invoice Language")) SettingsDropdownRow("Alternate Invoice Language", prn.alternateLanguage, listOf("None", "Hindi")) { updPrn(prn.copy(alternateLanguage = it)) }
                            if (matches("Print text size")) SettingsDropdownRow("Print text size", prn.printTextSize, listOf("Small", "Normal", "Large", "Extra Large")) { updPrn(prn.copy(printTextSize = it)) }
                            if (matches("Page size")) SettingsDropdownRow("Page size", prn.pageSize, listOf("A4", "A5", "Letter")) { updPrn(prn.copy(pageSize = it)) }
                            if (matches("Orientation")) SettingsDropdownRow("Orientation", prn.orientation, listOf("Portrait", "Landscape")) { updPrn(prn.copy(orientation = it)) }

                            SettingsSectionHeader("Print Company Info/Header", trailingEdit = onFirmSettings)
                            if (matches("Print repeat header in all pages")) SettingsSwitchRow("Print repeat header in all pages", prn.repeatHeaderAllPages) { updPrn(prn.copy(repeatHeaderAllPages = it)) }
                            if (matches("Print Company Name")) SettingsSwitchRow("Print Company Name", prn.printCompanyName) { updPrn(prn.copy(printCompanyName = it)) }
                            if (matches("Company Name Text Size")) SettingsDropdownRow("Company Name Text Size", prn.companyNameTextSize, listOf("Small", "Normal", "Large", "Extra Large")) { updPrn(prn.copy(companyNameTextSize = it)) }
                            if (matches("Company logo")) SettingsSwitchRow("Company logo", prn.printCompanyLogo) { updPrn(prn.copy(printCompanyLogo = it)) }
                            if (matches("Address")) SettingsSwitchRow("Address", prn.printAddress) { updPrn(prn.copy(printAddress = it)) }
                            if (matches("Email")) SettingsSwitchRow("Email", prn.printEmail) { updPrn(prn.copy(printEmail = it)) }
                            if (matches("Phone number")) SettingsSwitchRow("Phone number", prn.printPhone) { updPrn(prn.copy(printPhone = it)) }
                            if (matches("GSTIN on Sale")) SettingsSwitchRow("GSTIN on Sale", prn.printGstinOnSale) { updPrn(prn.copy(printGstinOnSale = it)) }
                            if (matches("Print Bill of Supply for non tax invoices")) SettingsSwitchRow("Print Bill of Supply for non tax invoices", prn.printBillOfSupplyForNonTax) { updPrn(prn.copy(printBillOfSupplyForNonTax = it)) }
                            if (matches("Extra spaces on top of PDF")) SettingsStepperRow("Extra spaces on top of PDF", prn.extraTopSpace, 0, 10) { updPrn(prn.copy(extraTopSpace = it)) }
                            if (matches("Print Original Duplicate")) SettingsSwitchRow("Print Original/Duplicate", prn.printOriginalDuplicate) { updPrn(prn.copy(printOriginalDuplicate = it)) }
                            if (matches("Default no. of copies")) SettingsNavRow("Default no. of copies", prn.defaultCopies) { showDefaultCopiesDialog = true }
                            if (matches("Change Transaction Names")) SettingsNavRow("Change Transaction Names", prn.titleSale) { showTxnNamesDialog = true }

                            SettingsSectionHeader("Totals & Taxes")
                            if (matches("Expand table to print on whole page")) SettingsSwitchRow("Expand table to print on whole page", prn.expandTableFullPage) { updPrn(prn.copy(expandTableFullPage = it)) }
                            if (matches("Item Table Customization")) SettingsNavRow("Item Table Customization", "Toggle HSN, Unit, GST, Free Qty, Batch") { showTableColsDialog = true }
                            if (matches("Total Item Quantity")) SettingsSwitchRow("Total Item Quantity", prn.showTotalItemQty) { updPrn(prn.copy(showTotalItemQty = it)) }
                            if (matches("Amount with Decimal")) SettingsSwitchRow("Amount with Decimal (eg 0.00)", prn.amountWithDecimal) { updPrn(prn.copy(amountWithDecimal = it)) }
                            if (matches("Received amount")) SettingsSwitchRow("Received amount", prn.showReceivedAmount) { updPrn(prn.copy(showReceivedAmount = it)) }
                            if (matches("Balance amount")) SettingsSwitchRow("Balance amount", prn.showBalanceAmount) { updPrn(prn.copy(showBalanceAmount = it)) }
                            if (matches("Print Current Balance of Party")) SettingsSwitchRow("Print Current Balance of Party", prn.showPartyCurrentBalance) { updPrn(prn.copy(showPartyCurrentBalance = it)) }
                            if (matches("Tax details")) SettingsSwitchRow("Tax details", prn.showTaxDetails) { updPrn(prn.copy(showTaxDetails = it)) }
                            if (matches("Amount Grouping")) SettingsSwitchRow("Amount Grouping", prn.amountGrouping) { updPrn(prn.copy(amountGrouping = it)) }
                            if (matches("Amount in words format")) SettingsDropdownRow("Amount in words format", prn.amountInWordsFormat, listOf("Indian", "International")) { updPrn(prn.copy(amountInWordsFormat = it)) }
                            if (matches("You Saved")) SettingsSwitchRow("You Saved", prn.showYouSaved) { updPrn(prn.copy(showYouSaved = it)) }

                            SettingsSectionHeader("Footer")
                            if (matches("Print description")) SettingsSwitchRow("Print description", prn.printDescription) { updPrn(prn.copy(printDescription = it)) }
                            if (matches("Terms & Conditions")) SettingsSwitchRow("Terms & Conditions", prn.printTermsAndConditions) { updPrn(prn.copy(printTermsAndConditions = it)) }
                            if (matches("Set Terms & Conditions")) SettingsNavRow("Set Terms & Conditions", txn.termsText.lines().firstOrNull().orEmpty().take(34)) { showTermsDialog = true }
                            if (matches("Print Received by details")) SettingsSwitchRow("Print Received by details", prn.printReceivedBy) { updPrn(prn.copy(printReceivedBy = it)) }
                            if (matches("Print Delivered by details")) SettingsSwitchRow("Print Delivered by details", prn.printDeliveredBy) { updPrn(prn.copy(printDeliveredBy = it)) }
                            if (matches("Print Signature Text")) SettingsSwitchRow("Print Signature Text", prn.printSignatureText) { updPrn(prn.copy(printSignatureText = it)) }
                            if (matches("Set Custom Signature Text")) SettingsNavRow("Set Custom Signature Text", prn.customSignatureText) { showSignTextDialog = true }
                            if (matches("Payment mode")) SettingsSwitchRow("Payment mode", prn.printPaymentMode) { updPrn(prn.copy(printPaymentMode = it)) }
                            if (matches("Print Acknowledgement")) SettingsSwitchRow("Print Acknowledgement", prn.printAcknowledgement) { updPrn(prn.copy(printAcknowledgement = it)) }
                            if (matches("Print Page Numbers")) SettingsSwitchRow("Print Page Numbers", prn.printPageNumbers) { updPrn(prn.copy(printPageNumbers = it)) }
                            if (matches("Show Bank & Signature by Default")) SettingsSwitchRow("Show Bank & Signature by Default", prn.includeBankAndSign) { updPrn(prn.copy(includeBankAndSign = it)) }
                            if (matches("Auto-Fit 1 A4 Page")) SettingsSwitchRow("Auto-Fit Full A4 Page (All Formats)", prn.fitSinglePage) { updPrn(prn.copy(fitSinglePage = it)) }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text("Invoice App Branding Footer", fontSize = 14.5.sp, color = TextDark)
                                    Text("Abhi OFF hai — Play Store launch par enable hoga", fontSize = 11.sp, color = TextMuted)
                                }
                                Surface(color = Color(0xFFDCFCE7), shape = RoundedCornerShape(6.dp)) {
                                    Text("OFF", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = SuccessGreen, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                                }
                            }
                        } else {
                            SettingsSwitchRow("Make Thermal Printer Default", prn.defaultPrinter == "Thermal") {
                                updPrn(prn.copy(defaultPrinter = if (it) "Thermal" else "Regular"))
                            }
                            SettingsSectionHeader("Thermal Receipt Settings")
                            SettingsDropdownRow("Paper Width", prn.thermalPaperWidth, listOf("80mm", "58mm")) { updPrn(prn.copy(thermalPaperWidth = it)) }
                            SettingsDropdownRow("Text Size", prn.thermalTextSize, listOf("Normal", "Large")) { updPrn(prn.copy(thermalTextSize = it)) }
                            SettingsSwitchRow("Print Company Logo", prn.thermalPrintLogo) { updPrn(prn.copy(thermalPrintLogo = it)) }
                            SettingsSwitchRow("Print Address", prn.thermalPrintAddress) { updPrn(prn.copy(thermalPrintAddress = it)) }
                            SettingsSwitchRow("Print Phone Number", prn.thermalPrintPhone) { updPrn(prn.copy(thermalPrintPhone = it)) }
                            SettingsSwitchRow("Print GSTIN", prn.thermalPrintGstin) { updPrn(prn.copy(thermalPrintGstin = it)) }
                            SettingsSwitchRow("Print Bank Details", prn.thermalPrintBank) { updPrn(prn.copy(thermalPrintBank = it)) }
                            SettingsSwitchRow("Print Signature", prn.thermalPrintSign) { updPrn(prn.copy(thermalPrintSign = it)) }
                            SettingsSwitchRow("Print Terms & Conditions", prn.thermalPrintTerms) { updPrn(prn.copy(thermalPrintTerms = it)) }
                            SettingsNavRow("Receipt Footer Greeting", prn.thermalFooterText) { showThermalFooterDialog = true }
                        }
                    }

                    "taxes_gst" -> {
                        if (matches("Tax List GST Slab")) {
                            val slabsLabel = taxGst.taxSlabs.joinToString(", ") {
                                AccountingEngine.formatGstPct(it)
                            }
                            SettingsNavRow("Tax List", slabsLabel) { showTaxListDialog = true }
                        }
                        if (matches("Bulk Update Tax Slab")) {
                            SettingsNavRow("Bulk Update Tax Slab", "Sabhi items ka GST % ek saath update karein", onBulkTaxUpdate)
                        }
                        if (matches("GST")) SettingsSwitchRow("GST", taxGst.gstEnabled) { updTax(taxGst.copy(gstEnabled = it)) }
                        if (matches("HSN SAC Code")) SettingsSwitchRow("HSN/SAC Code", taxGst.hsnSacEnabled) { updTax(taxGst.copy(hsnSacEnabled = it)) }
                        if (matches("Reverse Charge")) SettingsSwitchRow("Reverse Charge", txn.reverseCharge) { updTxn(txn.copy(reverseCharge = it)) }
                        if (matches("State of Supply")) SettingsSwitchRow("State of Supply", txn.stateOfSupplyEnabled) { updTxn(txn.copy(stateOfSupplyEnabled = it)) }
                        if (matches("E-Way Bill No.")) SettingsSwitchRow("E-Way Bill No.", txn.ewayBillNoEnabled) { updTxn(txn.copy(ewayBillNoEnabled = it)) }
                        if (matches("Composite Scheme")) SettingsSwitchRow("Composite Scheme", taxGst.compositeScheme) { updTax(taxGst.copy(compositeScheme = it)) }
                        if (matches("Enable TCS")) {
                            SettingsSwitchRow("Enable TCS", taxGst.tcsEnabled) { updTax(taxGst.copy(tcsEnabled = it)) }
                            if (taxGst.tcsEnabled) {
                                SettingsNavRow("Default TCS Rate", "${taxGst.tcsDefaultPct}% (tap to edit)") { showTcsTdsDialog = "TCS" }
                            }
                        }
                        if (matches("Enable TDS")) {
                            SettingsSwitchRow("Enable TDS", taxGst.tdsEnabled) { updTax(taxGst.copy(tdsEnabled = it)) }
                            if (taxGst.tdsEnabled) {
                                SettingsNavRow("Default TDS Rate", "${taxGst.tdsDefaultPct}% (tap to edit)") { showTcsTdsDialog = "TDS" }
                            }
                        }
                    }

                    "party" -> {
                        if (matches("GSTIN Number")) SettingsSwitchRow("GSTIN Number", ptyCfg.gstinEnabled) { updPty(ptyCfg.copy(gstinEnabled = it)) }
                        if (matches("Party Grouping")) SettingsSwitchRow("Party Grouping", ptyCfg.partyGroupingEnabled) { updPty(ptyCfg.copy(partyGroupingEnabled = it)) }
                        if (matches("Party Additional Fields")) {
                            val activeLabels = listOfNotNull(
                                if (ptyCfg.field1Enabled) ptyCfg.field1Label else null,
                                if (ptyCfg.field2Enabled) ptyCfg.field2Label else null,
                                if (ptyCfg.field3Enabled) ptyCfg.field3Label else null,
                                if (ptyCfg.dateFieldEnabled) ptyCfg.dateFieldLabel else null
                            ).joinToString(", ").ifBlank { "None" }
                            SettingsNavRow("Party Additional Fields", activeLabels) { showPartyAddFieldsDialog = true }
                        }
                        if (matches("Party Shipping Address")) SettingsSwitchRow("Party Shipping Address", ptyCfg.shippingAddressEnabled) { updPty(ptyCfg.copy(shippingAddressEnabled = it)) }
                        if (matches("Loyalty Points")) {
                            SettingsSwitchRow("Loyalty Points", ptyCfg.loyaltyPointsEnabled) { updPty(ptyCfg.copy(loyaltyPointsEnabled = it)) }
                            if (ptyCfg.loyaltyPointsEnabled) {
                                SettingsNavRow("Loyalty Earn Rate", "${ptyCfg.loyaltyPointsPer100} pts per ₹100 Sale (tap to edit)") { showLoyaltyRateDialog = true }
                            }
                        }
                    }

                    "item" -> {
                        if (matches("Enable Item")) SettingsSwitchRow("Enable Item", itmCfg.enableItem) { updItm(itmCfg.copy(enableItem = it)) }
                        if (matches("Item Type")) {
                            SettingsDropdownRow("Item Type", itmCfg.itemType, listOf("Products and Services", "Products Only", "Services Only")) {
                                updItm(itmCfg.copy(itemType = it))
                            }
                        }
                        if (matches("Barcode scanning for items")) SettingsSwitchRow("Barcode scanning for items", txn.barcodeScanning) { updTxn(txn.copy(barcodeScanning = it)) }
                        if (matches("Stock maintenance")) SettingsSwitchRow("Stock maintenance", itmCfg.stockMaintenance) { updItm(itmCfg.copy(stockMaintenance = it)) }
                        if (matches("Manufacturing")) SettingsSwitchRow("Manufacturing", itmCfg.manufacturingEnabled) { updItm(itmCfg.copy(manufacturingEnabled = it)) }
                        if (matches("Item Units")) SettingsSwitchRow("Item Units", itmCfg.itemUnitsEnabled) { updItm(itmCfg.copy(itemUnitsEnabled = it)) }
                        if (matches("Default Unit")) {
                            SettingsSwitchRow("Default Unit", itmCfg.defaultUnitEnabled) { updItm(itmCfg.copy(defaultUnitEnabled = it)) }
                            if (itmCfg.defaultUnitEnabled) {
                                SettingsDropdownRow("Select Default Unit", itmCfg.defaultUnit, COMMON_UNITS) { updItm(itmCfg.copy(defaultUnit = it)) }
                            }
                        }
                        if (matches("Item Category")) SettingsSwitchRow("Item Category", itmCfg.itemCategoryEnabled) { updItm(itmCfg.copy(itemCategoryEnabled = it)) }
                        if (matches("Party wise item rate")) SettingsSwitchRow("Party wise item rate", itmCfg.partyWiseItemRate) { updItm(itmCfg.copy(partyWiseItemRate = it)) }
                        if (matches("Wholesale Price")) SettingsSwitchRow("Wholesale Price", itmCfg.wholesalePriceEnabled) { updItm(itmCfg.copy(wholesalePriceEnabled = it)) }
                        if (matches("Quantity Decimal places")) SettingsStepperRow("Quantity (Upto Decimal places)", itmCfg.qtyDecimalPlaces, 0, 4) { updItm(itmCfg.copy(qtyDecimalPlaces = it)) }
                        if (matches("Item wise tax")) SettingsSwitchRow("Item wise tax", itmCfg.itemWiseTax) { updItm(itmCfg.copy(itemWiseTax = it)) }
                        if (matches("Calculate Tax based on MRP")) SettingsSwitchRow("Calculate Tax based on MRP", itmCfg.calculateTaxOnMrp) { updItm(itmCfg.copy(calculateTaxOnMrp = it)) }
                        if (matches("Item wise discount")) SettingsSwitchRow("Item wise discount", itmCfg.itemWiseDiscount) { updItm(itmCfg.copy(itemWiseDiscount = it)) }
                        if (matches("Update Sale Price from TXN")) SettingsSwitchRow("Update Sale Price from TXN", itmCfg.updateSalePriceFromTxn) { updItm(itmCfg.copy(updateSalePriceFromTxn = it)) }
                        if (matches("Additional Item Fields")) {
                            val activeExtras = listOfNotNull(
                                if (itmCfg.showMrpField) "MRP" else null,
                                if (itmCfg.showBatchField) "Batch/Mfg" else null,
                                if (itmCfg.showPackingField) "Packing" else null
                            ).joinToString(", ").ifBlank { "None" }
                            SettingsNavRow("Additional Item Fields", activeExtras) { showAddItemFieldsDialog = true }
                        }
                        if (matches("Item Custom Fields")) {
                            SettingsNavRow(
                                "Item Custom Fields",
                                if (itmCfg.customFieldsEnabled) "${itmCfg.customField1Label}, ${itmCfg.customField2Label}" else "OFF"
                            ) { showItemCustomFieldsDialog = true }
                        }
                        if (matches("Description")) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(itmCfg.descriptionLabel.ifBlank { "Description" }, fontSize = 15.sp, color = Color(0xFF111827), modifier = Modifier.weight(1f))
                                IconButton(onClick = { showDescLabelDialog = true }) {
                                    Icon(Icons.Default.Edit, contentDescription = "Rename Description", tint = TextMuted, modifier = Modifier.size(19.dp))
                                }
                                Switch(checked = itmCfg.descriptionEnabled, onCheckedChange = { updItm(itmCfg.copy(descriptionEnabled = it)) })
                            }
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                        }

                        SettingsSectionHeader("GST")
                        if (matches("HSN SAC Code")) SettingsSwitchRow("HSN/SAC Code", taxGst.hsnSacEnabled) { updTax(taxGst.copy(hsnSacEnabled = it)) }
                    }

                    else -> {
                        Box(modifier = Modifier.padding(14.dp)) {
                            SettingsComingSoonCard(selectedEntry.title)
                        }
                    }
                }
            }
        }
    }

    // ---------- SUB-DIALOGS ----------

    if (showTermsDialog) {
        var tDraft by remember { mutableStateOf(txn.termsText) }
        AlertDialog(
            onDismissRequest = { showTermsDialog = false },
            title = { Text("Set Terms & Conditions", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = tDraft, onValueChange = { tDraft = it }, label = { Text("Terms (printed on invoices)") }, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { Button(onClick = { updTxn(txn.copy(termsText = tDraft.trim())); showTermsDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showTermsDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddFieldsDialog) {
        var en by remember { mutableStateOf(txn.additionalFieldsEnabled) }
        var l1 by remember { mutableStateOf(txn.additionalField1Label) }
        var l2 by remember { mutableStateOf(txn.additionalField2Label) }
        AlertDialog(
            onDismissRequest = { showAddFieldsDialog = false },
            title = { Text("Additional Invoice Fields", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = en, onCheckedChange = { en = it }); Text("Enable Additional Fields") }
                    OutlinedTextField(value = l1, onValueChange = { l1 = it }, label = { Text("Field 1 Name") }, singleLine = true)
                    OutlinedTextField(value = l2, onValueChange = { l2 = it }, label = { Text("Field 2 Name") }, singleLine = true)
                }
            },
            confirmButton = { Button(onClick = { updTxn(txn.copy(additionalFieldsEnabled = en, additionalField1Label = l1.trim().ifBlank { "Field 1" }, additionalField2Label = l2.trim().ifBlank { "Field 2" })); showAddFieldsDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showAddFieldsDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAddChargeDialog) {
        var en by remember { mutableStateOf(txn.additionalChargesEnabled) }
        var lbl by remember { mutableStateOf(txn.additionalChargeLabel) }
        AlertDialog(
            onDismissRequest = { showAddChargeDialog = false },
            title = { Text("Additional Charges", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = en, onCheckedChange = { en = it }); Text("Show Charge Field on Bills") }
                    OutlinedTextField(value = lbl, onValueChange = { lbl = it }, label = { Text("Label (e.g. Packing / Freight)") }, singleLine = true)
                }
            },
            confirmButton = { Button(onClick = { updTxn(txn.copy(additionalChargesEnabled = en, additionalChargeLabel = lbl.trim().ifBlank { "Packing / Freight" })); showAddChargeDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showAddChargeDialog = false }) { Text("Cancel") } }
        )
    }

    if (showCountLabelDialog) {
        var cLbl by remember { mutableStateOf(txn.countLabel) }
        AlertDialog(
            onDismissRequest = { showCountLabelDialog = false },
            title = { Text("Rename Count Field", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = cLbl, onValueChange = { cLbl = it }, label = { Text("Custom Name (e.g. Rolls, Bundles)") }, singleLine = true) },
            confirmButton = { Button(onClick = { updTxn(txn.copy(countLabel = cLbl.trim().ifBlank { "Count" })); showCountLabelDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showCountLabelDialog = false }) { Text("Cancel") } }
        )
    }

    if (showPayTermsDialog) {
        var daysStr by remember { mutableStateOf(txn.defaultPaymentTermsDays.toString()) }
        AlertDialog(
            onDismissRequest = { showPayTermsDialog = false },
            title = { Text("Default Payment Terms", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = daysStr, onValueChange = { daysStr = it.filter { ch -> ch.isDigit() } }, label = { Text("Default Due Days (0 = None)") }, singleLine = true) },
            confirmButton = { Button(onClick = { updTxn(txn.copy(defaultPaymentTermsDays = daysStr.toIntOrNull() ?: 0)); showPayTermsDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showPayTermsDialog = false }) { Text("Cancel") } }
        )
    }

    if (showThemeColorDialog) {
        AlertDialog(
            onDismissRequest = { showThemeColorDialog = false },
            title = { Text("Invoice Theme (Print-Ready B&W)", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Boxed" to "Bordered GST Tax Invoice (B&W)",
                        "Traditional" to "Shree Ganeshay Namah Royal Traditional (B&W)",
                        "Tally" to "Tally Grid Tax Invoice (B&W)",
                        "Classic" to "Classic Modern Invoice (B&W)",
                        "Compact" to "Compact Invoice (B&W)"
                    ).forEach { (k, desc) ->
                        val sel = prn.template == k
                        Surface(
                            color = if (sel) BrandBlueLight else BgLight,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().clickable { updPrn(prn.copy(template = k)) }
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = sel, onClick = { updPrn(prn.copy(template = k)) })
                                Column {
                                    Text(k, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                    Text(desc, fontSize = 11.sp, color = TextMuted)
                                }
                            }
                        }
                    }
                    if (prn.template == "Traditional") {
                        var tradHdrDraft by remember(prn.traditionalHeaderText) { mutableStateOf(prn.traditionalHeaderText) }
                        OutlinedTextField(
                            value = tradHdrDraft,
                            onValueChange = {
                                tradHdrDraft = it
                                updPrn(prn.copy(traditionalHeaderText = it))
                            },
                            label = { Text("Top Invocation Header") },
                            placeholder = { Text("|| श्री गणेशाय नमः ||") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { updPrn(prn.copy(showTraditionalSymbols = !prn.showTraditionalSymbols)) }
                        ) {
                            Checkbox(
                                checked = prn.showTraditionalSymbols,
                                onCheckedChange = { updPrn(prn.copy(showTraditionalSymbols = it)) }
                            )
                            Text("Show Om & Swastika Emblems", fontSize = 12.sp, color = TextDark)
                        }
                    }
                    Surface(
                        color = SurfaceTonal,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Sabhi invoice formats crisp pure-black B&W print styling use karte hain taaki laser/inkjet print sharp aaye. Theme option layout & borders badalta hai.",
                            fontSize = 11.5.sp,
                            color = TextMuted,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThemeColorDialog = false }) { Text("Done") } }
        )
    }

    if (showDefaultCopiesDialog) {
        AlertDialog(
            onDismissRequest = { showDefaultCopiesDialog = false },
            title = { Text("Default No. of Copies (1 Multi-Page PDF)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    COPY_OPTIONS.forEach { cp ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { updPrn(prn.copy(defaultCopies = cp)); showDefaultCopiesDialog = false }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = prn.defaultCopies == cp, onClick = { updPrn(prn.copy(defaultCopies = cp)); showDefaultCopiesDialog = false })
                            Text(cp, fontSize = 13.5.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDefaultCopiesDialog = false }) { Text("Close") } }
        )
    }

    if (showTxnNamesDialog) {
        var sSale by remember { mutableStateOf(prn.titleSale) }
        var sPur by remember { mutableStateOf(prn.titlePurchase) }
        var sEst by remember { mutableStateOf(prn.titleEstimate) }
        var sPro by remember { mutableStateOf(prn.titleProforma) }
        var sDc by remember { mutableStateOf(prn.titleDeliveryChallan) }
        var sCn by remember { mutableStateOf(prn.titleCreditNote) }
        var sDn by remember { mutableStateOf(prn.titleDebitNote) }
        AlertDialog(
            onDismissRequest = { showTxnNamesDialog = false },
            title = { Text("Change Transaction Names", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = sSale, onValueChange = { sSale = it }, label = { Text("Sale Invoice Title") }, singleLine = true)
                    OutlinedTextField(value = sPur, onValueChange = { sPur = it }, label = { Text("Purchase Title") }, singleLine = true)
                    OutlinedTextField(value = sEst, onValueChange = { sEst = it }, label = { Text("Estimate Title") }, singleLine = true)
                    OutlinedTextField(value = sPro, onValueChange = { sPro = it }, label = { Text("Proforma Title") }, singleLine = true)
                    OutlinedTextField(value = sDc, onValueChange = { sDc = it }, label = { Text("Delivery Challan Title") }, singleLine = true)
                    OutlinedTextField(value = sCn, onValueChange = { sCn = it }, label = { Text("Credit Note Title") }, singleLine = true)
                    OutlinedTextField(value = sDn, onValueChange = { sDn = it }, label = { Text("Debit Note Title") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    updPrn(prn.copy(titleSale = sSale.trim(), titlePurchase = sPur.trim(), titleEstimate = sEst.trim(), titleProforma = sPro.trim(), titleDeliveryChallan = sDc.trim(), titleCreditNote = sCn.trim(), titleDebitNote = sDn.trim()))
                    showTxnNamesDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showTxnNamesDialog = false }) { Text("Cancel") } }
        )
    }

    if (showTableColsDialog) {
        AlertDialog(
            onDismissRequest = { showTableColsDialog = false },
            title = { Text("Item Table Customization", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SettingsSwitchRow("Show HSN / SAC", prn.showColHsn) { updPrn(prn.copy(showColHsn = it)) }
                    SettingsSwitchRow("Show Unit", prn.showColUnit) { updPrn(prn.copy(showColUnit = it)) }
                    SettingsSwitchRow("Show GST %", prn.showColGst) { updPrn(prn.copy(showColGst = it)) }
                    SettingsSwitchRow("Show Discount", prn.showColDiscount) { updPrn(prn.copy(showColDiscount = it)) }
                    SettingsSwitchRow("Show Free Quantity", prn.showColFreeQty) { updPrn(prn.copy(showColFreeQty = it)) }
                    SettingsSwitchRow("Show ${txn.countLabel.ifBlank { "Count" }}", prn.showColCount) { updPrn(prn.copy(showColCount = it)) }
                    SettingsSwitchRow("Show Description / Sizes", prn.showColItemDesc) { updPrn(prn.copy(showColItemDesc = it)) }
                    SettingsSwitchRow("Show Batch / Mfg Date", prn.showColBatchMfg) { updPrn(prn.copy(showColBatchMfg = it)) }
                }
            },
            confirmButton = { TextButton(onClick = { showTableColsDialog = false }) { Text("Done") } }
        )
    }

    if (showSignTextDialog) {
        var sDraft by remember { mutableStateOf(prn.customSignatureText) }
        AlertDialog(
            onDismissRequest = { showSignTextDialog = false },
            title = { Text("Custom Signature Text", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = sDraft, onValueChange = { sDraft = it }, label = { Text("Signature Caption") }, singleLine = true) },
            confirmButton = { Button(onClick = { updPrn(prn.copy(customSignatureText = sDraft.trim().ifBlank { "Authorized Signatory" })); showSignTextDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showSignTextDialog = false }) { Text("Cancel") } }
        )
    }

    if (showThermalFooterDialog) {
        var fDraft by remember { mutableStateOf(prn.thermalFooterText) }
        AlertDialog(
            onDismissRequest = { showThermalFooterDialog = false },
            title = { Text("Thermal Footer Text", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = fDraft, onValueChange = { fDraft = it }, label = { Text("Greeting Text") }, singleLine = true) },
            confirmButton = { Button(onClick = { updPrn(prn.copy(thermalFooterText = fDraft.trim().ifBlank { "Thank You! Visit Again" })); showThermalFooterDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showThermalFooterDialog = false }) { Text("Cancel") } }
        )
    }

    if (showTaxListDialog) {
        var newSlabText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTaxListDialog = false },
            title = { Text("GST Tax Slabs List", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Custom GST % add ya remove karein:", fontSize = 12.sp, color = TextMuted)
                    taxGst.taxSlabs.forEach { slab ->
                        val sLbl = "GST@${AccountingEngine.formatGstPct(slab)}"
                        Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(sLbl, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp, color = TextDark)
                                if (taxGst.taxSlabs.size > 1) {
                                    IconButton(modifier = Modifier.size(40.dp), onClick = {
                                        updTax(taxGst.copy(taxSlabs = taxGst.taxSlabs.filterNot { it == slab }))
                                    }) { Icon(Icons.Default.Delete, contentDescription = "Remove", tint = SaleRed, modifier = Modifier.size(18.dp)) }
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newSlabText,
                            onValueChange = { newSlabText = it },
                            label = { Text("Add Rate %") },
                            placeholder = { Text("e.g. 1.5, 3, 7.5, 40") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = {
                            val raw = AccountingEngine.parseFiniteDoubleOrNull(newSlabText)
                            val v = raw?.let { AccountingEngine.round2(it) }
                            when {
                                v == null || v !in 0.0..100.0 -> Toast.makeText(context, "0 se 100 ke beech valid GST % dalein", Toast.LENGTH_SHORT).show()
                                taxGst.taxSlabs.any { kotlin.math.abs(it - v) < 0.005 } -> Toast.makeText(context, "${AccountingEngine.formatGstPct(v)} pehle se list me hai", Toast.LENGTH_SHORT).show()
                                else -> {
                                    updTax(taxGst.copy(taxSlabs = (taxGst.taxSlabs + v).distinct().sorted()))
                                    newSlabText = ""
                                    Toast.makeText(context, "GST@${AccountingEngine.formatGstPct(v)} added!", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }) { Text("+ Add") }
                    }
                    TextButton(
                        onClick = {
                            updTax(taxGst.copy(taxSlabs = listOf(0.0, 5.0, 12.0, 18.0, 28.0)))
                            Toast.makeText(context, "Default slabs restored", Toast.LENGTH_SHORT).show()
                        },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("Reset Default Slabs (0, 5, 12, 18, 28%)", fontSize = 11.5.sp, color = TextMuted)
                    }
                    OutlinedButton(onClick = { showTaxListDialog = false; onBulkTaxUpdate() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Bulk Update Items GST %", fontWeight = FontWeight.Bold, color = BrandBlue)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTaxListDialog = false }) { Text("Done") } }
        )
    }

    showTcsTdsDialog?.let { kind ->
        val isTcs = kind == "TCS"
        var rateStr by remember(kind) { mutableStateOf((if (isTcs) taxGst.tcsDefaultPct else taxGst.tdsDefaultPct).toString()) }
        AlertDialog(
            onDismissRequest = { showTcsTdsDialog = null },
            title = { Text("Default $kind Rate (%)", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = rateStr,
                    onValueChange = { rateStr = it },
                    label = { Text("$kind % (e.g. 0.1 or 1 or 2)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val v = (AccountingEngine.parseFiniteDoubleOrNull(rateStr) ?: 0.0).coerceIn(0.0, 50.0)
                    updTax(if (isTcs) taxGst.copy(tcsDefaultPct = v) else taxGst.copy(tdsDefaultPct = v))
                    showTcsTdsDialog = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showTcsTdsDialog = null }) { Text("Cancel") } }
        )
    }

    if (showAddItemFieldsDialog) {
        AlertDialog(
            onDismissRequest = { showAddItemFieldsDialog = false },
            title = { Text("Additional Item Fields", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    SettingsSwitchRow("MRP Field", itmCfg.showMrpField) { updItm(itmCfg.copy(showMrpField = it)) }
                    SettingsSwitchRow("Batch No. / Mfg. Date", itmCfg.showBatchField) { updItm(itmCfg.copy(showBatchField = it)) }
                    SettingsSwitchRow("Packing Label", itmCfg.showPackingField) { updItm(itmCfg.copy(showPackingField = it)) }
                }
            },
            confirmButton = { TextButton(onClick = { showAddItemFieldsDialog = false }) { Text("Done") } }
        )
    }

    if (showItemCustomFieldsDialog) {
        var en by remember { mutableStateOf(itmCfg.customFieldsEnabled) }
        var l1 by remember { mutableStateOf(itmCfg.customField1Label) }
        var l2 by remember { mutableStateOf(itmCfg.customField2Label) }
        AlertDialog(
            onDismissRequest = { showItemCustomFieldsDialog = false },
            title = { Text("Item Custom Fields", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(checked = en, onCheckedChange = { en = it }); Text("Enable Custom Fields on Items") }
                    OutlinedTextField(value = l1, onValueChange = { l1 = it }, label = { Text("Custom Field 1 Name") }, singleLine = true)
                    OutlinedTextField(value = l2, onValueChange = { l2 = it }, label = { Text("Custom Field 2 Name") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    updItm(itmCfg.copy(customFieldsEnabled = en, customField1Label = l1.trim().ifBlank { "Brand" }, customField2Label = l2.trim().ifBlank { "Material" }))
                    showItemCustomFieldsDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showItemCustomFieldsDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDescLabelDialog) {
        var dLbl by remember { mutableStateOf(itmCfg.descriptionLabel) }
        AlertDialog(
            onDismissRequest = { showDescLabelDialog = false },
            title = { Text("Rename Description Field", fontWeight = FontWeight.Bold) },
            text = { OutlinedTextField(value = dLbl, onValueChange = { dLbl = it }, label = { Text("Custom Name (e.g. Specifications)") }, singleLine = true) },
            confirmButton = { Button(onClick = { updItm(itmCfg.copy(descriptionLabel = dLbl.trim().ifBlank { "Description" })); showDescLabelDialog = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showDescLabelDialog = false }) { Text("Cancel") } }
        )
    }

    if (showPartyAddFieldsDialog) {
        var f1En by remember { mutableStateOf(ptyCfg.field1Enabled) }
        var f1Lbl by remember { mutableStateOf(ptyCfg.field1Label) }
        var f1Prn by remember { mutableStateOf(ptyCfg.field1ShowInPrint) }
        var f2En by remember { mutableStateOf(ptyCfg.field2Enabled) }
        var f2Lbl by remember { mutableStateOf(ptyCfg.field2Label) }
        var f2Prn by remember { mutableStateOf(ptyCfg.field2ShowInPrint) }
        var f3En by remember { mutableStateOf(ptyCfg.field3Enabled) }
        var f3Lbl by remember { mutableStateOf(ptyCfg.field3Label) }
        var f3Prn by remember { mutableStateOf(ptyCfg.field3ShowInPrint) }
        var dtEn by remember { mutableStateOf(ptyCfg.dateFieldEnabled) }
        var dtLbl by remember { mutableStateOf(ptyCfg.dateFieldLabel) }
        var dtPrn by remember { mutableStateOf(ptyCfg.dateFieldShowInPrint) }

        AlertDialog(
            onDismissRequest = { showPartyAddFieldsDialog = false },
            title = { Text("Party Additional Fields", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { f1En = !f1En }) {
                        Checkbox(checked = f1En, onCheckedChange = { f1En = it })
                        Text("Additional Field 1", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    if (f1En) {
                        OutlinedTextField(value = f1Lbl, onValueChange = { f1Lbl = it }, label = { Text("Field Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show in print", fontSize = 13.sp, color = TextMuted)
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = f1Prn, onCheckedChange = { f1Prn = it })
                        }
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { f2En = !f2En }) {
                        Checkbox(checked = f2En, onCheckedChange = { f2En = it })
                        Text("Additional Field 2", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    if (f2En) {
                        OutlinedTextField(value = f2Lbl, onValueChange = { f2Lbl = it }, label = { Text("Field Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show in print", fontSize = 13.sp, color = TextMuted)
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = f2Prn, onCheckedChange = { f2Prn = it })
                        }
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { f3En = !f3En }) {
                        Checkbox(checked = f3En, onCheckedChange = { f3En = it })
                        Text("Additional Field 3", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    if (f3En) {
                        OutlinedTextField(value = f3Lbl, onValueChange = { f3Lbl = it }, label = { Text("Field Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show in print", fontSize = 13.sp, color = TextMuted)
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = f3Prn, onCheckedChange = { f3Prn = it })
                        }
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { dtEn = !dtEn }) {
                        Checkbox(checked = dtEn, onCheckedChange = { dtEn = it })
                        Text("Date Field", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                    if (dtEn) {
                        OutlinedTextField(value = dtLbl, onValueChange = { dtLbl = it }, label = { Text("Field Name*") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show in print", fontSize = 13.sp, color = TextMuted)
                            Spacer(Modifier.width(8.dp))
                            Switch(checked = dtPrn, onCheckedChange = { dtPrn = it })
                        }
                    }
                }
            },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = BrandBlue), onClick = {
                    updPty(
                        ptyCfg.copy(
                            field1Enabled = f1En, field1Label = f1Lbl.trim().ifBlank { "Aadhaar Number" }, field1ShowInPrint = f1Prn,
                            field2Enabled = f2En, field2Label = f2Lbl.trim().ifBlank { "PAN Number" }, field2ShowInPrint = f2Prn,
                            field3Enabled = f3En, field3Label = f3Lbl.trim().ifBlank { "Additional Field 3" }, field3ShowInPrint = f3Prn,
                            dateFieldEnabled = dtEn, dateFieldLabel = dtLbl.trim().ifBlank { "Date Field" }, dateFieldShowInPrint = dtPrn
                        )
                    )
                    showPartyAddFieldsDialog = false
                }) { Text("SAVE") }
            },
            dismissButton = { TextButton(onClick = { showPartyAddFieldsDialog = false }) { Text("CANCEL") } }
        )
    }

    if (showLoyaltyRateDialog) {
        var rText by remember { mutableStateOf(ptyCfg.loyaltyPointsPer100.toString()) }
        AlertDialog(
            onDismissRequest = { showLoyaltyRateDialog = false },
            title = { Text("Loyalty Points Earn Rate", fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(
                        value = rText,
                        onValueChange = { rText = it },
                        label = { Text("Points per ₹100 Sale") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    updPty(ptyCfg.copy(loyaltyPointsPer100 = (AccountingEngine.parseFiniteDoubleOrNull(rText) ?: 1.0).coerceIn(0.0, 100.0)))
                    showLoyaltyRateDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showLoyaltyRateDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SettingsSectionHeader(title: String, trailingEdit: (() -> Unit)? = null) {
    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    Row(
        modifier = Modifier.fillMaxWidth().background(primarySoft.copy(alpha = 0.55f)).padding(horizontal = 18.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title.uppercase(Locale.US), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp, color = primaryTone)
        if (trailingEdit != null) {
            Icon(Icons.Default.Edit, contentDescription = "Edit Firm", tint = primaryTone, modifier = Modifier.size(18.dp).clickable { trailingEdit() })
        }
    }
}

@Composable
private fun SettingsSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 15.sp, color = Color(0xFF111827), modifier = Modifier.weight(1f).padding(end = 10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
    HorizontalDivider(color = Color(0xFFF1F5F9))
}

@Composable
private fun SettingsNavRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(label, fontSize = 15.sp, color = Color(0xFF111827))
            if (value.isNotBlank()) Text(value, fontSize = 11.5.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color(0xFF64748B), modifier = Modifier.size(20.dp))
    }
    HorizontalDivider(color = Color(0xFFF1F5F9))
}

@Composable
private fun SettingsDropdownRow(label: String, current: String, options: List<String>, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 15.sp, color = Color(0xFF111827), modifier = Modifier.weight(1f).padding(end = 8.dp))
        Box {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(current, fontSize = 14.sp, color = Color(0xFF475569), fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = Color(0xFF64748B), modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { opt ->
                    DropdownMenuItem(text = { Text(opt, fontWeight = if (opt == current) FontWeight.Bold else FontWeight.Normal) }, onClick = { expanded = false; onSelect(opt) })
                }
            }
        }
    }
    HorizontalDivider(color = Color(0xFFF1F5F9))
}

@Composable
private fun CompactInlineDropdown(current: String, options: List<String>, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    var exp by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(SurfaceTonal).clickable { exp = true }.border(1.dp, BorderSubtle, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(current, fontSize = 13.5.sp, color = TextDark)
            Icon(Icons.Default.ArrowDropDown, null, tint = TextMuted, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = exp, onDismissRequest = { exp = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { exp = false; onSelect(o) }) }
        }
    }
}

@Composable
private fun SettingsStepperRow(label: String, value: Int, minVal: Int, maxVal: Int, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 15.sp, color = Color(0xFF111827), modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                color = SurfaceTonal,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).clickable { if (value > minVal) onChange(value - 1) }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease", tint = TextDark, modifier = Modifier.size(18.dp))
                }
            }
            Text(value.toString(), fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = TextDark, modifier = Modifier.width(26.dp), textAlign = TextAlign.Center)
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).clickable { if (value < maxVal) onChange(value + 1) }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, contentDescription = "Increase", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
    HorizontalDivider(color = Color(0xFFF1F5F9))
}

@Composable
private fun SettingsComingSoonCard(sectionTitle: String) {
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.Info, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(20.dp))
            Text("$sectionTitle ke andar ke baaki options aapke agle update me add kar diye jayenge.", fontSize = 12.5.sp, color = TextMuted, lineHeight = 17.sp)
        }
    }
}

@Composable
fun SettingsHubDialog(
    pinEnabled: Boolean,
    onFirmSettings: () -> Unit,
    onPinSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = BgLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().clickable { onFirmSettings() }) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Business, null, tint = BrandBlue)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Firm Settings & Logo/Sign", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("Edit, Delete Firm, Logo, Signature, Bank, UPI", fontSize = 11.sp, color = TextMuted)
                        }
                    }
                }
                Surface(color = BgLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().clickable { onPinSettings() }) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Lock, null, tint = if (pinEnabled) SuccessGreen else TextMuted)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("App Lock (4-Digit PIN)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(if (pinEnabled) "PIN Lock ON" else "PIN Lock OFF", fontSize = 11.sp, color = if (pinEnabled) SuccessGreen else TextMuted)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}


@Composable
fun RecycleBinDialog(
    firmId: Long,
    onRestore: (TrashEntry, onFinished: () -> Unit) -> Unit,
    onPermanentDelete: (TrashEntry) -> Unit,
    onEmptyAll: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var entries by remember(firmId) { mutableStateOf(AppPrefs.getTrashEntries(context, firmId)) }
    var busyEntryKey by remember { mutableStateOf<String?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recycle Bin (${entries.size})", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (entries.isNotEmpty()) {
                    TextButton(onClick = { confirmEmpty = true }) {
                        Text("Empty", color = SaleRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        text = {
            if (entries.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
                    Text("Recycle Bin khali hai.\nDelete ki gayi entries yahan restore ke liye save hongi.", fontSize = 13.sp, color = TextMuted, textAlign = TextAlign.Center)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(entries, key = { "${it.kind}_${it.id}" }) { entry ->
                        Surface(
                            color = BgLight,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(entry.title, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${entry.kind} • ${entry.subtitle}", fontSize = 11.sp, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("Deleted: ${entry.deletedAt}", fontSize = 10.sp, color = TextMuted)
                                    }
                                    if (entry.amount != 0.0) {
                                        Text("₹ %.2f".format(entry.amount), fontWeight = FontWeight.Bold, fontSize = 13.sp, color = BrandBlue)
                                    }
                                }
                                val entryKey = "${entry.kind}_${entry.id}"
                                val isBusy = busyEntryKey == entryKey
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(
                                        enabled = busyEntryKey == null,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        onClick = {
                                            busyEntryKey = entryKey
                                            onRestore(entry) {
                                                entries = AppPrefs.getTrashEntries(context, firmId)
                                                busyEntryKey = null
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.Restore, null, tint = if (isBusy) TextMuted else SuccessGreen, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (isBusy) "Restoring..." else "Restore", color = if (isBusy) TextMuted else SuccessGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                    TextButton(
                                        enabled = busyEntryKey == null,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        onClick = {
                                            onPermanentDelete(entry)
                                            entries = AppPrefs.getTrashEntries(context, firmId)
                                        }
                                    ) {
                                        Icon(Icons.Default.DeleteForever, null, tint = SaleRed, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Delete Forever", color = SaleRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("Empty Recycle Bin?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("Saari ${entries.size} deleted entries permanently hat jayengi. Ye undo nahi hoga.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        confirmEmpty = false
                        onEmptyAll()
                        entries = emptyList()
                    }
                ) { Text("Empty All") }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalculatorDialog(onDismiss: () -> Unit) {
    var display by remember { mutableStateOf("0") }
    var storedVal by remember { mutableStateOf<Double?>(null) }
    var pendingOp by remember { mutableStateOf<String?>(null) }
    var clearNext by remember { mutableStateOf(false) }

    fun fmt(v: Double): String {
        if (!v.isFinite()) return "0"
        val s = if (v % 1.0 == 0.0) "%.0f".format(v) else "%.2f".format(v)
        return s.take(14)
    }

    fun compute(a: Double, b: Double, op: String): Double = when (op) {
        "+" -> a + b
        "-" -> a - b
        "×" -> a * b
        "÷" -> if (b != 0.0) a / b else 0.0
        else -> b
    }

    fun pressDigit(d: String) {
        if (clearNext || display == "0") {
            display = if (d == ".") "0." else d
            clearNext = false
        } else if (d != "." || !display.contains(".")) {
            display += d
        }
    }

    fun pressOp(op: String) {
        val cur = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0
        val sv = storedVal
        val po = pendingOp
        if (sv != null && po != null && !clearNext) {
            val res = compute(sv, cur, po)
            storedVal = res
            display = fmt(res)
        } else {
            storedVal = cur
        }
        pendingOp = op
        clearNext = true
    }

    val primaryTone = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GST & Quick Calculator", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = primarySoft.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp), horizontalAlignment = Alignment.End) {
                        val svDisp = storedVal
                        val poDisp = pendingOp
                        if (poDisp != null && svDisp != null) {
                            Text("${fmt(svDisp)} $poDisp", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, color = TextMuted)
                        }
                        Text(display, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, color = primaryTone, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 12, 18).forEach { gst ->
                        AssistChip(onClick = {
                            val v = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0
                            display = fmt(v * (1.0 + gst / 100.0)); clearNext = true
                        }, label = { Text("+$gst%", fontSize = 11.sp) })
                    }
                    AssistChip(onClick = {
                        val v = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0
                        display = fmt(v / 1.05); clearNext = true
                    }, label = { Text("-5%", fontSize = 11.sp) })
                    AssistChip(onClick = {
                        val v = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0
                        display = fmt(v / 1.18); clearNext = true
                    }, label = { Text("-18%", fontSize = 11.sp) })
                }
                val keys = listOf(
                    listOf("C", "⌫", "%", "÷"),
                    listOf("7", "8", "9", "×"),
                    listOf("4", "5", "6", "-"),
                    listOf("1", "2", "3", "+"),
                    listOf("0", ".", "00", "=")
                )
                keys.forEach { row ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { k ->
                            Button(
                                onClick = {
                                    when (k) {
                                        "C" -> { display = "0"; storedVal = null; pendingOp = null; clearNext = false }
                                        "⌫" -> display = if (display.length > 1) display.dropLast(1) else "0"
                                        "%" -> { val v = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0; display = fmt(v / 100.0); clearNext = true }
                                        "+", "-", "×", "÷" -> pressOp(k)
                                        "=" -> {
                                            val cur = AccountingEngine.parseFiniteDoubleOrNull(display) ?: 0.0
                                            val svEq = storedVal
                                            val poEq = pendingOp
                                            if (svEq != null && poEq != null) {
                                                display = fmt(compute(svEq, cur, poEq))
                                                storedVal = null; pendingOp = null; clearNext = true
                                            }
                                        }
                                        else -> pressDigit(k)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = when (k) {
                                        "C" -> SaleRedLight
                                        "+", "-", "×", "÷", "=" -> primaryTone
                                        else -> SurfaceTonal
                                    },
                                    contentColor = when (k) {
                                        "C" -> SaleRed
                                        "+", "-", "×", "÷", "=" -> Color.White
                                        else -> TextDark
                                    }
                                ),
                                border = if (k in listOf("+", "-", "×", "÷", "=")) null else BorderStroke(0.8.dp, if (k == "C") SaleRed.copy(alpha = 0.25f) else BorderSubtle),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) { Text(k, fontWeight = FontWeight.Bold, fontSize = 15.5.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun VerifyDataDialog(
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    banks: List<BankEntity>,
    loans: List<LoanEntity> = emptyList(),
    assets: List<AssetEntity> = emptyList(),
    productions: List<ProductionEntity> = emptyList(),
    onOpenItem: ((ItemEntity) -> Unit)? = null,
    onAutoFix: (defaultBankName: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val audit = remember(parties, items, txns, banks, loans, assets, productions) {
        AccountingEngine.auditFirm(parties, items, txns, banks, loans, assets, productions)
    }
    var assignBankName by remember { mutableStateOf(banks.firstOrNull()?.name ?: "") }
    LaunchedEffect(banks) {
        if (banks.none { it.name.equals(assignBankName, ignoreCase = true) }) {
            assignBankName = banks.firstOrNull()?.name.orEmpty()
        }
    }
    val fixableCount = audit.variantMismatchCount + audit.badPaymentRowCount +
        (if (assignBankName.isNotBlank()) audit.unassignedBankCount + audit.orphanedBankCount else 0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Verify & Reconcile Accounts", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ReportRow("Total Assets", "₹ %.2f".format(audit.totalAssets), BrandBlue)
                ReportRow("Total Liabilities", "₹ %.2f".format(audit.totalLiab), WarningOrange)
                ReportRow("Owner Equity", "₹ %.2f".format(audit.equity), if (audit.equity >= 0) SuccessGreen else SaleRed)
                ReportRow("Net Profit (Excl. GST)", "₹ %.2f".format(audit.netProfit), if (audit.netProfit >= 0) SuccessGreen else SaleRed)
                ReportRow("Trial Balance Diff*", "₹ %.2f".format(audit.trialDiffAbs), BrandBlue)
                if (audit.tcsPayable > 0.01 || audit.tcsReceivable > 0.01) {
                    ReportRow("TCS Pay / Recv", "₹%.0f / ₹%.0f".format(audit.tcsPayable, audit.tcsReceivable), BrandBlue)
                }
                if (audit.tdsPayable > 0.01 || audit.tdsReceivable > 0.01) {
                    ReportRow("TDS Pay / Recv", "₹%.0f / ₹%.0f".format(audit.tdsPayable, audit.tdsReceivable), WarningOrange)
                }
                if (kotlin.math.abs(audit.paymentDiscountNet) > 0.01) {
                    ReportRow("Pay Discount Net", "₹ %.2f".format(audit.paymentDiscountNet), if (audit.paymentDiscountNet >= 0) SuccessGreen else WarningOrange)
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                ReportRow("Negative Stock Items", "${audit.negativeStockCount}", if (audit.negativeStockCount > 0) SaleRed else SuccessGreen)
                if (audit.negativeStockItems.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)) {
                        audit.negativeStockItems.forEach { itm ->
                            Surface(
                                color = SaleRed.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth().let { m -> if (onOpenItem != null) m.clickable { onOpenItem(itm) } else m }
                            ) {
                                Text(
                                    "• ${itm.name}: ${"%.2f".format(Locale.US, itm.stock)} ${itm.unit}${if (onOpenItem != null) "  (tap to open)" else ""}",
                                    fontSize = 10.5.sp,
                                    color = SaleRed,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 14.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
                ReportRow("Size Total Mismatches", "${audit.variantMismatchCount}", if (audit.variantMismatchCount > 0) WarningOrange else SuccessGreen)
                if (audit.variantMismatchItems.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)) {
                        audit.variantMismatchItems.forEach { (itm, totalStk, varSum) ->
                            val diff = AccountingEngine.round2(totalStk - varSum)
                            val diffStr = if (diff >= 0) "+$diff" else "$diff"
                            Surface(
                                color = WarningOrange.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.fillMaxWidth().let { m -> if (onOpenItem != null) m.clickable { onOpenItem(itm) } else m }
                            ) {
                                Text(
                                    "• ${itm.name}\n  Total: ${"%.2f".format(Locale.US, totalStk)} | Sizes Sum: ${"%.2f".format(Locale.US, varSum)} (Diff: $diffStr)",
                                    fontSize = 10.5.sp,
                                    color = TextDark,
                                    lineHeight = 14.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
                if (audit.negativeVariantItems.isNotEmpty() && audit.negativeStockItems.isEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(start = 4.dp, bottom = 2.dp)) {
                        Text("Negative Size Variants (info):", fontSize = 10.5.sp, color = WarningOrange, fontWeight = FontWeight.Bold)
                        audit.negativeVariantItems.forEach { (itm, negList) ->
                            Text(
                                "• ${itm.name} (${negList.joinToString(", ")})",
                                fontSize = 10.sp,
                                color = TextMuted,
                                lineHeight = 13.sp,
                                modifier = Modifier.let { m -> if (onOpenItem != null) m.clickable { onOpenItem(itm) } else m }
                            )
                        }
                    }
                }
                ReportRow("Unassigned Bank/UPI", "${audit.unassignedBankCount}", if (audit.unassignedBankCount > 0) WarningOrange else SuccessGreen)
                ReportRow("Deleted-Bank Refs", "${audit.orphanedBankCount}", if (audit.orphanedBankCount > 0) WarningOrange else SuccessGreen)
                ReportRow("Payment Row Drift", "${audit.badPaymentRowCount}", if (audit.badPaymentRowCount > 0) WarningOrange else SuccessGreen)
                ReportRow("Duplicate Invoice Nos", "${audit.duplicateInvNoCount}", if (audit.duplicateInvNoCount > 0) WarningOrange else SuccessGreen)
                ReportRow("GST / Round-Off Drift", "${audit.gstRoundOffMismatchCount}", if (audit.gstRoundOffMismatchCount > 0) WarningOrange else SuccessGreen)

                if ((audit.unassignedBankCount > 0 || audit.orphanedBankCount > 0) && banks.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Assign unassigned / deleted-bank entries to:", fontSize = 11.sp, color = TextMuted, fontWeight = FontWeight.Bold)
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        banks.forEach { b ->
                            FilterChip(
                                selected = assignBankName == b.name,
                                onClick = { assignBankName = b.name },
                                label = { Text(b.name, fontSize = 11.sp) }
                            )
                        }
                    }
                }
                if (fixableCount > 0) {
                    if (audit.variantMismatchCount > 0) {
                        Text(
                            "Note: Auto-Fix dabane se pehle mismatch items tap karke check karein — Auto-Fix 'In Stock' ko 'Sizes Sum' ke barabar kar dega.",
                            fontSize = 10.sp,
                            color = WarningOrange,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 13.5.sp
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = { onAutoFix(assignBankName.ifBlank { null }) },
                        colors = ButtonDefaults.buttonColors(containerColor = SuccessGreen),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Auto-Fix $fixableCount Issues") }
                } else {
                    Text("Sabhi accounts, GST, stock totals aur payments synced hain.", fontSize = 11.5.sp, color = SuccessGreen, fontWeight = FontWeight.SemiBold)
                }
                Text("*Trial Balance Diff opening capital / prior-period entries ko dikhata hai.", fontSize = 10.sp, color = TextMuted)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
fun BulkTaxUpdateDialog(
    items: List<ItemEntity>,
    onApply: (Double) -> Unit,
    onDismiss: () -> Unit
) {
    val bCtx = LocalContext.current
    val slabs = remember { AppPrefs.getTaxGstSettings(bCtx).taxSlabs }
    var selectedGst by remember { mutableStateOf(slabs.firstOrNull { it == 5.0 } ?: slabs.firstOrNull() ?: 5.0) }
    var customGstText by remember { mutableStateOf("") }
    var saveCustomToList by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bulk Update Tax Slab", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sabhi ${items.size} items ka GST % ek saath update karein:", fontSize = 12.sp, color = TextMuted)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    slabs.forEach { s ->
                        FilterChip(
                            selected = customGstText.isBlank() && selectedGst == s,
                            onClick = { selectedGst = s; customGstText = "" },
                            label = { Text(AccountingEngine.formatGstPct(s)) }
                        )
                    }
                }
                OutlinedTextField(
                    value = customGstText,
                    onValueChange = { customGstText = it },
                    label = { Text("Ya Manual Custom GST %") },
                    placeholder = { Text("e.g. 1.5, 3, 7.5, 40") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                if (customGstText.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { saveCustomToList = !saveCustomToList }) {
                        Checkbox(checked = saveCustomToList, onCheckedChange = { saveCustomToList = it })
                        Text("Tax List me bhi save karein", fontSize = 11.5.sp, color = TextDark)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    val finalGst = if (customGstText.isNotBlank()) {
                        val parsed = AccountingEngine.parseFiniteDoubleOrNull(customGstText)?.let { AccountingEngine.round2(it) }
                        if (parsed == null || parsed !in 0.0..100.0) {
                            Toast.makeText(bCtx, "0 se 100 ke beech valid GST % dalein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (saveCustomToList) AppPrefs.addTaxSlab(bCtx, parsed)
                        parsed
                    } else selectedGst
                    onApply(finalGst)
                }
            ) { Text("Update All (${items.size})") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun parseFyStartYear(label: String): Int? {
    val m = Regex("(\\d{2,4})\\s*[-/]\\s*(\\d{2,4})").find(label) ?: return null
    val y1 = m.groupValues[1].toIntOrNull() ?: return null
    return if (y1 < 100) 2000 + y1 else y1
}

private fun formatFyLabelFromStartYear(startYr: Int): String {
    val y1 = startYr % 100
    val y2 = (startYr + 1) % 100
    return "FY%02d-%02d".format(Locale.US, y1, y2)
}

private fun suggestClosingFyLabel(txns: List<TxnEntity>): String {
    val cal = Calendar.getInstance()
    val curYr = cal.get(Calendar.YEAR)
    val curFyStart = if (cal.get(Calendar.MONTH) >= Calendar.APRIL) curYr else curYr - 1
    if (txns.isEmpty()) return formatFyLabelFromStartYear(curFyStart)
    // Count how many txns fall in each Indian FY (Apr 1 - Mar 31) and pick dominant year
    val fyCounts = mutableMapOf<Int, Int>()
    txns.forEach { t ->
        val parts = t.date.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull()
        val m = parts.getOrNull(1)?.toIntOrNull()
        if (y != null && m != null) {
            val fyS = if (m >= 4) y else y - 1
            fyCounts[fyS] = (fyCounts[fyS] ?: 0) + 1
        }
    }
    val dominant = fyCounts.maxByOrNull { it.value }?.key ?: curFyStart
    return formatFyLabelFromStartYear(dominant)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloseFinancialYearDialog(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity> = emptyList(),
    onConfirmCloseFy: (
        closingFyLabel: String,
        nextFyLabel: String,
        newFyStartDate: String,
        keepArchiveCopy: Boolean,
        clearProductions: Boolean,
        clearSettledCheques: Boolean,
        autoLockClosedFy: Boolean,
        preservePendingDocs: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val cal = remember { Calendar.getInstance() }
    val curFyStart = if (cal.get(Calendar.MONTH) >= Calendar.APRIL) cal.get(Calendar.YEAR) else cal.get(Calendar.YEAR) - 1
    val fyPresets = remember(curFyStart) {
        listOf(
            formatFyLabelFromStartYear(curFyStart - 1),
            formatFyLabelFromStartYear(curFyStart),
            formatFyLabelFromStartYear(curFyStart + 1)
        )
    }

    var closingFy by remember(firm.id, txns.size) { mutableStateOf(suggestClosingFyLabel(txns)) }
    var keepArchiveCopy by remember { mutableStateOf(false) }
    var clearProductions by remember { mutableStateOf(true) }
    var clearSettledCheques by remember { mutableStateOf(true) }
    var autoLockClosedFy by remember { mutableStateOf(true) }
    var preservePendingDocs by remember { mutableStateOf(true) }
    var showConfirmStep by remember { mutableStateOf(false) }
    val pendingPreservableCount = remember(txns) {
        txns.count {
            it.type in AccountingEngine.NON_POSTING_TYPES ||
                (it.type == "Delivery Challan" && it.paidAmt <= 0.005)
        }
    }
    val paidChallanCount = remember(txns) {
        txns.count { it.type == "Delivery Challan" && it.paidAmt > 0.005 }
    }

    val startYrParsed = parseFyStartYear(closingFy)
    val nextFyLabel = if (startYrParsed != null) formatFyLabelFromStartYear(startYrParsed + 1) else "New FY"
    val newFyStartDate = if (startYrParsed != null) "${startYrParsed + 1}-04-01" else {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }
    val filePreview = NativeExportUtils.sanitizeFyFileName(firm.name, closingFy)

    val pnlFy = remember(items, txns, productions) { AccountingEngine.computePnLSummary("", "", items, txns, productions) }
    val totalSales = pnlFy.netSalesTaxable
    val totalPurch = pnlFy.netPurchTaxable
    val totalExp = pnlFy.operatingExpenses + pnlFy.loanInterestExpense
    val bankNamesLower = remember(banks) { banks.map { it.name.trim().lowercase() }.toSet() }
    val unassignedBankNet = remember(txns, bankNamesLower) { txns.sumOf { AccountingEngine.unassignedBankImpactOf(it, bankNamesLower) } }
    val cashBal = calcTotalCashBalance(txns)
    val bankBal = calcTotalBanksLiveBalance(banks, txns) + unassignedBankNet
    val recvTotal = parties.filter { it.bal > 0 }.sumOf { it.bal }
    val payTotal = parties.filter { it.bal < 0 }.sumOf { kotlin.math.abs(it.bal) }
    val stockVal = items.sumOf { it.stock * (if (it.purchRate > 0) it.purchRate else it.saleRate) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Close Financial Year", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(firm.name.uppercase(), fontWeight = FontWeight.Bold, color = BrandBlue, fontSize = 13.5.sp)

                Text("Closing Financial Year", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    fyPresets.forEach { preset ->
                        FilterChip(
                            selected = closingFy.equals(preset, ignoreCase = true),
                            onClick = { closingFy = preset },
                            label = { Text(preset, fontSize = 11.5.sp) }
                        )
                    }
                }
                OutlinedTextField(
                    value = closingFy,
                    onValueChange = { closingFy = it },
                    label = { Text("Closing FY Label (e.g. FY25-26)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(color = Color(0xFFDCFCE7), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Auto Backup File:", fontSize = 10.5.sp, color = SuccessGreen, fontWeight = FontWeight.Bold)
                        Text("Downloads/SalabAccounting/$filePreview", fontSize = 11.5.sp, color = TextDark, fontWeight = FontWeight.SemiBold)
                        Text("New FY: $nextFyLabel  (Starts ${formatDisplayDateSlash(newFyStartDate)})", fontSize = 11.sp, color = BrandBlue, fontWeight = FontWeight.Bold)
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                ReportRow("Net Sales (Excl. GST)", "₹ %.0f".format(totalSales), SuccessGreen)
                ReportRow("Net Purchases (Excl. GST)", "₹ %.0f".format(totalPurch), TextDark)
                ReportRow("Expenses + Loan Int.", "₹ %.0f".format(totalExp), WarningOrange)
                ReportRow("Cash B/F (Auto)", "₹ %.2f".format(cashBal), if (cashBal >= 0) SuccessGreen else SaleRed)
                ReportRow("Banks B/F (${banks.size})", "₹ %.2f".format(bankBal), BrandBlue)
                ReportRow("Recv / Pay B/F", "₹%.0f / ₹%.0f".format(recvTotal, payTotal), TextDark)
                ReportRow("Stock Value B/F", "₹ %.0f".format(stockVal), BrandBlue)
                ReportRow("Bills to Clear", "${if (preservePendingDocs) (txns.size - pendingPreservableCount).coerceAtLeast(0) else txns.size}", SaleRed)
                if (pendingPreservableCount > 0) {
                    ReportRow("Pending Docs Kept", "$pendingPreservableCount", if (preservePendingDocs) SuccessGreen else TextMuted)
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { keepArchiveCopy = !keepArchiveCopy }) {
                    Checkbox(checked = keepArchiveCopy, onCheckedChange = { keepArchiveCopy = it })
                    Text("App me purane FY ki Archive firm copy bhi rakhein", fontSize = 11.5.sp, color = TextDark)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { clearProductions = !clearProductions }) {
                    Checkbox(checked = clearProductions, onCheckedChange = { clearProductions = it })
                    Text("Purane BOM production logs clear karein (stock safe)", fontSize = 11.5.sp, color = TextDark)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { clearSettledCheques = !clearSettledCheques }) {
                    Checkbox(checked = clearSettledCheques, onCheckedChange = { clearSettledCheques = it })
                    Text("Cleared/Bounced cheques hatayein (Pending safe)", fontSize = 11.5.sp, color = TextDark)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { autoLockClosedFy = !autoLockClosedFy }) {
                    Checkbox(checked = autoLockClosedFy, onCheckedChange = { autoLockClosedFy = it })
                    Text("Closed FY end date ko lock rakhein (backdated guard)", fontSize = 11.5.sp, color = TextDark)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { preservePendingDocs = !preservePendingDocs }) {
                    Checkbox(checked = preservePendingDocs, onCheckedChange = { preservePendingDocs = it })
                    Text("Pending Quotes, Orders & Unpaid Challans safe rakhein", fontSize = 11.5.sp, color = TextDark)
                }
                if (preservePendingDocs && paidChallanCount > 0) {
                    Text(
                        "Note: $paidChallanCount advance-paid Delivery Challan(s) Cash/Bank double-count rokne ke liye clear honge (backup me safe).",
                        fontSize = 10.5.sp,
                        color = WarningOrange
                    )
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    if (closingFy.isNotBlank()) showConfirmStep = true
                }
            ) { Text("Backup & Start $nextFyLabel", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (showConfirmStep) {
        AlertDialog(
            onDismissRequest = { showConfirmStep = false },
            title = { Text("Confirm Close $closingFy?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("1. Pehle \"$filePreview\" backup automatically save hoga (fail hone par koi data nahi hatega).")
                    Text("2. Party balances, Stock, Sizes, Bank balances, Cash, BOMs, Loans aur Assets naye year $nextFyLabel me carry forward rahenge.")
                    Text("3. Purane ${if (preservePendingDocs) (txns.size - pendingPreservableCount).coerceAtLeast(0) else txns.size} bills clear hokar Invoice No. #1 se naya FY chalu hoga${if (preservePendingDocs && pendingPreservableCount > 0) " ($pendingPreservableCount pending docs safe rahenge)" else ""}.")
                    if (keepArchiveCopy) {
                        Text("4. Purane year ka read-only clone \"${firm.name} (${closingFy.trim()} Archive)\" app me bhi rahega.", color = BrandBlue, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        showConfirmStep = false
                        onConfirmCloseFy(
                            closingFy.trim(),
                            nextFyLabel,
                            newFyStartDate,
                            keepArchiveCopy,
                            clearProductions,
                            clearSettledCheques,
                            autoLockClosedFy,
                            preservePendingDocs
                        )
                    }
                ) { Text("Yes, Close & Start New FY") }
            },
            dismissButton = { TextButton(onClick = { showConfirmStep = false }) { Text("Back") } }
        )
    }
}


@Composable
fun DateLockSettingsDialog(
    firm: FirmEntity,
    currentLockDate: String,
    onSaveLockDate: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var lockText by remember(currentLockDate) { mutableStateOf(currentLockDate) }
    var pendingSave by remember { mutableStateOf<String?>(null) }

    val cal = remember { Calendar.getInstance() }
    val curYr = cal.get(Calendar.YEAR)
    val yesterdayIso = remember {
        val c = Calendar.getInstance()
        c.add(Calendar.DAY_OF_YEAR, -1)
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(c.time)
    }
    val mar31Curr = if (cal.get(Calendar.MONTH) >= Calendar.APRIL) "$curYr-03-31" else "${curYr - 1}-03-31"
    val mar31Prev = if (cal.get(Calendar.MONTH) >= Calendar.APRIL) "${curYr - 1}-03-31" else "${curYr - 2}-03-31"

    fun requestApply(targetDate: String) {
        val clean = targetDate.trim()
        if (clean.isNotBlank() && !Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(clean)) {
            Toast.makeText(context, "Format YYYY-MM-DD rakhein (e.g. 2026-03-31)", Toast.LENGTH_SHORT).show()
            return
        }
        val pin = AppPrefs.getPin(context)
        if (pin.isNotBlank()) pendingSave = clean
        else onSaveLockDate(clean)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Date / FY Lock Guard", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(firm.name.uppercase(), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                Text(
                    if (currentLockDate.isBlank()) "Abhi koi date locked nahi hai."
                    else "Locked Date: $currentLockDate (is din ya pehle ki entries edit/delete/add nahi hongi).",
                    fontSize = 12.sp,
                    color = if (currentLockDate.isBlank()) TextMuted else SaleRed,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selected = lockText == mar31Curr, onClick = { lockText = mar31Curr }, label = { Text("31 Mar ${mar31Curr.take(4)}", fontSize = 11.sp) })
                    FilterChip(selected = lockText == mar31Prev, onClick = { lockText = mar31Prev }, label = { Text("31 Mar ${mar31Prev.take(4)}", fontSize = 11.sp) })
                    FilterChip(selected = lockText == yesterdayIso, onClick = { lockText = yesterdayIso }, label = { Text("Yesterday", fontSize = 11.sp) })
                }
                OutlinedTextField(
                    value = lockText,
                    onValueChange = { lockText = it },
                    label = { Text("Lock Up To Date (YYYY-MM-DD)") },
                    placeholder = { Text("e.g. 2026-03-31 (empty = unlock)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (currentLockDate.isNotBlank()) {
                    TextButton(onClick = { requestApply("") }, contentPadding = PaddingValues(0.dp)) {
                        Text("Clear / Unlock All Dates", color = SaleRed, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                Text("Tip: GSTR-1 / FY close ke baad date lock lagane se purane records safe rehte hain.", fontSize = 10.5.sp, color = TextMuted)
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = { requestApply(lockText) }
            ) { Text("Save Lock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    pendingSave?.let { cleanDate ->
        PinVerifyDialog(
            expectedPin = AppPrefs.getPin(context),
            actionLabel = if (cleanDate.isBlank()) "Unlock Dates" else "Set Date Lock ($cleanDate)",
            onVerified = {
                pendingSave = null
                onSaveLockDate(cleanDate)
            },
            onDismiss = { pendingSave = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpeningAdjVoucherDialog(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    onApplyPartyOpeningAdj: (party: PartyEntity, signedDelta: Double, date: String, reason: String) -> Unit,
    onApplyItemOpeningAdj: (item: ItemEntity, variantName: String, signedDelta: Double, date: String, reason: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var tab by remember { mutableStateOf("party") } // party, item, log
    var selectedParty by remember(parties) { mutableStateOf(parties.firstOrNull()) }
    var partyExp by remember { mutableStateOf(false) }
    var selectedItem by remember(items) { mutableStateOf(items.firstOrNull()) }
    var itemExp by remember { mutableStateOf(false) }
    var selectedVariant by remember(selectedItem?.id) { mutableStateOf("") }
    var isIncrease by remember { mutableStateOf(true) }
    var valueText by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf(today) }
    var reasonText by remember { mutableStateOf("") }
    var logRefreshTick by remember { mutableStateOf(0) }

    val itemVariants = remember(selectedItem?.id) {
        selectedItem?.let { parseVariants(it.variantsJson) } ?: emptyList()
    }
    val auditEntries = remember(firm.id, logRefreshTick) { AppPrefs.getOpeningAuditLog(context, firm.id) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Opening Adj Audit Voucher", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(selected = tab == "party", onClick = { tab = "party" }, label = { Text("Party Adj", fontSize = 11.sp) })
                    FilterChip(selected = tab == "item", onClick = { tab = "item" }, label = { Text("Item Stock", fontSize = 11.sp) })
                    FilterChip(selected = tab == "log", onClick = { tab = "log"; logRefreshTick++ }, label = { Text("Audit Log (${auditEntries.size})", fontSize = 11.sp) })
                }

                when (tab) {
                    "party" -> {
                        if (parties.isEmpty()) {
                            Text("Pehle kam se kam ek party add karein.", fontSize = 12.sp, color = TextMuted)
                        } else {
                            ExposedDropdownMenuBox(expanded = partyExp, onExpandedChange = { partyExp = !partyExp }) {
                                OutlinedTextField(
                                    value = selectedParty?.let { "${it.name} (₹ %.2f)".format(it.bal) } ?: "Select Party",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Party") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = partyExp) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth()
                                )
                                ExposedDropdownMenu(expanded = partyExp, onDismissRequest = { partyExp = false }) {
                                    parties.forEach { p ->
                                        DropdownMenuItem(
                                            text = { Text("${p.name} (₹ %.2f)".format(p.bal)) },
                                            onClick = { selectedParty = p; partyExp = false }
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = isIncrease, onClick = { isIncrease = true }, label = { Text("+ Debit (To Get)", fontSize = 11.sp) })
                                FilterChip(selected = !isIncrease, onClick = { isIncrease = false }, label = { Text("- Credit (To Give)", fontSize = 11.sp) })
                            }
                            OutlinedTextField(
                                value = valueText,
                                onValueChange = { valueText = it },
                                label = { Text("Adjustment Amount (₹)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = dateText,
                                onValueChange = { dateText = it },
                                label = { Text("Voucher Date (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = reasonText,
                                onValueChange = { reasonText = it },
                                label = { Text("Reason (Required for Audit Trail)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("Yeh Opening Adj voucher Cash/Bank/P&L ko touch nahi karta, sirf Party Balance + Opening Diff update karta hai.", fontSize = 10.5.sp, color = TextMuted)
                        }
                    }
                    "item" -> {
                        if (items.isEmpty()) {
                            Text("Pehle kam se kam ek item add karein.", fontSize = 12.sp, color = TextMuted)
                        } else {
                            ExposedDropdownMenuBox(expanded = itemExp, onExpandedChange = { itemExp = !itemExp }) {
                                OutlinedTextField(
                                    value = selectedItem?.let { "${it.name} (${it.stock} ${it.unit})" } ?: "Select Item",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Item") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = itemExp) },
                                    modifier = Modifier.menuAnchor().fillMaxWidth()
                                )
                                ExposedDropdownMenu(expanded = itemExp, onDismissRequest = { itemExp = false }) {
                                    items.forEach { itm ->
                                        DropdownMenuItem(
                                            text = { Text("${itm.name} (${itm.stock} ${itm.unit})") },
                                            onClick = { selectedItem = itm; selectedVariant = ""; itemExp = false }
                                        )
                                    }
                                }
                            }
                            if (itemVariants.isNotEmpty()) {
                                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    itemVariants.forEach { v ->
                                        FilterChip(selected = selectedVariant == v.name, onClick = { selectedVariant = v.name }, label = { Text("${v.name} (${v.stock})", fontSize = 10.5.sp) })
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(selected = isIncrease, onClick = { isIncrease = true }, label = { Text("+ Increase Stock", fontSize = 11.sp) })
                                FilterChip(selected = !isIncrease, onClick = { isIncrease = false }, label = { Text("- Decrease Stock", fontSize = 11.sp) })
                            }
                            OutlinedTextField(
                                value = valueText,
                                onValueChange = { valueText = it },
                                label = { Text("Qty Delta (${selectedItem?.unit ?: "Unit"})") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = dateText,
                                onValueChange = { dateText = it },
                                label = { Text("Voucher Date (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = reasonText,
                                onValueChange = { reasonText = it },
                                label = { Text("Reason (Required for Audit Trail)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    else -> {
                        if (auditEntries.isEmpty()) {
                            Text("Abhi koi Opening Adjustment audit entry nahi hai.", fontSize = 12.sp, color = TextMuted)
                        } else {
                            auditEntries.take(25).forEach { e ->
                                Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${e.kind}: ${e.targetName}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                        Text(
                                            "${e.date}  •  ${if (e.delta >= 0) "+" else ""}${"%.2f".format(e.delta)} ${e.unitOrLabel}  (${"%.2f".format(e.prevValue)} → ${"%.2f".format(e.newValue)})",
                                            fontSize = 11.sp,
                                            color = if (e.delta >= 0) SuccessGreen else SaleRed,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text("Reason: ${e.reason}  •  ${e.createdAt}", fontSize = 10.5.sp, color = TextMuted)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (tab != "log") {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    onClick = {
                        val mag = AccountingEngine.parseFiniteDoubleOrNull(valueText) ?: 0.0
                        if (mag <= 0.0) {
                            Toast.makeText(context, "Valid amount / qty dalein", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        if (reasonText.isBlank()) {
                            Toast.makeText(context, "Audit reason likhna zaroori hai", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val dt = dateText.trim().ifBlank { today }
                        if (AppPrefs.isDateLocked(context, firm.id, dt)) {
                            Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, firm.id)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                            return@Button
                        }
                        val signed = if (isIncrease) mag else -mag
                        if (tab == "party") {
                            val p = selectedParty ?: return@Button
                            onApplyPartyOpeningAdj(p, signed, dt, reasonText.trim())
                        } else {
                            val itm = selectedItem ?: return@Button
                            if (itemVariants.isNotEmpty() && selectedVariant.isBlank()) {
                                Toast.makeText(context, "Variant / Size select karein", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            onApplyItemOpeningAdj(itm, selectedVariant, signed, dt, reasonText.trim())
                        }
                        onDismiss()
                    }
                ) { Text("Post Audit Voucher") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuditTrailDialog(
    firm: FirmEntity,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var logs by remember(firm.id) { mutableStateOf(AppPrefs.getAuditLogs(context, firm.id)) }
    var filterAction by remember { mutableStateOf("ALL") }
    var confirmClear by remember { mutableStateOf(false) }

    val shown = remember(logs, filterAction) {
        if (filterAction == "ALL") logs else logs.filter { it.action.equals(filterAction, true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Audit Trail (${shown.size})", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("${firm.name} • Edit / Delete / Restore History", fontSize = 11.5.sp, color = TextMuted)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("ALL", "EDIT", "DELETE", "RESTORE").forEach { tag ->
                        FilterChip(
                            selected = filterAction == tag,
                            onClick = { filterAction = tag },
                            label = { Text(tag, fontSize = 11.sp) }
                        )
                    }
                }
                if (shown.isEmpty()) {
                    Text(
                        "Abhi koi Edit/Delete/Restore history record nahi hai.\nAage jab bhi koi bill, cash/bank entry, ya BOM/batch edit ya delete hoga, uska record yahan save hoga.",
                        fontSize = 12.5.sp,
                        color = TextMuted,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false)
                    ) {
                        items(shown) { e ->
                            val badgeColor = when (e.action) {
                                "DELETE" -> SaleRed
                                "RESTORE" -> SuccessGreen
                                else -> WarningOrange
                            }
                            Surface(
                                color = BgLight,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "${e.action} • ${e.txnType} ${e.invNo}".trim(),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = badgeColor
                                        )
                                        Text(e.timestamp, fontSize = 10.sp, color = TextMuted)
                                    }
                                    if (e.partyName.isNotBlank()) {
                                        Text(e.partyName, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                    }
                                    Text(
                                        "₹${"%.2f".format(Locale.US, e.oldTotal)} → ₹${"%.2f".format(Locale.US, e.newTotal)}",
                                        fontSize = 11.5.sp,
                                        color = BrandBlue,
                                        fontWeight = FontWeight.Medium
                                    )
                                    if (e.summary.isNotBlank()) {
                                        Text(e.summary, fontSize = 10.5.sp, color = TextMuted)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (shown.isNotEmpty()) {
                    TextButton(onClick = {
                        val rows = shown.map { e ->
                            listOf(
                                e.timestamp,
                                e.action,
                                e.txnType,
                                e.invNo,
                                e.partyName,
                                "%.2f".format(Locale.US, e.oldTotal),
                                "%.2f".format(Locale.US, e.newTotal),
                                e.summary
                            )
                        }
                        NativeExportUtils.exportCsvReport(
                            context = context,
                            fileName = "Audit_Trail_${firm.name.replace(Regex("[^a-zA-Z0-9]+"), "_")}.csv",
                            header = listOf("Timestamp", "Action", "Voucher Type", "Invoice No", "Party", "Old Total", "New Total", "Details"),
                            rows = rows
                        )
                    }) { Text("Export CSV") }
                }
                Button(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (logs.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) { Text("Clear", color = SaleRed) }
            }
        }
    )

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear Audit Trail?", fontWeight = FontWeight.Bold, color = SaleRed) },
            text = { Text("Is firm ki saari Edit/Delete history log clear ho jayegi. Accounting data par koi asar nahi padega.") },
            confirmButton = {
                Button(
                    onClick = {
                        AppPrefs.clearAuditLogs(context, firm.id)
                        logs = emptyList()
                        confirmClear = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed)
                ) { Text("Clear Log") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GstrPeriodPickerDialog(
    exportKind: String, // "export_gstr1", "export_gstr1_xlsx", "export_gstr2", "export_gstr2_xlsx"
    onConfirm: (filter: ReportFilterState, saveToDownloads: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val initialRange = remember { computeDatePresetRange("This Month") }
    var preset by remember { mutableStateOf("This Month") }
    var fromDate by remember { mutableStateOf(initialRange.first) }
    var toDate by remember { mutableStateOf(initialRange.second) }
    var saveToDownloads by remember { mutableStateOf(false) }

    val titleText = when (exportKind) {
        "export_gstr1" -> "Export GSTR-1 CSV"
        "export_gstr1_xlsx" -> "Export GSTR-1 Excel (4 Sheets)"
        "export_gstr2" -> "Export GSTR-2 CSV"
        else -> "Export GSTR-2 Excel (3 Sheets)"
    }
    val subtitleText = when (exportKind) {
        "export_gstr1_xlsx" -> "Sheets: B2B, B2C, CDNR & HSN"
        "export_gstr2_xlsx" -> "Sheets: GSTR-2, GSTR-3B & GST-Rates"
        "export_gstr1" -> "Sales & Credit Notes (UTF-8 CSV)"
        else -> "Purchases & Debit Notes (UTF-8 CSV)"
    }
    val periodLabel = if (fromDate.isBlank() && toDate.isBlank()) {
        "All Time"
    } else {
        "${if (fromDate.isNotBlank()) formatDisplayDateSlash(fromDate) else "Start"} TO ${if (toDate.isNotBlank()) formatDisplayDateSlash(toDate) else "Today"}"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(titleText, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextDark)
                Text(subtitleText, fontSize = 11.5.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Select Period", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextMuted)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DATE_PRESETS.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = {
                                preset = p
                                if (p != "Custom") {
                                    val (f, t) = computeDatePresetRange(p)
                                    fromDate = f
                                    toDate = t
                                }
                            },
                            label = { Text(p, fontSize = 11.sp) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = if (fromDate.isNotBlank()) formatDisplayDateSlash(fromDate) else "Start",
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("From") },
                            trailingIcon = { Icon(Icons.Default.CalendarToday, null, tint = BrandBlue, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable {
                                    showAndroidDatePicker(context, fromDate) { picked ->
                                        preset = "Custom"
                                        fromDate = picked
                                    }
                                }
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedTextField(
                            value = if (toDate.isNotBlank()) formatDisplayDateSlash(toDate) else "Today",
                            onValueChange = {},
                            readOnly = true,
                            singleLine = true,
                            label = { Text("To") },
                            trailingIcon = { Icon(Icons.Default.CalendarToday, null, tint = BrandBlue, modifier = Modifier.size(16.dp)) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable {
                                    showAndroidDatePicker(context, toDate) { picked ->
                                        preset = "Custom"
                                        toDate = picked
                                    }
                                }
                        )
                    }
                }
                Surface(color = BgLight, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Range: $periodLabel",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextDark,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { saveToDownloads = !saveToDownloads },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Save Directly to Downloads", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                        Text("ON = Downloads/SalabAccounting • OFF = Share menu", fontSize = 10.5.sp, color = TextMuted)
                    }
                    Switch(checked = saveToDownloads, onCheckedChange = { saveToDownloads = it })
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = {
                    if (fromDate.isNotBlank() && toDate.isNotBlank() && fromDate > toDate) {
                        Toast.makeText(context, "From date, To date se pehle honi chahiye", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onConfirm(
                        ReportFilterState(preset = preset, fromDate = fromDate, toDate = toDate),
                        saveToDownloads
                    )
                }
            ) { Text("Export", fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
