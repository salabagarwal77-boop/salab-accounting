package com.salab.accounting.features.fieldops

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonSyntaxException
import com.google.gson.reflect.TypeToken
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

// ---------- 1. PURE-JVM ISO DATE MATH (API 24+ SAFE, ZERO java.time) ----------

object FieldOpsDateMath {

    fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

    fun daysInMonth(year: Int, month: Int): Int = when (month) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        2 -> if (isLeapYear(year)) 29 else 28
        else -> 30
    }

    fun parseIso(iso: String): Triple<Int, Int, Int>? {
        val parts = iso.trim().split("-")
        if (parts.size != 3) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        if (y !in 1970..2100 || m !in 1..12 || d !in 1..daysInMonth(y, m)) return null
        return Triple(y, m, d)
    }

    fun toEpochDay(iso: String): Long? {
        val parsed = parseIso(iso) ?: return null
        val yRaw = parsed.first.toLong()
        val m = parsed.second.toLong()
        val d = parsed.third.toLong()
        val y = if (m <= 2L) yRaw - 1L else yRaw
        val era = (if (y >= 0L) y else y - 399L) / 400L
        val yoe = y - era * 400L
        val mp = if (m > 2L) m - 3L else m + 9L
        val doy = (153L * mp + 2L) / 5L + d - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146097L + doe - 719468L
    }

    fun daysBetween(fromIso: String, toIso: String): Long? {
        val a = toEpochDay(fromIso) ?: return null
        val b = toEpochDay(toIso) ?: return null
        return b - a
    }

    fun formatDisplaySlash(iso: String): String {
        val parsed = parseIso(iso) ?: return iso
        return "%02d/%02d/%04d".format(Locale.US, parsed.third, parsed.second, parsed.first)
    }
}

// ---------- 2. JOB-WORK / KARIGAR BALANCE & ITC-04 CALCULATOR ----------

data class JobWorkLineItem(
    val itemId: Long = 0L, val itemName: String = "", val variantName: String = "", val hsn: String = "",
    val unit: String = "Pcs", val qty: Double = 0.0, val wastageQty: Double = 0.0, val itemValue: Double = 0.0,
    val pieceRate: Double = 0.0, val jobCharges: Double = 0.0
)

object JobWorkLinesCodec {
    private const val TAG_KEY = "JW_LINES"
    private val TAG_RE = Regex("\\[$TAG_KEY:([^\\]]*)]")
    private val gson = Gson()
    private val lineListType = object : TypeToken<List<JobWorkLineItem>>() {}.type
    private val B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private fun pureUrlB64Encode(data: ByteArray): String = buildString(((data.size + 2) / 3) * 4) {
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF; val has1 = i + 1 < data.size; val has2 = i + 2 < data.size
            val b1 = if (has1) data[i + 1].toInt() and 0xFF else 0; val b2 = if (has2) data[i + 2].toInt() and 0xFF else 0
            append(B64_CHARS[(b0 ushr 2) and 0x3F]); append(B64_CHARS[((b0 shl 4) or (b1 ushr 4)) and 0x3F])
            if (has1) append(B64_CHARS[((b1 shl 2) or (b2 ushr 6)) and 0x3F]); if (has2) append(B64_CHARS[b2 and 0x3F]); i += 3
        }
    }
    private fun b64Val(ch: Char): Int = when (ch) { in 'A'..'Z' -> ch - 'A'; in 'a'..'z' -> ch - 'a' + 26; in '0'..'9' -> ch - '0' + 52; '-', '+' -> 62; '_', '/' -> 63; else -> -1 }
    private fun pureUrlB64Decode(raw: String): ByteArray {
        val s = raw.trim().trimEnd('='); val out = ArrayList<Byte>((s.length * 3) / 4); var i = 0
        while (i < s.length) {
            val v0 = b64Val(s[i]); val v1 = if (i + 1 < s.length) b64Val(s[i + 1]) else -1; if (v0 < 0 || v1 < 0) break
            val has2 = i + 2 < s.length; val has3 = i + 3 < s.length; val v2 = if (has2) b64Val(s[i + 2]) else 0; val v3 = if (has3) b64Val(s[i + 3]) else 0
            if ((has2 && v2 < 0) || (has3 && v3 < 0)) break; val triple = (v0 shl 18) or (v1 shl 12) or (v2 shl 6) or v3
            out.add(((triple ushr 16) and 0xFF).toByte()); if (has2) out.add(((triple ushr 8) and 0xFF).toByte()); if (has3) out.add((triple and 0xFF).toByte()); i += 4
        }
        return out.toByteArray()
    }
    fun formatLineDisplayName(itemName: String, variantName: String): String {
        val nm = itemName.trim(); val vn = variantName.trim()
        return if (vn.isNotEmpty() && !nm.endsWith("($vn)", ignoreCase = true)) "$nm ($vn)" else nm
    }
    fun stripLinesTag(rawNote: String): String = rawNote.replace(TAG_RE, "").replace(Regex("\\s{2,}"), " ").trim()
    fun encodeNoteWithLines(userNote: String, lines: List<JobWorkLineItem>): String {
        val cleanNote = stripLinesTag(userNote); val cleanLines = lines.filter { it.itemName.trim().isNotEmpty() && it.qty > 0.0 }
        if (cleanLines.isEmpty()) return cleanNote
        val encoded = pureUrlB64Encode(gson.toJson(cleanLines).toByteArray(Charsets.UTF_8))
        return if (cleanNote.isEmpty()) "[$TAG_KEY:$encoded]" else "$cleanNote [$TAG_KEY:$encoded]"
    }
    fun parseLines(rawNote: String): List<JobWorkLineItem> {
        val b64 = TAG_RE.find(rawNote)?.groupValues?.get(1)?.trim().orEmpty()
        if (b64.isEmpty()) return emptyList()
        return try { (gson.fromJson<List<JobWorkLineItem>>(String(pureUrlB64Decode(b64), Charsets.UTF_8), lineListType) ?: emptyList()).filter { it.itemName.trim().isNotEmpty() && it.qty.isFinite() && it.qty > 0.0 } } catch (_: Exception) { emptyList() }
    }
    fun expandChallanLines(c: JobWorkChallanInput): List<JobWorkLineItem> =
        if (c.lines.isNotEmpty()) c.lines else listOf(JobWorkLineItem(c.itemId, c.itemName, "", c.hsn, c.unit.ifBlank { "Pcs" }, c.qty, c.wastageQty, c.itemValue, c.pieceRate, c.jobCharges))
}

