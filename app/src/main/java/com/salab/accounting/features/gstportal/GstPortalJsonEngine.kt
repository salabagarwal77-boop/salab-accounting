package com.salab.accounting.features.gstportal

import com.google.gson.GsonBuilder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

data class GstFirmInput(
    val name: String,
    val gstin: String = "",
    val addr: String = "",
    val state: String = "09-Uttar Pradesh",
    val phone: String = "",
    val email: String = ""
)

data class GstPartyInput(
    val id: Long,
    val name: String,
    val gstin: String = "",
    val addr: String = "",
    val shipAddr: String = "",
    val state: String = "",
    val phone: String = ""
)

data class GstItemInput(
    val id: Long,
    val name: String,
    val type: String = "Goods",
    val hsn: String = "",
    val unit: String = "Pcs"
)

data class GstLineInput(
    val itemId: Long,
    val name: String,
    val unit: String,
    val qty: Double,
    val freeQty: Double = 0.0,
    val rate: Double,
    val gstPct: Double,
    val discountAmt: Double = 0.0,
    val taxable: Double,
    val tax: Double,
    val total: Double,
    val hsn: String = ""
)

data class GstTxnInput(
    val id: Long,
    val type: String, // Sale | Sale Return | Purchase | Purchase Return | Delivery Challan | Expense | Payment-In | Payment-Out
    val no: String,
    val date: String, // yyyy-MM-dd
    val partyId: Long = 0L,
    val partyName: String = "",
    val partyGstin: String = "",
    val supplyState: String = "",
    val isInterState: Boolean = false,
    val reverseCharge: Boolean = false,
    val total: Double = 0.0,
    val extraCharge: Double = 0.0,
    val roundOff: Double = 0.0,
    val billDiscAmt: Double = 0.0,
    val tcsPct: Double = 0.0,
    val tcsAmt: Double = 0.0,
    val tdsPct: Double = 0.0,
    val tdsAmt: Double = 0.0,
    val ewayBillNo: String = "",
    val transporterName: String = "",
    val vehicleNo: String = "",
    val deliveryLocation: String = "",
    val lines: List<GstLineInput> = emptyList(),
    val billTaxExtra: Double = 0.0,
    val extraChargeTax: Double = 0.0
)

data class GstComplianceSummary(
    val b2bSaleCount: Int,
    val b2bSaleValue: Double,
    val b2cSaleCount: Int,
    val b2cSaleValue: Double,
    val cdnrCount: Int,
    val cdnrValue: Double,
    val rcmOutwardCount: Int,
    val rcmOutwardTaxable: Double,
    val rcmInwardCount: Int,
    val rcmInwardTaxable: Double,
    val tdsPayableAmt: Double,
    val tdsPayableDocs: Int,
    val tdsReceivableAmt: Double,
    val tdsReceivableDocs: Int,
    val tcsTotalAmt: Double,
    val tcsDocs: Int,
    val serviceSacCount: Int,
    val serviceSacTaxable: Double,
    val serviceSacTax: Double,
    val ewayEligibleCount: Int,
    val ewayEligibleValue: Double
)

data class GstValidationReport(
    val warnings: List<String>,
    val b2bInvoiceCount: Int,
    val ewayReadyCount: Int,
    val eInvoiceReadyCount: Int
)

/**
 * Pure-JVM offline GSTN / NIC portal JSON builder & compliance summarizer.
 * Generates standard GSTR-1 Offline JSON, e-Way Bill bulk JSON (v1.0.0421 style), and e-Invoice INV-01 v1.1 style JSON
 * without external libraries or Android imports. Always validate generated files in the official GST Offline Tool / NIC portal.
 */
object GstPortalJsonEngine {

    private val prettyGson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val GSTIN_RE = Regex("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$")
    private val PIN_RE = Regex("\\b([1-9][0-9]{5})\\b")
    private val DOC_NO_STEM_RE = Regex("^(.*?)(\\d+)\\s*$")

    private fun r2(v: Double): Double = if (v.isFinite()) round(v * 100.0) / 100.0 else 0.0

    fun normalizeGstin(raw: String): String =
        raw.trim().uppercase(Locale.US).replace(Regex("\\s+"), "")

    fun isValidGstin(raw: String): Boolean =
        GSTIN_RE.matches(normalizeGstin(raw))

    fun extractStateCode(stateOrGstin: String, fallback: String = "09"): String {
        val clean = stateOrGstin.trim()
        if (clean.length >= 2 && clean[0].isDigit() && clean[1].isDigit()) {
            return clean.substring(0, 2)
        }
        return fallback
    }

    fun extractPinCode(address: String, fallbackPin: Int = 0): Int {
        val m = PIN_RE.find(address) ?: return fallbackPin
        return m.groupValues[1].toIntOrNull() ?: fallbackPin
    }

    fun formatDateDdMmYyyyDash(iso: String): String {
        val p = iso.trim().split("-")
        return if (p.size == 3 && p[0].length == 4) "${p[2].padStart(2, '0')}-${p[1].padStart(2, '0')}-${p[0]}" else iso
    }

    fun formatDateDdMmYyyySlash(iso: String): String {
        val p = iso.trim().split("-")
        return if (p.size == 3 && p[0].length == 4) "${p[2].padStart(2, '0')}/${p[1].padStart(2, '0')}/${p[0]}" else iso
    }

