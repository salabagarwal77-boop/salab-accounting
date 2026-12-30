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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.*

import kotlinx.coroutines.CoroutineScope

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
            onBack = {
                st.invoiceSheetType = null
                st.editingInvoiceTxn = null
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
            onDeleteTxn = { target ->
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
                val convDate = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
                if (AppPrefs.isDateLocked(context, activeFirm.id, convDate)) {
                    Toast.makeText(context, "Date locked (<= ${AppPrefs.getFirmLockDate(context, activeFirm.id)}).", Toast.LENGTH_LONG).show()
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
            onSave = { txn, _, _ ->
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
                        if (prevEdit != null) {
                            AccountingEngine.replaceTransaction(db, prevEdit, txn, opRates)
                            val diffNote = buildString {
                                if (prevEdit.date != txn.date) append("Date ${prevEdit.date}→${txn.date} ")
                                if (prevEdit.partyName != txn.partyName) append("Party ${prevEdit.partyName}→${txn.partyName} ")
                                if (isEmpty()) append("Date: ${txn.date}")
                            }.trim()
                            AppPrefs.recordAuditLog(context, txn.firmId, "EDIT", txn.type, txn.no, txn.partyName, prevEdit.total, txn.total, diffNote)
                        } else {
                            AccountingEngine.saveNewTransaction(db, txn, opRates)
                        }
                        if (prevEdit == null && txn.type == "Sale" && itemCfgMain.updateSalePriceFromTxn) {
                            AccountingEngine.safeParseBillLines(txn.itemsJson).forEach { line ->
                                val isPrimaryUnit = line.baseQty <= 0.0 || kotlin.math.abs(line.baseQty - line.qty) < 0.001
                                if (isPrimaryUnit && line.itemId != 0L && line.rate > 0.0) {
                                    dao.getItemById(line.itemId)?.let { curItem ->
                                        if (!line.variantName.isNullOrBlank()) {
                                            val updVars = parseVariants(curItem.variantsJson).map { v ->
                                                if (v.name.equals(line.variantName, true)) {
                                                    if (itemCfgMain.wholesalePriceEnabled && v.wholeRate > 0.0) v.copy(wholeRate = line.rate) else v.copy(rate = line.rate)
                                                } else v
                                            }
                                            dao.insertItem(curItem.copy(variantsJson = variantsToJson(updVars)))
                                        } else {
                                            val upd = if (itemCfgMain.wholesalePriceEnabled && curItem.wholeRate > 0.0) curItem.copy(wholeRate = line.rate) else curItem.copy(saleRate = line.rate)
                                            dao.insertItem(upd)
                                        }
                                    }
                                }
                            }
                        }
                        withContext(Dispatchers.Main) {
                            st.invoiceSheetType = null
                            st.editingInvoiceTxn = null
                            st.startInvoiceInViewMode = false
                            st.initialPartyForVoucher = null
                            if (st.viewingParty == null) st.selectedTab = "txns"
                            st.justSavedTxn = txn
                            Toast.makeText(context, "${txn.type} #${txn.no} Saved!", Toast.LENGTH_SHORT).show()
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
            onDeleteItem = {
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
                val dt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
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
            onOpenItemPerformance = { st.showDashboard = false; st.showItemPerformance = true }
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
    if (st.showCashInHand && activeFirm != null) {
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
    if (st.showBankAccounts && activeFirm != null) {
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

}