data class JobWorkChallanInput(
    val id: Long, val challanNo: String, val karigarId: Long = 0L, val karigarName: String, val karigarGstin: String = "",
    val direction: String, val natureOfWork: String = "", val itemId: Long = 0L, val itemName: String, val hsn: String = "",
    val unit: String = "Pcs", val qty: Double = 0.0, val wastageQty: Double = 0.0, val itemValue: Double = 0.0,
    val pieceRate: Double = 0.0, val jobCharges: Double = 0.0, val challanDate: String = "", val dueDate: String = "",
    val assetType: String = "Inputs", val linkedIssueId: Long = 0L, val lines: List<JobWorkLineItem> = emptyList()
)

data class KarigarItemBalance(
    val karigarName: String, val karigarGstin: String, val itemName: String, val unit: String, val issuedQty: Double,
    val receivedQty: Double, val wastageQty: Double, val pendingQty: Double, val totalJobCharges: Double,
    val pendingIssuedValue: Double, val oldestOpenIssueDate: String, val isItc04Overdue: Boolean, val isDueSoon: Boolean,
    val variantName: String = ""
)

data class KarigarLedgerSummary(
    val karigarName: String,
    val karigarGstin: String,
    val itemBalances: List<KarigarItemBalance>,
    val totalIssuedQty: Double,
    val totalReceivedQty: Double,
    val totalWastageQty: Double,
    val totalPendingQty: Double,
    val totalMazdooriPayable: Double,
    val overdueCount: Int
)

data class Itc04Summary(
    val sentCount: Int,
    val sentQty: Double,
    val sentValue: Double,
    val receivedCount: Int,
    val receivedQty: Double,
    val receivedWastageQty: Double,
    val receivedValue: Double,
    val totalMazdoori: Double,
    val overdueIssues: List<JobWorkChallanInput>
)

object JobWorkBalanceCalculator {

    private const val ITC04_INPUTS_DAYS = 365L
    private const val ITC04_CAPITAL_DAYS = 1095L
    private const val DUE_SOON_WINDOW_DAYS = 30L

    private fun r2(v: Double): Double = if (v.isFinite()) round(v * 100.0) / 100.0 else 0.0

    fun itc04LimitDays(assetType: String): Long =
        if (assetType.equals("Capital Goods", ignoreCase = true)) ITC04_CAPITAL_DAYS else ITC04_INPUTS_DAYS