    fun formatFilingPeriodMmYyyy(isoDate: String): String {
        val p = isoDate.trim().split("-")
        return if (p.size >= 2 && p[0].length == 4) "${p[1].padStart(2, '0')}${p[0]}" else "012026"
    }

    fun mapUqc(rawUnit: String): String {
        val u = rawUnit.trim().uppercase(Locale.US)
        return when {
            u.startsWith("BOX") -> "BOX"
            u.startsWith("DOZ") || u.startsWith("DZN") -> "DOZ"
            u.startsWith("PCS") || u.startsWith("PC") || u.startsWith("PIECE") -> "PCS"
            u.startsWith("KG") || u.startsWith("KILO") -> "KGS"
            u.startsWith("GRM") || u == "GM" || u == "G" || u.startsWith("GRAM") -> "GMS"
            u.startsWith("LTR") || u == "LT" || u.startsWith("LIT") -> "LTR"
            u.startsWith("ML") -> "MLT"
            u.startsWith("MTR") || u == "M" || u.startsWith("MET") -> "MTR"
            u.startsWith("NOS") || u.startsWith("NUM") || u == "NO" -> "NOS"
            u.startsWith("PACK") || u.startsWith("PKT") -> "PAC"
            u.startsWith("SET") -> "SET"
            u.startsWith("ROL") -> "ROL"
            u.startsWith("BAG") -> "BAG"
            u.startsWith("PAIR") || u == "PRS" -> "PRS"
            u.startsWith("BTL") || u.startsWith("BOTTLE") -> "BTL"
            u.startsWith("CAN") -> "CAN"
            u.startsWith("BDL") || u.startsWith("BUNDLE") -> "BDL"
            u.startsWith("TIN") -> "TIN"
            else -> "OTH"
        }
    }

    private fun splitCgstSgst(tax: Double): Pair<Double, Double> {
        val total = r2(tax)
        val c = r2(total / 2.0)
        val s = r2(total - c)
        return c to s
    }

    private fun discFactorForTxn(txn: GstTxnInput): Double {
        val grossTotal = txn.lines.sumOf { it.total }
        if (grossTotal <= 0.0 || txn.billDiscAmt <= 0.0) return 1.0
        val after = (grossTotal - txn.billDiscAmt.coerceIn(0.0, grossTotal)).coerceAtLeast(0.0)
        return (after / grossTotal).coerceIn(0.0, 1.0)
    }

    private fun resolvePartyGstin(txn: GstTxnInput, partyById: Map<Long, GstPartyInput>): String {
        val direct = normalizeGstin(txn.partyGstin)
        if (direct.isNotBlank()) return direct
        return normalizeGstin(partyById[txn.partyId]?.gstin.orEmpty())
    }

    private fun isServiceLine(line: GstLineInput, itemById: Map<Long, GstItemInput>): Boolean {
        val itm = itemById[line.itemId]
        val hsn = line.hsn.ifBlank { itm?.hsn.orEmpty() }.trim()
        return itm?.type?.equals("Service", ignoreCase = true) == true || hsn.startsWith("99")
    }

    // ---------- 1. GSTR-1 OFFLINE PORTAL JSON ----------

