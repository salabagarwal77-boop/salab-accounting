package com.salab.accounting.data

import android.content.Context
import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.FirmPrefixes
import com.salab.accounting.ui.ItemExtraMeta
import com.salab.accounting.ui.PartyExtraMeta
import com.salab.accounting.ui.calcBankLiveBalance
import com.salab.accounting.ui.calcTotalCashBalance
import java.io.File
import kotlin.math.abs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import com.salab.accounting.features.attachments.TxnAttachmentCodec
import com.salab.accounting.features.attachments.TxnAttachmentStore
import com.salab.accounting.features.barcode.BarcodeLogic
import com.salab.accounting.features.billingpack.BillingPackPrefs
import com.salab.accounting.features.billingpack.RecurringBillTemplate
import com.salab.accounting.features.fieldops.JobWorkLinesCodec
import com.salab.accounting.ui.parseVariants
import com.salab.accounting.ui.variantsToJson

object JsonBackupImporter {
    data class ImportSummary(
        val firms: Int,
        val parties: Int,
        val items: Int,
        val txns: Int,
        val boms: Int,
        val banks: Int,
        val firstFirmId: Long?,
        val restoredFirmNames: List<String> = emptyList()
    )

    data class FirmPreview(
        val oldId: Long,
        val name: String,
        val parties: Int,
        val items: Int,
        val txns: Int,
        val banks: Int,
        val hasLogo: Boolean,
        val hasSign: Boolean
    )

    data class BackupPreview(
        val app: String,
        val version: Int,
        val firms: List<FirmPreview>,
        val totalParties: Int,
        val totalItems: Int,
        val totalTxns: Int,
        val totalBanks: Int
    )

    private fun parseRootObject(jsonString: String): JsonObject {
        if (jsonString.isBlank()) {
            throw IllegalArgumentException("Backup file khali hai")
        }
        val parsed = try {
            JsonParser.parseString(jsonString)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid backup JSON format: ${e.message ?: "parse error"}")
        }
        if (!parsed.isJsonObject) {
            throw IllegalArgumentException("Invalid backup JSON: root object expected")
        }
        return parsed.asJsonObject
    }

    private fun JsonObject.optJsonArray(key: String): JsonArray =
        if (has(key) && get(key).isJsonArray) getAsJsonArray(key) else JsonArray()

    fun previewBackup(jsonString: String): BackupPreview {
        val root = parseRootObject(jsonString)
        val appName = root.optString("app", "Salab Accounting Backup")
        val ver = root.optInt("version", 0)
        val firmsArr = root.optJsonArray("firms")
        val partiesArr = root.optJsonArray("parties")
        val itemsArr = root.optJsonArray("items")
        val txnsArr = root.optJsonArray("txns")
        val banksArr = root.optJsonArray("banks")
        val mediaObj = if (root.has("firmMedia") && root.get("firmMedia").isJsonObject) root.getAsJsonObject("firmMedia") else null

        val firmPreviews = firmsArr.mapNotNull { el ->
            if (!el.isJsonObject) return@mapNotNull null
            val o = el.asJsonObject
            val fid = o.optLong("id", 0L)
            val m = mediaObj?.takeIf { it.has(fid.toString()) && it.get(fid.toString()).isJsonObject }?.getAsJsonObject(fid.toString())
            val logoB64 = m?.optString("logoBase64", "") ?: o.optString("logoBase64", "")
            val signB64 = m?.optString("signatureBase64", "") ?: o.optString("signatureBase64", "")
            FirmPreview(
                oldId = fid,
                name = o.optString("name", "Restored Firm"),
                parties = partiesArr.count { it.isJsonObject && it.asJsonObject.optLong("firmId", fid) == fid },
                items = itemsArr.count { it.isJsonObject && it.asJsonObject.optLong("firmId", fid) == fid },
                txns = txnsArr.count { it.isJsonObject && it.asJsonObject.optLong("firmId", fid) == fid },
                banks = banksArr.count { it.isJsonObject && it.asJsonObject.optLong("firmId", fid) == fid },
                hasLogo = logoB64.isNotBlank(),
                hasSign = signB64.isNotBlank()
            )
        }
        return BackupPreview(
            app = appName,
            version = ver,
            firms = firmPreviews,
            totalParties = partiesArr.size(),
            totalItems = itemsArr.size(),
            totalTxns = txnsArr.size(),
            totalBanks = banksArr.size()
        )
    }

    suspend fun importJson(jsonString: String, dao: AppDao): ImportSummary =
        importAsNewFirms(jsonString, dao, null)

    /**
     * ALWAYS restores backup into brand-new separate firm(s) with fresh unique IDs and remapped
     * foreign keys so existing active firms are NEVER overwritten or disturbed.
     */
    private data class InternalImportResult(
        val summary: ImportSummary,
        val applyPrefsAndMedia: () -> Unit
    )

    suspend fun importAsNewFirms(
        jsonString: String,
        dao: AppDao,
        context: Context? = null,
        customFirmNameOverride: String? = null,
        restoreGlobalSettings: Boolean = true,
        db: AppDatabase? = null
    ): ImportSummary {
        val res = if (db != null) {
            db.withTransaction {
                importAsNewFirmsInternal(
                    jsonString = jsonString,
                    dao = dao,
                    context = context,
                    customFirmNameOverride = customFirmNameOverride,
                    restoreGlobalSettings = restoreGlobalSettings
                )
            }
        } else {
            importAsNewFirmsInternal(
                jsonString = jsonString,
                dao = dao,
                context = context,
                customFirmNameOverride = customFirmNameOverride,
                restoreGlobalSettings = restoreGlobalSettings
            )
        }
        res.applyPrefsAndMedia()
        return res.summary
    }

