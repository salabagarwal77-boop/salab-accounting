package com.salab.accounting.features.pos

import kotlin.math.floor
import kotlin.math.round

enum class PosPayMode(val id: String, val label: String) {
    CASH("Cash", "Cash"),
    UPI("Bank / UPI", "UPI / QR"),
    SPLIT("Split", "Split"),
    CREDIT("Credit", "Udhar")
}

data class PosCartItem(
    val cartKey: String,
    val itemId: Long,
    val name: String,
    val variantName: String = "",
    val unit: String = "Pcs",
    val hsn: String = "",
    val gstPct: Double = 0.0,
    val unitRate: Double,
    val qty: Double = 1.0,
    val discountPct: Double = 0.0,
    val mrp: Double = 0.0
)

data class PosLineCalc(
    val taxable: Double,
    val tax: Double,
    val discountAmt: Double,
    val total: Double
)

data class PosBillSummary(
    val itemCount: Int,
    val totalQty: Double,
    val linesTotal: Double,
    val taxableTotal: Double,
    val taxTotal: Double,
    val billDiscAmt: Double,
    val roundOff: Double,
    val grandTotal: Double,
    val paidAmt: Double,
    val balanceDue: Double,
    val changeReturn: Double,
    val appliedSplitCash: Double = 0.0,
    val appliedSplitUpi: Double = 0.0
)

object QuickPosLogic {

    private fun round2(v: Double): Double = if (v.isFinite()) round(v * 100.0) / 100.0 else 0.0

    fun makeCartKey(itemId: Long, variantName: String): String =
        if (variantName.isBlank()) "$itemId" else "$itemId::${variantName.trim().lowercase()}"

    /**
     * Resolves display/billing rate with wholesale fallback so variants with wholeRate set never show Rs.0.
     */
    fun resolveDefaultRate(
        variantRate: Double,
        variantWholeRate: Double,
        itemSaleRate: Double,
        itemWholeRate: Double
    ): Double = when {
        variantRate.isFinite() && variantRate > 0.0 -> variantRate
        variantWholeRate.isFinite() && variantWholeRate > 0.0 -> variantWholeRate
        itemSaleRate.isFinite() && itemSaleRate > 0.0 -> itemSaleRate
        itemWholeRate.isFinite() && itemWholeRate > 0.0 -> itemWholeRate
        else -> 0.0
    }

    fun computeLineAmounts(
        qty: Double,
        rate: Double,
        gstPct: Double,
        discountPct: Double,
        isInclusiveGst: Boolean,
        gstActive: Boolean,
        mrpUnit: Double = 0.0,
        taxOnMrp: Boolean = false
    ): PosLineCalc {
        val safeQty = if (qty.isFinite() && qty > 0.0) qty else 0.0
        val safeRate = if (rate.isFinite() && rate > 0.0) rate else 0.0
        val safeDisc = if (discountPct.isFinite()) discountPct.coerceIn(0.0, 100.0) else 0.0
        val safeGst = if (gstActive && gstPct.isFinite() && gstPct > 0.0) gstPct else 0.0

        val gross = safeQty * safeRate
        val discAmt = round2(gross * (safeDisc / 100.0))
        val afterDisc = (gross - discAmt).coerceAtLeast(0.0)

        return if (safeGst <= 0.0) {
            val tot = round2(afterDisc)
            PosLineCalc(taxable = tot, tax = 0.0, discountAmt = discAmt, total = tot)
        } else if (taxOnMrp && mrpUnit.isFinite() && mrpUnit > 0.0) {
            val tot = round2(afterDisc)
            val mrpTotal = mrpUnit * safeQty
            val tax = round2(mrpTotal - mrpTotal / (1.0 + safeGst / 100.0))
            val taxable = round2((tot - tax).coerceAtLeast(0.0))
            PosLineCalc(taxable = taxable, tax = tax, discountAmt = discAmt, total = tot)
        } else if (isInclusiveGst) {
            val tot = round2(afterDisc)
            val taxable = round2(tot / (1.0 + safeGst / 100.0))
            val tax = round2(tot - taxable)
            PosLineCalc(taxable = taxable, tax = tax, discountAmt = discAmt, total = tot)
        } else {
            val taxable = round2(afterDisc)
            val tax = round2(taxable * (safeGst / 100.0))
            val tot = round2(taxable + tax)
            PosLineCalc(taxable = taxable, tax = tax, discountAmt = discAmt, total = tot)
        }
    }