    fun buildGstr1PortalJson(
        firm: GstFirmInput,
        parties: List<GstPartyInput>,
        items: List<GstItemInput>,
        txns: List<GstTxnInput>,
        filingPeriodIso: String,
        b2clThreshold: Double = 100000.0 // Verify current GST portal B2CL threshold before filing.
    ): String {
        val partyById = parties.associateBy { it.id }
        val itemById = items.associateBy { it.id }
        val firmGstin = normalizeGstin(firm.gstin)
        val firmStateCode = extractStateCode(firmGstin.ifBlank { firm.state }, "").ifBlank { "09" }
        val fp = formatFilingPeriodMmYyyy(filingPeriodIso)

        val b2bByCtin = linkedMapOf<String, MutableList<Map<String, Any>>>()
        val b2clByPos = linkedMapOf<String, MutableList<Map<String, Any>>>()
        data class B2csKey(val splyTy: String, val pos: String, val rate: Double)
        data class B2csAcc(var txval: Double = 0.0, var iamt: Double = 0.0, var camt: Double = 0.0, var samt: Double = 0.0)
        val b2csMap = linkedMapOf<B2csKey, B2csAcc>()
        val cdnrByCtin = linkedMapOf<String, MutableList<Map<String, Any>>>()
        val cdnurList = mutableListOf<Map<String, Any>>()
        data class HsnKey(val code: String, val uqc: String, val rt: Double)
        data class HsnAcc(var desc: String = "", var qty: Double = 0.0, var txval: Double = 0.0, var iamt: Double = 0.0, var camt: Double = 0.0, var samt: Double = 0.0, var total: Double = 0.0)
        val hsnMap = linkedMapOf<HsnKey, HsnAcc>()
        val saleInvNos = mutableListOf<String>()
        val creditNoteNos = mutableListOf<String>()

        fun buildItmsList(byRate: Map<Double, Pair<Double, Double>>, splyTy: String, useAbs: Boolean): List<Map<String, Any>> =
            byRate.entries.sortedBy { it.key }.mapIndexed { idx, (rt, pair) ->
                val rawTx = if (useAbs) abs(pair.first) else pair.first
                val rawTax = if (useAbs) abs(pair.second) else pair.second
                val det = linkedMapOf<String, Any>(
                    "rt" to rt,
                    "txval" to r2(rawTx),
                    "csamt" to 0.0
                )
                if (splyTy == "INTER") {
                    det["iamt"] = r2(rawTax)
                } else {
                    val (cg, sg) = splitCgstSgst(rawTax)
                    det["camt"] = cg
                    det["samt"] = sg
                }
                linkedMapOf<String, Any>(
                    "num" to ((idx + 1) * 100 + rt.toInt()),
                    "itm_det" to det
                )
            }

        txns.filter { it.type == "Sale" || it.type == "Sale Return" }.forEach { t ->
            val pGstin = resolvePartyGstin(t, partyById)
            val isB2b = isValidGstin(pGstin)
            val pos = extractStateCode(
                t.supplyState.ifBlank { pGstin.ifBlank { partyById[t.partyId]?.state.orEmpty() } },
                firmStateCode
            )
            val splyTy = if (t.isInterState || pos != firmStateCode) "INTER" else "INTRA"
            val factor = discFactorForTxn(t)
            val sign = if (t.type == "Sale Return") -1.0 else 1.0
            if (t.type == "Sale") saleInvNos.add(t.no.ifBlank { "INV-${t.id}" }.take(16))
            else creditNoteNos.add(t.no.ifBlank { "CN-${t.id}" }.take(16))

            val byRate = linkedMapOf<Double, Pair<Double, Double>>()
            if (t.lines.isEmpty()) {
                val base = r2((t.total - t.extraCharge - t.roundOff - t.tcsAmt + t.tdsAmt - t.extraChargeTax - t.billTaxExtra).coerceAtLeast(0.0))
                val extraTaxTotal = r2(t.extraChargeTax + t.billTaxExtra)
                val infRate = if (base > 0.005 && extraTaxTotal > 0.005) r2((extraTaxTotal / base) * 100.0) else 0.0
                byRate[infRate] = base to extraTaxTotal
            } else {
                t.lines.forEach { l ->
                    val rate = r2(l.gstPct.coerceAtLeast(0.0))
                    val txbl = l.taxable * factor
                    val tax = l.tax * factor
                    val prev = byRate[rate] ?: (0.0 to 0.0)
                    byRate[rate] = (prev.first + txbl) to (prev.second + tax)

                    val itm = itemById[l.itemId]
                    val isSvc = isServiceLine(l, itemById)
                    val hsnCode = l.hsn.ifBlank { itm?.hsn.orEmpty() }.trim().ifBlank { if (isSvc) "99" else "0000" }
                    val uqc = if (isSvc) "NA" else mapUqc(l.unit.ifBlank { itm?.unit.orEmpty() })
                    val hKey = HsnKey(hsnCode, uqc, rate)
                    val hAcc = hsnMap.getOrPut(hKey) { HsnAcc(desc = (itm?.name ?: l.name).take(30)) }
                    if (hAcc.desc.isBlank()) hAcc.desc = (itm?.name ?: l.name).take(30)
                    hAcc.qty += sign * (l.qty + l.freeQty.coerceAtLeast(0.0))
                    hAcc.txval += sign * txbl
                    if (splyTy == "INTER") {
                        hAcc.iamt += sign * tax
                    } else {
                        val (cg, sg) = splitCgstSgst(tax)
                        hAcc.camt += sign * cg
                        hAcc.samt += sign * sg
                    }
                    hAcc.total += sign * (txbl + tax)
                }
                val addonTax = r2(t.extraChargeTax + t.billTaxExtra)
                if (addonTax > 0.005) {
                    val targetRate = if (t.extraCharge > 0.005 && t.extraChargeTax > 0.005) {
                        r2((t.extraChargeTax / t.extraCharge) * 100.0)
                    } else {
                        byRate.keys.maxOrNull() ?: 0.0
                    }
                    val prev = byRate[targetRate] ?: (0.0 to 0.0)
                    val addonTxbl = if (t.extraCharge > 0.005 && t.extraChargeTax > 0.005) t.extraCharge else 0.0
                    byRate[targetRate] = (prev.first + addonTxbl) to (prev.second + addonTax)
                }
            }

            when {
                t.type == "Sale" && isB2b -> {
                    val invObj = linkedMapOf<String, Any>(
                        "inum" to t.no.ifBlank { "INV-${t.id}" }.take(16),
                        "idt" to formatDateDdMmYyyyDash(t.date),
                        "val" to r2(t.total),
                        "pos" to pos,
                        "rchrg" to if (t.reverseCharge) "Y" else "N",
                        "inv_typ" to "R",
                        "itms" to buildItmsList(byRate, splyTy, useAbs = false)
                    )
                    b2bByCtin.getOrPut(pGstin) { mutableListOf() }.add(invObj)
                }
                t.type == "Sale Return" && isB2b -> {
                    val ntObj = linkedMapOf<String, Any>(
                        "ntty" to "C",
                        "nt_num" to t.no.ifBlank { "CN-${t.id}" }.take(16),
                        "nt_dt" to formatDateDdMmYyyyDash(t.date),
                        "pos" to pos,
                        "rchrg" to if (t.reverseCharge) "Y" else "N",
                        "inv_typ" to "R",
                        "val" to r2(abs(t.total)),
                        "itms" to buildItmsList(byRate, splyTy, useAbs = true)
                    )
                    cdnrByCtin.getOrPut(pGstin) { mutableListOf() }.add(ntObj)
                }
                t.type == "Sale" && !isB2b && splyTy == "INTER" && t.total > b2clThreshold -> {
                    val invObj = linkedMapOf<String, Any>(
                        "inum" to t.no.ifBlank { "INV-${t.id}" }.take(16),
                        "idt" to formatDateDdMmYyyyDash(t.date),
                        "val" to r2(t.total),
                        "itms" to buildItmsList(byRate, "INTER", useAbs = false)
                    )
                    b2clByPos.getOrPut(pos) { mutableListOf() }.add(invObj)
                }
                t.type == "Sale Return" && !isB2b && splyTy == "INTER" && abs(t.total) > b2clThreshold -> {
                    val ntObj = linkedMapOf<String, Any>(
                        "typ" to "B2CL",
                        "ntty" to "C",
                        "nt_num" to t.no.ifBlank { "CN-${t.id}" }.take(16),
                        "nt_dt" to formatDateDdMmYyyyDash(t.date),
                        "pos" to pos,
                        "val" to r2(abs(t.total)),
                        "itms" to buildItmsList(byRate, "INTER", useAbs = true)
                    )
                    cdnurList.add(ntObj)
                }
                else -> {
                    byRate.forEach { (rt, pair) ->
                        val bKey = B2csKey(splyTy, pos, rt)
                        val bAcc = b2csMap.getOrPut(bKey) { B2csAcc() }
                        bAcc.txval += sign * pair.first
                        if (splyTy == "INTER") {
                            bAcc.iamt += sign * pair.second
                        } else {
                            val (cg, sg) = splitCgstSgst(pair.second)
                            bAcc.camt += sign * cg
                            bAcc.samt += sign * sg
                        }
                    }
                }
            }
        }

        val b2bArr = b2bByCtin.entries.map { (ctin, invList) ->
            linkedMapOf<String, Any>("ctin" to ctin, "inv" to invList)
        }
        val b2clArr = b2clByPos.entries.map { (pos, invList) ->
            linkedMapOf<String, Any>("pos" to pos, "inv" to invList)
        }
        val b2csArr = b2csMap.entries
            .filter { abs(it.value.txval) > 0.005 || abs(it.value.iamt + it.value.camt + it.value.samt) > 0.005 }
            .map { (k, a) ->
                val row = linkedMapOf<String, Any>(
                    "sply_ty" to k.splyTy,
                    "rt" to k.rate,
                    "typ" to "OE",
                    "pos" to k.pos,
                    "txval" to r2(a.txval),
                    "csamt" to 0.0
                )
                if (k.splyTy == "INTER") {
                    row["iamt"] = r2(a.iamt)
                } else {
                    row["camt"] = r2(a.camt)
                    row["samt"] = r2(a.samt)
                }
                row
            }
        val cdnrArr = cdnrByCtin.entries.map { (ctin, notes) ->
            linkedMapOf<String, Any>("ctin" to ctin, "nt" to notes)
        }
        val hsnData = hsnMap.entries
            .filter { abs(it.value.txval) > 0.005 || abs(it.value.qty) > 0.001 }
            .mapIndexed { idx, (k, a) ->
                linkedMapOf<String, Any>(
                    "num" to (idx + 1),
                    "hsn_sc" to k.code,
                    "desc" to a.desc,
                    "uqc" to k.uqc,
                    "qty" to r2(a.qty),
                    "rt" to k.rt,
                    "val" to r2(a.total),
                    "txval" to r2(a.txval),
                    "iamt" to r2(a.iamt),
                    "camt" to r2(a.camt),
                    "samt" to r2(a.samt),
                    "csamt" to 0.0
                )
            }
        fun buildDocIssueDocs(rawNos: List<String>): List<Map<String, Any>> {
            if (rawNos.isEmpty()) return emptyList()
            data class ParsedDocNo(val raw: String, val stemKey: String, val seq: Long?)
            val parsed = rawNos.map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .map { no ->
                    val m = DOC_NO_STEM_RE.find(no)
                    val seq = m?.groupValues?.get(2)?.toLongOrNull()
                    if (m != null && seq != null) {
                        ParsedDocNo(no, m.groupValues[1].trim().lowercase(Locale.US), seq)
                    } else {
                        ParsedDocNo(no, "raw::${no.lowercase(Locale.US)}", null)
                    }
                }
            return parsed.groupBy { it.stemKey }
                .entries
                .sortedBy { it.key }
                .mapIndexed { idx, (_, group) ->
                    val sorted = group.sortedWith(
                        compareBy<ParsedDocNo> { it.seq ?: Long.MAX_VALUE }.thenBy { it.raw }
                    )
                    linkedMapOf<String, Any>(
                        "num" to (idx + 1),
                        "from" to sorted.first().raw,
                        "to" to sorted.last().raw,
                        "totnum" to sorted.size,
                        "cancel" to 0,
                        "net_issue" to sorted.size
                    )
                }
        }

        val docDet = mutableListOf<Map<String, Any>>()
        val saleDocs = buildDocIssueDocs(saleInvNos)
        if (saleDocs.isNotEmpty()) {
            docDet.add(
                linkedMapOf<String, Any>(
                    "doc_num" to 1,
                    "docs" to saleDocs
                )
            )
        }
        val cnDocs = buildDocIssueDocs(creditNoteNos)
        if (cnDocs.isNotEmpty()) {
            docDet.add(
                linkedMapOf<String, Any>(
                    "doc_num" to 5,
                    "docs" to cnDocs
                )
            )
        }

        val root = linkedMapOf<String, Any>(
            "gstin" to firmGstin,
            "fp" to fp,
            "b2b" to b2bArr,
            "b2cl" to b2clArr,
            "b2cs" to b2csArr,
            "cdnr" to cdnrArr,
            "cdnur" to cdnurList,
            "hsn" to linkedMapOf("data" to hsnData),
            "doc_issue" to linkedMapOf("doc_det" to docDet)
        )
        return prettyGson.toJson(root)
    }