    fun computeEffectiveCharges(qty: Double, pieceRate: Double, explicitCharges: Double): Double {
        if (explicitCharges.isFinite() && explicitCharges > 0.0) return r2(explicitCharges)
        val safeQty = if (qty.isFinite() && qty > 0.0) qty else 0.0
        val safeRate = if (pieceRate.isFinite() && pieceRate > 0.0) pieceRate else 0.0
        return r2(safeQty * safeRate)
    }

    fun computeKarigarBalances(
        challans: List<JobWorkChallanInput>,
        todayIso: String
    ): List<KarigarLedgerSummary> {
        data class Key(val kNameLower: String, val itemLower: String, val varLower: String, val unitLower: String)
        data class Acc(
            var kName: String,
            var kGstin: String,
            var itemName: String,
            var variantName: String,
            var unit: String,
            var issuedQty: Double = 0.0,
            var receivedQty: Double = 0.0,
            var wastageQty: Double = 0.0,
            var issuedVal: Double = 0.0,
            var receivedVal: Double = 0.0,
            var jobCharges: Double = 0.0,
            var oldestIssueDate: String = "",
            var limitDays: Long = ITC04_INPUTS_DAYS
        )

        val buckets = linkedMapOf<Key, Acc>()
        challans.forEach { c ->
            val kClean = c.karigarName.trim().ifBlank { "Unnamed Karigar" }
            val isReceive = c.direction.equals("Receive", ignoreCase = true)
            JobWorkLinesCodec.expandChallanLines(c).forEach { ln ->
                val iClean = ln.itemName.trim().ifBlank { "Item" }
                val vClean = ln.variantName.trim()
                val uClean = ln.unit.trim().ifBlank { "Pcs" }
                val key = Key(kClean.lowercase(Locale.US), iClean.lowercase(Locale.US), vClean.lowercase(Locale.US), uClean.lowercase(Locale.US))
                val acc = buckets.getOrPut(key) { Acc(kClean, c.karigarGstin.trim(), iClean, vClean, uClean) }
                if (acc.kGstin.isBlank() && c.karigarGstin.isNotBlank()) acc.kGstin = c.karigarGstin.trim()
                val q = ln.qty.coerceAtLeast(0.0)
                val w = ln.wastageQty.coerceAtLeast(0.0)
                val v = ln.itemValue.coerceAtLeast(0.0)
                val chg = computeEffectiveCharges(q, ln.pieceRate, ln.jobCharges)
                if (isReceive) {
                    acc.receivedQty += q
                    acc.wastageQty += w
                    acc.receivedVal += v
                    acc.jobCharges += chg
                } else {
                    acc.issuedQty += q
                    acc.issuedVal += v
                    if (c.challanDate.isNotBlank() && (acc.oldestIssueDate.isBlank() || c.challanDate < acc.oldestIssueDate)) {
                        acc.oldestIssueDate = c.challanDate
                        acc.limitDays = itc04LimitDays(c.assetType)
                    }
                }
            }
        }

        val itemsList = buckets.values.map { a ->
            val pending = r2(a.issuedQty - a.receivedQty - a.wastageQty)
            val pendingVal = if (pending > 0.005) r2((a.issuedVal - a.receivedVal).coerceAtLeast(0.0)) else 0.0
            val elapsed = if (pending > 0.005 && a.oldestIssueDate.isNotBlank()) {
                FieldOpsDateMath.daysBetween(a.oldestIssueDate, todayIso)
            } else null
            val overdue = elapsed != null && elapsed > a.limitDays
            val dueSoon = elapsed != null && !overdue && elapsed >= (a.limitDays - DUE_SOON_WINDOW_DAYS)
            KarigarItemBalance(
                karigarName = a.kName,
                karigarGstin = a.kGstin,
                itemName = a.itemName,
                unit = a.unit,
                issuedQty = r2(a.issuedQty),
                receivedQty = r2(a.receivedQty),
                wastageQty = r2(a.wastageQty),
                pendingQty = pending,
                totalJobCharges = r2(a.jobCharges),
                pendingIssuedValue = pendingVal,
                oldestOpenIssueDate = if (pending > 0.005) a.oldestIssueDate else "",
                isItc04Overdue = overdue,
                isDueSoon = dueSoon,
                variantName = a.variantName
            )
        }

        return itemsList
            .groupBy { it.karigarName.lowercase(Locale.US) }
            .values
            .map { rows ->
                val sortedRows = rows.sortedWith(compareByDescending<KarigarItemBalance> { it.pendingQty }.thenBy { it.itemName.lowercase(Locale.US) })
                val first = sortedRows.first()
                KarigarLedgerSummary(
                    karigarName = first.karigarName,
                    karigarGstin = sortedRows.firstOrNull { it.karigarGstin.isNotBlank() }?.karigarGstin.orEmpty(),
                    itemBalances = sortedRows,
                    totalIssuedQty = r2(sortedRows.sumOf { it.issuedQty }),
                    totalReceivedQty = r2(sortedRows.sumOf { it.receivedQty }),
                    totalWastageQty = r2(sortedRows.sumOf { it.wastageQty }),
                    totalPendingQty = r2(sortedRows.sumOf { it.pendingQty }),
                    totalMazdooriPayable = r2(sortedRows.sumOf { it.totalJobCharges }),
                    overdueCount = sortedRows.count { it.isItc04Overdue }
                )
            }
            .sortedWith(compareByDescending<KarigarLedgerSummary> { it.overdueCount }.thenByDescending { it.totalPendingQty }.thenBy { it.karigarName.lowercase(Locale.US) })
    }