    fun computeCartSummary(
        cart: List<PosCartItem>,
        isInclusiveGst: Boolean,
        gstActive: Boolean,
        billDiscAmt: Double,
        roundToNearestRupee: Boolean,
        payMode: PosPayMode,
        cashTendered: Double = 0.0,
        splitCash: Double = 0.0,
        splitUpi: Double = 0.0,
        taxOnMrp: Boolean = false
    ): PosBillSummary {
        var linesTotal = 0.0
        var grossTaxable = 0.0
        var grossTax = 0.0
        var totalQty = 0.0

        cart.forEach { ci ->
            val calc = computeLineAmounts(ci.qty, ci.unitRate, ci.gstPct, ci.discountPct, isInclusiveGst, gstActive, ci.mrp, taxOnMrp)
            linesTotal += calc.total
            grossTaxable += calc.taxable
            grossTax += calc.tax
            totalQty += ci.qty.coerceAtLeast(0.0)
        }
        linesTotal = round2(linesTotal)
        val clampedDisc = round2((if (billDiscAmt.isFinite()) billDiscAmt else 0.0).coerceIn(0.0, linesTotal))
        val factor = if (linesTotal > 0.0) ((linesTotal - clampedDisc) / linesTotal).coerceIn(0.0, 1.0) else 1.0
        val netTaxable = round2(grossTaxable * factor)
        val netTax = round2(grossTax * factor)
        val rawGrand = round2((linesTotal - clampedDisc).coerceAtLeast(0.0))
        val grand = if (roundToNearestRupee) floor(rawGrand + 0.5 + 1e-9) else rawGrand
        val rOff = round2(grand - rawGrand)

        val paid: Double
        val change: Double
        var appliedCash = 0.0
        var appliedUpi = 0.0
        when (payMode) {
            PosPayMode.CASH -> {
                paid = grand
                val safeTender = if (cashTendered.isFinite() && cashTendered > 0.0) cashTendered else 0.0
                change = if (safeTender > grand) round2(safeTender - grand) else 0.0
            }
            PosPayMode.UPI -> {
                paid = grand
                change = 0.0
            }
            PosPayMode.SPLIT -> {
                val c = if (splitCash.isFinite() && splitCash > 0.0) round2(splitCash) else 0.0
                val u = if (splitUpi.isFinite() && splitUpi > 0.0) round2(splitUpi) else 0.0
                val tendered = round2(c + u)
                paid = round2(tendered.coerceAtMost(grand))
                change = if (tendered > grand) round2(tendered - grand) else 0.0
                // Return overpayment from cash drawer first; if UPI alone exceeds grand, clamp UPI too.
                appliedUpi = round2(u.coerceAtMost(paid))
                appliedCash = round2((paid - appliedUpi).coerceAtLeast(0.0))
            }
            PosPayMode.CREDIT -> {
                paid = 0.0
                change = 0.0
            }
        }
        val balDue = round2((grand - paid).coerceAtLeast(0.0))

        return PosBillSummary(
            itemCount = cart.size,
            totalQty = round2(totalQty),
            linesTotal = linesTotal,
            taxableTotal = netTaxable,
            taxTotal = netTax,
            billDiscAmt = clampedDisc,
            roundOff = rOff,
            grandTotal = grand,
            paidAmt = paid,
            balanceDue = balDue,
            changeReturn = change,
            appliedSplitCash = appliedCash,
            appliedSplitUpi = appliedUpi
        )
    }

    fun addOrIncrementItem(
        current: List<PosCartItem>,
        incoming: PosCartItem
    ): List<PosCartItem> {
        val idx = current.indexOfFirst { it.cartKey == incoming.cartKey }
        return if (idx >= 0) {
            val prev = current[idx]
            current.toMutableList().apply {
                this[idx] = prev.copy(qty = round2(prev.qty + incoming.qty.coerceAtLeast(0.01)))
            }
        } else {
            current + incoming
        }
    }

    fun updateItemQty(
        current: List<PosCartItem>,
        cartKey: String,
        newQty: Double
    ): List<PosCartItem> {
        if (!newQty.isFinite() || newQty <= 0.0001) {
            return current.filterNot { it.cartKey == cartKey }
        }
        return current.map { if (it.cartKey == cartKey) it.copy(qty = round2(newQty)) else it }
    }

    fun updateItemRate(
        current: List<PosCartItem>,
        cartKey: String,
        newRate: Double
    ): List<PosCartItem> {
        if (!newRate.isFinite() || newRate < 0.0) return current
        return current.map { if (it.cartKey == cartKey) it.copy(unitRate = round2(newRate)) else it }
    }
}