    // ---------- 2. NIC e-WAY BILL OFFLINE JSON (v1.0.0421 style) ----------

    fun buildEwayBillJson(
        firm: GstFirmInput,
        parties: List<GstPartyInput>,
        items: List<GstItemInput>,
        txns: List<GstTxnInput>,
        defaultDistanceKm: Int = 0
    ): String {
        val partyById = parties.associateBy { it.id }
        val itemById = items.associateBy { it.id }
        val firmGstin = normalizeGstin(firm.gstin).ifBlank { "URP" }
        val firmStateInt = extractStateCode(firm.gstin.ifBlank { firm.state }, "09").toIntOrNull() ?: 9
        val firmPin = extractPinCode(firm.addr, 0)

        val billLists = txns
            .filter { it.type in setOf("Sale", "Delivery Challan", "Purchase") }
            .map { t ->
                val isInward = t.type == "Purchase"
                val party = partyById[t.partyId]
                val pGstin = resolvePartyGstin(t, partyById).ifBlank { "URP" }
                val pAddr = (party?.shipAddr?.ifBlank { party.addr } ?: t.deliveryLocation).trim()
                val pStateInt = extractStateCode(
                    t.supplyState.ifBlank { pGstin.takeIf { it != "URP" }.orEmpty().ifBlank { party?.state.orEmpty() } },
                    firmStateInt.toString().padStart(2, '0')
                ).toIntOrNull() ?: firmStateInt
                val pPin = extractPinCode(pAddr, 0)
                val factor = discFactorForTxn(t)

                var totTxbl = 0.0
                var totCgst = 0.0
                var totSgst = 0.0
                var totIgst = 0.0
                val isInter = t.isInterState || (pStateInt != firmStateInt)

                val itemList = t.lines.mapIndexed { idx, l ->
                    val itm = itemById[l.itemId]
                    val hsnInt = l.hsn.ifBlank { itm?.hsn.orEmpty() }.filter { it.isDigit() }.toIntOrNull() ?: 0
                    val txbl = r2(l.taxable * factor)
                    val tax = r2(l.tax * factor)
                    totTxbl += txbl
                    val (cRate, sRate, iRate) = if (isInter) {
                        totIgst += tax
                        Triple(0.0, 0.0, l.gstPct)
                    } else {
                        val (cg, sg) = splitCgstSgst(tax)
                        totCgst += cg
                        totSgst += sg
                        Triple(r2(l.gstPct / 2.0), r2(l.gstPct / 2.0), 0.0)
                    }
                    linkedMapOf<String, Any>(
                        "itemNo" to (idx + 1),
                        "productName" to l.name.take(50),
                        "productDesc" to l.name.take(80),
                        "hsnCode" to hsnInt,
                        "quantity" to r2(l.qty),
                        "qtyUnit" to mapUqc(l.unit.ifBlank { itm?.unit.orEmpty() }),
                        "taxableAmount" to txbl,
                        "sgstRate" to sRate,
                        "cgstRate" to cRate,
                        "igstRate" to iRate,
                        "cessRate" to 0.0
                    )
                }

                val fromGstin = if (isInward) pGstin else firmGstin
                val fromName = if (isInward) (party?.name ?: t.partyName) else firm.name
                val fromAddr = if (isInward) pAddr else firm.addr
                val fromPin = if (isInward) pPin else firmPin
                val fromState = if (isInward) pStateInt else firmStateInt

                val toGstin = if (isInward) firmGstin else pGstin
                val toName = if (isInward) firm.name else (party?.name ?: t.partyName)
                val toAddr = if (isInward) firm.addr else pAddr
                val toPin = if (isInward) firmPin else pPin
                val toState = if (isInward) firmStateInt else pStateInt

                linkedMapOf<String, Any>(
                    "userGstin" to firmGstin,
                    "supplyType" to if (isInward) "I" else "O",
                    "subSupplyType" to 1,
                    "docType" to if (t.type == "Delivery Challan") "CHL" else "INV",
                    "docNo" to t.no.ifBlank { "DOC-${t.id}" }.take(16),
                    "docDate" to formatDateDdMmYyyySlash(t.date),
                    "transType" to 1,
                    "fromGstin" to fromGstin,
                    "fromTrdName" to fromName.take(60),
                    "fromAddr1" to fromAddr.replace("\n", " ").take(100),
                    "fromPlace" to "",
                    "fromPincode" to fromPin,
                    "fromStateCode" to fromState,
                    "actualFromStateCode" to fromState,
                    "toGstin" to toGstin,
                    "toTrdName" to toName.take(60),
                    "toAddr1" to toAddr.replace("\n", " ").take(100),
                    "toPlace" to t.deliveryLocation.take(40),
                    "toPincode" to toPin,
                    "toStateCode" to toState,
                    "actualToStateCode" to toState,
                    "totalValue" to r2(totTxbl),
                    "cgstValue" to r2(totCgst),
                    "sgstValue" to r2(totSgst),
                    "igstValue" to r2(totIgst),
                    "cessValue" to 0.0,
                    "OthValue" to r2(t.extraCharge + t.roundOff),
                    "totInvValue" to r2(t.total),
                    "transMode" to 1,
                    "transDistance" to defaultDistanceKm.coerceAtLeast(0),
                    "transporterName" to t.transporterName.take(60),
                    "transporterId" to "",
                    "transDocNo" to "",
                    "transDocDate" to formatDateDdMmYyyySlash(t.date),
                    "vehicleNo" to t.vehicleNo.uppercase(Locale.US).replace(" ", "").take(15),
                    "vehicleType" to "R",
                    "itemList" to itemList
                )
            }

        val root = linkedMapOf<String, Any>(
            "version" to "1.0.0421",
            "billLists" to billLists
        )
        return prettyGson.toJson(root)
    }