    fun computeItc04Summary(
        challans: List<JobWorkChallanInput>,
        todayIso: String
    ): Itc04Summary {
        var sentCnt = 0
        var sentQty = 0.0
        var sentVal = 0.0
        var recCnt = 0
        var recQty = 0.0
        var recWaste = 0.0
        var recVal = 0.0
        var totalChg = 0.0
        val receivedByIssue = HashMap<Long, Double>()

        challans.forEach { c ->
            val expLines = JobWorkLinesCodec.expandChallanLines(c)
            if (c.direction.equals("Receive", ignoreCase = true)) {
                recCnt++
                var settledOnChallan = 0.0
                expLines.forEach { ln ->
                    val q = ln.qty.coerceAtLeast(0.0)
                    val w = ln.wastageQty.coerceAtLeast(0.0)
                    recQty += q
                    recWaste += w
                    recVal += ln.itemValue.coerceAtLeast(0.0)
                    totalChg += computeEffectiveCharges(q, ln.pieceRate, ln.jobCharges)
                    settledOnChallan += q + w
                }
                if (c.linkedIssueId > 0L) {
                    receivedByIssue[c.linkedIssueId] = (receivedByIssue[c.linkedIssueId] ?: 0.0) + settledOnChallan
                }
            } else {
                sentCnt++
                expLines.forEach { ln ->
                    sentQty += ln.qty.coerceAtLeast(0.0)
                    sentVal += ln.itemValue.coerceAtLeast(0.0)
                }
            }
        }

        val overdue = challans.filter { c ->
            if (c.direction.equals("Receive", ignoreCase = true)) return@filter false
            val issuedTotal = JobWorkLinesCodec.expandChallanLines(c).sumOf { it.qty.coerceAtLeast(0.0) }
            val settled = receivedByIssue[c.id] ?: 0.0
            if (settled >= issuedTotal - 0.005) return@filter false
            val elapsed = FieldOpsDateMath.daysBetween(c.challanDate, todayIso) ?: return@filter false
            elapsed > itc04LimitDays(c.assetType)
        }

        return Itc04Summary(
            sentCount = sentCnt,
            sentQty = r2(sentQty),
            sentValue = r2(sentVal),
            receivedCount = recCnt,
            receivedQty = r2(recQty),
            receivedWastageQty = r2(recWaste),
            receivedValue = r2(recVal),
            totalMazdoori = r2(totalChg),
            overdueIssues = overdue
        )
    }

    private fun csvCell(raw: String): String =
        if (raw.contains(',') || raw.contains('"') || raw.contains('\n')) {
            "\"" + raw.replace("\"", "\"\"") + "\""
        } else raw