    private suspend fun importAsNewFirmsInternal(
        jsonString: String,
        dao: AppDao,
        context: Context? = null,
        customFirmNameOverride: String? = null,
        restoreGlobalSettings: Boolean = true
    ): InternalImportResult {
        val root = parseRootObject(jsonString)
        val emptySummary = ImportSummary(0, 0, 0, 0, 0, 0, null)
        val firmsArr = root.optJsonArray("firms")
        if (firmsArr.size() == 0) return InternalImportResult(emptySummary) {}
        val pendingSideEffects = mutableListOf<() -> Unit>()

        val existingFirms = dao.getAllFirms()
        var existingMaxId = existingFirms.maxOfOrNull { it.id } ?: 0L
        existingFirms.forEach { ef ->
            val fid = ef.id
            dao.getPartiesForFirm(fid).forEach { if (it.id > existingMaxId) existingMaxId = it.id }
            dao.getItemsForFirm(fid).forEach { if (it.id > existingMaxId) existingMaxId = it.id }
            dao.getTxnsForFirm(fid).forEach { if (it.id > existingMaxId) existingMaxId = it.id }
            dao.getBomsForFirm(fid).forEach { if (it.id > existingMaxId) existingMaxId = it.id }
            dao.getBanksForFirm(fid).forEach { if (it.id > existingMaxId) existingMaxId = it.id }
            dao.getProductionsForFirm(fid).forEach { if (it.id > existingMaxId) existingMaxId = it.id }
            dao.getChequesForFirm(fid).forEach { if (it.id > existingMaxId) existingMaxId = it.id }
            dao.getLoansForFirm(fid).forEach { if (it.id > existingMaxId) existingMaxId = it.id }
            dao.getAssetsForFirm(fid).forEach { if (it.id > existingMaxId) existingMaxId = it.id }
            dao.getGodownsForFirm(fid).forEach { if (it.id > existingMaxId) existingMaxId = it.id }
        }
        val existingNamesLower = existingFirms.map { it.name.trim().lowercase() }.toSet()
        val idSeed = maxOf(System.currentTimeMillis(), existingMaxId + 10_000L)
        val idGen = AtomicLong(idSeed)
        fun nextId(): Long = idGen.incrementAndGet()

        val dateTag = SimpleDateFormat("dd MMM", Locale.US).format(Date())
        val firmIdMap = mutableMapOf<Long, Long>()
        val printingBankNameByNewFirm = mutableMapOf<Long, String>()
        val mediaObj = if (root.has("firmMedia") && root.get("firmMedia").isJsonObject) root.getAsJsonObject("firmMedia") else null

        val newFirms = mutableListOf<FirmEntity>()
        val restoredNames = mutableListOf<String>()

        firmsArr.forEach { el ->
            val o = el.asJsonObject
            val oldFirmId = o.optLong("id", 0L)
            val newFirmId = nextId()
            firmIdMap[oldFirmId] = newFirmId

            val rawName = o.optString("name", "My Firm").trim().ifBlank { "My Firm" }
            val baseRestored = if (!customFirmNameOverride.isNullOrBlank()) {
                customFirmNameOverride.trim()
            } else if (rawName.contains("(Restored", ignoreCase = true)) {
                "${rawName.substringBefore("(Restored").trim()} (Restored $dateTag)"
            } else {
                "$rawName (Restored)"
            }
            var finalName = baseRestored
            var counter = 2
            while (finalName.lowercase() in existingNamesLower || restoredNames.any { it.equals(finalName, ignoreCase = true) }) {
                finalName = "$baseRestored #$counter"
                counter += 1
            }
            restoredNames.add(finalName)

            newFirms.add(
                FirmEntity(
                    id = newFirmId,
                    name = finalName,
                    phone = o.optString("phone"),
                    email = o.optString("email"),
                    gstin = o.optString("gstin"),
                    state = o.optString("state", "09-Uttar Pradesh"),
                    addr = o.optString("addr"),
                    bank = o.optString("bank"),
                    ac = o.optString("ac"),
                    ifsc = o.optString("ifsc"),
                    upi = o.optString("upi"),
                    invPrefix = o.optString("invPrefix"),
                    invStart = o.optInt("invStart", 1)
                )
            )

            // Restore optional embedded Logo, Signature & Printing Bank Name under the NEW firmId
            val mObj = mediaObj?.takeIf { it.has(oldFirmId.toString()) && it.get(oldFirmId.toString()).isJsonObject }?.getAsJsonObject(oldFirmId.toString())
            val logoB64 = mObj?.optString("logoBase64", "") ?: o.optString("logoBase64", "")
            val signB64 = mObj?.optString("signatureBase64", "") ?: o.optString("signatureBase64", "")
            val printBankName = mObj?.optString("printingBankName", "") ?: ""
            if (printBankName.isNotBlank()) printingBankNameByNewFirm[newFirmId] = printBankName
            if (context != null) {
                val fpJson = if (root.has("firmPrefixes") && root.get("firmPrefixes").isJsonObject) {
                    val fpObj = root.getAsJsonObject("firmPrefixes")
                    if (fpObj.has(oldFirmId.toString()) && fpObj.get(oldFirmId.toString()).isJsonObject) {
                        fpObj.getAsJsonObject(oldFirmId.toString())
                    } else null
                } else null
                pendingSideEffects.add {
                    if (logoB64.isNotBlank()) FirmMediaStore.saveImageFromBase64(context, logoB64, newFirmId, "logo")
                    if (signB64.isNotBlank()) FirmMediaStore.saveImageFromBase64(context, signB64, newFirmId, "sign")
                    if (fpJson != null) {
                        try {
                            val fp = Gson().fromJson(fpJson, FirmPrefixes::class.java)
                            if (fp != null) AppPrefs.setFirmPrefixes(context, newFirmId, fp)
                        } catch (_: Exception) {}
                    }
                }
            }
        }
        dao.insertFirms(newFirms)
        val fallbackNewFirmId = newFirms.first().id
        fun mapFirm(oldFid: Long): Long = firmIdMap[oldFid] ?: fallbackNewFirmId

        // 2. Parties (remap id + firmId)
        val partyIdMap = mutableMapOf<Long, Long>()
        val parties = mutableListOf<PartyEntity>()
        root.getAsJsonArray("parties")?.forEach { el ->
            val o = el.asJsonObject
            val oldPid = o.optLong("id")
            val newPid = nextId()
            if (oldPid != 0L) partyIdMap[oldPid] = newPid
            parties.add(
                PartyEntity(
                    id = newPid,
                    firmId = mapFirm(o.optLong("firmId")),
                    name = o.optString("name"),
                    phone = o.optString("phone"),
                    gstin = o.optString("gstin"),
                    addr = o.optString("addr"),
                    shipAddr = o.optString("shipAddr"),
                    state = o.optString("state", "09-Uttar Pradesh"),
                    groupName = o.optString("groupName", o.optString("group", "General")),
                    bal = o.optDouble("bal", 0.0),
                    creditLimit = o.optDouble("creditLimit", 0.0),
                    lastDate = o.optString("lastDate")
                )
            )
        }
        if (parties.isNotEmpty()) dao.insertParties(parties)
        // Restore partyMeta (Aadhaar / PAN / invoice print toggles) with remapped partyIds
        if (context != null && root.has("partyMeta") && root.get("partyMeta").isJsonObject) {
            val pmObj = root.getAsJsonObject("partyMeta")
            val mg = Gson()
            pmObj.entrySet().forEach { (oldKey, el) ->
                val oldPid = oldKey.toLongOrNull() ?: return@forEach
                val newPid = partyIdMap[oldPid] ?: return@forEach
                if (el.isJsonObject) {
                    try {
                        val meta = mg.fromJson(el, PartyExtraMeta::class.java)
                        if (meta != null) pendingSideEffects.add { AppPrefs.setPartyMeta(context, newPid, meta) }
                    } catch (_: Exception) {}
                }
            }
        }

        // 3. Items (remap id + firmId)
        val itemIdMap = mutableMapOf<Long, Long>()
        val items = mutableListOf<ItemEntity>()
        root.getAsJsonArray("items")?.forEach { el ->
            val o = el.asJsonObject
            val oldIid = o.optLong("id")
            val newIid = nextId()
            if (oldIid != 0L) itemIdMap[oldIid] = newIid
            val rawCode = o.optString("code")
            val rawVarsJson = o.get("variants")?.toString() ?: o.optString("variantsJson", "[]")
            val stableCode = if (rawCode.isBlank() && oldIid != 0L) {
                BarcodeLogic.generateInternalEan13(oldIid)
            } else rawCode
            val stableVarsJson = if (oldIid != 0L && rawVarsJson.isNotBlank() && rawVarsJson.trim() != "[]") {
                val parsedVars = parseVariants(rawVarsJson)
                if (parsedVars.any { it.barcode.isNullOrBlank() && it.name.isNotBlank() }) {
                    val usedCodes = HashSet<String>()
                    stableCode.trim().takeIf { it.isNotEmpty() }?.let { usedCodes.add(it) }
                    parsedVars.forEach { v -> v.barcode?.trim()?.takeIf { it.isNotEmpty() }?.let { usedCodes.add(it) } }
                    variantsToJson(
                        parsedVars.map { v ->
                            if (v.barcode.isNullOrBlank() && v.name.isNotBlank()) {
                                val gen = BarcodeLogic.generateVariantEan13(oldIid, v.name, usedCodes)
                                usedCodes.add(gen)
                                v.copy(barcode = gen)
                            } else v
                        }
                    )
                } else rawVarsJson
            } else rawVarsJson
            items.add(
                ItemEntity(
                    id = newIid,
                    firmId = mapFirm(o.optLong("firmId")),
                    name = o.optString("name"),
                    type = o.optString("type", "Goods"),
                    code = stableCode,
                    hsn = o.optString("hsn"),
                    gst = o.optDouble("gst", 0.0),
                    unit = o.optString("unit", "Pcs"),
                    secUnit = o.optString("secUnit"),
                    conv = o.optDouble("conv", 0.0),
                    saleRate = o.optDouble("saleRate", 0.0),
                    wholeRate = o.optDouble("wholeRate", 0.0),
                    purchRate = o.optDouble("purchRate", 0.0),
                    stock = o.optDouble("stock", 0.0),
                    minStock = o.optDouble("minStock", 0.0),
                    variantsJson = stableVarsJson,
                    godownStocksJson = o.optString("godownStocksJson", "{}")
                )
            )
        }
        if (items.isNotEmpty()) dao.insertItems(items)
        // Restore itemMeta (Description / Batch tracking / Tax inclusive flags) with remapped itemIds
        if (context != null && root.has("itemMeta") && root.get("itemMeta").isJsonObject) {
            val imObj = root.getAsJsonObject("itemMeta")
            val mg = Gson()
            imObj.entrySet().forEach { (oldKey, el) ->
                val oldIid = oldKey.toLongOrNull() ?: return@forEach
                val newIid = itemIdMap[oldIid] ?: return@forEach
                if (el.isJsonObject) {
                    try {
                        val meta = mg.fromJson(el, ItemExtraMeta::class.java)
                        if (meta != null) pendingSideEffects.add { AppPrefs.setItemMeta(context, newIid, meta) }
                    } catch (_: Exception) {}
                }
            }
        }

        // Helper to remap JSON array of objects containing "itemId"
        val gson = Gson()
        fun remapItemIdsInJson(rawJson: String): String {
            if (rawJson.isBlank() || rawJson == "[]") return "[]"
            return try {
                val arr = JsonParser.parseString(rawJson).asJsonArray
                arr.forEach { el ->
                    if (el.isJsonObject) {
                        val obj = el.asJsonObject
                        val oldIid = obj.optLong("itemId", 0L)
                        val mappedIid = if (oldIid != 0L) itemIdMap[oldIid] else null
                        if (mappedIid != null) {
                            obj.addProperty("itemId", mappedIid)
                        }
                    }
                }
                gson.toJson(arr)
            } catch (_: Exception) {
                rawJson
            }
        }

        // Pre-allocate ID maps for Productions, Cheques, Loans, Assets so TxnEntity.note tags remap cleanly
        val prodIdMap = mutableMapOf<Long, Long>()
        root.getAsJsonArray("productions")?.forEach { el ->
            val oldId = el.asJsonObject.optLong("id", 0L)
            if (oldId != 0L) prodIdMap[oldId] = nextId()
        }
        val chequeIdMap = mutableMapOf<Long, Long>()
        root.getAsJsonArray("cheques")?.forEach { el ->
            val oldId = el.asJsonObject.optLong("id", 0L)
            if (oldId != 0L) chequeIdMap[oldId] = nextId()
        }
        val loanIdMap = mutableMapOf<Long, Long>()
        root.getAsJsonArray("loans")?.forEach { el ->
            val oldId = el.asJsonObject.optLong("id", 0L)
            if (oldId != 0L) loanIdMap[oldId] = nextId()
        }
        val assetIdMap = mutableMapOf<Long, Long>()
        root.getAsJsonArray("assets")?.forEach { el ->
            val oldId = el.asJsonObject.optLong("id", 0L)
            if (oldId != 0L) assetIdMap[oldId] = nextId()
        }

        // 4. Transactions (remap id + firmId + partyId + BillLine.itemId + internal note tags)
        val txnIdMap = mutableMapOf<Long, Long>()
        val txns = mutableListOf<TxnEntity>()
        root.getAsJsonArray("txns")?.forEach { el ->
            val o = el.asJsonObject
            val oldTid = o.optLong("id", 0L)
            val newTid = nextId()
            if (oldTid != 0L) txnIdMap[oldTid] = newTid
            val oldPid = o.optLong("partyId", 0L)
            val newPid = if (oldPid != 0L) (partyIdMap[oldPid] ?: 0L) else 0L
            val rawItemsJson = o.get("items")?.toString() ?: o.optString("itemsJson", "[]")
            val remappedNote = AccountingEngine.remapTxnNoteTags(
                rawNote = o.optString("note"),
                partyIdMap = partyIdMap,
                itemIdMap = itemIdMap,
                chequeIdMap = chequeIdMap,
                loanIdMap = loanIdMap,
                assetIdMap = assetIdMap,
                prodIdMap = prodIdMap
            )
            txns.add(
                TxnEntity(
                    id = newTid,
                    firmId = mapFirm(o.optLong("firmId")),
                    type = o.optString("type"),
                    no = o.optString("no"),
                    date = o.optString("date"),
                    partyId = newPid,
                    partyName = o.optString("partyName"),
                    total = o.optDouble("total", 0.0),
                    paidAmt = o.optDouble("paidAmt", 0.0),
                    balDue = o.optDouble("balDue", 0.0),
                    payMode = o.optString("payMode", "Cash"),
                    note = remappedNote,
                    itemsJson = remapItemIdsInJson(rawItemsJson),
                    dueDate = o.optString("dueDate"),
                    transport = o.optString("transport"),
                    extraCharge = o.optDouble("extraCharge", 0.0),
                    roundOff = o.optDouble("roundOff", 0.0),
                    isInterState = if (o.has("isInterState") && !o.get("isInterState").isJsonNull) {
                        try { o.get("isInterState").asBoolean } catch (_: Exception) { false }
                    } else false,
                    bankName = o.optString("bankName")
                )
            )
        }
        val attCtx = context
        val attBackupObj = if (attCtx != null && root.has("txnAttachments") && root.get("txnAttachments").isJsonObject) {
            root.getAsJsonObject("txnAttachments")
        } else null
        val restoredAttNameMap = linkedMapOf<String, String>()
        val finalTxns = txns.map { t ->
            var updNote = if (t.note.contains("[BILL_ALLOC:")) {
                AccountingEngine.remapBillAllocTag(t.note, txnIdMap)
            } else t.note
            if (attCtx != null && attBackupObj != null && updNote.contains("[ATT:")) {
                val origNames = TxnAttachmentCodec.parseAttachmentNames(updNote)
                if (origNames.isNotEmpty()) {
                    val mappedNames = origNames.map { origName ->
                        val existingMapped = restoredAttNameMap["${t.firmId}::$origName"]
                        if (existingMapped != null) {
                            existingMapped
                        } else if (attBackupObj.has(origName) && attBackupObj.get(origName).isJsonPrimitive) {
                            val b64 = try { attBackupObj.get(origName).asString } catch (_: Exception) { "" }
                            if (b64.isNotBlank()) {
                                val safeBase = origName.replace(Regex("[^A-Za-z0-9._-]+"), "_")
                                val candidate = ("r${t.firmId}_$safeBase").takeLast(80).let {
                                    if (it.startsWith(".")) "r$it" else it
                                }
                                val finalName = if (TxnAttachmentCodec.isValidAttachmentFileName(candidate)) candidate else origName
                                restoredAttNameMap["${t.firmId}::$origName"] = finalName
                                pendingSideEffects.add { TxnAttachmentStore.saveFileFromBase64(attCtx, finalName, b64) }
                                finalName
                            } else origName
                        } else origName
                    }
                    updNote = TxnAttachmentCodec.encodeAttachmentTag(updNote, mappedNames)
                }
            }
            if (updNote != t.note) t.copy(note = updNote) else t
        }
        if (finalTxns.isNotEmpty()) dao.insertTxns(finalTxns)

        // 5. BOMs (remap id + firmId + fgId + materials[].itemId)
        val bomIdMap = mutableMapOf<Long, Long>()
        val boms = mutableListOf<BomEntity>()
        root.getAsJsonArray("boms")?.forEach { el ->
            val o = el.asJsonObject
            val oldBid = o.optLong("id")
            val newBid = nextId()
            if (oldBid != 0L) bomIdMap[oldBid] = newBid
            val oldFg = o.optLong("fgId", 0L)
            val rawMats = o.get("materials")?.toString() ?: o.optString("materialsJson", "[]")
            val rawExtras = o.get("extraList")?.toString() ?: o.optString("extraListJson", "[]")
            boms.add(
                BomEntity(
                    id = newBid,
                    firmId = mapFirm(o.optLong("firmId")),
                    fgId = if (oldFg != 0L) (itemIdMap[oldFg] ?: 0L) else 0L,
                    fgName = o.optString("fgName"),
                    variantName = o.optString("variantName"),
                    outQty = o.optDouble("outQty", 1.0),
                    materialsJson = remapItemIdsInJson(rawMats),
                    extraListJson = rawExtras
                )
            )
        }
        if (boms.isNotEmpty()) dao.insertBoms(boms)

        // 6. Banks (remap id + firmId + printing bank pref!)
        val banks = mutableListOf<BankEntity>()
        root.getAsJsonArray("banks")?.forEach { el ->
            val o = el.asJsonObject
            val newFirmId = mapFirm(o.optLong("firmId"))
            val newBankId = nextId()
            val bankName = o.optString("name", "Bank")
            banks.add(
                BankEntity(
                    id = newBankId,
                    firmId = newFirmId,
                    name = bankName,
                    ac = o.optString("ac"),
                    ifsc = o.optString("ifsc"),
                    opening = o.optDouble("opening", 0.0)
                )
            )
            if (context != null) {
                val targetPrintName = printingBankNameByNewFirm[newFirmId]
                if (targetPrintName != null && targetPrintName.equals(bankName, ignoreCase = true)) {
                    pendingSideEffects.add { AppPrefs.setPrintingBankId(context, newFirmId, newBankId) }
                }
            }
        }
        if (banks.isNotEmpty()) dao.insertBanks(banks)

        // 7. Productions (remap id + firmId + bomId + fgId + USED/MATS note snapshots)
        val prods = mutableListOf<ProductionEntity>()
        root.getAsJsonArray("productions")?.forEach { el ->
            val o = el.asJsonObject
            val oldProdId = o.optLong("id", 0L)
            val newProdId = if (oldProdId != 0L) (prodIdMap[oldProdId] ?: nextId()) else nextId()
            val oldBom = o.optLong("bomId", 0L)
            val oldFg = o.optLong("fgId", 0L)
            prods.add(
                ProductionEntity(
                    id = newProdId,
                    firmId = mapFirm(o.optLong("firmId")),
                    bomId = if (oldBom != 0L) (bomIdMap[oldBom] ?: 0L) else 0L,
                    fgId = if (oldFg != 0L) (itemIdMap[oldFg] ?: 0L) else 0L,
                    fgName = o.optString("fgName"),
                    qtyProduced = o.optDouble("qtyProduced", 0.0),
                    totalCost = o.optDouble("totalCost", 0.0),
                    unitCost = o.optDouble("unitCost", 0.0),
                    date = o.optString("date"),
                    note = AccountingEngine.remapProdNoteTags(o.optString("note"), itemIdMap)
                )
            )
        }
        if (prods.isNotEmpty()) dao.insertProductions(prods)

        // 8. Cheques (using pre-allocated IDs for CHQ_ID tag integrity)
        root.getAsJsonArray("cheques")?.forEach { el ->
            val o = el.asJsonObject
            val oldId = o.optLong("id", 0L)
            val newId = if (oldId != 0L) (chequeIdMap[oldId] ?: nextId()) else nextId()
            dao.insertCheque(
                ChequeEntity(
                    id = newId,
                    firmId = mapFirm(o.optLong("firmId")),
                    partyName = o.optString("partyName"),
                    bankName = o.optString("bankName"),
                    chequeNo = o.optString("chequeNo"),
                    amount = o.optDouble("amount", 0.0),
                    date = o.optString("date"),
                    type = o.optString("type", "Received"),
                    status = o.optString("status", "Pending")
                )
            )
        }

        // 9. Loans (using pre-allocated IDs for LOAN_ID tag integrity)
        root.getAsJsonArray("loans")?.forEach { el ->
            val o = el.asJsonObject
            val oldId = o.optLong("id", 0L)
            val newId = if (oldId != 0L) (loanIdMap[oldId] ?: nextId()) else nextId()
            dao.insertLoan(
                LoanEntity(
                    id = newId,
                    firmId = mapFirm(o.optLong("firmId")),
                    title = o.optString("title"),
                    lender = o.optString("lender"),
                    principal = o.optDouble("principal", 0.0),
                    balance = o.optDouble("balance", 0.0),
                    rate = o.optDouble("rate", 0.0),
                    date = o.optString("date")
                )
            )
        }

        // 10. Assets (using pre-allocated IDs for ASSET_ID tag integrity)
        root.getAsJsonArray("assets")?.forEach { el ->
            val o = el.asJsonObject
            val oldId = o.optLong("id", 0L)
            val newId = if (oldId != 0L) (assetIdMap[oldId] ?: nextId()) else nextId()
            dao.insertAsset(
                AssetEntity(
                    id = newId,
                    firmId = mapFirm(o.optLong("firmId")),
                    name = o.optString("name"),
                    category = o.optString("category", "Equipment"),
                    value = o.optDouble("value", 0.0),
                    date = o.optString("date")
                )
            )
        }

        // 11. Godowns
        root.getAsJsonArray("godowns")?.forEach { el ->
            val o = el.asJsonObject
            dao.insertGodown(
                GodownEntity(
                    id = nextId(),
                    firmId = mapFirm(o.optLong("firmId")),
                    name = o.optString("name"),
                    location = o.optString("location")
                )
            )
        }

        // 11b. Extended Modules (v24+ optional arrays — fully backward-compatible with v23 backups)
        val batchesOut = mutableListOf<ItemBatchEntity>()
        root.getAsJsonArray("itemBatches")?.forEach { el ->
            val o = el.asJsonObject
            val oldItem = o.optLong("itemId", 0L)
            batchesOut.add(
                ItemBatchEntity(
                    id = nextId(),
                    firmId = mapFirm(o.optLong("firmId")),
                    itemId = if (oldItem != 0L) (itemIdMap[oldItem] ?: 0L) else 0L,
                    itemName = o.optString("itemName"),
                    batchNo = o.optString("batchNo"),
                    mfgDate = o.optString("mfgDate"),
                    expiryDate = o.optString("expiryDate"),
                    qty = o.optDouble("qty", 0.0),
                    mrp = o.optDouble("mrp", 0.0),
                    purchRate = o.optDouble("purchRate", 0.0),
                    supplierName = o.optString("supplierName"),
                    notes = o.optString("notes")
                )
            )
        }
        if (batchesOut.isNotEmpty()) dao.insertItemBatches(batchesOut)

        val serialsOut = mutableListOf<ItemSerialEntity>()
        root.getAsJsonArray("itemSerials")?.forEach { el ->
            val o = el.asJsonObject
            val oldItem = o.optLong("itemId", 0L)
            serialsOut.add(
                ItemSerialEntity(
                    id = nextId(),
                    firmId = mapFirm(o.optLong("firmId")),
                    itemId = if (oldItem != 0L) (itemIdMap[oldItem] ?: 0L) else 0L,
                    itemName = o.optString("itemName"),
                    serialNo = o.optString("serialNo"),
                    imei2 = o.optString("imei2"),
                    status = o.optString("status", "In Stock"),
                    warrantyMonths = o.optInt("warrantyMonths", 0),
                    warrantyExpiry = o.optString("warrantyExpiry"),
                    partyName = o.optString("partyName"),
                    billNo = o.optString("billNo"),
                    purchaseDate = o.optString("purchaseDate"),
                    saleDate = o.optString("saleDate"),
                    notes = o.optString("notes")
                )
            )
        }
        if (serialsOut.isNotEmpty()) dao.insertItemSerials(serialsOut)

        val yieldLogsOut = mutableListOf<MfgYieldLogEntity>()
        root.getAsJsonArray("mfgYieldLogs")?.forEach { el ->
            val o = el.asJsonObject
            val oldProd = o.optLong("productionId", 0L)
            val oldFg = o.optLong("fgId", 0L)
            yieldLogsOut.add(
                MfgYieldLogEntity(
                    id = nextId(),
                    firmId = mapFirm(o.optLong("firmId")),
                    productionId = if (oldProd != 0L) (prodIdMap[oldProd] ?: 0L) else 0L,
                    fgId = if (oldFg != 0L) (itemIdMap[oldFg] ?: 0L) else 0L,
                    fgName = o.optString("fgName"),
                    batchDate = o.optString("batchDate"),
                    expectedQty = o.optDouble("expectedQty", 0.0),
                    actualGoodQty = o.optDouble("actualGoodQty", 0.0),
                    wastageQty = o.optDouble("wastageQty", 0.0),
                    scrapQty = o.optDouble("scrapQty", 0.0),
                    scrapValue = o.optDouble("scrapValue", 0.0),
                    byProductName = o.optString("byProductName"),
                    byProductQty = o.optDouble("byProductQty", 0.0),
                    byProductValue = o.optDouble("byProductValue", 0.0),
                    note = o.optString("note")
                )
            )
        }
        if (yieldLogsOut.isNotEmpty()) dao.insertMfgYieldLogs(yieldLogsOut)

        val jobWorkIdMap = mutableMapOf<Long, Long>()
        root.getAsJsonArray("jobWorkChallans")?.forEach { el ->
            val oldId = el.asJsonObject.optLong("id", 0L)
            if (oldId != 0L) jobWorkIdMap[oldId] = nextId()
        }
        val jobWorkOut = mutableListOf<JobWorkChallanEntity>()
        root.getAsJsonArray("jobWorkChallans")?.forEach { el ->
            val o = el.asJsonObject
            val oldId = o.optLong("id", 0L)
            val newId = if (oldId != 0L) (jobWorkIdMap[oldId] ?: nextId()) else nextId()
            val oldKarigar = o.optLong("karigarId", 0L)
            val oldItem = o.optLong("itemId", 0L)
            val oldLinked = o.optLong("linkedIssueId", 0L)
            jobWorkOut.add(
                JobWorkChallanEntity(
                    id = newId,
                    firmId = mapFirm(o.optLong("firmId")),
                    challanNo = o.optString("challanNo"),
                    karigarId = if (oldKarigar != 0L) (partyIdMap[oldKarigar] ?: 0L) else 0L,
                    karigarName = o.optString("karigarName"),
                    karigarGstin = o.optString("karigarGstin"),
                    direction = o.optString("direction", "Issue"),
                    natureOfWork = o.optString("natureOfWork"),
                    itemId = if (oldItem != 0L) (itemIdMap[oldItem] ?: 0L) else 0L,
                    itemName = o.optString("itemName"),
                    hsn = o.optString("hsn"),
                    unit = o.optString("unit", "Pcs"),
                    qty = o.optDouble("qty", 0.0),
                    wastageQty = o.optDouble("wastageQty", 0.0),
                    itemValue = o.optDouble("itemValue", 0.0),
                    pieceRate = o.optDouble("pieceRate", 0.0),
                    jobCharges = o.optDouble("jobCharges", 0.0),
                    challanDate = o.optString("challanDate"),
                    dueDate = o.optString("dueDate"),
                    assetType = o.optString("assetType", "Inputs"),
                    linkedIssueId = if (oldLinked != 0L) (jobWorkIdMap[oldLinked] ?: 0L) else 0L,
                    note = run {
                        val rawJwNote = o.optString("note")
                        val parsedLines = JobWorkLinesCodec.parseLines(rawJwNote)
                        if (parsedLines.isNotEmpty()) {
                            val remappedLines = parsedLines.map { ln ->
                                val mappedId = if (ln.itemId != 0L) (itemIdMap[ln.itemId] ?: 0L) else 0L
                                ln.copy(itemId = mappedId)
                            }
                            JobWorkLinesCodec.encodeNoteWithLines(JobWorkLinesCodec.stripLinesTag(rawJwNote), remappedLines)
                        } else rawJwNote
                    }
                )
            )
        }
        if (jobWorkOut.isNotEmpty()) dao.insertJobWorkChallans(jobWorkOut)

        val routeAssignOut = mutableListOf<RouteAssignmentEntity>()
        root.getAsJsonArray("routeAssignments")?.forEach { el ->
            val o = el.asJsonObject
            val oldParty = o.optLong("partyId", 0L)
            routeAssignOut.add(
                RouteAssignmentEntity(
                    id = nextId(),
                    firmId = mapFirm(o.optLong("firmId")),
                    partyId = if (oldParty != 0L) (partyIdMap[oldParty] ?: 0L) else 0L,
                    partyName = o.optString("partyName"),
                    areaRoute = o.optString("areaRoute"),
                    salesmanName = o.optString("salesmanName"),
                    visitDay = o.optString("visitDay"),
                    targetCollection = o.optDouble("targetCollection", 0.0),
                    visitSeq = o.optInt("visitSeq", 0),
                    note = o.optString("note")
                )
            )
        }
        if (routeAssignOut.isNotEmpty()) dao.insertRouteAssignments(routeAssignOut)

        val beatOrdersOut = mutableListOf<BeatOrderEntity>()
        root.getAsJsonArray("beatOrders")?.forEach { el ->
            val o = el.asJsonObject
            val oldParty = o.optLong("partyId", 0L)
            beatOrdersOut.add(
                BeatOrderEntity(
                    id = nextId(),
                    firmId = mapFirm(o.optLong("firmId")),
                    orderNo = o.optString("orderNo"),
                    orderDate = o.optString("orderDate"),
                    salesmanName = o.optString("salesmanName"),
                    areaRoute = o.optString("areaRoute"),
                    partyId = if (oldParty != 0L) (partyIdMap[oldParty] ?: 0L) else 0L,
                    partyName = o.optString("partyName"),
                    itemsSummary = o.optString("itemsSummary"),
                    itemsJson = remapItemIdsInJson(o.optString("itemsJson", "[]")),
                    totalAmount = o.optDouble("totalAmount", 0.0),
                    collectedAmt = o.optDouble("collectedAmt", 0.0),
                    payMode = o.optString("payMode", "Cash"),
                    status = o.optString("status", "Pending"),
                    note = o.optString("note")
                )
            )
        }
        if (beatOrdersOut.isNotEmpty()) dao.insertBeatOrders(beatOrdersOut)

        val projectIdMap = mutableMapOf<Long, Long>()
        val projectSitesOut = mutableListOf<ProjectSiteEntity>()
        root.getAsJsonArray("projectSites")?.forEach { el ->
            val o = el.asJsonObject
            val oldProjId = o.optLong("id", 0L)
            val newProjId = nextId()
            if (oldProjId != 0L) projectIdMap[oldProjId] = newProjId
            projectSitesOut.add(
                ProjectSiteEntity(
                    id = newProjId,
                    firmId = mapFirm(o.optLong("firmId")),
                    name = o.optString("name"),
                    clientName = o.optString("clientName"),
                    location = o.optString("location"),
                    budget = o.optDouble("budget", 0.0),
                    contractValue = o.optDouble("contractValue", 0.0),
                    startDate = o.optString("startDate"),
                    endDate = o.optString("endDate"),
                    status = o.optString("status", "Active"),
                    note = o.optString("note")
                )
            )
        }
        if (projectSitesOut.isNotEmpty()) dao.insertProjectSites(projectSitesOut)

        val projectEntriesOut = mutableListOf<ProjectEntryEntity>()
        root.getAsJsonArray("projectEntries")?.forEach { el ->
            val o = el.asJsonObject
            val oldProj = o.optLong("projectId", 0L)
            val mappedProj = if (oldProj != 0L) (projectIdMap[oldProj] ?: 0L) else 0L
            if (mappedProj != 0L) {
                projectEntriesOut.add(
                    ProjectEntryEntity(
                        id = nextId(),
                        firmId = mapFirm(o.optLong("firmId")),
                        projectId = mappedProj,
                        entryType = o.optString("entryType", "Expense"),
                        title = o.optString("title"),
                        partyName = o.optString("partyName"),
                        amount = o.optDouble("amount", 0.0),
                        entryDate = o.optString("entryDate"),
                        payMode = o.optString("payMode", "Cash"),
                        refNo = o.optString("refNo"),
                        note = o.optString("note")
                    )
                )
            }
        }
        if (projectEntriesOut.isNotEmpty()) dao.insertProjectEntries(projectEntriesOut)

        val rentalsOut = mutableListOf<RentalLedgerEntity>()
        root.getAsJsonArray("rentalLedgers")?.forEach { el ->
            val o = el.asJsonObject
            val oldParty = o.optLong("partyId", 0L)
            val oldItem = o.optLong("itemId", 0L)
            rentalsOut.add(
                RentalLedgerEntity(
                    id = nextId(),
                    firmId = mapFirm(o.optLong("firmId")),
                    challanNo = o.optString("challanNo"),
                    partyId = if (oldParty != 0L) (partyIdMap[oldParty] ?: 0L) else 0L,
                    partyName = o.optString("partyName"),
                    itemId = if (oldItem != 0L) (itemIdMap[oldItem] ?: 0L) else 0L,
                    itemName = o.optString("itemName"),
                    unit = o.optString("unit", "Nos"),
                    qty = o.optDouble("qty", 0.0),
                    depositAmt = o.optDouble("depositAmt", 0.0),
                    rentRate = o.optDouble("rentRate", 0.0),
                    rentPeriod = o.optString("rentPeriod", "Day"),
                    issueDate = o.optString("issueDate"),
                    dueReturnDate = o.optString("dueReturnDate"),
                    returnDate = o.optString("returnDate"),
                    returnedQty = o.optDouble("returnedQty", 0.0),
                    damagedQty = o.optDouble("damagedQty", 0.0),
                    status = o.optString("status", "Issued"),
                    note = o.optString("note")
                )
            )
        }
        if (rentalsOut.isNotEmpty()) dao.insertRentalLedgers(rentalsOut)

        // 12. Restore app settings (except PIN) & per-firm extended preferences (custom GST slabs, Rate Card hidden list, FY lock date, reconciled txns, opening audit log, edit/delete audit trail)
        if (context != null) {
            val applySettingsAndPerFirmPrefs: () -> Unit = {
                if (restoreGlobalSettings) {
                    val gSettings = Gson()
                    if (root.has("generalSettings") && root.get("generalSettings").isJsonObject) {
                try {
                    val gs = gSettings.fromJson(root.getAsJsonObject("generalSettings"), com.salab.accounting.ui.GeneralSettings::class.java)
                    if (gs != null) {
                        @Suppress("USELESS_ELVIS")
                        AppPrefs.setGeneralSettings(
                            context,
                            gs.copy(
                                appLanguage = (gs.appLanguage ?: "English").ifBlank { "English" },
                                businessCurrency = (gs.businessCurrency ?: "₹").ifBlank { "₹" },
                                dateFormat = (gs.dateFormat ?: "dd/MM/yyyy").ifBlank { "dd/MM/yyyy" },
                                appTheme = (gs.appTheme ?: "Default Blue").ifBlank { "Default Blue" }
                            )
                        )
                    }
                } catch (_: Exception) {}
            }
            if (root.has("transactionSettings") && root.get("transactionSettings").isJsonObject) {
                try {
                    val ts = gSettings.fromJson(root.getAsJsonObject("transactionSettings"), com.salab.accounting.ui.TransactionSettings::class.java)
                    if (ts != null) {
                        @Suppress("USELESS_ELVIS")
                        AppPrefs.setTransactionSettings(
                            context,
                            ts.copy(
                                countLabel = (ts.countLabel ?: "Count").ifBlank { "Count" },
                                roundOffMethod = (ts.roundOffMethod ?: "Nearest").ifBlank { "Nearest" },
                                roundOffTo = if (ts.roundOffTo <= 0) 1 else ts.roundOffTo,
                                shareTxnAs = (ts.shareTxnAs ?: "Share as PDF").ifBlank { "Share as PDF" },
                                termsText = ts.termsText ?: "Goods once sold will not be taken back.\nAll disputes subject to local jurisdiction.",
                                additionalField1Label = (ts.additionalField1Label ?: "Broker Name").ifBlank { "Broker Name" },
                                additionalField2Label = (ts.additionalField2Label ?: "Salesman").ifBlank { "Salesman" },
                                additionalChargeLabel = (ts.additionalChargeLabel ?: "Packing / Freight").ifBlank { "Packing / Freight" }
                            )
                        )
                    }
                } catch (_: Exception) {}
            }
            if (root.has("invoicePrintSettings") && root.get("invoicePrintSettings").isJsonObject) {
                try {
                    val ps = gSettings.fromJson(root.getAsJsonObject("invoicePrintSettings"), com.salab.accounting.ui.InvoicePrintSettings::class.java)
                    if (ps != null) {
                        @Suppress("USELESS_ELVIS")
                        AppPrefs.setInvoicePrintSettings(
                            context,
                            ps.copy(
                                defaultPrinter = (ps.defaultPrinter ?: "Regular").ifBlank { "Regular" },
                                template = (ps.template ?: "Boxed").takeIf { it in setOf("Boxed", "Tally", "Classic", "Compact", "Traditional") } ?: "Boxed",
                                accentColorHex = (ps.accentColorHex ?: "#1565C0").ifBlank { "#1565C0" },
                                alternateLanguage = (ps.alternateLanguage ?: "None").ifBlank { "None" },
                                printTextSize = (ps.printTextSize ?: "Normal").ifBlank { "Normal" },
                                pageSize = (ps.pageSize ?: "A4").ifBlank { "A4" },
                                orientation = (ps.orientation ?: "Portrait").ifBlank { "Portrait" },
                                companyNameTextSize = (ps.companyNameTextSize ?: "Large").ifBlank { "Large" },
                                defaultCopies = (ps.defaultCopies ?: "Original").trim().ifBlank { "Original" },
                                titleSale = (ps.titleSale ?: "Tax Invoice").ifBlank { "Tax Invoice" },
                                titlePurchase = (ps.titlePurchase ?: "Purchase Bill").ifBlank { "Purchase Bill" },
                                titleEstimate = (ps.titleEstimate ?: "Estimate / Quotation").ifBlank { "Estimate / Quotation" },
                                titleProforma = (ps.titleProforma ?: "Proforma Invoice").ifBlank { "Proforma Invoice" },
                                titleDeliveryChallan = (ps.titleDeliveryChallan ?: "Delivery Challan").ifBlank { "Delivery Challan" },
                                titleCreditNote = (ps.titleCreditNote ?: "Credit Note").ifBlank { "Credit Note" },
                                titleDebitNote = (ps.titleDebitNote ?: "Debit Note").ifBlank { "Debit Note" },
                                titleSaleOrder = (ps.titleSaleOrder ?: "Sale Order").ifBlank { "Sale Order" },
                                titlePurchaseOrder = (ps.titlePurchaseOrder ?: "Purchase Order").ifBlank { "Purchase Order" },
                                amountInWordsFormat = (ps.amountInWordsFormat ?: "Indian").ifBlank { "Indian" },
                                customSignatureText = (ps.customSignatureText ?: "Authorized Signatory").ifBlank { "Authorized Signatory" },
                                traditionalHeaderText = (ps.traditionalHeaderText ?: "|| श्री गणेशाय नमः ||").ifBlank { "|| श्री गणेशाय नमः ||" },
                                thermalPaperWidth = (ps.thermalPaperWidth ?: "80mm").ifBlank { "80mm" },
                                thermalTextSize = (ps.thermalTextSize ?: "Normal").ifBlank { "Normal" },
                                thermalFooterText = (ps.thermalFooterText ?: "Thank You! Visit Again").ifBlank { "Thank You! Visit Again" }
                            )
                        )
                    }
                } catch (_: Exception) {}
            }
            if (root.has("partySettings") && root.get("partySettings").isJsonObject) {
                try {
                    val pts = gSettings.fromJson(root.getAsJsonObject("partySettings"), com.salab.accounting.ui.PartySettings::class.java)
                    if (pts != null) {
                        @Suppress("USELESS_ELVIS")
                        AppPrefs.setPartySettings(
                            context,
                            pts.copy(
                                field1Label = (pts.field1Label ?: "Aadhaar Number").trim().ifBlank { "Aadhaar Number" },
                                field2Label = (pts.field2Label ?: "PAN Number").trim().ifBlank { "PAN Number" },
                                field3Label = (pts.field3Label ?: "Additional Field 3").trim().ifBlank { "Additional Field 3" },
                                dateFieldLabel = (pts.dateFieldLabel ?: "Date Field").trim().ifBlank { "Date Field" },
                                loyaltyPointsPer100 = if (pts.loyaltyPointsPer100.isNaN() || pts.loyaltyPointsPer100 < 0.0) 1.0 else pts.loyaltyPointsPer100
                            )
                        )
                    }
                } catch (_: Exception) {}
            }
            if (root.has("itemSettings") && root.get("itemSettings").isJsonObject) {
                try {
                    val its = gSettings.fromJson(root.getAsJsonObject("itemSettings"), com.salab.accounting.ui.ItemSettings::class.java)
                    if (its != null) {
                        @Suppress("USELESS_ELVIS")
                        AppPrefs.setItemSettings(
                            context,
                            its.copy(
                                itemType = (its.itemType ?: "Products and Services").ifBlank { "Products and Services" },
                                defaultUnit = (its.defaultUnit ?: "Box").trim().ifBlank { "Box" },
                                descriptionLabel = (its.descriptionLabel ?: "Description").trim().ifBlank { "Description" },
                                customField1Label = (its.customField1Label ?: "Brand").trim().ifBlank { "Brand" },
                                customField2Label = (its.customField2Label ?: "Material").trim().ifBlank { "Material" }
                            )
                        )
                    }
                } catch (_: Exception) {}
            }
            if (root.has("taxGstSettings") && root.get("taxGstSettings").isJsonObject) {
                try {
                    val txObj = root.getAsJsonObject("taxGstSettings")
                    val backedTax = gSettings.fromJson(txObj, com.salab.accounting.ui.TaxGstSettings::class.java)
                    val curTax = AppPrefs.getTaxGstSettings(context)
                    fun optTaxBool(key: String, fallback: Boolean): Boolean =
                        if (txObj.has(key) && !txObj.get(key).isJsonNull) try { txObj.get(key).asBoolean } catch (_: Exception) { fallback } else fallback
                    fun optTaxPct(key: String, fallback: Double): Double =
                        if (txObj.has(key) && !txObj.get(key).isJsonNull) {
                            try {
                                val v = txObj.get(key).asDouble
                                if (v.isFinite()) AccountingEngine.round2(v).coerceIn(0.0, 50.0) else fallback
                            } catch (_: Exception) { fallback }
                        } else fallback
                    val incomingSlabs = (backedTax?.taxSlabs ?: emptyList())
                        .filter { it.isFinite() }
                        .map { AccountingEngine.round2(it) }
                        .filter { it in 0.0..100.0 }
                    val mergedSlabs = if (incomingSlabs.isNotEmpty()) {
                        (curTax.taxSlabs + incomingSlabs)
                            .map { AccountingEngine.round2(it) }
                            .filter { it in 0.0..100.0 }
                            .distinct()
                            .sorted()
                    } else curTax.taxSlabs
                    AppPrefs.setTaxGstSettings(
                        context,
                        curTax.copy(
                            gstEnabled = optTaxBool("gstEnabled", curTax.gstEnabled),
                            hsnSacEnabled = optTaxBool("hsnSacEnabled", curTax.hsnSacEnabled),
                            compositeScheme = optTaxBool("compositeScheme", curTax.compositeScheme),
                            tcsEnabled = optTaxBool("tcsEnabled", curTax.tcsEnabled),
                            tcsDefaultPct = optTaxPct("tcsDefaultPct", curTax.tcsDefaultPct),
                            tdsEnabled = optTaxBool("tdsEnabled", curTax.tdsEnabled),
                            tdsDefaultPct = optTaxPct("tdsDefaultPct", curTax.tdsDefaultPct),
                            taxSlabs = mergedSlabs.ifEmpty { listOf(0.0, 5.0, 12.0, 18.0, 28.0) }
                        )
                    )
                } catch (_: Exception) {}
            }
                    if (root.has("favReports") && root.get("favReports").isJsonArray) {
                        try {
                            val favIds = root.getAsJsonArray("favReports").mapNotNull { el ->
                                if (el.isJsonPrimitive) el.asString.trim().takeIf { it.isNotEmpty() } else null
                            }.toSet()
                            if (favIds.isNotEmpty()) AppPrefs.setFavReports(context, favIds)
                        } catch (_: Exception) {}
                    }
                    if (root.has("autoBackupMode") && root.get("autoBackupMode").isJsonPrimitive) {
                        try {
                            val mode = root.get("autoBackupMode").asString.trim().lowercase(Locale.US)
                            if (mode in setOf("off", "daily", "weekly")) {
                                AppPrefs.setAutoBackupMode(context, mode)
                            }
                        } catch (_: Exception) {}
                    }
                    if (root.has("modulePrefs") && root.get("modulePrefs").isJsonObject) {
                        val allowedPrefFiles = setOf(
                            "salab_feature_hub_prefs", "salab_quick_pos_prefs", "salab_field_ops_prefs",
                            "salab_tracking_prefs", "salab_projects_rental_prefs", "salab_gst_portal_prefs",
                            "salab_whatsapp_prefs", "salab_upi_qr_prefs", "salab_bt_thermal_prefs",
                            "salab_attachment_prefs", "salab_reorder_prefs", "salab_import_prefs",
                            "salab_global_search_prefs", "salab_staff_mode_prefs", "salab_billing_pack_prefs",
                            "salab_drive_backup_prefs"
                        )
                        root.getAsJsonObject("modulePrefs").entrySet().forEach { (prefName, prefVal) ->
                            if (prefName !in allowedPrefFiles || !prefVal.isJsonObject) return@forEach
                            try {
                                val ed = context.getSharedPreferences(prefName, Context.MODE_PRIVATE).edit()
                                prefVal.asJsonObject.entrySet().forEach { (k, el) ->
                                    if (prefName == "salab_billing_pack_prefs" && k == "recurring_templates_json") return@forEach
                                    if (prefName == "salab_drive_backup_prefs" && k in setOf("saf_folder_uri", "saf_folder_label", "saf_last_sync_ts")) return@forEach
                                    if (!el.isJsonObject) return@forEach
                                    val entry = el.asJsonObject
                                    val t = entry.optString("t")
                                    val v = entry.get("v") ?: return@forEach
                                    if (v.isJsonNull) return@forEach
                                    when (t) {
                                        "B" -> ed.putBoolean(k, v.asBoolean)
                                        "I" -> ed.putInt(k, v.asInt)
                                        "L" -> ed.putLong(k, v.asLong)
                                        "F" -> ed.putFloat(k, v.asFloat)
                                        "S" -> ed.putString(k, v.asString)
                                    }
                                }
                                ed.apply()
                            } catch (_: Exception) {}
                        }
                    }
                }
                val rcObj = if (root.has("rateCardHiddenItems") && root.get("rateCardHiddenItems").isJsonObject) root.getAsJsonObject("rateCardHiddenItems") else null
            val lockObj = if (root.has("firmLockDates") && root.get("firmLockDates").isJsonObject) root.getAsJsonObject("firmLockDates") else null
            val recObj = if (root.has("reconciledTxnIds") && root.get("reconciledTxnIds").isJsonObject) root.getAsJsonObject("reconciledTxnIds") else null
            val auditObj = if (root.has("openingAuditLogs") && root.get("openingAuditLogs").isJsonObject) root.getAsJsonObject("openingAuditLogs") else null
            val editAuditObj = if (root.has("auditLogs") && root.get("auditLogs").isJsonObject) root.getAsJsonObject("auditLogs") else null
            val activeFyObj = if (root.has("firmActiveFy") && root.get("firmActiveFy").isJsonObject) root.getAsJsonObject("firmActiveFy") else null
            val trashObj = if (root.has("trash") && root.get("trash").isJsonObject) root.getAsJsonObject("trash") else null
            val gRestore = Gson()
            firmIdMap.forEach { (oldFid, newFid) ->
                val fKey = oldFid.toString()
                if (rcObj != null && rcObj.has(fKey) && rcObj.get(fKey).isJsonArray) {
                    val mappedHidden = rcObj.getAsJsonArray(fKey).mapNotNull { el ->
                        try { itemIdMap[el.asLong] } catch (_: Exception) { null }
                    }.toSet()
                    AppPrefs.setRateCardHiddenItemIds(context, newFid, mappedHidden)
                }
                if (lockObj != null && lockObj.has(fKey) && !lockObj.get(fKey).isJsonNull) {
                    val ld = try { lockObj.get(fKey).asString.trim() } catch (_: Exception) { "" }
                    if (ld.isNotBlank()) AppPrefs.setFirmLockDate(context, newFid, ld)
                }
                if (activeFyObj != null && activeFyObj.has(fKey) && activeFyObj.get(fKey).isJsonPrimitive) {
                    val fyLabel = try { activeFyObj.get(fKey).asString.trim() } catch (_: Exception) { "" }
                    if (fyLabel.isNotBlank()) AppPrefs.setFirmActiveFy(context, newFid, fyLabel)
                }
                if (recObj != null && recObj.has(fKey) && recObj.get(fKey).isJsonArray) {
                    val mappedRec = recObj.getAsJsonArray(fKey).mapNotNull { el ->
                        try { txnIdMap[el.asLong] } catch (_: Exception) { null }
                    }.toSet()
                    AppPrefs.setReconciledTxnIds(context, newFid, mappedRec)
                }
                if (auditObj != null && auditObj.has(fKey) && auditObj.get(fKey).isJsonArray) {
                    val mappedAudits = auditObj.getAsJsonArray(fKey).mapNotNull { el ->
                        try {
                            val entry = gRestore.fromJson(el, com.salab.accounting.ui.OpeningAuditEntry::class.java)
                            val remappedTarget = if (entry.kind == "ITEM") (itemIdMap[entry.targetId] ?: entry.targetId) else (partyIdMap[entry.targetId] ?: entry.targetId)
                            entry.copy(id = nextId(), firmId = newFid, targetId = remappedTarget)
                        } catch (_: Exception) { null }
                    }
                    if (mappedAudits.isNotEmpty()) AppPrefs.setOpeningAuditLog(context, newFid, mappedAudits)
                }
                if (editAuditObj != null && editAuditObj.has(fKey) && editAuditObj.get(fKey).isJsonArray) {
                    val mappedEditAudits = editAuditObj.getAsJsonArray(fKey).mapNotNull { el ->
                        if (!el.isJsonObject) return@mapNotNull null
                        try {
                            gRestore.fromJson(el, com.salab.accounting.ui.AuditLogEntry::class.java)
                        } catch (_: Exception) { null }
                    }
                    if (mappedEditAudits.isNotEmpty()) AppPrefs.setAuditLogs(context, newFid, mappedEditAudits)
                }
                if (trashObj != null && trashObj.has(fKey) && trashObj.get(fKey).isJsonArray) {
                    val mappedTrash = trashObj.getAsJsonArray(fKey).mapNotNull { el ->
                        if (!el.isJsonObject) return@mapNotNull null
                        try {
                            val te = gRestore.fromJson(el, com.salab.accounting.ui.TrashEntry::class.java)
                            val newEntryId = nextId()
                            val remappedPayload = try {
                                val pObj = JsonParser.parseString(te.payloadJson).asJsonObject
                                pObj.addProperty("id", newEntryId)
                                pObj.addProperty("firmId", newFid)
                                when (te.kind) {
                                    "TXN" -> {
                                        val oldP = pObj.optLong("partyId", 0L)
                                        if (oldP != 0L) pObj.addProperty("partyId", partyIdMap[oldP] ?: 0L)
                                        val rawIt = pObj.optString("itemsJson", "[]")
                                        pObj.addProperty("itemsJson", remapItemIdsInJson(rawIt))
                                        val noteRm = AccountingEngine.remapTxnNoteTags(
                                            rawNote = pObj.optString("note"),
                                            partyIdMap = partyIdMap,
                                            itemIdMap = itemIdMap,
                                            chequeIdMap = chequeIdMap,
                                            loanIdMap = loanIdMap,
                                            assetIdMap = assetIdMap,
                                            prodIdMap = prodIdMap
                                        )
                                        pObj.addProperty("note", AccountingEngine.remapBillAllocTag(noteRm, txnIdMap))
                                    }
                                    "PRODUCTION" -> {
                                        val oldFg = pObj.optLong("fgId", 0L)
                                        if (oldFg != 0L) pObj.addProperty("fgId", itemIdMap[oldFg] ?: 0L)
                                        val oldBm = pObj.optLong("bomId", 0L)
                                        if (oldBm != 0L) pObj.addProperty("bomId", bomIdMap[oldBm] ?: 0L)
                                        pObj.addProperty("note", AccountingEngine.remapProdNoteTags(pObj.optString("note"), itemIdMap))
                                    }
                                }
                                gRestore.toJson(pObj)
                            } catch (_: Exception) {
                                te.payloadJson
                            }
                            te.copy(id = newEntryId, firmId = newFid, payloadJson = remappedPayload)
                        } catch (_: Exception) { null }
                    }
                    if (mappedTrash.isNotEmpty()) AppPrefs.setTrashEntries(context, newFid, mappedTrash)
                }
                val recObjMap = if (root.has("recurringTemplates") && root.get("recurringTemplates").isJsonObject) root.getAsJsonObject("recurringTemplates") else null
                if (recObjMap != null && recObjMap.has(fKey) && recObjMap.get(fKey).isJsonArray) {
                    val mappedTemplates = recObjMap.getAsJsonArray(fKey).mapNotNull { el ->
                        if (!el.isJsonObject) return@mapNotNull null
                        try {
                            val tpl = gRestore.fromJson(el, RecurringBillTemplate::class.java)
                            val remappedSrc = try {
                                val sObj = JsonParser.parseString(tpl.sourceTxnJson).asJsonObject
                                sObj.addProperty("id", nextId())
                                sObj.addProperty("firmId", newFid)
                                val oldP = sObj.optLong("partyId", 0L)
                                if (oldP != 0L) sObj.addProperty("partyId", partyIdMap[oldP] ?: 0L)
                                sObj.addProperty("itemsJson", remapItemIdsInJson(sObj.optString("itemsJson", "[]")))
                                val nRm = AccountingEngine.remapTxnNoteTags(
                                    rawNote = sObj.optString("note"),
                                    partyIdMap = partyIdMap,
                                    itemIdMap = itemIdMap,
                                    chequeIdMap = chequeIdMap,
                                    loanIdMap = loanIdMap,
                                    assetIdMap = assetIdMap,
                                    prodIdMap = prodIdMap
                                )
                                sObj.addProperty("note", AccountingEngine.remapBillAllocTag(nRm, txnIdMap))
                                gRestore.toJson(sObj)
                            } catch (_: Exception) {
                                tpl.sourceTxnJson
                            }
                            tpl.copy(id = nextId(), firmId = newFid, sourceTxnJson = remappedSrc)
                        } catch (_: Exception) { null }
                    }
                    if (mappedTemplates.isNotEmpty()) {
                        BillingPackPrefs.setTemplatesForFirm(context, newFid, mappedTemplates)
                    }
                }
            }
            }
            pendingSideEffects.add(applySettingsAndPerFirmPrefs)
        }

        val summary = ImportSummary(
            firms = newFirms.size,
            parties = parties.size,
            items = items.size,
            txns = txns.size,
            boms = boms.size,
            banks = banks.size,
            firstFirmId = newFirms.firstOrNull()?.id,
            restoredFirmNames = restoredNames
        )
        return InternalImportResult(
            summary = summary,
            applyPrefsAndMedia = {
                pendingSideEffects.forEach { it() }
            }
        )
    }

    data class CloseFyResult(
        val ok: Boolean,
        val fileName: String = "",
        val backupPath: String = "",
        val backupFile: File? = null,
        val archivedFirmName: String = "",
        val closingCash: Double = 0.0,
        val openingBanksTotal: Double = 0.0,
        val clearedTxnsCount: Int = 0,
        val preservedDocsCount: Int = 0,
        val clearedPaidChallanCount: Int = 0,
        val nextFyLabel: String = "",
        val newFyStartDate: String = "",
        val warnings: List<String> = emptyList(),
        val error: String = ""
    )

    /**
     * Safely closes a firm's financial year:
     * 1) Writes & verifies `<FirmName>_<fyLabel>.json` backup (aborts if backup fails!).
     * 2) Optionally saves a separate read-only archive firm inside the app.
     * 3) Bakes live bank balances into BankEntity.opening, records Opening Cash Balance B/F,
     *    clears old FY txns (and optionally productions / settled cheques), resets invStart = 1,
     *    and stores the new active FY label in AppPrefs.
     * Parties (with closing balances), Items & Stock (with sizes/godowns), BOMs, Loans, Assets, Godowns stay intact.
     */
    suspend fun closeFinancialYearForFirm(
        firm: FirmEntity,
        closingFyLabel: String,
        nextFyLabel: String,
        newFyStartDate: String,
        keepArchiveCopy: Boolean,
        clearProductions: Boolean,
        clearSettledCheques: Boolean,
        dao: AppDao,
        context: Context,
        db: AppDatabase? = null,
        preservePendingDocs: Boolean = true
    ): CloseFyResult {
        return try {
            val cleanClosing = closingFyLabel.trim().ifBlank { "FY" }
            val cleanNext = nextFyLabel.trim().ifBlank { "New FY" }

            // STEP 1: Mandatory verified firm-specific FY backup BEFORE touching any data!
            val backupRes = NativeExportUtils.exportFirmFyBackup(context, dao, firm, cleanClosing)
            if (!backupRes.ok) {
                return CloseFyResult(ok = false, error = "Backup failed: ${backupRes.error}. Old data untouched.")
            }

            // STEP 2: Snapshot current live data before rollover
            val oldTxns = dao.getTxnsForFirm(firm.id)
            val oldBanks = dao.getBanksForFirm(firm.id)
            val oldCheques = dao.getChequesForFirm(firm.id)
            val closingCash = calcTotalCashBalance(oldTxns)
            val bankNamesLower = oldBanks.map { it.name.trim().lowercase() }.toSet()
            val unassignedBankNet = oldTxns.sumOf { AccountingEngine.unassignedBankImpactOf(it, bankNamesLower) }
            val updatedBanks = oldBanks.map { b ->
                val liveBal = calcBankLiveBalance(b, oldTxns)
                b.copy(opening = liveBal)
            }.toMutableList()
            val printBankId = AppPrefs.getPrintingBankId(context, firm.id)
            var carriedUnassignedViaOpeningTxn = 0.0
            if (abs(unassignedBankNet) > 0.009) {
                val targetIdx = updatedBanks.indexOfFirst { it.id == printBankId }.takeIf { it >= 0 }
                    ?: if (updatedBanks.isNotEmpty()) 0 else -1
                if (targetIdx >= 0) {
                    val tb = updatedBanks[targetIdx]
                    updatedBanks[targetIdx] = tb.copy(opening = tb.opening + unassignedBankNet)
                } else {
                    carriedUnassignedViaOpeningTxn = unassignedBankNet
                }
            }
            val openingBanksTotal = updatedBanks.sumOf { it.opening } + carriedUnassignedViaOpeningTxn

            // STEP 3..9: Archive copy (if enabled) + FY rollover run atomically inside one DB transaction;
            // Archive media & per-firm prefs are written ONLY after the DB transaction commits.
            var archiveResult: InternalImportResult? = null
            var archivedName = ""

            val applyRollover: suspend () -> Unit = {
                if (keepArchiveCopy) {
                    val archRes = importAsNewFirmsInternal(
                        jsonString = backupRes.jsonString,
                        dao = dao,
                        context = context,
                        customFirmNameOverride = "${firm.name} ($cleanClosing Archive)",
                        restoreGlobalSettings = false
                    )
                    archiveResult = archRes
                    archivedName = archRes.summary.restoredFirmNames.firstOrNull() ?: ""
                }
                // STEP 4: Bake live closing bank balances into opening balances
                if (updatedBanks.isNotEmpty()) {
                    dao.insertBanks(updatedBanks)
                }

                // STEP 5: Clear closed FY transactions (preserving pending Quotes/Orders & unpaid Challans if enabled)
                val preservedPending = if (preservePendingDocs) {
                    oldTxns.filter {
                        it.type in AccountingEngine.NON_POSTING_TYPES ||
                            (it.type == "Delivery Challan" && it.paidAmt <= 0.005)
                    }
                } else emptyList()
                dao.deleteTxnsByFirm(firm.id)
                if (preservedPending.isNotEmpty()) {
                    dao.insertTxns(preservedPending)
                }

                // STEP 6: Bring forward closing Cash In-Hand as single Opening Cash entry in new FY
                if (abs(closingCash) > 0.009) {
                    dao.insertTxn(
                        TxnEntity(
                            id = AccountingEngine.nextId(),
                            firmId = firm.id,
                            type = "Cash Adjust",
                            no = "OP-1",
                            date = newFyStartDate.ifBlank { "2026-04-01" },
                            partyName = if (closingCash >= 0.0) "Opening Cash Balance (+)" else "Opening Cash Balance (-)",
                            total = abs(closingCash),
                            paidAmt = abs(closingCash),
                            balDue = 0.0,
                            payMode = "Cash",
                            note = AccountingEngine.encodeAdjustDirTag("Brought forward from $cleanClosing", closingCash >= 0.0)
                        )
                    )
                }
                if (abs(carriedUnassignedViaOpeningTxn) > 0.009) {
                    dao.insertTxn(
                        TxnEntity(
                            id = AccountingEngine.nextId(),
                            firmId = firm.id,
                            type = "Bank Adjust",
                            no = "OP-B1",
                            date = newFyStartDate.ifBlank { "2026-04-01" },
                            partyName = if (carriedUnassignedViaOpeningTxn >= 0.0) "Opening Bank Balance (+)" else "Opening Bank Balance (-)",
                            total = abs(carriedUnassignedViaOpeningTxn),
                            paidAmt = abs(carriedUnassignedViaOpeningTxn),
                            balDue = 0.0,
                            payMode = "Bank / UPI",
                            bankName = "",
                            note = AccountingEngine.encodeAdjustDirTag("Unassigned Bank/UPI brought forward from $cleanClosing", carriedUnassignedViaOpeningTxn >= 0.0)
                        )
                    )
                }

                // STEP 7: Optionally clear old production logs (BOM formulas & item stock stay intact)
                if (clearProductions) {
                    dao.deleteProductionsByFirm(firm.id)
                }

                // STEP 8: Optionally remove settled cheques (Pending cheques stay safe)
                if (clearSettledCheques) {
                    oldCheques.filter { !it.status.equals("Pending", ignoreCase = true) }.forEach { chq ->
                        dao.deleteCheque(chq)
                    }
                }

                // STEP 9: Reset invoice numbering
                dao.insertFirm(firm.copy(invStart = 1))
            }
            val preservedCount = if (preservePendingDocs) {
                oldTxns.count {
                    it.type in AccountingEngine.NON_POSTING_TYPES ||
                        (it.type == "Delivery Challan" && it.paidAmt <= 0.005)
                }
            } else 0
            val clearedPaidChallans = if (preservePendingDocs) {
                oldTxns.count { it.type == "Delivery Challan" && it.paidAmt > 0.005 }
            } else 0
            if (db != null) db.withTransaction { applyRollover() } else applyRollover()

            val postWarnings = mutableListOf<String>()
            try {
                archiveResult?.applyPrefsAndMedia?.invoke()
            } catch (e: Exception) {
                postWarnings.add("Archive media/prefs: ${e.message ?: "error"}")
            }
            try {
                AppPrefs.setReconciledTxnIds(context, firm.id, emptySet())
            } catch (e: Exception) {
                postWarnings.add("Reconciled list reset: ${e.message ?: "error"}")
            }
            try {
                AppPrefs.setFirmActiveFy(context, firm.id, cleanNext)
            } catch (e: Exception) {
                postWarnings.add("Active FY label save: ${e.message ?: "error"}")
            }
            try {
                AppPrefs.resetOpeningPurchRatesForItems(context, dao.getItemsForFirm(firm.id))
            } catch (e: Exception) {
                postWarnings.add("Opening cost reset: ${e.message ?: "error"}")
            }

            CloseFyResult(
                ok = true,
                fileName = backupRes.fileName,
                backupPath = backupRes.displayPath,
                backupFile = backupRes.savedFile,
                archivedFirmName = archivedName,
                closingCash = closingCash,
                openingBanksTotal = openingBanksTotal,
                clearedTxnsCount = (oldTxns.size - preservedCount).coerceAtLeast(0),
                preservedDocsCount = preservedCount,
                clearedPaidChallanCount = clearedPaidChallans,
                nextFyLabel = cleanNext,
                newFyStartDate = newFyStartDate,
                warnings = postWarnings
            )
        } catch (e: Exception) {
            CloseFyResult(ok = false, error = e.message ?: "Financial year close error")
        }
    }

    suspend fun deleteFirmCompletely(
        firm: FirmEntity,
        dao: AppDao,
        context: Context,
        db: AppDatabase? = null
    ) {
        val fid = firm.id
        val partyIds = mutableListOf<Long>()
        val itemIds = mutableListOf<Long>()
        val firmAttNames = LinkedHashSet<String>()
        val otherFirmAttNames = LinkedHashSet<String>()
        val deleteDb: suspend () -> Unit = {
            partyIds.addAll(dao.getPartiesForFirm(fid).map { it.id })
            itemIds.addAll(dao.getItemsForFirm(fid).map { it.id })
            dao.getTxnsForFirm(fid).forEach { t ->
                firmAttNames.addAll(TxnAttachmentCodec.parseAttachmentNames(t.note))
            }
            dao.getAllFirms().filter { it.id != fid }.forEach { other ->
                dao.getTxnsForFirm(other.id).forEach { t ->
                    otherFirmAttNames.addAll(TxnAttachmentCodec.parseAttachmentNames(t.note))
                }
            }
            dao.deletePartiesByFirm(fid)
            dao.deleteItemsByFirm(fid)
            dao.deleteTxnsByFirm(fid)
            dao.deleteBomsByFirm(fid)
            dao.deleteBanksByFirm(fid)
            dao.deleteProductionsByFirm(fid)
            dao.deleteChequesByFirm(fid)
            dao.deleteLoansByFirm(fid)
            dao.deleteAssetsByFirm(fid)
            dao.deleteGodownsByFirm(fid)
            dao.deleteItemBatchesByFirm(fid)
            dao.deleteItemSerialsByFirm(fid)
            dao.deleteMfgYieldLogsByFirm(fid)
            dao.deleteJobWorkChallansByFirm(fid)
            dao.deleteRouteAssignmentsByFirm(fid)
            dao.deleteBeatOrdersByFirm(fid)
            dao.deleteProjectEntriesByFirm(fid)
            dao.deleteProjectSitesByFirm(fid)
            dao.deleteRentalLedgersByFirm(fid)
            dao.deleteFirm(firm)
        }
        if (db != null) db.withTransaction { deleteDb() } else deleteDb()
        partyIds.forEach { AppPrefs.clearPartyMeta(context, it) }
        itemIds.forEach { AppPrefs.clearItemMeta(context, it) }
        FirmMediaStore.deleteAllMediaForFirm(context, fid)
        BillingPackPrefs.deleteTemplatesForFirm(context, fid)
        firmAttNames.filterNot { it in otherFirmAttNames }.forEach { fname ->
            TxnAttachmentStore.deleteFile(context, fname)
        }
        AppPrefs.clearFirmPrefs(context, fid)
    }

    private fun JsonObject.optString(key: String, default: String = ""): String =
        if (has(key) && !get(key).isJsonNull) try { get(key).asString } catch (_: Exception) { default } else default

    private fun JsonObject.optLong(key: String, default: Long = 0L): Long =
        if (has(key) && !get(key).isJsonNull) try { get(key).asLong } catch (_: Exception) { default } else default

    private fun JsonObject.optInt(key: String, default: Int = 0): Int =
        if (has(key) && !get(key).isJsonNull) try { get(key).asInt } catch (_: Exception) { default } else default

    private fun JsonObject.optDouble(key: String, default: Double = 0.0): Double =
        if (has(key) && !get(key).isJsonNull) try { get(key).asDouble } catch (_: Exception) { default } else default
}