    // ---------- 3. NIC e-INVOICE INV-01 JSON (v1.1 style) ----------

    fun buildEInvoiceJson(
        firm: GstFirmInput,
        parties: List<GstPartyInput>,
        items: List<GstItemInput>,
        txns: List<GstTxnInput>
    ): String {
        val partyById = parties.associateBy { it.id }
        val itemById = items.associateBy { it.id }
        val firmGstin = normalizeGstin(firm.gstin)
        val firmStateCode = extractStateCode(firmGstin.ifBlank { firm.state }, "09")
        val firmPin = extractPinCode(firm.addr, 0)

        val docs = txns
            .filter { it.type == "Sale" || it.type == "Sale Return" }
            .filter { isValidGstin(resolvePartyGstin(it, partyById)) }
            .map { t ->
                val party = partyById[t.partyId]
                val buyerGstin = resolvePartyGstin(t, partyById)
                val pos = extractStateCode(
                    t.supplyState.ifBlank { buyerGstin.ifBlank { party?.state.orEmpty() } },
                    firmStateCode
                )
                val isInter = t.isInterState || (pos != firmStateCode)
                val factor = discFactorForTxn(t)

                var assValSum = 0.0
                var cgstSum = 0.0
                var sgstSum = 0.0
                var igstSum = 0.0
                var totItemSum = 0.0

                val itemList = t.lines.mapIndexed { idx, l ->
                    val itm = itemById[l.itemId]
                    val isSvc = isServiceLine(l, itemById)
                    val hsnStr = l.hsn.ifBlank { itm?.hsn.orEmpty() }.trim().ifBlank { if (isSvc) "99" else "0000" }
                    val gross = r2(l.qty * l.rate)
                    val disc = r2(l.discountAmt)
                    val assAmt = r2(l.taxable * factor)
                    val tax = r2(l.tax * factor)
                    val (igst, cgst, sgst) = if (isInter) {
                        Triple(tax, 0.0, 0.0)
                    } else {
                        val (c, s) = splitCgstSgst(tax)
                        Triple(0.0, c, s)
                    }
                    val totItem = r2(assAmt + igst + cgst + sgst)
                    assValSum += assAmt
                    cgstSum += cgst
                    sgstSum += sgst
                    igstSum += igst
                    totItemSum += totItem

                    linkedMapOf<String, Any>(
                        "SlNo" to (idx + 1).toString(),
                        "PrdDesc" to l.name.take(80),
                        "IsServc" to if (isSvc) "Y" else "N",
                        "HsnCd" to hsnStr,
                        "Qty" to r2(l.qty),
                        "FreeQty" to r2(l.freeQty.coerceAtLeast(0.0)),
                        "Unit" to if (isSvc) "OTH" else mapUqc(l.unit.ifBlank { itm?.unit.orEmpty() }),
                        "UnitPrice" to r2(l.rate),
                        "TotAmt" to gross,
                        "Discount" to disc,
                        "AssAmt" to assAmt,
                        "GstRt" to r2(l.gstPct),
                        "IgstAmt" to igst,
                        "CgstAmt" to cgst,
                        "SgstAmt" to sgst,
                        "CesRt" to 0.0,
                        "CesAmt" to 0.0,
                        "TotItemVal" to totItem
                    )
                }

                linkedMapOf<String, Any>(
                    "Version" to "1.1",
                    "TranDtls" to linkedMapOf(
                        "TaxSch" to "GST",
                        "SupTyp" to "B2B",
                        "RegRev" to if (t.reverseCharge) "Y" else "N",
                        "IgstOnIntra" to "N"
                    ),
                    "DocDtls" to linkedMapOf(
                        "Typ" to if (t.type == "Sale Return") "CRN" else "INV",
                        "No" to t.no.ifBlank { "DOC-${t.id}" }.take(16),
                        "Dt" to formatDateDdMmYyyySlash(t.date)
                    ),
                    "SellerDtls" to linkedMapOf(
                        "Gstin" to firmGstin,
                        "LglNm" to firm.name.take(100),
                        "Addr1" to firm.addr.replace("\n", " ").take(100),
                        "Loc" to firm.state.substringAfter("-", firm.state).take(50),
                        "Pin" to firmPin,
                        "Stcd" to firmStateCode
                    ),
                    "BuyerDtls" to linkedMapOf(
                        "Gstin" to buyerGstin,
                        "LglNm" to (party?.name ?: t.partyName).take(100),
                        "Pos" to pos,
                        "Addr1" to (party?.addr.orEmpty()).replace("\n", " ").take(100),
                        "Loc" to (party?.state?.substringAfter("-", party.state).orEmpty()).take(50),
                        "Pin" to extractPinCode(party?.addr.orEmpty(), extractPinCode(party?.shipAddr.orEmpty(), 0)),
                        "Stcd" to extractStateCode(buyerGstin.ifBlank { pos }, pos)
                    ),
                    "ItemList" to itemList,
                    "ValDtls" to run {
                        val addonTax = r2(t.extraChargeTax + t.billTaxExtra)
                        val effIgst = if (isInter) r2(igstSum + addonTax) else r2(igstSum)
                        val (acg, asg) = if (!isInter && addonTax > 0.005) splitCgstSgst(addonTax) else (0.0 to 0.0)
                        linkedMapOf(
                            "AssVal" to r2(assValSum),
                            "CgstVal" to r2(cgstSum + acg),
                            "SgstVal" to r2(sgstSum + asg),
                            "IgstVal" to effIgst,
                            "CesVal" to 0.0,
                            "Discount" to 0.0,
                            "OthChrg" to r2(t.extraCharge + t.tcsAmt - t.tdsAmt),
                            "RndOffAmt" to r2(t.roundOff),
                            "TotInvVal" to r2(t.total)
                        )
                    }
                )
            }
        return prettyGson.toJson(docs)
    }