    fun buildItc04Csv(challans: List<JobWorkChallanInput>): String = buildString {
        appendLine("Table,Challan No,Date,Karigar Name,GSTIN,Goods Type,Nature of Work,Item Name,Variant / Size,HSN,UQC,Qty,Wastage Qty,Taxable Value,Piece Rate,Job Charges")
        challans.sortedBy { it.challanDate }.forEach { c ->
            val tbl = if (c.direction.equals("Receive", ignoreCase = true)) "Table 5A (Received)" else "Table 4 (Sent)"
            JobWorkLinesCodec.expandChallanLines(c).forEach { ln ->
                val chg = computeEffectiveCharges(ln.qty, ln.pieceRate, ln.jobCharges)
                val cols = listOf(tbl, c.challanNo, c.challanDate, c.karigarName, c.karigarGstin, c.assetType, c.natureOfWork, ln.itemName, ln.variantName, ln.hsn, ln.unit, "%.2f".format(Locale.US, ln.qty), "%.2f".format(Locale.US, ln.wastageQty), "%.2f".format(Locale.US, ln.itemValue), "%.2f".format(Locale.US, ln.pieceRate), "%.2f".format(Locale.US, chg))
                appendLine(cols.joinToString(",") { csvCell(it) })
            }
        }
    }
}

// ---------- 3. AREA / ROUTE / SALESMAN COLLECTION ANALYZER ----------

data class RoutePartyInput(
    val partyId: Long,
    val name: String,
    val phone: String = "",
    val addr: String = "",
    val groupName: String = "General",
    val balance: Double = 0.0
)

data class RouteAssignmentInput(
    val partyId: Long,
    val areaRoute: String = "",
    val salesmanName: String = "",
    val visitDay: String = "",
    val targetCollection: Double = 0.0,
    val visitSeq: Int = 0
)

data class RouteStopRow(
    val partyId: Long,
    val partyName: String,
    val phone: String,
    val addr: String,
    val areaRoute: String,
    val salesmanName: String,
    val visitDay: String,
    val visitSeq: Int,
    val targetCollection: Double,
    val balanceDue: Double
)

data class RouteSummaryStats(
    val totalStops: Int,
    val receivableStops: Int,
    val totalBalanceDue: Double,
    val totalTarget: Double,
    val distinctRoutes: List<String>,
    val distinctSalesmen: List<String>,
    val distinctDays: List<String>
)

object RouteCollectionAnalyzer {

    val VISIT_DAYS = listOf("All Days", "Daily", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    private fun r2(v: Double): Double = if (v.isFinite()) round(v * 100.0) / 100.0 else 0.0

    fun buildStops(
        parties: List<RoutePartyInput>,
        assignments: List<RouteAssignmentInput>,
        routeFilter: String = "All",
        salesmanFilter: String = "All",
        dayFilter: String = "All Days",
        onlyReceivables: Boolean = true
    ): List<RouteStopRow> {
        val assignByParty = assignments.associateBy { it.partyId }
        return parties.mapNotNull { p ->
            val a = assignByParty[p.partyId]
            val effRoute = a?.areaRoute?.trim()?.takeIf { it.isNotEmpty() }
                ?: p.groupName.trim().takeIf { it.isNotEmpty() && !it.equals("General", true) }
                ?: "Unassigned"
            val effSalesman = a?.salesmanName?.trim().orEmpty().ifBlank { "Unassigned" }
            val effDay = a?.visitDay?.trim().orEmpty().ifBlank { "Unassigned" }

            if (onlyReceivables && p.balance <= 0.005) return@mapNotNull null
            if (routeFilter != "All" && !effRoute.equals(routeFilter, ignoreCase = true)) return@mapNotNull null
            if (salesmanFilter != "All" && !effSalesman.equals(salesmanFilter, ignoreCase = true)) return@mapNotNull null
            if (dayFilter != "All Days" && !effDay.equals(dayFilter, ignoreCase = true) && !effDay.equals("Daily", ignoreCase = true)) return@mapNotNull null

            RouteStopRow(
                partyId = p.partyId,
                partyName = p.name,
                phone = p.phone,
                addr = p.addr,
                areaRoute = effRoute,
                salesmanName = effSalesman,
                visitDay = effDay,
                visitSeq = a?.visitSeq ?: 999,
                targetCollection = r2(a?.targetCollection ?: 0.0),
                balanceDue = r2(p.balance.coerceAtLeast(0.0))
            )
        }.sortedWith(
            compareBy<RouteStopRow> { if (it.visitSeq <= 0) Int.MAX_VALUE else it.visitSeq }
                .thenByDescending { it.balanceDue }
                .thenBy { it.partyName.lowercase(Locale.US) }
        )
    }

    fun summarizeAllParties(
        parties: List<RoutePartyInput>,
        assignments: List<RouteAssignmentInput>,
        filteredStops: List<RouteStopRow>
    ): RouteSummaryStats {
        val assignByParty = assignments.associateBy { it.partyId }
        val routes = linkedSetOf<String>()
        val salesmen = linkedSetOf<String>()
        val days = linkedSetOf<String>()
        parties.forEach { p ->
            val a = assignByParty[p.partyId]
            val rName = a?.areaRoute?.trim()?.takeIf { it.isNotEmpty() }
                ?: p.groupName.trim().takeIf { it.isNotEmpty() && !it.equals("General", true) }
                ?: "Unassigned"
            routes.add(rName)
            a?.salesmanName?.trim()?.takeIf { it.isNotEmpty() }?.let { salesmen.add(it) }
            a?.visitDay?.trim()?.takeIf { it.isNotEmpty() }?.let { days.add(it) }
        }
        return RouteSummaryStats(
            totalStops = filteredStops.size,
            receivableStops = filteredStops.count { it.balanceDue > 0.005 },
            totalBalanceDue = r2(filteredStops.sumOf { it.balanceDue }),
            totalTarget = r2(filteredStops.sumOf { it.targetCollection }),
            distinctRoutes = routes.sorted(),
            distinctSalesmen = salesmen.sorted(),
            distinctDays = days.sorted()
        )
    }
}

// ---------- 4. OFFLINE BEAT-ORDER JSON SYNC PACK ----------

data class BeatOrderSyncItem(
    val orderNo: String,
    val orderDate: String,
    val salesmanName: String = "",
    val areaRoute: String = "",
    val partyName: String,
    val itemsSummary: String = "",
    val totalAmount: Double = 0.0,
    val collectedAmt: Double = 0.0,
    val payMode: String = "Cash",
    val note: String = ""
)

data class BeatSyncEnvelope(
    val format: String = "SALAB_BEAT_SYNC_V1",
    val firmName: String = "",
    val exportedAt: String = "",
    val orders: List<BeatOrderSyncItem> = emptyList()
)

data class BeatImportResult(
    val newOrders: List<BeatOrderSyncItem>,
    val duplicateCount: Int,
    val error: String = ""
)

object BeatOrderSyncCodec {

