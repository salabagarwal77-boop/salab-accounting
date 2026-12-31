package com.salab.accounting.features.fieldops

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonSyntaxException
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

data class JobWorkChallanInput(
    val id: Long,
    val challanNo: String,
    val karigarId: Long = 0L,
    val karigarName: String,
    val karigarGstin: String = "",
    val direction: String, // "Issue" | "Receive"
    val natureOfWork: String = "",
    val itemId: Long = 0L,
    val itemName: String,
    val hsn: String = "",
    val unit: String = "Pcs",
    val qty: Double = 0.0,
    val wastageQty: Double = 0.0,
    val itemValue: Double = 0.0,
    val pieceRate: Double = 0.0,
    val jobCharges: Double = 0.0,
    val challanDate: String = "",
    val dueDate: String = "",
    val assetType: String = "Inputs", // "Inputs" (365d) | "Capital Goods" (1095d)
    val linkedIssueId: Long = 0L
)

data class KarigarItemBalance(
    val karigarName: String,
    val karigarGstin: String,
    val itemName: String,
    val unit: String,
    val issuedQty: Double,
    val receivedQty: Double,
    val wastageQty: Double,
    val pendingQty: Double,
    val totalJobCharges: Double,
    val pendingIssuedValue: Double,
    val oldestOpenIssueDate: String,
    val isItc04Overdue: Boolean,
    val isDueSoon: Boolean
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
        data class Key(val kNameLower: String, val itemLower: String, val unitLower: String)
        data class Acc(
            var kName: String,
            var kGstin: String,
            var itemName: String,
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
            val iClean = c.itemName.trim().ifBlank { "Item" }
            val uClean = c.unit.trim().ifBlank { "Pcs" }
            val key = Key(kClean.lowercase(Locale.US), iClean.lowercase(Locale.US), uClean.lowercase(Locale.US))
            val acc = buckets.getOrPut(key) { Acc(kClean, c.karigarGstin.trim(), iClean, uClean) }
            if (acc.kGstin.isBlank() && c.karigarGstin.isNotBlank()) acc.kGstin = c.karigarGstin.trim()

            val isReceive = c.direction.equals("Receive", ignoreCase = true)
            val q = c.qty.coerceAtLeast(0.0)
            val w = c.wastageQty.coerceAtLeast(0.0)
            val v = c.itemValue.coerceAtLeast(0.0)
            val chg = computeEffectiveCharges(q, c.pieceRate, c.jobCharges)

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
                isDueSoon = dueSoon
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
        var sentCnt = 0; var sentQty = 0.0; var sentVal = 0.0
        var recCnt = 0; var recQty = 0.0; var recWaste = 0.0; var recVal = 0.0
        var totalChg = 0.0
        val receivedByIssue = HashMap<Long, Double>()

        challans.forEach { c ->
            if (c.direction.equals("Receive", ignoreCase = true)) {
                recCnt++
                recQty += c.qty.coerceAtLeast(0.0)
                recWaste += c.wastageQty.coerceAtLeast(0.0)
                recVal += c.itemValue.coerceAtLeast(0.0)
                totalChg += computeEffectiveCharges(c.qty, c.pieceRate, c.jobCharges)
                if (c.linkedIssueId > 0L) {
                    receivedByIssue[c.linkedIssueId] = (receivedByIssue[c.linkedIssueId] ?: 0.0) + c.qty.coerceAtLeast(0.0) + c.wastageQty.coerceAtLeast(0.0)
                }
            } else {
                sentCnt++
                sentQty += c.qty.coerceAtLeast(0.0)
                sentVal += c.itemValue.coerceAtLeast(0.0)
            }
        }

        val overdue = challans.filter { c ->
            if (c.direction.equals("Receive", ignoreCase = true)) return@filter false
            val settled = receivedByIssue[c.id] ?: 0.0
            if (settled >= c.qty - 0.005) return@filter false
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
        appendLine("Table,Challan No,Date,Karigar Name,GSTIN,Goods Type,Nature of Work,Item Name,HSN,UQC,Qty,Wastage Qty,Taxable Value,Piece Rate,Job Charges")
        challans.sortedBy { it.challanDate }.forEach { c ->
            val tbl = if (c.direction.equals("Receive", ignoreCase = true)) "Table 5A (Received)" else "Table 4 (Sent)"
            val chg = computeEffectiveCharges(c.qty, c.pieceRate, c.jobCharges)
            val cols = listOf(
                tbl,
                c.challanNo,
                c.challanDate,
                c.karigarName,
                c.karigarGstin,
                c.assetType,
                c.natureOfWork,
                c.itemName,
                c.hsn,
                c.unit,
                "%.2f".format(Locale.US, c.qty),
                "%.2f".format(Locale.US, c.wastageQty),
                "%.2f".format(Locale.US, c.itemValue),
                "%.2f".format(Locale.US, c.pieceRate),
                "%.2f".format(Locale.US, chg)
            )
            appendLine(cols.joinToString(",") { csvCell(it) })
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