    // ---------- 4. COMPLIANCE SUMMARY (TDS, TCS, RCM, SERVICE/SAC, e-WAY) ----------

    fun computeComplianceSummary(
        parties: List<GstPartyInput>,
        items: List<GstItemInput>,
        txns: List<GstTxnInput>,
        ewayThreshold: Double = 50000.0
    ): GstComplianceSummary {
        val partyById = parties.associateBy { it.id }
        val itemById = items.associateBy { it.id }

        var b2bCount = 0; var b2bVal = 0.0
        var b2cCount = 0; var b2cVal = 0.0
        var cdnrCount = 0; var cdnrVal = 0.0
        var rcmOutCount = 0; var rcmOutTaxable = 0.0
        var rcmInCount = 0; var rcmInTaxable = 0.0
        var tdsPay = 0.0; var tdsPayDocs = 0
        var tdsRec = 0.0; var tdsRecDocs = 0
        var tcsTot = 0.0; var tcsDocs = 0
        var svcCount = 0; var svcTaxable = 0.0; var svcTax = 0.0
        var ewayCount = 0; var ewayVal = 0.0

        txns.forEach { t ->
            val pGstin = resolvePartyGstin(t, partyById)
            val isB2b = isValidGstin(pGstin)
            val factor = discFactorForTxn(t)
            val txblSum = if (t.lines.isNotEmpty()) {
                t.lines.sumOf { it.taxable } * factor
            } else {
                (t.total - t.extraCharge - t.roundOff - t.tcsAmt + t.tdsAmt - t.extraChargeTax - t.billTaxExtra).coerceAtLeast(0.0)
            }
            val signRet = if (t.type == "Sale Return" || t.type == "Purchase Return") -1.0 else 1.0

            when (t.type) {
                "Sale" -> {
                    if (isB2b) { b2bCount++; b2bVal += t.total } else { b2cCount++; b2cVal += t.total }
                    if (t.reverseCharge) { rcmOutCount++; rcmOutTaxable += txblSum }
                    if (t.total >= ewayThreshold || t.ewayBillNo.isNotBlank()) { ewayCount++; ewayVal += t.total }
                    t.lines.forEach { l ->
                        if (isServiceLine(l, itemById)) {
                            svcCount++
                            svcTaxable += l.taxable * factor
                            svcTax += l.tax * factor
                        }
                    }
                }
                "Sale Return" -> {
                    if (isB2b) { cdnrCount++; cdnrVal += abs(t.total) }
                    t.lines.forEach { l ->
                        if (isServiceLine(l, itemById)) {
                            if (svcCount > 0) svcCount--
                            svcTaxable -= l.taxable * factor
                            svcTax -= l.tax * factor
                        }
                    }
                }
                "Purchase", "Expense" -> {
                    if (t.reverseCharge) { rcmInCount++; rcmInTaxable += txblSum }
                }
                "Purchase Return" -> {
                    if (t.reverseCharge) { rcmInTaxable -= txblSum }
                }
                "Delivery Challan" -> {
                    if (t.total >= ewayThreshold || t.ewayBillNo.isNotBlank()) { ewayCount++; ewayVal += t.total }
                }
            }

            if (t.tdsAmt > 0.005) {
                if (t.type in setOf("Purchase", "Purchase Return", "Expense", "Payment-Out")) {
                    tdsPay += signRet * t.tdsAmt
                    tdsPayDocs++
                } else if (t.type in setOf("Sale", "Sale Return", "Payment-In")) {
                    tdsRec += signRet * t.tdsAmt
                    tdsRecDocs++
                }
            }
            if (t.tcsAmt > 0.005 && t.type in setOf("Sale", "Sale Return", "Purchase", "Purchase Return")) {
                tcsTot += signRet * t.tcsAmt
                tcsDocs++
            }
        }

        return GstComplianceSummary(
            b2bSaleCount = b2bCount,
            b2bSaleValue = r2(b2bVal),
            b2cSaleCount = b2cCount,
            b2cSaleValue = r2(b2cVal),
            cdnrCount = cdnrCount,
            cdnrValue = r2(cdnrVal),
            rcmOutwardCount = rcmOutCount,
            rcmOutwardTaxable = r2(rcmOutTaxable),
            rcmInwardCount = rcmInCount,
            rcmInwardTaxable = r2(rcmInTaxable),
            tdsPayableAmt = r2(tdsPay),
            tdsPayableDocs = tdsPayDocs,
            tdsReceivableAmt = r2(tdsRec),
            tdsReceivableDocs = tdsRecDocs,
            tcsTotalAmt = r2(tcsTot),
            tcsDocs = tcsDocs,
            serviceSacCount = svcCount,
            serviceSacTaxable = r2(svcTaxable),
            serviceSacTax = r2(svcTax),
            ewayEligibleCount = ewayCount,
            ewayEligibleValue = r2(ewayVal)
        )
    }

