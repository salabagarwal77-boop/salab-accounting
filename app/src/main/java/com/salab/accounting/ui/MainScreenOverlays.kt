package com.salab.accounting.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import com.salab.accounting.ui.theme.*
import com.salab.accounting.features.security.AccessRole
import com.salab.accounting.features.security.StaffModePrefs
import com.salab.accounting.features.billingpack.BillingPackPrefs
import com.salab.accounting.features.billingpack.RecurringBillsSheet
import com.salab.accounting.features.pos.QuickPosScreen
import com.salab.accounting.features.reorder.AutoReorderSheet
import com.salab.accounting.features.search.GlobalEntityType
import com.salab.accounting.features.search.GlobalSearchSheet
import com.salab.accounting.features.importcsv.BulkImportSheet
import com.salab.accounting.features.gstportal.GstComplianceSheet
import com.salab.accounting.features.tracking.BatchExpirySheet
import com.salab.accounting.features.tracking.SerialWarrantySheet
import com.salab.accounting.features.tracking.MfgYieldSheet
import com.salab.accounting.features.fieldops.JobWorkKarigarSheet
import com.salab.accounting.features.fieldops.RouteAndBeatSheet
import com.salab.accounting.features.projects.ProjectPnlSheet
import com.salab.accounting.features.projects.RentalLedgerSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

