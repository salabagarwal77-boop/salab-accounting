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
import java.text.SimpleDateFormat
import java.util.*

private val SoftCashMint = Color(0xFFDCFCE7)
private val SoftBankBlue = Color(0xFFEAF4FD)
private val SoftCardBlue = Color(0xFFECF4FC)

// ---------- SHARED BALANCE HELPERS ----------

fun isCashAdjustTxn(t: TxnEntity): Boolean {
    return t.type == "Cash Adjust" ||
        (t.type == "Payment-In" && t.partyName.startsWith("Cash Adjust")) ||
        (t.type == "Expense" && t.partyName.startsWith("Cash Adjust"))
}

fun isBankAdjustTxn(t: TxnEntity): Boolean = t.type == "Bank Adjust"

fun isCashIncrease(t: TxnEntity): Boolean {
    return when (t.type) {
        "Cash Adjust" -> !t.partyName.contains("(-)") && !t.note.startsWith("[-]")
        "Payment-In" -> true
        "Sale", "Delivery Challan", "Purchase Return" -> true
        "Bank Transfer" -> t.partyName.endsWith("→ Cash")
        else -> false
    }
}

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
        val parts = t.partyName.split(" → ")
        if (parts.size == 2) {
            when {
                parts[0].equals("Cash", true) -> "Cash Deposit (${parts[1]})"
                parts[1].equals("Cash", true) -> "Bank Withdrawal (${parts[0]})"
                else -> "Transfer (${parts[0]} → ${parts[1]})"
            }
        } else t.partyName.ifBlank { "Bank Transfer" }
    }
    t.type == "Cash Adjust" || isCashAdjustTxn(t) -> t.partyName.ifBlank { "Cash Adjust" }
    t.type == "Bank Adjust" -> t.partyName.ifBlank { "Bank Adjust" }
    t.partyName.isNotBlank() -> "${t.type} - ${t.partyName}"
    else -> t.type
}

