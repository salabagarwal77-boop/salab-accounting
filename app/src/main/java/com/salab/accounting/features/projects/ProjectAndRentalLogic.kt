package com.salab.accounting.features.projects

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.round

// ---------- 1. PURE-JVM ISO DATE MATH (API 24+ SAFE, ZERO java.time) ----------

object ProjectRentalDateMath {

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

    fun isValidIsoDate(iso: String): Boolean = parseIso(iso) != null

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

// ---------- 2. PROJECT / SITE / VEHICLE PROFIT & LOSS CALCULATOR ----------

data class ProjectSiteInput(
    val id: Long,
    val name: String,
    val clientName: String = "",
    val location: String = "",
    val budget: Double = 0.0,
    val contractValue: Double = 0.0,
    val startDate: String = "",
    val endDate: String = "",
    val status: String = "Active" // Active | Completed | On Hold
)

data class ProjectEntryInput(
    val id: Long,
    val projectId: Long,
    val entryType: String, // Income | Material | Labour | Expense
    val title: String,
    val partyName: String = "",
    val amount: Double = 0.0,
    val entryDate: String = "",
    val payMode: String = "Cash",
    val refNo: String = ""
)

data class ProjectPnlSummary(
    val projectId: Long,
    val projectName: String,
    val clientName: String,
    val status: String,
    val entryCount: Int,
    val totalIncome: Double,
    val materialCost: Double,
    val labourCost: Double,
    val otherExpense: Double,
    val totalCost: Double,
    val netProfit: Double,
    val marginPct: Double,
    val budget: Double,
    val budgetUsedPct: Double,
    val budgetRemaining: Double,
    val contractValue: Double,
    val contractBalance: Double,
    val isOverBudget: Boolean
)

data class PortfolioPnlSummary(
    val activeCount: Int,
    val totalIncome: Double,
    val totalCost: Double,
    val totalNetProfit: Double,
    val overallMarginPct: Double,
    val overBudgetCount: Int
)

object ProjectPnlCalculator {

    val ENTRY_TYPES = listOf("Income", "Material", "Labour", "Expense")
    val PROJECT_STATUSES = listOf("Active", "Completed", "On Hold")

    private fun r2(v: Double): Double = if (v.isFinite()) round(v * 100.0) / 100.0 else 0.0

    fun computeProjectPnl(
        site: ProjectSiteInput,
        entries: List<ProjectEntryInput>
    ): ProjectPnlSummary {
        var inc = 0.0
        var mat = 0.0
        var lab = 0.0
        var oth = 0.0
        val linked = entries.filter { it.projectId == site.id }
        linked.forEach { e ->
            val amt = (if (e.amount.isFinite()) e.amount else 0.0).coerceAtLeast(0.0)
            when (e.entryType.trim().lowercase(Locale.US)) {
                "income", "receipt", "billing" -> inc += amt
                "material", "purchase" -> mat += amt
                "labour", "labor", "wages", "mazdoori" -> lab += amt
                else -> oth += amt
            }
        }
        val totalInc = r2(inc)
        val totalMat = r2(mat)
        val totalLab = r2(lab)
        val totalOth = r2(oth)
        val totalCost = r2(totalMat + totalLab + totalOth)
        val netProfit = r2(totalInc - totalCost)
        val marginPct = if (totalInc > 0.005) r2((netProfit / totalInc) * 100.0) else 0.0
        val safeBudget = r2((if (site.budget.isFinite()) site.budget else 0.0).coerceAtLeast(0.0))
        val budgetUsedPct = if (safeBudget > 0.005) r2((totalCost / safeBudget) * 100.0) else 0.0
        val budgetRem = if (safeBudget > 0.005) r2(safeBudget - totalCost) else 0.0
        val safeContract = r2((if (site.contractValue.isFinite()) site.contractValue else 0.0).coerceAtLeast(0.0))
        val contractBal = if (safeContract > 0.005) r2((safeContract - totalInc).coerceAtLeast(0.0)) else 0.0

        return ProjectPnlSummary(
            projectId = site.id,
            projectName = site.name,
            clientName = site.clientName,
            status = site.status,
            entryCount = linked.size,
            totalIncome = totalInc,
            materialCost = totalMat,
            labourCost = totalLab,
            otherExpense = totalOth,
            totalCost = totalCost,
            netProfit = netProfit,
            marginPct = marginPct,
            budget = safeBudget,
            budgetUsedPct = budgetUsedPct,
            budgetRemaining = budgetRem,
            contractValue = safeContract,
            contractBalance = contractBal,
            isOverBudget = safeBudget > 0.005 && totalCost > safeBudget + 0.005
        )
    }