    // ---------- 5. PRE-EXPORT VALIDATION WARNINGS ----------

    fun validateForPortal(
        firm: GstFirmInput,
        parties: List<GstPartyInput>,
        items: List<GstItemInput>,
        txns: List<GstTxnInput>,
        ewayThreshold: Double = 50000.0
    ): GstValidationReport {
        val partyById = parties.associateBy { it.id }
        val itemById = items.associateBy { it.id }
        val warnings = mutableListOf<String>()

        if (!isValidGstin(firm.gstin)) {
            warnings.add("Firm ka valid 15-digit GSTIN set nahi hai — portal upload se pehle Firm Settings update karein.")
        }
        if (extractStateCode(firm.gstin.ifBlank { firm.state }, "").isBlank()) {
            warnings.add("Firm state code set nahi hai — default 09 fallback avoid karne ke liye Firm Settings me State select karein.")
        }
        var missingHsnDocs = 0
        var invalidB2bGstin = 0
        var missingVehicleEway = 0
        var missingPinB2b = 0
        var b2bCount = 0
        var ewayCount = 0

        txns.filter { it.type in setOf("Sale", "Sale Return", "Delivery Challan") }.forEach { t ->
            val pGstin = resolvePartyGstin(t, partyById)
            val party = partyById[t.partyId]
            if (pGstin.isNotBlank() && !isValidGstin(pGstin)) {
                invalidB2bGstin++
            }
            if (t.type == "Sale" && isValidGstin(pGstin)) {
                b2bCount++
                val pinFound = extractPinCode(party?.addr.orEmpty(), extractPinCode(party?.shipAddr.orEmpty(), 0))
                if (pinFound == 0) missingPinB2b++
            }
            if (t.lines.any { l -> l.hsn.ifBlank { itemById[l.itemId]?.hsn.orEmpty() }.isBlank() }) {
                missingHsnDocs++
            }
            if (t.type in setOf("Sale", "Delivery Challan") && (t.total >= ewayThreshold || t.ewayBillNo.isNotBlank())) {
                ewayCount++
                if (t.vehicleNo.isBlank() && t.transporterName.isBlank()) missingVehicleEway++
            }
        }
        if (invalidB2bGstin > 0) warnings.add("$invalidB2bGstin bill(s) me invalid party GSTIN hai (B2CS me count hoga).")
        if (missingHsnDocs > 0) warnings.add("$missingHsnDocs bill(s) ke items me HSN/SAC code khali hai.")
        if (b2bCount > 0 && extractPinCode(firm.addr, 0) == 0) warnings.add("Firm address me 6-digit PIN code missing hai (e-Invoice / e-Way ke liye zaroori).")
        if (missingPinB2b > 0) warnings.add("$missingPinB2b B2B bill(s) me buyer address ka 6-digit PIN missing hai (e-Invoice ke liye zaroori).")
        if (missingVehicleEway > 0) warnings.add("$missingVehicleEway e-Way eligible bill(s) me Vehicle No./Transporter nahi hai.")

        return GstValidationReport(
            warnings = warnings,
            b2bInvoiceCount = b2bCount,
            ewayReadyCount = ewayCount,
            eInvoiceReadyCount = b2bCount
        )
    }
}