suspend fun rollbackAndDeleteTxn(txn: TxnEntity, dao: AppDao) {
    // Legacy non-atomic fallback; UI callers use AccountingEngine.deleteTransaction(db, txn)
    val party = if (txn.partyId != 0L) dao.getPartyById(txn.partyId) else null
    if (txn.type == "Transfer") {
        val link = AccountingEngine.parsePartyXferLink(txn.note)
        if (link != null) {
            dao.getPartyById(link.fromPartyId)?.let { dao.insertParty(it.copy(bal = it.bal + txn.total)) }
            dao.getPartyById(link.toPartyId)?.let { dao.insertParty(it.copy(bal = it.bal - txn.total)) }
        }
    } else if (party != null) {
        dao.insertParty(party.copy(bal = party.bal - AccountingEngine.partyBalanceDelta(txn)))
    }
    if (txn.type in listOf("Sale", "Delivery Challan", "Purchase", "Sale Return", "Purchase Return")) {
        val revDir = when (txn.type) {
            "Sale", "Delivery Challan", "Purchase Return" -> 1.0
            "Purchase", "Sale Return" -> -1.0
            else -> 0.0
        }
        AccountingEngine.safeParseBillLines(txn.itemsJson).forEach { l ->
            if (l.itemId == 0L) return@forEach
            val item = dao.getItemById(l.itemId) ?: return@forEach
            val q = if (l.baseQty > 0.0) l.baseQty else l.qty
            if (l.variantName.isNotBlank()) {
                val vars = parseVariants(item.variantsJson).map { v ->
                    if (v.name.equals(l.variantName, ignoreCase = true)) v.copy(stock = v.stock + (revDir * q)) else v
                }
                dao.insertItem(item.copy(stock = vars.sumOf { it.stock }, variantsJson = variantsToJson(vars)))
            } else {
                dao.insertItem(item.copy(stock = item.stock + (revDir * q)))
            }
        }
    }
    dao.deleteTxn(txn)
}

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
    var expParties by remember { mutableStateOf(false) }
    var expItems by remember { mutableStateOf(false) }
    var expSale by remember { mutableStateOf(false) }
    var expPurchase by remember { mutableStateOf(false) }
    var expCashBank by remember { mutableStateOf(false) }
    var expCatalog by remember { mutableStateOf(false) }
    var expBackup by remember { mutableStateOf(false) }
    var expUtilities by remember { mutableStateOf(false) }

    val firmLogo = remember(activeFirm?.id, activeFirm?.name) {
        activeFirm?.let { FirmMediaStore.loadBitmap(context, it.id, "logo") }
    }
    val firmInitials = remember(activeFirm?.name) {
        activeFirm?.name?.trim()?.split(" ")
            ?.filter { it.isNotBlank() }
            ?.take(2)
            ?.joinToString("") { it.first().uppercase() }
            ?.ifBlank { "SA" } ?: "SA"
    }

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
            // Blue Firm Header with Logo/Initials Badge + Change Company >
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BrandBlue)
                    .clickable { onClose(); onChangeCompany() }
                    .padding(horizontal = 16.dp, vertical = 18.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        if (firmLogo != null) {
                            Image(
                                bitmap = firmLogo.asImageBitmap(),
                                contentDescription = "Firm Logo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(firmInitials, color = BrandBlue, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = activeFirm?.name?.uppercase() ?: "ADD YOUR FIRM",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = activeFirm?.let { f ->
                                val baseSub = f.gstin.ifBlank { f.phone.ifBlank { f.state } }
                                val fy = AppPrefs.getFirmActiveFy(context, f.id)
                                if (fy.isNotBlank()) "$baseSub • $fy" else baseSub
                            } ?: "Offline SQLite Accounting",
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 2.dp)
                        ) {
                            Text(
                                text = "Change Company ($firmsCount)",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Icon(
                                Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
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
                }
            }

            // Items Accordion
            DrawerMainRow(Icons.Default.Inventory2, "Items", expandable = true, expanded = expItems) { expItems = !expItems }
            AnimatedVisibility(visible = expItems) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.Inventory2, "All Items", onRowClick = { onClose(); onAction("items_all") }, onPlusClick = { onClose(); onAction("add_item") })
                    DrawerSubRow(Icons.Default.PriceChange, "Rate Card Editor", onRowClick = { onClose(); onAction("rate_card") })
                    DrawerSubRow(Icons.Default.Warning, "Low Stock Alerts", onRowClick = { onClose(); onAction("reports") })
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
                    DrawerSubRow(Icons.Default.Description, "Estimate/Quotation", onRowClick = { onClose(); onAction("txns_quote") }, onPlusClick = { onClose(); onAction("quotation") })
                    DrawerSubRow(Icons.Default.Event, "Sale Order", onRowClick = { onClose(); onAction("txns_sale_order") }, onPlusClick = { onClose(); onAction("sale_order") })
                    DrawerSubRow(Icons.Default.SwapHoriz, "Delivery Challan", onRowClick = { onClose(); onAction("txns_challan") }, onPlusClick = { onClose(); onAction("challan") })
                    DrawerSubRow(Icons.Default.Business, "Sale FA", onRowClick = { onClose(); onAction("assets") }, onPlusClick = { onClose(); onAction("add_asset") })
                }
            }

            // Purchase Accordion
            DrawerMainRow(Icons.Default.ShoppingCart, "Purchase", expandable = true, expanded = expPurchase) { expPurchase = !expPurchase }
            AnimatedVisibility(visible = expPurchase) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.ShoppingCart, "Purchase Bills", onRowClick = { onClose(); onAction("txns_purchase") }, onPlusClick = { onClose(); onAction("purchase") })
                    DrawerSubRow(Icons.Default.ArrowUpward, "Payment-Out", onRowClick = { onClose(); onAction("txns_pay_out") }, onPlusClick = { onClose(); onAction("pay_out") })
                    DrawerSubRow(Icons.Default.Undo, "Purchase Return", subTitle = "Debit Note", onRowClick = { onClose(); onAction("txns_purch_ret") }, onPlusClick = { onClose(); onAction("purch_ret") })
                    DrawerSubRow(Icons.Default.Description, "Purchase Order", onRowClick = { onClose(); onAction("txns_purch_order") }, onPlusClick = { onClose(); onAction("purch_order") })
                    DrawerSubRow(Icons.Default.Business, "Purchase FA", onRowClick = { onClose(); onAction("assets") }, onPlusClick = { onClose(); onAction("add_asset") })
                }
            }

            DrawerMainRow(Icons.Default.ReceiptLong, "Expense", onPlusClick = { onClose(); onAction("expense") }) { onClose(); onAction("txns_expense") }
            DrawerMainRow(Icons.Default.PrecisionManufacturing, "Manufacturing & BOM") { onClose(); onAction("bom") }

            // Cash, Bank & Assets Accordion
            DrawerMainRow(Icons.Default.AccountBalance, "Cash, Bank & Assets", expandable = true, expanded = expCashBank) { expCashBank = !expCashBank }
            AnimatedVisibility(visible = expCashBank) {
                Column(modifier = Modifier.fillMaxWidth().background(BgLight)) {
                    DrawerSubRow(Icons.Default.AccountBalance, "Bank Accounts", onRowClick = { onClose(); onAction("banks") }, onPlusClick = { onClose(); onAction("add_bank") })
                    DrawerSubRow(Icons.Default.Payments, "Cash In-Hand", onRowClick = { onClose(); onAction("cash") }, onPlusClick = { onClose(); onAction("cash_adjust") })
                    DrawerSubRow(Icons.Default.CreditCard, "Cheques", onRowClick = { onClose(); onAction("cheques") }, onPlusClick = { onClose(); onAction("add_cheque") })
                    DrawerSubRow(Icons.Default.Percent, "Loan Accounts", onRowClick = { onClose(); onAction("loans") }, onPlusClick = { onClose(); onAction("add_loan") })
                    DrawerSubRow(Icons.Default.Business, "Fixed Assets (FA)", onRowClick = { onClose(); onAction("assets") }, onPlusClick = { onClose(); onAction("add_asset") })
                    DrawerSubRow(Icons.Default.Warehouse, "Godowns & Stores", onRowClick = { onClose(); onAction("godowns") }, onPlusClick = { onClose(); onAction("add_godown") })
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

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color(0xFFE2E8F0))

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
                    DrawerSubRow(Icons.Default.Calculate, "Open Calculator", onRowClick = { onClose(); onAction("calculator") })
                    DrawerSubRow(Icons.Default.Percent, "Bulk Update Tax Slab", onRowClick = { onClose(); onAction("bulk_tax") })
                    DrawerSubRow(Icons.Default.Share, "Export Transactions CSV", onRowClick = { onClose(); onAction("export_txns_csv") })
                    DrawerSubRow(Icons.Default.Share, "Export Items CSV", onRowClick = { onClose(); onAction("export_items_csv") })
                    DrawerSubRow(Icons.Default.Assessment, "Export GSTR-1 CSV", onRowClick = { onClose(); onAction("export_gstr1") })
                    DrawerSubRow(Icons.Default.Assessment, "Export GSTR-2 CSV", onRowClick = { onClose(); onAction("export_gstr2") })
                    DrawerSubRow(Icons.Default.CalendarToday, "Close Financial Year", onRowClick = { onClose(); onAction("close_fy") })
                }
            }

            Spacer(Modifier.height(14.dp))
            Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Version : 1.0.0-phase17", fontSize = 12.sp, color = TextMuted)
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = if (expanded) BrandBlue else TextMuted, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = if (expanded) FontWeight.Bold else FontWeight.Medium,
                color = if (expanded) BrandBlue else TextDark,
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
                tint = if (expanded) BrandBlue else TextMuted,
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
    Surface(
        modifier = Modifier.size(26.dp).clickable(onClick = onClick),
        shape = CircleShape,
        color = Color.White,
        border = BorderStroke(1.3.dp, TextMuted.copy(alpha = 0.7f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Add, contentDescription = "Add", tint = TextDark, modifier = Modifier.size(16.dp))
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
                        val logo = remember(f.id) { FirmMediaStore.loadBitmap(context, f.id, "logo") }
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
                                        if (logo != null) {
                                            Image(bitmap = logo.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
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
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, null, modifier = Modifier.size(13.dp), tint = BrandBlue)
                                        Spacer(Modifier.width(3.dp))
                                        Text("Edit / Logo", fontSize = 10.5.sp, color = BrandBlue, fontWeight = FontWeight.SemiBold)
                                    }
                                    if (onBackupFirm != null) {
                                        TextButton(
                                            onClick = { onBackupFirm(f) },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Icon(Icons.Default.Backup, null, modifier = Modifier.size(13.dp), tint = SuccessGreen)
                                            Spacer(Modifier.width(3.dp))
                                            Text("Backup", fontSize = 10.5.sp, color = SuccessGreen, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    if (onDeleteFirm != null) {
                                        TextButton(
                                            onClick = { firmPendingDelete = f },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, null, modifier = Modifier.size(13.dp), tint = SaleRed)
                                            Spacer(Modifier.width(3.dp))
                                            Text("Delete", fontSize = 10.5.sp, color = SaleRed, fontWeight = FontWeight.SemiBold)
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
    var mode by remember { mutableStateOf(currentMode) }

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
                    Text("Run Auto Backup Now", color = SuccessGreen, fontWeight = FontWeight.Bold)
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
    onOpenBom: () -> Unit
) {
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
    val curMonth = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date())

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

    Scaffold(
        containerColor = BgLight,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null) } },
                title = { Text("Business Dashboard", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            )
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
            Text(firm.name.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = BrandBlue)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Sale (Today)", "₹ %.0f".format(todaySale), "Month: ₹ %.0f".format(monthSale), SuccessGreen, Modifier.weight(1f))
                SummaryCard("Net Profit (P&L)", "₹ %.0f".format(netProfit), "Excl. GST • Trading P&L", if (netProfit >= 0) SuccessGreen else SaleRed, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Cash In-Hand", "₹ %.0f".format(cashBal), "Tap to view / edit", if (cashBal >= 0) SuccessGreen else SaleRed, Modifier.weight(1f).clickable { onOpenCash() })
                SummaryCard("All Banks (${banks.size})", "₹ %.0f".format(banksBal), "Tap to view / edit", BrandBlue, Modifier.weight(1f).clickable { onOpenBanks() })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("You'll Get", "₹ %.0f".format(totGet), "${parties.count { it.bal > 0 }} parties", SuccessGreen, Modifier.weight(1f))
                SummaryCard("You'll Give", "₹ %.0f".format(totGive), "${parties.count { it.bal < 0 }} parties", WarningOrange, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SummaryCard("Stock Value", "₹ %.0f".format(stockVal), "$lowStockCount low stock", if (lowStockCount > 0) SaleRed else BrandBlue, Modifier.weight(1f))
                SummaryCard("Loans / Assets", "₹ %.0f".format(loanBal), "Assets: ₹ %.0f".format(assetsVal), TextMuted, Modifier.weight(1f))
            }

            ReportCard("Quick Business Overview") {
                ReportRow("Net Sales (Excl. GST)", "₹ %.2f".format(totalSale), SuccessGreen)
                ReportRow("Net Purchases (Excl. GST)", "₹ %.2f".format(totalPurch), TextDark)
                ReportRow("Expenses + Loan Int.", "₹ %.2f".format(totalExp), WarningOrange)
                ReportRow("Pending Cheques", "$pendingCheques", BrandBlue)
                ReportRow("Total Items", "${items.size}", TextDark)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenReports, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)) {
                    Text("Full Reports", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = onOpenBom, modifier = Modifier.weight(1f)) {
                    Text("Mfg / BOM", maxLines = 1, overflow = TextOverflow.Ellipsis)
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

    val cashEntries = remember(txns) {
        txns.mapNotNull { t ->
            val imp = calcCashImpact(t)
            if (imp != 0.0 || isCashAdjustTxn(t)) t to imp else null
        }
    }
    val cashBalance = cashEntries.sumOf { it.second }
    val shown = remember(cashEntries, searchQuery) {
        if (searchQuery.isBlank()) cashEntries
        else cashEntries.filter { (t, _) ->
            moneyRowTitle(t).contains(searchQuery, true) || t.date.contains(searchQuery, true) || t.note.contains(searchQuery, true)
        }
    }

    Scaffold(
        containerColor = Color(0xFFF3F6FA),
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = TextDark) } },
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
                        Text("Cash In-Hand", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = TextDark)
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
        },
        bottomBar = {
            Surface(color = Color.White.copy(alpha = 0.96f), shadowElevation = 10.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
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
                        shape = RoundedCornerShape(26.dp),
                        border = BorderStroke(1.5.dp, SaleRed),
                        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = SaleRed),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Text("Bank Transfer", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, softWrap = false)
                    }
                    Button(
                        onClick = { editingCashAdjust = null; showCashAdjust = true },
                        shape = RoundedCornerShape(26.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Text("Adjust Cash", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, softWrap = false)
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
                    color = SoftCashMint,
                    shape = RoundedCornerShape(14.dp),
                    shadowElevation = 1.dp,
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
                        }
                        IconButton(onClick = { NativeExportUtils.generateCashStatementPdf(context, firm, cashEntries, cashBalance) }) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = "Cash Statement PDF", tint = TextDark, modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }

            // Column Headers
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Transaction Details", fontSize = 13.sp, color = TextMuted, fontWeight = FontWeight.Medium)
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
                        shape = RoundedCornerShape(10.dp),
                        shadowElevation = 0.5.dp,
                        modifier = Modifier.fillMaxWidth().clickable {
                            when {
                                isCashAdjustTxn(t) -> { editingCashAdjust = t; showCashAdjust = true }
                                t.type == "Bank Transfer" -> { editingTransfer = t; showTransfer = true }
                                else -> onEditNormalTxn(t)
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    moneyRowTitle(t),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    formatTxnDateLong(t.date),
                                    fontSize = 12.sp,
                                    color = TextMuted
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
                scope.launch(Dispatchers.IO) {
                    if (editingCashAdjust == null) AccountingEngine.saveNewTransaction(db, updatedTxn)
                    else AccountingEngine.replaceTransaction(db, editingCashAdjust!!, updatedTxn)
                }
                Toast.makeText(context, if (editingCashAdjust == null) "Cash Adjusted!" else "Cash Entry Updated!", Toast.LENGTH_SHORT).show()
                showCashAdjust = false
                editingCashAdjust = null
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
                scope.launch(Dispatchers.IO) {
                    if (editingTransfer == null) AccountingEngine.saveNewTransaction(db, updatedTxn)
                    else AccountingEngine.replaceTransaction(db, editingTransfer!!, updatedTxn)
                }
                Toast.makeText(context, "Transfer Saved!", Toast.LENGTH_SHORT).show()
                showTransfer = false
                editingTransfer = null
            }
        )
    }

    deletingTxn?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTxn = null },
            title = { Text("Delete Cash Entry?", fontWeight = FontWeight.Bold) },
            text = {
                Text("\"${moneyRowTitle(target)}\" (₹ %.2f) delete karna chahte hain?".format(target.total))
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        scope.launch(Dispatchers.IO) { AccountingEngine.deleteTransaction(db, target) }
                        Toast.makeText(context, "Entry Deleted & Adjusted", Toast.LENGTH_SHORT).show()
                        deletingTxn = null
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

        Scaffold(
            containerColor = SoftBankBlue,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = TextDark) } },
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
                            Text("Bank Accounts List", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = TextDark)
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
            },
            bottomBar = {
                Surface(color = Color.White.copy(alpha = 0.96f), shadowElevation = 10.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = { editingBank = null; showAddEditBank = true },
                            shape = RoundedCornerShape(26.dp),
                            border = BorderStroke(1.5.dp, SaleRed),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = SaleRed),
                            modifier = Modifier.weight(1f).height(46.dp)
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
                            shape = RoundedCornerShape(26.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Text("Deposit / Withdraw", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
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
                            shape = RoundedCornerShape(14.dp),
                            shadowElevation = 2.dp,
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
                                        modifier = Modifier.size(32.dp),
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
                scope.launch(Dispatchers.IO) {
                    AccountingEngine.saveBankWithRenameSync(db, updated, oldName)
                    if (isNew && printingBankId == 0L) {
                        AppPrefs.setPrintingBankId(context, firm.id, updated.id)
                    }
                }
                if (isNew && printingBankId == 0L) printingBankId = updated.id
                Toast.makeText(context, if (isNew) "Bank Added!" else "Bank Updated!", Toast.LENGTH_SHORT).show()
                showAddEditBank = false
                editingBank = null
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
                scope.launch(Dispatchers.IO) { AccountingEngine.saveNewTransaction(db, txn) }
                Toast.makeText(context, "Bank Balance Adjusted!", Toast.LENGTH_SHORT).show()
                adjustingBank = null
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
                scope.launch(Dispatchers.IO) { AccountingEngine.saveNewTransaction(db, txn) }
                Toast.makeText(context, "Transfer Saved!", Toast.LENGTH_SHORT).show()
                transferMode = null
            }
        )
    }

    deletingBank?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingBank = null },
            title = { Text("Delete Bank: ${target.name}?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Yeh bank account list se delete ho jayega.")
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
                        scope.launch(Dispatchers.IO) {
                            if (deleteLinkedEntries) {
                                txns.filter {
                                    (it.type == "Bank Adjust" && it.bankName.equals(target.name, ignoreCase = true)) ||
                                        (it.type == "Bank Transfer" && it.partyName.split(" → ").any { p -> p.equals(target.name, ignoreCase = true) })
                                }.forEach { AccountingEngine.deleteTransaction(db, it) }
                            }
                            dao.deleteBank(target)
                        }
                        if (printingBankId == target.id) {
                            printingBankId = 0L
                            AppPrefs.setPrintingBankId(context, firm.id, 0L)
                        }
                        if (selectedBankId == target.id) selectedBankId = null
                        Toast.makeText(context, "Bank Deleted", Toast.LENGTH_SHORT).show()
                        deletingBank = null
                    }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deletingBank = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PrintingBadgePill(isPrinting: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isPrinting) Color(0xFFF1F5F9) else Color.White,
        border = BorderStroke(1.dp, if (isPrinting) Color(0xFF94A3B8) else Color(0xFFCBD5E1)),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                if (isPrinting) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (isPrinting) Color(0xFF475569) else Color(0xFF94A3B8),
                modifier = Modifier.size(14.dp)
            )
            Text(
                if (isPrinting) "PRINTING" else "SET PRINT",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (isPrinting) Color(0xFF475569) else Color(0xFF94A3B8)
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
    Column(
        modifier = modifier.clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier.size(58.dp).clip(CircleShape).background(Color(0xFFF1F5F9)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = Color(0xFF1E3A5F), modifier = Modifier.size(28.dp))
        }
        Text(label, fontSize = 13.sp, color = TextDark, textAlign = TextAlign.Center, lineHeight = 16.sp)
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

    val entries = remember(txns, bank.name) {
        txns.mapNotNull { t ->
            val imp = calcBankImpact(t, bank.name)
            if (imp != 0.0) t to imp else null
        }
    }
    val liveBal = calcBankLiveBalance(bank, txns)

    Scaffold(
        containerColor = SoftBankBlue,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White),
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = TextDark) } },
                title = { Text("Bank Details", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = TextDark) },
                actions = {
                    IconButton(onClick = onEditBank) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Bank", tint = TextDark)
                    }
                    IconButton(onClick = { NativeExportUtils.generateBankStatementPdf(context, firm, bank, entries, liveBal) }) {
                        Icon(Icons.Default.Share, contentDescription = "Share Statement PDF", tint = TextDark)
                    }
                }
            )
        },
        floatingActionButtonPosition = FabPosition.Center,
        floatingActionButton = {
            Button(
                onClick = onOpenDepositWithdraw,
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 13.dp)
            ) {
                Text("Deposit / Withdraw", fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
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

            // Soft Blue Balance Card with PRINTING Badge (exact screenshot!)
            item {
                Surface(
                    color = SoftCardBlue,
                    shape = RoundedCornerShape(14.dp),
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

            // White Transactions Header & Rows
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Transactions", fontSize = 13.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                    Text("Amount", fontSize = 13.sp, color = TextMuted, fontWeight = FontWeight.Medium)
                }
            }

            if (entries.isEmpty()) {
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
                items(entries, key = { it.first.id }) { (t, imp) ->
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(10.dp),
                        shadowElevation = 0.5.dp,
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
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    moneyRowTitle(t),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    formatDisplayDateSlash(t.date),
                                    fontSize = 12.sp,
                                    color = TextMuted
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
                scope.launch(Dispatchers.IO) { AccountingEngine.replaceTransaction(db, target, upd) }
                Toast.makeText(context, "Bank Entry Updated!", Toast.LENGTH_SHORT).show()
                editingAdjust = null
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
                scope.launch(Dispatchers.IO) { AccountingEngine.replaceTransaction(db, target, upd) }
                Toast.makeText(context, "Transfer Updated!", Toast.LENGTH_SHORT).show()
                editingTransfer = null
            }
        )
    }

    deletingTxn?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingTxn = null },
            title = { Text("Delete Bank Entry?", fontWeight = FontWeight.Bold) },
            text = { Text("\"${moneyRowTitle(target)}\" (₹ %.2f) delete karna chahte hain?".format(target.total)) },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = SaleRed),
                    onClick = {
                        scope.launch(Dispatchers.IO) { AccountingEngine.deleteTransaction(db, target) }
                        Toast.makeText(context, "Bank Entry Deleted & Adjusted", Toast.LENGTH_SHORT).show()
                        deletingTxn = null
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
    var bName by remember { mutableStateOf(existing?.name ?: "") }
    var ac by remember { mutableStateOf(existing?.ac ?: "") }
    var ifsc by remember { mutableStateOf(existing?.ifsc ?: "") }
    var opening by remember { mutableStateOf(if (existing != null) existing.opening.toString() else "0") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add Bank Account" else "Edit Bank Account", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = bName, onValueChange = { bName = it }, label = { Text("Bank Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = ac, onValueChange = { ac = it }, label = { Text("Account Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = ifsc, onValueChange = { ifsc = it.uppercase() }, label = { Text("IFSC Code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = opening, onValueChange = { opening = it }, label = { Text("Opening Balance (₹)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                    if (bName.isNotBlank()) {
                        onSave(
                            BankEntity(
                                id = existing?.id ?: System.currentTimeMillis(),
                                firmId = firmId,
                                name = bName.trim(),
                                ac = ac.trim(),
                                ifsc = ifsc.trim().uppercase(),
                                opening = opening.toDoubleOrNull() ?: 0.0
                            )
                        )
                    }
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
            else !existing.partyName.contains("(-)") && existing.type != "Expense" && !existing.note.startsWith("[-]")
        )
    }
    var amtText by remember(existing?.id) { mutableStateOf(existing?.total?.toString() ?: "") }
    var date by remember(existing?.id) { mutableStateOf(existing?.date?.ifBlank { today } ?: today) }
    var note by remember(existing?.id) { mutableStateOf(existing?.note?.removePrefix("[-]")?.trim() ?: "") }

    val amt = amtText.toDoubleOrNull() ?: 0.0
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
                OutlinedTextField(value = amtText, onValueChange = { amtText = it }, label = { Text("Amount (₹) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                    if (amt > 0.0) {
                        onSave(
                            TxnEntity(
                                id = existing?.id ?: System.currentTimeMillis(),
                                firmId = firmId,
                                type = "Cash Adjust",
                                date = date.trim().ifBlank { today },
                                partyName = if (isAdd) "Cash Adjust (+)" else "Cash Adjust (-)",
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = "Cash",
                                note = note.trim()
                            )
                        )
                    }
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
        mutableStateOf(if (existing == null) true else !existing.partyName.contains("(-)") && !existing.note.startsWith("[-]"))
    }
    var amtText by remember(existing?.id) { mutableStateOf(existing?.total?.toString() ?: "") }
    var date by remember(existing?.id) { mutableStateOf(existing?.date?.ifBlank { today } ?: today) }
    var note by remember(existing?.id) { mutableStateOf(existing?.note?.removePrefix("[-]")?.trim() ?: "") }

    val amt = amtText.toDoubleOrNull() ?: 0.0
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
                OutlinedTextField(value = amtText, onValueChange = { amtText = it }, label = { Text("Amount (₹) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                    if (amt > 0.0) {
                        onSave(
                            TxnEntity(
                                id = existing?.id ?: System.currentTimeMillis(),
                                firmId = firmId,
                                type = "Bank Adjust",
                                date = date.trim().ifBlank { today },
                                partyName = if (isAdd) "Bank Adjust (+)" else "Bank Adjust (-)",
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = "Bank / UPI",
                                note = note.trim(),
                                bankName = selectedBank.name
                            )
                        )
                    }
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
    val initParts = existing?.partyName?.split(" → ") ?: emptyList()
    val initMode = when {
        initParts.size == 2 && initParts[0].equals("Cash", ignoreCase = true) -> "cash_to_bank"
        initParts.size == 2 && initParts[1].equals("Cash", ignoreCase = true) -> "bank_to_cash"
        initParts.size == 2 -> "bank_to_bank"
        else -> initialMode
    }

    var mode by remember(existing?.id, initialMode) { mutableStateOf(initMode) }
    var fromBank by remember(existing?.id, initialBank?.id) {
        mutableStateOf(
            if (initParts.size == 2) banks.find { it.name.equals(initParts[0], ignoreCase = true) } ?: initialBank ?: banks.first()
            else initialBank ?: banks.first()
        )
    }
    var toBank by remember(existing?.id, initialBank?.id) {
        mutableStateOf(
            if (initParts.size == 2) banks.find { it.name.equals(initParts[1], ignoreCase = true) } ?: banks.last()
            else if (initialMode == "cash_to_bank" && initialBank != null) initialBank
            else banks.firstOrNull { it.id != fromBank.id } ?: banks.last()
        )
    }
    var fromExp by remember { mutableStateOf(false) }
    var toExp by remember { mutableStateOf(false) }
    var amtText by remember(existing?.id) { mutableStateOf(existing?.total?.toString() ?: "") }
    var date by remember(existing?.id) { mutableStateOf(existing?.date?.ifBlank { today } ?: today) }
    var note by remember(existing?.id) { mutableStateOf(existing?.note ?: "") }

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
                OutlinedTextField(value = amtText, onValueChange = { amtText = it }, label = { Text("Amount (₹) *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                    val amt = amtText.toDoubleOrNull() ?: 0.0
                    val valid = amt > 0.0 && (mode != "bank_to_bank" || fromBank.id != toBank.id)
                    if (valid) {
                        val label = when (mode) {
                            "cash_to_bank" -> "Cash → ${toBank.name}"
                            "bank_to_cash" -> "${fromBank.name} → Cash"
                            else -> "${fromBank.name} → ${toBank.name}"
                        }
                        val primaryBank = if (mode == "cash_to_bank") toBank.name else fromBank.name
                        onSave(
                            TxnEntity(
                                id = existing?.id ?: System.currentTimeMillis(),
                                firmId = firmId,
                                type = "Bank Transfer",
                                date = date.trim().ifBlank { today },
                                partyName = label,
                                total = amt,
                                paidAmt = amt,
                                balDue = 0.0,
                                payMode = if (mode == "bank_to_bank") "Bank / UPI" else "Cash",
                                note = note.trim(),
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalculatorDialog(onDismiss: () -> Unit) {
    var display by remember { mutableStateOf("0") }
    var storedVal by remember { mutableStateOf<Double?>(null) }
    var pendingOp by remember { mutableStateOf<String?>(null) }
    var clearNext by remember { mutableStateOf(false) }

    fun fmt(v: Double): String {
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
        val cur = display.toDoubleOrNull() ?: 0.0
        if (storedVal != null && pendingOp != null && !clearNext) {
            val res = compute(storedVal!!, cur, pendingOp!!)
            storedVal = res
            display = fmt(res)
        } else {
            storedVal = cur
        }
        pendingOp = op
        clearNext = true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GST & Quick Calculator", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = BgLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.End) {
                        if (pendingOp != null && storedVal != null) {
                            Text("${fmt(storedVal!!)} $pendingOp", fontSize = 11.sp, color = TextMuted)
                        }
                        Text(display, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = BrandBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 12, 18).forEach { gst ->
                        AssistChip(onClick = {
                            val v = display.toDoubleOrNull() ?: 0.0
                            display = fmt(v * (1.0 + gst / 100.0)); clearNext = true
                        }, label = { Text("+$gst%", fontSize = 11.sp) })
                    }
                    AssistChip(onClick = {
                        val v = display.toDoubleOrNull() ?: 0.0
                        display = fmt(v / 1.05); clearNext = true
                    }, label = { Text("-5%", fontSize = 11.sp) })
                    AssistChip(onClick = {
                        val v = display.toDoubleOrNull() ?: 0.0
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
                                        "%" -> { val v = display.toDoubleOrNull() ?: 0.0; display = fmt(v / 100.0); clearNext = true }
                                        "+", "-", "×", "÷" -> pressOp(k)
                                        "=" -> {
                                            val cur = display.toDoubleOrNull() ?: 0.0
                                            if (storedVal != null && pendingOp != null) {
                                                display = fmt(compute(storedVal!!, cur, pendingOp!!))
                                                storedVal = null; pendingOp = null; clearNext = true
                                            }
                                        }
                                        else -> pressDigit(k)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (k in listOf("+", "-", "×", "÷", "=")) BrandBlue else BgLight,
                                    contentColor = if (k in listOf("+", "-", "×", "÷", "=")) Color.White else TextDark
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.weight(1f).height(44.dp)
                            ) { Text(k, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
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
    onAutoFix: (defaultBankName: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val audit = remember(parties, items, txns, banks, loans, assets, productions) {
        AccountingEngine.auditFirm(parties, items, txns, banks, loans, assets, productions)
    }
    var assignBankName by remember(banks.size) { mutableStateOf(banks.firstOrNull()?.name ?: "") }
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
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                ReportRow("Negative Stock Items", "${audit.negativeStockCount}", if (audit.negativeStockCount > 0) SaleRed else SuccessGreen)
                ReportRow("Size Total Mismatches", "${audit.variantMismatchCount}", if (audit.variantMismatchCount > 0) WarningOrange else SuccessGreen)
                ReportRow("Unassigned Bank/UPI", "${audit.unassignedBankCount}", if (audit.unassignedBankCount > 0) WarningOrange else SuccessGreen)
                ReportRow("Deleted-Bank Refs", "${audit.orphanedBankCount}", if (audit.orphanedBankCount > 0) WarningOrange else SuccessGreen)
                ReportRow("Payment Row Drift", "${audit.badPaymentRowCount}", if (audit.badPaymentRowCount > 0) WarningOrange else SuccessGreen)
                ReportRow("Duplicate Invoice Nos", "${audit.duplicateInvNoCount}", if (audit.duplicateInvNoCount > 0) WarningOrange else SuccessGreen)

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
    var selectedGst by remember { mutableStateOf(5.0) }
    val slabs = listOf(0.0, 5.0, 12.0, 18.0, 28.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bulk Update Tax Slab", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sabhi ${items.size} items ka GST % ek saath update karein:", fontSize = 12.sp, color = TextMuted)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    slabs.forEach { s ->
                        FilterChip(selected = selectedGst == s, onClick = { selectedGst = s }, label = { Text("${s.toInt()}%") })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                onClick = { onApply(selectedGst) }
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
    onConfirmCloseFy: (
        closingFyLabel: String,
        nextFyLabel: String,
        newFyStartDate: String,
        keepArchiveCopy: Boolean,
        clearProductions: Boolean,
        clearSettledCheques: Boolean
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
    var showConfirmStep by remember { mutableStateOf(false) }

    val startYrParsed = parseFyStartYear(closingFy)
    val nextFyLabel = if (startYrParsed != null) formatFyLabelFromStartYear(startYrParsed + 1) else "New FY"
    val newFyStartDate = if (startYrParsed != null) "${startYrParsed + 1}-04-01" else {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }
    val filePreview = NativeExportUtils.sanitizeFyFileName(firm.name, closingFy)

    val pnlFy = remember(items, txns) { AccountingEngine.computePnLSummary("", "", items, txns, emptyList()) }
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
                ReportRow("Bills to Clear", "${txns.size}", SaleRed)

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
                    Text("3. Purane ${txns.size} bills clear hokar Invoice No. #1 se naya FY chalu hoga.")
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
                            clearSettledCheques
                        )
                    }
                ) { Text("Yes, Close & Start New FY") }
            },
            dismissButton = { TextButton(onClick = { showConfirmStep = false }) { Text("Back") } }
        )
    }
}