    fun summarizePortfolio(summaries: List<ProjectPnlSummary>): PortfolioPnlSummary {
        val inc = r2(summaries.sumOf { it.totalIncome })
        val cost = r2(summaries.sumOf { it.totalCost })
        val net = r2(inc - cost)
        val margin = if (inc > 0.005) r2((net / inc) * 100.0) else 0.0
        return PortfolioPnlSummary(
            activeCount = summaries.count { it.status.equals("Active", true) },
            totalIncome = inc,
            totalCost = cost,
            totalNetProfit = net,
            overallMarginPct = margin,
            overBudgetCount = summaries.count { it.isOverBudget }
        )
    }

    private fun csvCell(raw: String): String =
        if (raw.contains(',') || raw.contains('"') || raw.contains('\n')) {
            "\"" + raw.replace("\"", "\"\"") + "\""
        } else raw

    fun buildProjectPnlCsv(summaries: List<ProjectPnlSummary>): String = buildString {
        appendLine("Project / Site,Client,Status,Entries,Income,Material,Labour,Other Expense,Total Cost,Net Profit,Margin%,Budget,Over Budget,Contract Value,Contract Balance")
        summaries.forEach { s ->
            val cols = listOf(
                s.projectName,
                s.clientName,
                s.status,
                s.entryCount.toString(),
                "%.2f".format(Locale.US, s.totalIncome),
                "%.2f".format(Locale.US, s.materialCost),
                "%.2f".format(Locale.US, s.labourCost),
                "%.2f".format(Locale.US, s.otherExpense),
                "%.2f".format(Locale.US, s.totalCost),
                "%.2f".format(Locale.US, s.netProfit),
                "%.2f".format(Locale.US, s.marginPct),
                "%.2f".format(Locale.US, s.budget),
                if (s.isOverBudget) "YES" else "NO",
                "%.2f".format(Locale.US, s.contractValue),
                "%.2f".format(Locale.US, s.contractBalance)
            )
            appendLine(cols.joinToString(",") { csvCell(it) })
        }
    }
}

// ---------- 3. RENTAL / RETURNABLE GOODS LEDGER CALCULATOR ----------

data class RentalRecordInput(
    val id: Long,
    val challanNo: String,
    val partyName: String,
    val itemName: String,
    val unit: String = "Nos",
    val qty: Double = 0.0,
    val depositAmt: Double = 0.0,
    val rentRate: Double = 0.0,
    val rentPeriod: String = "Day", // Day | Week | Month
    val issueDate: String = "",
    val dueReturnDate: String = "",
    val returnDate: String = "",
    val returnedQty: Double = 0.0,
    val damagedQty: Double = 0.0
)

data class RentalStatusCalc(
    val pendingQty: Double,
    val elapsedDays: Long,
    val billingPeriods: Long,
    val accruedRent: Double,
    val netRefundableDeposit: Double,
    val isFullyReturned: Boolean,
    val isOverdue: Boolean,
    val derivedStatus: String // Issued | Partial | Returned | Overdue
)

data class PartyRentalSummary(
    val partyName: String,
    val openRecords: Int,
    val pendingQty: Double,
    val depositHeld: Double,
    val totalAccruedRent: Double,
    val overdueCount: Int
)

object RentalLedgerCalculator {

    val RENT_PERIODS = listOf("Day", "Week", "Month")

    private fun r2(v: Double): Double = if (v.isFinite()) round(v * 100.0) / 100.0 else 0.0

    fun computeBillingPeriods(elapsedDays: Long, rentPeriod: String): Long {
        val d = elapsedDays.coerceAtLeast(1L)
        return when (rentPeriod.trim().lowercase(Locale.US)) {
            "week", "weekly" -> ceil(d.toDouble() / 7.0).toLong().coerceAtLeast(1L)
            "month", "monthly" -> ceil(d.toDouble() / 30.0).toLong().coerceAtLeast(1L)
            else -> d
        }
    }