import kotlinx.coroutines.CoroutineScope
import androidx.room.withTransaction

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MainScreenOverlays(
    db: AppDatabase,
    dao: AppDao,
    st: MainScreenState,
    data: MainScreenData,
    scope: CoroutineScope
) {
    val context = LocalContext.current
    val activeFirm = data.activeFirm
    val itemCfgMain = data.itemCfgMain
    val parties = data.parties
    val items = data.items
    val txns = data.txns
    val boms = data.boms
    val productions = data.productions
    val banks = data.banks
    val cheques = data.cheques
    val loans = data.loans
    val assets = data.assets
    val godowns = data.godowns
    val liveRmRates = data.liveRmRates
    val staffPermsOv = remember(st.activeRole, st.showStaffPinDialog, st.featureRefreshTick) { StaffModePrefs.getPermissions(context) }
    val hideProfitOv = staffPermsOv.effectiveHideProfit(st.activeRole)
    val hideCostOv = staffPermsOv.effectiveHidePurchaseCost(st.activeRole)
    val hideBanksOv = staffPermsOv.effectiveHideBankBalances(st.activeRole)
    val lockDelOv = staffPermsOv.effectiveLockDelete(st.activeRole)

    // If viewing Party Details full screen (hide temporarily while creating/viewing an invoice)
    val curViewingParty = st.viewingParty
    if (curViewingParty != null && st.invoiceSheetType == null && st.editingTxn == null) {
        val p = curViewingParty
        val latestParty = parties.find { it.id == p.id } ?: p
        PartyDetailsSheet(
            firm = activeFirm,
            party = latestParty,
            banks = banks,
            partyTxns = txns.filter { AccountingEngine.txnTouchesParty(it, latestParty) },
            onBack = { st.viewingParty = null },
            onEdit = {
                st.editingParty = latestParty
                st.showPartyDialog = true
            },
            onDelete = {
                val hasLockedPartyTxn = txns.any { t ->
                    AccountingEngine.txnTouchesParty(t, latestParty) && AppPrefs.isDateLocked(context, latestParty.firmId, t.date)
                }
                if (hasLockedPartyTxn) {
                    Toast.makeText(context, "Party delete blocked: locked date (<= ${AppPrefs.getFirmLockDate(context, latestParty.firmId)}) ki entries maujood hain.", Toast.LENGTH_LONG).show()
                    return@PartyDetailsSheet
                }
                val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                val partyMetaSnapshot = Gson().toJson(AppPrefs.getPartyMeta(context, latestParty.id))
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.deleteParty(latestParty)
                        AppPrefs.addTrashEntry(
                            context,
                            TrashEntry(
                                id = latestParty.id,
                                firmId = latestParty.firmId,
                                kind = "PARTY",
                                title = latestParty.name,
                                subtitle = latestParty.phone.ifBlank { latestParty.groupName },
                                amount = latestParty.bal,
                                deletedAt = delTime,
                                payloadJson = Gson().toJson(latestParty),
                                metaJson = partyMetaSnapshot
                            )
                        )
                        AppPrefs.clearPartyMeta(context, latestParty.id)
                        withContext(Dispatchers.Main) {
                            st.viewingParty = null
                            Toast.makeText(context, "Party moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Party delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onTakePayment = {
                st.initialPartyForVoucher = latestParty
                st.paymentDialogType = "Payment-In"
            },
            onAddSale = {
                st.initialPartyForVoucher = latestParty
                st.editingInvoiceTxn = null
                st.startInvoiceInViewMode = false
                st.invoiceSheetType = "Sale"
            },
            onQuickVoucher = { vType ->
                st.initialPartyForVoucher = latestParty
                if (vType == "Payment-Out" || vType == "Payment-In") {
                    st.paymentDialogType = vType
                } else {
                    st.editingInvoiceTxn = null
                    st.startInvoiceInViewMode = false
                    st.invoiceSheetType = vType
                }
            },
            onOpenTxn = { t ->
                if (t.type in INVOICE_VOUCHER_TYPES) {
                    st.editingInvoiceTxn = t
                    st.startInvoiceInViewMode = true
                    st.invoiceSheetType = t.type
                } else {
                    st.editingTxn = t
                }
            },
            onDeleteTxn = { t ->
                if (lockDelOv) {
                    Toast.makeText(context, "Staff Mode me delete locked hai", Toast.LENGTH_SHORT).show()
                    return@PartyDetailsSheet
                }
                if (AppPrefs.isDateLocked(context, t.firmId, t.date)) {
                    Toast.makeText(context, "Locked entry (<= ${AppPrefs.getFirmLockDate(context, t.firmId)}) delete nahi ho sakti.", Toast.LENGTH_LONG).show()
                    return@PartyDetailsSheet
                }
                val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = AccountingEngine.safeParseBillLines(t.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(t.firmId), affIds)
                        AccountingEngine.deleteTransaction(db, t, opRates)
                        AppPrefs.addTrashEntry(
                            context,
                            TrashEntry(
                                id = t.id,
                                firmId = t.firmId,
                                kind = "TXN",
                                title = "${t.type} #${t.no.ifBlank { "-" }}",
                                subtitle = t.partyName.ifBlank { t.date },
                                amount = t.total,
                                deletedAt = delTime,
                                payloadJson = Gson().toJson(t)
                            )
                        )
                        AppPrefs.removeReconciledTxnId(context, t.firmId, t.id)
                        AppPrefs.recordAuditLog(context, t.firmId, "DELETE", t.type, t.no, t.partyName, t.total, 0.0, "Date: ${t.date}")
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "${t.type} moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    val curInvType = st.invoiceSheetType
    if (curInvType != null && activeFirm != null) {
        val curPfx = AppPrefs.getFirmPrefixes(context, activeFirm.id).prefixFor(curInvType).trim().ifBlank { if (curInvType == "Sale") activeFirm.invPrefix else "" }
        val curFyStart = AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, activeFirm.id))
        val nextNo = AccountingEngine.nextVoucherNumber(txns, curInvType, activeFirm.invStart, prefix = curPfx, fyStartDate = curFyStart)
        val prevEdit = st.editingInvoiceTxn
        InvoiceEntrySheet(
            firm = activeFirm,
            type = curInvType,
            nextNo = nextNo,
            parties = parties,
            items = items,
            txns = txns,
            banks = banks,
            godowns = godowns,
            editingTxn = prevEdit,
            initialParty = st.initialPartyForVoucher,
            startInViewMode = st.startInvoiceInViewMode,
            prefillTxn = st.prefillInvoiceTxn,
            recurringSourceTemplate = st.activeRecurringTemplate,
            onRecurringGenerated = { tpl, genDate ->
                BillingPackPrefs.advanceTemplateCycle(context, tpl.id, genDate)
                st.featureRefreshTick += 1
            },
            onBack = {
                st.invoiceSheetType = null
                st.editingInvoiceTxn = null
                st.prefillInvoiceTxn = null
                st.activeRecurringTemplate = null
                st.activeBeatOrderToConvert = null
                st.startInvoiceInViewMode = false
                st.initialPartyForVoucher = null
            },
            onQuickAddParty = { newP ->
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.insertParty(newP)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Party Added: ${newP.name}", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Party add failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            hideProfit = hideProfitOv,
            lockDelete = lockDelOv,
            onDeleteTxn = { target ->
                if (lockDelOv) {
                    Toast.makeText(context, "Staff Mode me delete locked hai", Toast.LENGTH_SHORT).show()
                    return@InvoiceEntrySheet
                }
                if (AppPrefs.isDateLocked(context, target.firmId, target.date)) {
                    Toast.makeText(context, "Locked entry (<= ${AppPrefs.getFirmLockDate(context, target.firmId)}) delete nahi ho sakti.", Toast.LENGTH_LONG).show()
                    return@InvoiceEntrySheet
                }
                val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = AccountingEngine.safeParseBillLines(target.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(target.firmId), affIds)
                        AccountingEngine.deleteTransaction(db, target, opRates)
                        AppPrefs.addTrashEntry(
                            context,
                            TrashEntry(
                                id = target.id,
                                firmId = target.firmId,
                                kind = "TXN",
                                title = "${target.type} #${target.no.ifBlank { "-" }}",
                                subtitle = target.partyName.ifBlank { target.date },
                                amount = target.total,
                                deletedAt = delTime,
                                payloadJson = Gson().toJson(target)
                            )
                        )
                        AppPrefs.removeReconciledTxnId(context, target.firmId, target.id)
                        AppPrefs.recordAuditLog(context, target.firmId, "DELETE", target.type, target.no, target.partyName, target.total, 0.0, "Date: ${target.date}")
                        withContext(Dispatchers.Main) {
                            st.invoiceSheetType = null
                            st.editingInvoiceTxn = null
                            st.startInvoiceInViewMode = false
                            st.initialPartyForVoucher = null
                            Toast.makeText(context, "${target.type} #${target.no} moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onConvertTxn = { target, destType ->
                val convDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val targetIsLocked = target.type !in AccountingEngine.NON_POSTING_TYPES &&
                    AppPrefs.isDateLocked(context, activeFirm.id, target.date)
                if (AppPrefs.isDateLocked(context, activeFirm.id, convDate) || targetIsLocked) {
                    Toast.makeText(
                        context,
                        "Date locked (<= ${AppPrefs.getFirmLockDate(context, activeFirm.id)}). Conversion blocked.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@InvoiceEntrySheet
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = AccountingEngine.safeParseBillLines(target.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(activeFirm.id), affIds)
                        val convFyStart = AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, activeFirm.id))
                        val converted = AccountingEngine.convertTransaction(
                            db = db,
                            firm = activeFirm,
                            target = target,
                            destType = destType,
                            newDate = convDate,
                            customPrefix = AppPrefs.getFirmPrefixes(context, activeFirm.id).prefixFor(destType),
                            openingRates = opRates,
                            keepOriginalDoc = true,
                            fyStartDate = convFyStart
                        )
                        withContext(Dispatchers.Main) {
                            st.invoiceSheetType = null
                            st.editingInvoiceTxn = null
                            st.startInvoiceInViewMode = false
                            st.initialPartyForVoucher = null
                            val keptMsg = if (target.type in AccountingEngine.NON_POSTING_TYPES) " (original kept)" else ""
                            Toast.makeText(context, "Converted to $destType #${converted.no}$keptMsg!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Convert failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onSave = { _, _, _ -> },
            onSaveWithCallback = { txn, _, _, onSaved ->
                if (AppPrefs.isDateLocked(context, txn.firmId, txn.date) || (prevEdit != null && AppPrefs.isDateLocked(context, prevEdit.firmId, prevEdit.date))) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, txn.firmId)}). Utilities → Date / FY Lock check karein.", Toast.LENGTH_LONG).show()
                    return@InvoiceEntrySheet
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = buildSet {
                            prevEdit?.let { pe -> AccountingEngine.safeParseBillLines(pe.itemsJson).forEach { if (it.itemId > 0L) add(it.itemId) } }
                            AccountingEngine.safeParseBillLines(txn.itemsJson).forEach { if (it.itemId > 0L) add(it.itemId) }
                        }
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(txn.firmId), affIds)
                        val beatToMark = if (prevEdit == null) st.activeBeatOrderToConvert else null
                        val persistedTxn = if (prevEdit != null) {
                            val rep = AccountingEngine.replaceTransaction(db, prevEdit, txn, opRates)
                            val diffNote = buildString {
                                if (prevEdit.date != txn.date) append("Date ${prevEdit.date}→${txn.date} ")
                                if (prevEdit.partyName != txn.partyName) append("Party ${prevEdit.partyName}→${txn.partyName} ")
                                if (isEmpty()) append("Date: ${txn.date}")
                            }.trim()
                            AppPrefs.recordAuditLog(context, txn.firmId, "EDIT", rep.type, rep.no, rep.partyName, prevEdit.total, rep.total, diffNote)
                            rep
                        } else {
                            AccountingEngine.saveNewTransaction(db, txn, opRates)
                        }
                        if (prevEdit == null && persistedTxn.type == "Sale" && itemCfgMain.updateSalePriceFromTxn) {
                            AccountingEngine.safeParseBillLines(persistedTxn.itemsJson).forEach { line ->
                                val isPrimaryUnit = line.baseQty <= 0.0 || kotlin.math.abs(line.baseQty - line.qty) < 0.001
                                if (isPrimaryUnit && line.itemId != 0L && line.rate > 0.0) {
                                    dao.getItemById(line.itemId)?.let { curItem ->
                                        val activeVKeys = line.variantQtys?.filterValues { it > 0.0 }?.keys.orEmpty()
                                        val singleTargetVar = when {
                                            line.variantName.isNotBlank() -> line.variantName.trim()
                                            activeVKeys.size == 1 -> activeVKeys.first().trim()
                                            else -> ""
                                        }
                                        val hasMultiVars = activeVKeys.size > 1
                                        when {
                                            singleTargetVar.isNotEmpty() -> {
                                                val updVars = parseVariants(curItem.variantsJson).map { v ->
                                                    if (v.name.equals(singleTargetVar, true)) {
                                                        if (itemCfgMain.wholesalePriceEnabled && v.wholeRate > 0.0) v.copy(wholeRate = line.rate) else v.copy(rate = line.rate)
                                                    } else v
                                                }
                                                dao.insertItem(curItem.copy(variantsJson = variantsToJson(updVars)))
                                            }
                                            hasMultiVars -> {
                                                // Do not overwrite base item rate from a blended multi-size line.
                                            }
                                            else -> {
                                                val upd = if (itemCfgMain.wholesalePriceEnabled && curItem.wholeRate > 0.0) curItem.copy(wholeRate = line.rate) else curItem.copy(saleRate = line.rate)
                                                dao.insertItem(upd)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (beatToMark != null) {
                            dao.insertBeatOrder(beatToMark.copy(status = "Converted"))
                        }
                        withContext(Dispatchers.Main) {
                            st.invoiceSheetType = null
                            st.editingInvoiceTxn = null
                            st.prefillInvoiceTxn = null
                            st.activeRecurringTemplate = null
                            st.activeBeatOrderToConvert = null
                            st.startInvoiceInViewMode = false
                            st.initialPartyForVoucher = null
                            if (st.viewingParty == null) st.selectedTab = "txns"
                            st.justSavedTxn = persistedTxn
                            if (beatToMark != null && beatToMark.collectedAmt > 0.005) {
                                st.pendingBeatReceiptOrder = beatToMark
                            }
                            Toast.makeText(context, "${persistedTxn.type} #${persistedTxn.no} Saved!", Toast.LENGTH_SHORT).show()
                            onSaved(persistedTxn)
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

    val curViewItem = st.viewingItem
    if (curViewItem != null && activeFirm != null && !st.showItemEditor && !st.showManufacturing && st.invoiceSheetType == null && st.editingTxn == null) {
        val latestItem = items.find { it.id == curViewItem.id } ?: curViewItem
        ItemDetailsSheet(
            firm = activeFirm,
            item = latestItem,
            boms = boms,
            txns = txns,
            productions = productions,
            liveRmRates = liveRmRates,
            onBack = { st.viewingItem = null },
            onEditItem = {
                st.editingItem = latestItem
                st.showItemEditor = true
            },
            onOpenSizeMatrix = {
                st.matrixItem = latestItem
            },
            onAdjustStock = { vName ->
                st.adjustingVariantName = vName
                st.adjustingItem = latestItem
            },
            onManufacture = { vName ->
                st.mfgDirectFgId = latestItem.id
                st.mfgDirectVariant = vName
                st.mfgStartInProduce = true
                st.mfgStartInBomEditor = false
                st.mfgEditingProd = null
                st.showManufacturing = true
            },
            onOpenTxn = { t ->
                if (t.type in INVOICE_VOUCHER_TYPES) {
                    st.editingInvoiceTxn = t
                    st.startInvoiceInViewMode = true
                    st.initialPartyForVoucher = null
                    st.invoiceSheetType = t.type
                } else {
                    st.editingTxn = t
                }
            },
            onEditProduction = { p ->
                st.mfgDirectFgId = p.fgId
                st.mfgDirectVariant = AccountingEngine.parseProdVariant(p)
                st.mfgStartInProduce = false
                st.mfgStartInBomEditor = false
                st.mfgEditingProd = p
                st.showManufacturing = true
            },
            hidePurchaseCost = hideCostOv,
            lockDelete = lockDelOv,
            onDeleteItem = {
                if (lockDelOv) {
                    Toast.makeText(context, "Staff Mode me item delete locked hai", Toast.LENGTH_SHORT).show()
                    return@ItemDetailsSheet
                }
                val hasLockedItemRef = txns.any { t ->
                    AppPrefs.isDateLocked(context, latestItem.firmId, t.date) &&
                        (AccountingEngine.safeParseBillLines(t.itemsJson).any { it.itemId == latestItem.id } ||
                            AccountingEngine.parseStockAdjLink(t.note)?.itemId == latestItem.id)
                } || productions.any { p ->
                    AppPrefs.isDateLocked(context, latestItem.firmId, p.date) &&
                        (p.fgId == latestItem.id || AccountingEngine.parseProdUsedList(p.note).any { it.itemId == latestItem.id })
                }
                if (hasLockedItemRef) {
                    Toast.makeText(context, "Item delete blocked: locked date (<= ${AppPrefs.getFirmLockDate(context, latestItem.firmId)}) ke bills/batches me use hua hai.", Toast.LENGTH_LONG).show()
                    return@ItemDetailsSheet
                }
                val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                val itemMetaSnapshot = Gson().toJson(AppPrefs.getItemMeta(context, latestItem.id))
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.deleteItem(latestItem)
                        AppPrefs.addTrashEntry(
                            context,
                            TrashEntry(
                                id = latestItem.id,
                                firmId = latestItem.firmId,
                                kind = "ITEM",
                                title = latestItem.name,
                                subtitle = "Stock: ${latestItem.stock} ${latestItem.unit}",
                                amount = latestItem.saleRate,
                                deletedAt = delTime,
                                payloadJson = Gson().toJson(latestItem),
                                metaJson = itemMetaSnapshot
                            )
                        )
                        AppPrefs.clearItemMeta(context, latestItem.id)
                        withContext(Dispatchers.Main) {
                            st.viewingItem = null
                            Toast.makeText(context, "Item moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Item delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    val itemEditorFirmId = st.activeFirmId
    if (st.showItemEditor && itemEditorFirmId != null && !st.showManufacturing) {
        ItemEditorScreen(
            firmId = itemEditorFirmId,
            existing = st.editingItem,
            boms = boms,
            onBack = {
                st.showItemEditor = false
                st.editingItem = null
            },
            onOpenBomEditor = { savedItm, vName ->
                st.showItemEditor = false
                st.editingItem = savedItm
                st.viewingItem = savedItm
                st.mfgDirectFgId = savedItm.id
                st.mfgDirectVariant = vName
                st.mfgStartInProduce = false
                st.mfgStartInBomEditor = true
                st.mfgEditingProd = null
                st.showManufacturing = true
            },
            onDelete = st.editingItem?.let { delItm ->
                {
                    val hasLockedItemRef = txns.any { t ->
                        AppPrefs.isDateLocked(context, delItm.firmId, t.date) &&
                            (AccountingEngine.safeParseBillLines(t.itemsJson).any { it.itemId == delItm.id } ||
                                AccountingEngine.parseStockAdjLink(t.note)?.itemId == delItm.id)
                    } || productions.any { p ->
                        AppPrefs.isDateLocked(context, delItm.firmId, p.date) &&
                            (p.fgId == delItm.id || AccountingEngine.parseProdUsedList(p.note).any { it.itemId == delItm.id })
                    }
                    if (hasLockedItemRef) {
                        Toast.makeText(context, "Item delete blocked: locked date (<= ${AppPrefs.getFirmLockDate(context, delItm.firmId)}) ke bills/batches me use hua hai.", Toast.LENGTH_LONG).show()
                    } else {
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        val itemMetaSnapshot = Gson().toJson(AppPrefs.getItemMeta(context, delItm.id))
                        scope.launch(Dispatchers.IO) {
                            try {
                                dao.deleteItem(delItm)
                                AppPrefs.addTrashEntry(
                                    context,
                                    TrashEntry(
                                        id = delItm.id,
                                        firmId = delItm.firmId,
                                        kind = "ITEM",
                                        title = delItm.name,
                                        subtitle = "Stock: ${delItm.stock} ${delItm.unit}",
                                        amount = delItm.saleRate,
                                        deletedAt = delTime,
                                        payloadJson = Gson().toJson(delItm),
                                        metaJson = itemMetaSnapshot
                                    )
                                )
                                AppPrefs.clearItemMeta(context, delItm.id)
                                withContext(Dispatchers.Main) {
                                    st.showItemEditor = false
                                    st.editingItem = null
                                    if (st.viewingItem?.id == delItm.id) st.viewingItem = null
                                    Toast.makeText(context, "Item moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Item delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }
            },
            onSave = { updatedItem, renamedVariantMap ->
                val dt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val orig = st.editingItem
                val fid = st.activeFirmId ?: return@ItemEditorScreen
                scope.launch(Dispatchers.IO) {
                    try {
                        AccountingEngine.saveItemWithVariantAudit(db, fid, orig, updatedItem, dt, renamedVariantMap)
                        withContext(Dispatchers.Main) {
                            if (st.viewingItem?.id == updatedItem.id) st.viewingItem = updatedItem
                            st.showItemEditor = false
                            st.editingItem = null
                            Toast.makeText(context, if (orig == null) "Item Added!" else "Item Updated!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Item save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    val mfgFirmId = st.activeFirmId
    if (st.showManufacturing && mfgFirmId != null) {
        ManufacturingSheet(
            firmId = mfgFirmId,
            firm = activeFirm,
            items = items,
            boms = boms,
            productions = productions,
            banks = banks,
            godowns = godowns,
            txns = txns,
            initialFgItemId = st.mfgDirectFgId,
            initialVariantName = st.mfgDirectVariant,
            startInProduce = st.mfgStartInProduce,
            startInBomEditor = st.mfgStartInBomEditor,
            initialEditingProd = st.mfgEditingProd,
            onBack = {
                st.showManufacturing = false
                st.mfgDirectFgId = null
                st.mfgDirectVariant = ""
                st.mfgStartInProduce = false
                st.mfgStartInBomEditor = false
                st.mfgEditingProd = null
            },
            onSaveBom = { bom ->
                val fid = st.activeFirmId ?: return@ManufacturingSheet
                scope.launch(Dispatchers.IO) {
                    try {
                        val oldBom = dao.getBomById(bom.id)
                        val (savedBom, mergedDups) = AccountingEngine.saveBomUnique(db, bom)
                        if (oldBom != null || mergedDups > 0) {
                            val diff = buildString {
                                if (oldBom != null && oldBom.fgName != savedBom.fgName) append("FG ${oldBom.fgName}→${savedBom.fgName} ")
                                if (oldBom != null && oldBom.variantName != savedBom.variantName) append("Var ${oldBom.variantName.ifBlank { "Common" }}→${savedBom.variantName.ifBlank { "Common" }} ")
                                if (oldBom != null && kotlin.math.abs(oldBom.outQty - savedBom.outQty) > 0.0001) append("OutQty ${oldBom.outQty}→${savedBom.outQty} ")
                                if (mergedDups > 0) append("Merged $mergedDups duplicate BOM(s) ")
                                if (isEmpty()) append("OutQty: ${savedBom.outQty}")
                            }.trim()
                            AppPrefs.recordAuditLog(
                                context, fid, "EDIT", "BOM Formula",
                                savedBom.variantName.ifBlank { "Common" }, savedBom.fgName,
                                oldBom?.let { bomBatchCost(it) } ?: 0.0, bomBatchCost(savedBom), diff
                            )
                        }
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, if (oldBom != null) "BOM Formula Updated!" else "New BOM Formula Saved!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "BOM save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onDeleteBom = { bom ->
                scope.launch(Dispatchers.IO) {
                    try {
                        val oldCost = bomBatchCost(bom)
                        dao.deleteBom(bom)
                        AppPrefs.recordAuditLog(
                            context, bom.firmId, "DELETE", "BOM Formula",
                            bom.variantName.ifBlank { "Common" }, bom.fgName,
                            oldCost, 0.0, "OutQty: ${bom.outQty}"
                        )
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "BOM Formula Deleted", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "BOM delete failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            },
            onDeduplicateBoms = {
                val fid = mfgFirmId
                scope.launch(Dispatchers.IO) {
                    val removed = AccountingEngine.deduplicateBomsForFirm(db, fid)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context,
                            if (removed > 0) "$removed duplicate BOM formula hata diye gaye!" else "Koi duplicate BOM nahi mila",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            },
            onProduceBatch = { bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, alsoUpdateBom, gdnName, onResult ->
                val fid = mfgFirmId
                if (AppPrefs.isDateLocked(context, fid, dt)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, fid)}).", Toast.LENGTH_LONG).show()
                    onResult(false)
                    return@ManufacturingSheet
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = buildSet {
                            if (bom.fgId > 0L) add(bom.fgId)
                            matsBatch.forEach { if (it.itemId > 0L) add(it.itemId) }
                        }
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(fid), affIds)
                        AccountingEngine.applyBomProduction(
                            db = db,
                            firmId = fid,
                            bom = bom,
                            qtyToProduce = qty,
                            mats = matsBatch,
                            extraOverheadBatch = extrasBatch.sumOf { it.amount },
                            date = dt,
                            variantNameOverride = vName,
                            extraCosts = extrasBatch,
                            alreadyScaledForBatch = true,
                            payMode = payMode,
                            bankName = bankName,
                            userNote = note,
                            openingRates = opRates,
                            godownName = gdnName
                        )
                        var bomSyncErr: String? = null
                        if (alsoUpdateBom && bom.id != 0L) {
                            try {
                                val oldBom = dao.getBomById(bom.id)
                                if (oldBom != null && oldBom.fgId == bom.fgId && oldBom.variantName.trim().equals(vName.trim(), ignoreCase = true)) {
                                    val (targetOutQty, f) = AccountingEngine.computeSafeBomSyncFactor(oldBom.outQty, qty)
                                    val normMats = matsBatch.map { m -> m.copy(qty = m.qty * f) }
                                    val normExtras = extrasBatch.map { e -> e.copy(amount = e.amount * f) }
                                    val updatedBom = oldBom.copy(
                                        fgName = bom.fgName,
                                        variantName = vName.trim(),
                                        outQty = targetOutQty,
                                        materialsJson = Gson().toJson(normMats),
                                        extraListJson = Gson().toJson(normExtras)
                                    )
                                    val (savedBom, _) = AccountingEngine.saveBomUnique(db, updatedBom)
                                    AppPrefs.recordAuditLog(
                                        context, fid, "EDIT", "BOM Formula",
                                        savedBom.variantName.ifBlank { "Common" }, savedBom.fgName,
                                        bomBatchCost(oldBom), bomBatchCost(savedBom),
                                        "Updated from Production Batch ($dt)"
                                    )
                                }
                            } catch (be: Exception) {
                                bomSyncErr = be.message ?: "BOM update error"
                            }
                        }
                        withContext(Dispatchers.Main) {
                            val vSuffix = if (vName.isNotBlank()) " ($vName)" else ""
                            if (bomSyncErr != null) {
                                Toast.makeText(context, "Produced $qty ${bom.fgName}$vSuffix, par BOM update fail hua: $bomSyncErr", Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, "Produced $qty ${bom.fgName}$vSuffix!", Toast.LENGTH_SHORT).show()
                            }
                            onResult(true)
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Production failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            onResult(false)
                        }
                    }
                }
            },
            onUpdateProduction = { oldProd, bom, qty, matsBatch, extrasBatch, dt, vName, payMode, bankName, note, gdnName, onResult ->
                val fid = mfgFirmId
                if (AppPrefs.isDateLocked(context, fid, oldProd.date) || AppPrefs.isDateLocked(context, fid, dt)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, fid)}).", Toast.LENGTH_LONG).show()
                    onResult(false)
                    return@ManufacturingSheet
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val affIds = buildSet {
                            if (oldProd.fgId > 0L) add(oldProd.fgId)
                            AccountingEngine.parseProdUsedList(oldProd.note).forEach { if (it.itemId > 0L) add(it.itemId) }
                            if (bom.fgId > 0L) add(bom.fgId)
                            matsBatch.forEach { if (it.itemId > 0L) add(it.itemId) }
                        }
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(fid), affIds)
                        AccountingEngine.replaceProductionBatch(
                            db = db,
                            oldProd = oldProd,
                            firmId = fid,
                            bom = bom,
                            qtyToProduce = qty,
                            matsBatch = matsBatch,
                            extrasBatch = extrasBatch,
                            date = dt,
                            variantName = vName,
                            payMode = payMode,
                            bankName = bankName,
                            userNote = note,
                            openingRates = opRates,
                            godownName = gdnName
                        )
                        val newCost = AccountingEngine.round2(
                            matsBatch.sumOf { it.qty * it.rate } + extrasBatch.sumOf { it.amount }
                        )
                        val oldVar = AccountingEngine.parseProdVariant(oldProd)
                        val oldPay = AccountingEngine.parseProdPayMode(oldProd)
                        val newPaySummary = AccountingEngine.summarizeExtraPayMode(extrasBatch, payMode, bankName).first
                        val diff = buildString {
                            if (oldProd.date != dt) append("Date ${oldProd.date}→$dt ")
                            if (kotlin.math.abs(oldProd.qtyProduced - qty) > 0.0001) append("Qty ${oldProd.qtyProduced}→$qty ")
                            if (oldVar != vName) append("Var ${oldVar.ifBlank { "Common" }}→${vName.ifBlank { "Common" }} ")
                            if (oldPay != newPaySummary) append("Pay $oldPay→$newPaySummary ")
                            if (isEmpty()) append("Date: $dt • Qty: $qty")
                        }.trim()
                        AppPrefs.recordAuditLog(
                            context, fid, "EDIT", "Manufacturing",
                            vName.ifBlank { "Batch" }, bom.fgName,
                            oldProd.totalCost, newCost, diff
                        )
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Manufacturing Batch Updated!", Toast.LENGTH_SHORT).show()
                            onResult(true)
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Batch update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                            onResult(false)
                        }
                    }
                }
            },
            onDeleteProduction = { prod ->
                if (AppPrefs.isDateLocked(context, prod.firmId, prod.date)) {
                    Toast.makeText(context, "Locked batch (<= ${AppPrefs.getFirmLockDate(context, prod.firmId)}) delete nahi ho sakta.", Toast.LENGTH_LONG).show()
                    return@ManufacturingSheet
                }
                scope.launch(Dispatchers.IO) {
                    try {
                        val pVar = AccountingEngine.parseProdVariant(prod)
                        val linkedOh = dao.getTxnsForFirm(prod.firmId).filter { AccountingEngine.parseProdId(it.note) == prod.id }
                        val gTrash = Gson()
                        val delTime = SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date())
                        val affIds = buildSet {
                            if (prod.fgId > 0L) add(prod.fgId)
                            AccountingEngine.parseProdUsedList(prod.note).forEach { if (it.itemId > 0L) add(it.itemId) }
                        }
                        val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(prod.firmId), affIds)
                        AccountingEngine.rollbackAndDeleteProduction(db, prod, opRates)
                        AppPrefs.addTrashEntry(
                            context,
                            TrashEntry(
                                id = prod.id,
                                firmId = prod.firmId,
                                kind = "PRODUCTION",
                                title = "${prod.fgName}${if (pVar.isNotBlank()) " ($pVar)" else ""} (+${prod.qtyProduced})",
                                subtitle = "Date: ${prod.date}${if (linkedOh.isNotEmpty()) " • ${linkedOh.size} OH entry" else ""}",
                                amount = prod.totalCost,
                                deletedAt = delTime,
                                payloadJson = gTrash.toJson(prod),
                                metaJson = if (linkedOh.isNotEmpty()) gTrash.toJson(linkedOh) else ""
                            )
                        )
                        AppPrefs.recordAuditLog(
                            context, prod.firmId, "DELETE", "Manufacturing",
                            pVar.ifBlank { "Batch" }, prod.fgName,
                            prod.totalCost, 0.0, "Date: ${prod.date} • Qty: ${prod.qtyProduced}"
                        )
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Production moved to Recycle Bin & stock restored!", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Rollback failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    if (st.showReports && activeFirm != null) {
        ReportsAndExportsSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            txns = txns,
            boms = boms,
            banks = banks,
            productions = productions,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            initialReportId = st.reportsInitialId,
            onBack = { st.showReports = false; st.reportsInitialId = null }
        )
    }

    st.editingTxn?.let { t ->
        if (activeFirm != null) {
            val pObj = parties.find { it.id == t.partyId } ?: parties.find { t.partyName.isNotBlank() && it.name.equals(t.partyName, ignoreCase = true) }
            val pShip = pObj?.shipAddr ?: ""
            TransactionDetailEditSheet(
                firm = activeFirm,
                txn = t,
                dao = dao,
                banks = banks,
                partyShipAddr = pShip,
                party = pObj,
                onEditFullItems = {
                    st.editingInvoiceTxn = t
                    st.startInvoiceInViewMode = false
                    st.initialPartyForVoucher = null
                    st.invoiceSheetType = t.type
                    st.editingTxn = null
                },
                onBack = {
                    st.editingTxn = null
                    when (st.returnToMoneySheet) {
                        "cash" -> { st.showCashInHand = true; st.returnToMoneySheet = null }
                        "bank" -> { st.showBankAccounts = true; st.returnToMoneySheet = null }
                    }
                }
            )
        }
    }
    if (st.showRateCardEditor && activeFirm != null) {
        RateCardEditorSheet(
            firm = activeFirm,
            items = items,
            onBack = { st.showRateCardEditor = false },
            onSaveItem = { upd ->
                scope.launch(Dispatchers.IO) {
                    try {
                        dao.insertItem(upd)
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "Rate update failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }
    val deskFirmId = st.activeFirmId
    if (st.showDeskCrud && deskFirmId != null) {
        DeskCrudManagerSheet(
            firmId = deskFirmId,
            banks = banks,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            items = items,
            parties = parties,
            dao = dao,
            initialSection = st.deskInitialSection,
            openAddOnStart = st.deskOpenAddOnStart,
            onBack = { st.showDeskCrud = false; st.deskOpenAddOnStart = false }
        )
    }
    if (st.showDashboard && activeFirm != null) {
        BusinessDashboardSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            txns = txns,
            banks = banks,
            cheques = cheques,
            loans = loans,
            assets = assets,
            productions = productions,
            onBack = { st.showDashboard = false },
            onOpenCash = { st.showDashboard = false; st.openCashAdjustOnStart = false; st.showCashInHand = true },
            onOpenBanks = { st.showDashboard = false; st.openAddBankOnStart = false; st.showBankAccounts = true },
            onOpenReports = { st.showDashboard = false; st.reportsInitialId = null; st.showReports = true },
            onOpenBom = { st.showDashboard = false; st.mfgDirectFgId = null; st.mfgDirectVariant = ""; st.mfgStartInProduce = false; st.mfgStartInBomEditor = false; st.mfgEditingProd = null; st.showManufacturing = true },
            onOpenPartyPerformance = { st.showDashboard = false; st.showPartyPerformance = true },
            onOpenItemPerformance = { st.showDashboard = false; st.showItemPerformance = true },
            onOpenReorder = { st.showDashboard = false; st.showAutoReorderSheet = true }
        )
    }
    if (st.showPartyPerformance && activeFirm != null) {
        PartyPerformanceSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            txns = txns,
            boms = boms,
            banks = banks,
            productions = productions,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            onOpenParty = { p -> st.showPartyPerformance = false; st.viewingParty = p },
            onBack = { st.showPartyPerformance = false }
        )
    }
    if (st.showItemPerformance && activeFirm != null) {
        ItemPerformanceSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            txns = txns,
            boms = boms,
            banks = banks,
            productions = productions,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            onOpenItem = { itm -> st.showItemPerformance = false; st.viewingItem = itm },
            onBack = { st.showItemPerformance = false }
        )
    }
    if (!hideBanksOv && st.showCashInHand && activeFirm != null) {
        CashInHandSheet(
            firm = activeFirm,
            txns = txns,
            banks = banks,
            dao = dao,
            openAdjustOnStart = st.openCashAdjustOnStart,
            onBack = { st.showCashInHand = false; st.openCashAdjustOnStart = false },
            onEditNormalTxn = { t -> st.returnToMoneySheet = "cash"; st.showCashInHand = false; st.editingTxn = t }
        )
    }
    if (st.showGlobalSearch && activeFirm != null) {
        GlobalSearchSheet(
            parties = parties,
            items = items,
            txns = txns,
            banks = banks,
            cheques = cheques,
            loans = loans,
            assets = assets,
            godowns = godowns,
            includeItems = itemCfgMain.enableItem,
            hidePurchaseCost = hideCostOv,
            hideBankCash = hideBanksOv,
            lockSettings = staffPermsOv.effectiveLockSettingsAndBackup(st.activeRole),
            onSelectResult = { res ->
                st.showGlobalSearch = false
                when (res.entityType) {
                    GlobalEntityType.PARTY -> {
                        parties.find { it.id == res.id }?.let { st.viewingParty = it }
                    }
                    GlobalEntityType.ITEM -> {
                        items.find { it.id == res.id }?.let { st.viewingItem = it }
                    }
                    GlobalEntityType.TXN -> {
                        txns.find { it.id == res.id }?.let { t ->
                            if (t.type in INVOICE_VOUCHER_TYPES) {
                                st.editingInvoiceTxn = t
                                st.startInvoiceInViewMode = true
                                st.initialPartyForVoucher = null
                                st.invoiceSheetType = t.type
                            } else {
                                st.editingTxn = t
                            }
                        }
                    }
                    GlobalEntityType.BANK -> {
                        st.openAddBankOnStart = false
                        st.showBankAccounts = true
                    }
                    GlobalEntityType.CHEQUE -> {
                        st.deskInitialSection = "cheques"
                        st.deskOpenAddOnStart = false
                        st.showDeskCrud = true
                    }
                    GlobalEntityType.LOAN -> {
                        st.deskInitialSection = "loans"
                        st.deskOpenAddOnStart = false
                        st.showDeskCrud = true
                    }
                    GlobalEntityType.ASSET -> {
                        st.deskInitialSection = "assets"
                        st.deskOpenAddOnStart = false
                        st.showDeskCrud = true
                    }
                    GlobalEntityType.GODOWN -> {
                        st.deskInitialSection = "godowns"
                        st.deskOpenAddOnStart = false
                        st.showDeskCrud = true
                    }
                }
            },
            onOpenFeatureHub = {
                st.showGlobalSearch = false
                st.showFeatureHub = true
            },
            onFeatureToggled = {
                st.featureRefreshTick += 1
            },
            onBack = { st.showGlobalSearch = false }
        )
    }
    if (st.showProjectPnlSheet && activeFirm != null) {
        ProjectPnlSheet(
            firm = activeFirm,
            parties = parties,
            projects = data.projectSites,
            entries = data.projectEntries,
            hideProfit = hideProfitOv,
            hidePurchaseCost = hideCostOv,
            lockDelete = lockDelOv,
            onSaveProject = { dao.insertProjectSite(it) },
            onDeleteProject = { site ->
                db.withTransaction {
                    dao.deleteProjectEntriesByProject(site.id)
                    dao.deleteProjectSite(site)
                }
            },
            onSaveEntry = { dao.insertProjectEntry(it) },
            onDeleteEntry = { dao.deleteProjectEntry(it) },
            onBack = { st.showProjectPnlSheet = false }
        )
    }
    if (st.showRentalLedgerSheet && activeFirm != null) {
        RentalLedgerSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            rentals = data.rentalLedgers,
            lockDelete = lockDelOv,
            onSaveRental = { dao.insertRentalLedger(it) },
            onDeleteRental = { dao.deleteRentalLedger(it) },
            onBack = { st.showRentalLedgerSheet = false }
        )
    }
    if (st.showJobWorkSheet && activeFirm != null) {
        JobWorkKarigarSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            challans = data.jobWorkChallans,
            hidePurchaseCost = hideCostOv,
            lockDelete = lockDelOv,
            onSaveChallan = { dao.insertJobWorkChallan(it) },
            onDeleteChallan = { dao.deleteJobWorkChallan(it) },
            onBack = { st.showJobWorkSheet = false }
        )
    }
    if (st.showRouteBeatSheet && activeFirm != null) {
        RouteAndBeatSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            assignments = data.routeAssignments,
            beatOrders = data.beatOrders,
            lockDelete = lockDelOv,
            onSaveAssignment = { dao.insertRouteAssignment(it) },
            onDeleteAssignment = { dao.deleteRouteAssignment(it) },
            onSaveBeatOrder = { dao.insertBeatOrder(it) },
            onSaveBeatOrdersBatch = { dao.insertBeatOrders(it) },
            onDeleteBeatOrder = { dao.deleteBeatOrder(it) },
            onOpenAsSaleOrder = { draftOrder, party ->
                st.showRouteBeatSheet = false
                st.editingInvoiceTxn = null
                st.startInvoiceInViewMode = false
                st.initialPartyForVoucher = party
                st.prefillInvoiceTxn = draftOrder
                st.activeRecurringTemplate = null
                st.activeBeatOrderToConvert = null
                st.invoiceSheetType = "Sale Order"
            },
            onOpenBeatOrderAsSaleOrder = { bo, draftOrder, party ->
                st.showRouteBeatSheet = false
                st.editingInvoiceTxn = null
                st.startInvoiceInViewMode = false
                st.initialPartyForVoucher = party
                st.prefillInvoiceTxn = draftOrder
                st.activeRecurringTemplate = null
                st.activeBeatOrderToConvert = bo
                st.invoiceSheetType = "Sale Order"
            },
            onBack = { st.showRouteBeatSheet = false }
        )
    }
    if (st.showBatchExpirySheet && activeFirm != null) {
        BatchExpirySheet(
            firmId = activeFirm.id,
            items = items,
            batches = data.itemBatches,
            hidePurchaseCost = hideCostOv,
            lockDelete = lockDelOv,
            onSaveBatch = { dao.insertItemBatch(it) },
            onDeleteBatch = { dao.deleteItemBatch(it) },
            onBack = { st.showBatchExpirySheet = false }
        )
    }
    if (st.showSerialWarrantySheet && activeFirm != null) {
        SerialWarrantySheet(
            firmId = activeFirm.id,
            items = items,
            serials = data.itemSerials,
            lockDelete = lockDelOv,
            onSaveSerial = { dao.insertItemSerial(it) },
            onDeleteSerial = { dao.deleteItemSerial(it) },
            onBack = { st.showSerialWarrantySheet = false }
        )
    }
    if (st.showMfgYieldSheet && activeFirm != null) {
        MfgYieldSheet(
            firmId = activeFirm.id,
            productions = productions,
            yieldLogs = data.mfgYieldLogs,
            hidePurchaseCost = hideCostOv,
            lockDelete = lockDelOv,
            onSaveLog = { dao.insertMfgYieldLog(it) },
            onDeleteLog = { dao.deleteMfgYieldLog(it) },
            onBack = { st.showMfgYieldSheet = false }
        )
    }
    if (st.showGstComplianceSheet && activeFirm != null) {
        GstComplianceSheet(
            firm = activeFirm,
            parties = parties,
            items = items,
            txns = txns,
            onOpenReport = { repId ->
                st.showGstComplianceSheet = false
                st.reportsInitialId = repId
                st.showReports = true
            },
            onBack = { st.showGstComplianceSheet = false }
        )
    }
    if (st.showBulkImport && activeFirm != null) {
        BulkImportSheet(
            firm = activeFirm,
            existingParties = parties,
            existingItems = items,
            onImportParties = { list ->
                if (list.isNotEmpty()) {
                    dao.insertParties(list)
                    AppPrefs.recordAuditLog(context, activeFirm.id, "IMPORT", "Parties CSV", "-", "${list.size} parties", 0.0, list.size.toDouble(), "Bulk CSV import")
                }
            },
            onImportItems = { list ->
                if (list.isNotEmpty()) {
                    dao.insertItems(list)
                    val importedIds = list.map { it.id }.toSet()
                    AppPrefs.captureMissingOpeningPurchRates(context, list, importedIds)
                    AppPrefs.recordAuditLog(context, activeFirm.id, "IMPORT", "Items CSV", "-", "${list.size} items", 0.0, list.size.toDouble(), "Bulk CSV import")
                }
            },
            onBack = { st.showBulkImport = false }
        )
    }
    if (st.showAutoReorderSheet && activeFirm != null) {
        AutoReorderSheet(
            firm = activeFirm,
            items = items,
            parties = parties,
            txns = txns,
            onCreatePurchaseOrder = { draftPo, supParty ->
                st.showAutoReorderSheet = false
                st.editingInvoiceTxn = null
                st.startInvoiceInViewMode = false
                st.initialPartyForVoucher = supParty
                st.prefillInvoiceTxn = draftPo
                st.activeRecurringTemplate = null
                st.invoiceSheetType = "Purchase Order"
            },
            onBack = { st.showAutoReorderSheet = false }
        )
    }
    if (st.showQuickPos && activeFirm != null) {
        val posPfx = AppPrefs.getFirmPrefixes(context, activeFirm.id).prefixFor("Sale").trim().ifBlank { activeFirm.invPrefix.trim() }
        val posFyStart = AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, activeFirm.id))
        val nextPosSeq = AccountingEngine.nextVoucherNumber(txns, "Sale", activeFirm.invStart, prefix = posPfx, fyStartDate = posFyStart)
        val fullPosNo = if (posPfx.isNotBlank()) "$posPfx$nextPosSeq" else nextPosSeq
        QuickPosScreen(
            firm = activeFirm,
            parties = parties,
            items = items,
            banks = banks,
            nextBillNo = fullPosNo,
            godowns = godowns,
            txns = txns,
            savedAppPin = st.savedPin,
            verifyOwnerPin = if (st.savedPin.isNotBlank()) ({ candidate ->
                val v = AppPrefs.verifyPinWithLockout(context, candidate, st.savedPin)
                v.ok to v.remainingLockoutSeconds
            }) else null,
            onBack = { st.showQuickPos = false },
            onSavePosTxn = { txn ->
                if (AppPrefs.isDateLocked(context, txn.firmId, txn.date)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, txn.firmId)})", Toast.LENGTH_LONG).show()
                    false
                } else {
                    try {
                        withContext(Dispatchers.IO) {
                            val affIds = AccountingEngine.safeParseBillLines(txn.itemsJson).mapNotNull { it.itemId.takeIf { id -> id > 0L } }.toSet()
                            val opRates = AppPrefs.captureMissingOpeningPurchRates(context, dao.getItemsForFirm(txn.firmId), affIds)
                            AccountingEngine.saveNewTransaction(db, txn, opRates)
                        }
                        true
                    } catch (e: Exception) {
                        Toast.makeText(context, "POS save failed: ${e.message ?: "DB error"}", Toast.LENGTH_LONG).show()
                        false
                    }
                }
            }
        )
    }
    if (st.showRecurringBillsSheet && activeFirm != null) {
        RecurringBillsSheet(
            firmId = activeFirm.id,
            onGenerateNow = { tpl, srcTxn ->
                st.showRecurringBillsSheet = false
                st.editingInvoiceTxn = null
                st.startInvoiceInViewMode = false
                st.initialPartyForVoucher = parties.find { it.id == srcTxn.partyId }
                st.prefillInvoiceTxn = srcTxn
                st.activeRecurringTemplate = tpl
                st.invoiceSheetType = tpl.voucherType
            },
            onBack = { st.showRecurringBillsSheet = false }
        )
    }
    if (!hideBanksOv && st.showBankAccounts && activeFirm != null) {
        BankAccountsSheet(
            firm = activeFirm,
            banks = banks,
            txns = txns,
            dao = dao,
            openAddOnStart = st.openAddBankOnStart,
            onBack = { st.showBankAccounts = false; st.openAddBankOnStart = false },
            onEditNormalTxn = { t -> st.returnToMoneySheet = "bank"; st.showBankAccounts = false; st.editingTxn = t }
        )
    }


    st.pendingBeatReceiptOrder?.let { bo ->
        if (activeFirm != null) {
            val boParty = parties.find { it.id == bo.partyId } ?: parties.find { it.name.equals(bo.partyName, true) }
            val needsBank = bo.payMode.equals("Bank / UPI", true)
            var pickedBank by remember(bo.id, banks) { mutableStateOf(banks.firstOrNull()) }
            val todayIso = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
            AlertDialog(
                onDismissRequest = { st.pendingBeatReceiptOrder = null },
                title = { Text("Record Beat Collection Receipt?", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Beat Order #${bo.orderNo} (${bo.partyName}) me ₹${"%.2f".format(Locale.US, bo.collectedAmt)} collection (${bo.payMode}) darj hai. Kya Payment-In receipt abhi create karein?",
                            fontSize = 13.sp,
                            color = TextDark
                        )
                        if (needsBank && banks.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                banks.forEach { b ->
                                    FilterChip(
                                        selected = pickedBank?.id == b.id,
                                        onClick = { pickedBank = b },
                                        label = { Text(b.name, fontSize = 11.sp) }
                                    )
                                }
                            }
                        } else if (needsBank) {
                            Text("Bank account added nahi hai — receipt Unassigned Bank/UPI me save hogi.", fontSize = 11.sp, color = WarningOrange)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val rcptDate = bo.orderDate.ifBlank { todayIso }
                            if (AppPrefs.isDateLocked(context, activeFirm.id, rcptDate)) {
                                Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, activeFirm.id)}). Receipt blocked.", Toast.LENGTH_LONG).show()
                                return@Button
                            }
                            st.pendingBeatReceiptOrder = null
                            scope.launch(Dispatchers.IO) {
                                try {
                                    val pfx = AppPrefs.getFirmPrefixes(context, activeFirm.id).prefixFor("Payment-In").trim()
                                    val fyStart = AccountingEngine.fyStartDateFromLabel(AppPrefs.getFirmActiveFy(context, activeFirm.id))
                                    val rcptNo = AccountingEngine.nextVoucherNumber(dao.getTxnsForFirm(activeFirm.id), "Payment-In", activeFirm.invStart, pfx, fyStart)
                                    val txn = TxnEntity(
                                        id = AccountingEngine.nextId(),
                                        firmId = activeFirm.id,
                                        type = "Payment-In",
                                        no = if (pfx.isNotBlank()) "$pfx$rcptNo" else rcptNo,
                                        date = rcptDate,
                                        partyId = boParty?.id ?: 0L,
                                        partyName = boParty?.name ?: bo.partyName,
                                        total = bo.collectedAmt,
                                        paidAmt = bo.collectedAmt,
                                        balDue = 0.0,
                                        payMode = if (needsBank) "Bank / UPI" else "Cash",
                                        bankName = if (needsBank) pickedBank?.name.orEmpty() else "",
                                        note = "Beat Order #${bo.orderNo} collection ${bo.salesmanName}".trim()
                                    )
                                    AccountingEngine.saveNewTransaction(db, txn)
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Payment-In Receipt saved!", Toast.LENGTH_SHORT).show()
                                    }
                                } catch (e: Exception) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "Receipt save failed: ${e.message ?: "error"}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                    ) { Text("Create Receipt") }
                },
                dismissButton = {
                    TextButton(onClick = { st.pendingBeatReceiptOrder = null }) { Text("Skip") }
                }
            )
        }
    }

}