    const val FORMAT_TAG = "SALAB_BEAT_SYNC_V1"
    private val prettyGson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val gson = Gson()

    fun dedupKey(orderNo: String, orderDate: String, partyName: String): String =
        "${orderNo.trim().lowercase(Locale.US)}|${orderDate.trim()}|${partyName.trim().lowercase(Locale.US)}"

    fun exportPackJson(
        firmName: String,
        exportedAtIso: String,
        orders: List<BeatOrderSyncItem>
    ): String {
        val env = BeatSyncEnvelope(
            format = FORMAT_TAG,
            firmName = firmName.trim(),
            exportedAt = exportedAtIso.trim(),
            orders = orders
        )
        return prettyGson.toJson(env)
    }

    fun parseAndDedupePack(
        rawJson: String,
        existingKeys: Set<String>
    ): BeatImportResult {
        if (rawJson.isBlank()) return BeatImportResult(emptyList(), 0, "File ya JSON khali hai.")
        val env = try {
            gson.fromJson(rawJson, BeatSyncEnvelope::class.java)
        } catch (e: JsonSyntaxException) {
            return BeatImportResult(emptyList(), 0, "Invalid JSON format.")
        } catch (e: Exception) {
            return BeatImportResult(emptyList(), 0, "JSON read error: ${e.message ?: "unknown"}")
        }
        if (env == null || env.format != FORMAT_TAG) {
            return BeatImportResult(emptyList(), 0, "Yeh Salab Beat Sync JSON pack nahi hai.")
        }
        val seen = HashSet<String>(existingKeys)
        val fresh = mutableListOf<BeatOrderSyncItem>()
        var dupes = 0
        env.orders.forEach { o ->
            if (o.partyName.isBlank() || o.orderNo.isBlank()) return@forEach
            val key = dedupKey(o.orderNo, o.orderDate, o.partyName)
            if (key in seen) {
                dupes++
            } else {
                seen.add(key)
                fresh.add(o)
            }
        }
        return BeatImportResult(fresh, dupes)
    }

    fun summarizePackValue(orders: List<BeatOrderSyncItem>): Pair<Double, Double> {
        val ordVal = round(orders.sumOf { if (it.totalAmount.isFinite()) it.totalAmount else 0.0 } * 100.0) / 100.0
        val colVal = round(orders.sumOf { if (it.collectedAmt.isFinite()) it.collectedAmt else 0.0 } * 100.0) / 100.0
        return ordVal to colVal
    }
}