    fun evaluateRecord(
        rec: RentalRecordInput,
        todayIso: String,
        damageDeductionAmt: Double = 0.0
    ): RentalStatusCalc {
        val safeQty = rec.qty.coerceAtLeast(0.0)
        val safeRet = rec.returnedQty.coerceAtLeast(0.0)
        val safeDmg = rec.damagedQty.coerceAtLeast(0.0)
        val pending = r2((safeQty - safeRet - safeDmg).coerceAtLeast(0.0))
        val isReturned = safeQty > 0.0 && pending <= 0.0001

        val endRef = if (isReturned && rec.returnDate.isNotBlank()) rec.returnDate else todayIso
        val elapsedRaw = if (rec.issueDate.isNotBlank()) {
            ProjectRentalDateMath.daysBetween(rec.issueDate, endRef) ?: 0L
        } else 0L
        val elapsed = elapsedRaw.coerceAtLeast(1L)
        val periods = if (rec.rentRate > 0.0) computeBillingPeriods(elapsed, rec.rentPeriod) else 0L
        val accruedRent = if (rec.rentRate > 0.0) r2(periods * safeQty * rec.rentRate) else 0.0
        val dmgDed = r2((if (damageDeductionAmt.isFinite()) damageDeductionAmt else 0.0).coerceAtLeast(0.0))
        val netRefund = r2(rec.depositAmt.coerceAtLeast(0.0) - accruedRent - dmgDed)

        val overdueDays = if (!isReturned && rec.dueReturnDate.isNotBlank()) {
            ProjectRentalDateMath.daysBetween(rec.dueReturnDate, todayIso) ?: 0L
        } else 0L
        val isOverdue = !isReturned && overdueDays > 0L

        val status = when {
            isReturned -> "Returned"
            isOverdue -> "Overdue"
            safeRet > 0.005 || safeDmg > 0.005 -> "Partial"
            else -> "Issued"
        }

        return RentalStatusCalc(
            pendingQty = pending,
            elapsedDays = elapsed,
            billingPeriods = periods,
            accruedRent = accruedRent,
            netRefundableDeposit = netRefund,
            isFullyReturned = isReturned,
            isOverdue = isOverdue,
            derivedStatus = status
        )
    }

    fun summarizeByParty(
        records: List<RentalRecordInput>,
        todayIso: String
    ): List<PartyRentalSummary> {
        return records
            .groupBy { it.partyName.trim().ifBlank { "Walk-in" }.lowercase(Locale.US) }
            .values
            .map { grp ->
                val evals = grp.map { it to evaluateRecord(it, todayIso) }
                val open = evals.filter { !it.second.isFullyReturned }
                PartyRentalSummary(
                    partyName = grp.first().partyName.trim().ifBlank { "Walk-in" },
                    openRecords = open.size,
                    pendingQty = r2(open.sumOf { it.second.pendingQty }),
                    depositHeld = r2(open.sumOf { it.first.depositAmt.coerceAtLeast(0.0) }),
                    totalAccruedRent = r2(open.sumOf { it.second.accruedRent }),
                    overdueCount = open.count { it.second.isOverdue }
                )
            }
            .sortedWith(compareByDescending<PartyRentalSummary> { it.overdueCount }.thenByDescending { it.pendingQty }.thenBy { it.partyName.lowercase(Locale.US) })
    }

    private fun csvCell(raw: String): String =
        if (raw.contains(',') || raw.contains('"') || raw.contains('\n')) {
            "\"" + raw.replace("\"", "\"\"") + "\""
        } else raw

    fun buildRentalCsv(records: List<RentalRecordInput>, todayIso: String): String = buildString {
        appendLine("Challan No,Party,Item,Unit,Issued Qty,Returned Qty,Damaged Qty,Pending Qty,Deposit,Rent Rate,Period,Issue Date,Due Date,Status,Accrued Rent")
        records.forEach { r ->
            val st = evaluateRecord(r, todayIso)
            val cols = listOf(
                r.challanNo,
                r.partyName,
                r.itemName,
                r.unit,
                "%.2f".format(Locale.US, r.qty),
                "%.2f".format(Locale.US, r.returnedQty),
                "%.2f".format(Locale.US, r.damagedQty),
                "%.2f".format(Locale.US, st.pendingQty),
                "%.2f".format(Locale.US, r.depositAmt),
                "%.2f".format(Locale.US, r.rentRate),
                r.rentPeriod,
                r.issueDate,
                r.dueReturnDate,
                st.derivedStatus,
                "%.2f".format(Locale.US, st.accruedRent)
            )
            appendLine(cols.joinToString(",") { csvCell(it) })
        }
    }
}
