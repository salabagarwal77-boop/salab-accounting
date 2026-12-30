package com.salab.accounting.ui

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

internal fun ReportBuildContext.buildItemStockReports(): ReportDataset? {
    return when (def.id) {
        // ---------- 4. ITEM / STOCK REPORTS ----------
        "stock_summary" -> {
            val totQty = items.sumOf { it.stock }
            val totVal = items.sumOf { it.stock * itemCostRate(it) }
            data class GdnStockAcc(var itemIds: MutableSet<Long> = mutableSetOf(), var qty: Double = 0.0, var value: Double = 0.0)
            val gdnBuckets = linkedMapOf<String, GdnStockAcc>()
            val gdnCanonical = godowns.associate { it.name.trim().lowercase(Locale.US) to it.name.trim() }
            var hasAnyGodownData = godowns.isNotEmpty()
            items.forEach { itm ->
                val c = itemCostRate(itm)
                val gMap = AccountingEngine.parseGodownMap(itm.godownStocksJson)
                if (gMap.isNotEmpty()) {
                    hasAnyGodownData = true
                    var mappedSum = 0.0
                    gMap.forEach { (rawName, q) ->
                        if (abs(q) > 0.0001) {
                            val key = gdnCanonical[rawName.trim().lowercase(Locale.US)] ?: rawName.trim()
                            val acc = gdnBuckets.getOrPut(key) { GdnStockAcc() }
                            acc.itemIds.add(itm.id)
                            acc.qty += q
                            acc.value += q * c
                            mappedSum += q
                        }
                    }
                    val rem = AccountingEngine.round2(itm.stock - mappedSum)
                    if (abs(rem) > 0.01) {
                        val acc = gdnBuckets.getOrPut("Unassigned") { GdnStockAcc() }
                        acc.itemIds.add(itm.id)
                        acc.qty += rem
                        acc.value += rem * c
                    }
                } else if (abs(itm.stock) > 0.0001 && hasAnyGodownData) {
                    val acc = gdnBuckets.getOrPut("Unassigned") { GdnStockAcc() }
                    acc.itemIds.add(itm.id)
                    acc.qty += itm.stock
                    acc.value += itm.stock * c
                }
            }
            val dsStock = base(
                kpis = listOf(ReportKpi("Total Items", "${items.size}", "#1565C0"), ReportKpi("Total Qty", r0(totQty), "#0F172A"), ReportKpi("Stock Value", rs(totVal), "#15803D")),
                headers = listOf("Item Name", "HSN", "Stock", "Unit", "Cost/Unit", "Sale Rate", "Stock Value"),
                rows = items.sortedBy { it.name.lowercase(Locale.US) }.map { itm ->
                    val c = itemCostRate(itm)
                    listOf(itm.name, itm.hsn.ifBlank { "-" }, r2(itm.stock), itm.unit, r2(c), r2(itm.saleRate), r2(itm.stock * c))
                },
                totals = listOf("Total", "${items.size}", r2(totQty), "", "", "", r2(totVal)),
                weights = listOf(2.1f, 0.9f, 0.85f, 0.7f, 0.9f, 0.9f, 1.15f),
                numCols = setOf(2, 4, 5, 6)
            )
            if (hasAnyGodownData && gdnBuckets.isNotEmpty()) {
                dsStock.copy(
                    summaryTitle = "Godown-Wise Stock Summary",
                    summaryHeaders = listOf("Godown / Store", "Items", "Total Qty", "Stock Value (₹)"),
                    summaryRows = gdnBuckets.entries.map { (gName, acc) ->
                        listOf(gName, "${acc.itemIds.size}", r2(acc.qty), r2(acc.value))
                    },
                    summaryTotalsRow = listOf("TOTAL", "${items.size}", r2(totQty), r2(totVal)),
                    summaryNumericCols = setOf(1, 2, 3)
                )
            } else dsStock
        }

        "item_by_party" -> {
            val map = linkedMapOf<Pair<String, String>, Triple<Double, Double, Double>>() // (Item, Party) -> (SaleQty, PurchQty, Amt)
            rangedTxns.filter { it.type == "Sale" || it.type == "Purchase" }.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    val k = l.name to t.partyName
                    val c = map[k] ?: Triple(0.0, 0.0, 0.0)
                    if (t.type == "Sale") map[k] = Triple(c.first + l.qty, c.second, c.third + l.total)
                    else map[k] = Triple(c.first, c.second + l.qty, c.third + l.total)
                }
            }
            val rows = map.entries.map { (k, v) -> listOf(k.first, k.second, r0(v.first), r0(v.second), r2(v.third)) }
            base(
                kpis = listOf(ReportKpi("Entries", "${rows.size}", "#1565C0"), ReportKpi("Sale Qty", r0(map.values.sumOf { it.first }), "#15803D"), ReportKpi("Amount", rs(map.values.sumOf { it.third }), "#0F172A")),
                headers = listOf("Item", "Party", "Sale Qty", "Purch Qty", "Value"),
                rows = rows,
                totals = listOf("Total", "", r0(map.values.sumOf { it.first }), r0(map.values.sumOf { it.second }), r2(map.values.sumOf { it.third })),
                weights = listOf(1.8f, 1.6f, 0.8f, 0.8f, 1.1f),
                numCols = setOf(2, 3, 4)
            )
        }

        "item_performance" -> {
            val asOn = filter.toDate.ifBlank { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }
            val perfRows = AccountingEngine.computeItemPerformance(items, txns, filter.fromDate, filter.toDate, asOn, includeZeroSale = true)
            val soldRows = perfRows.filter { it.invoiceCount > 0 || abs(it.soldQty) > 0.0001 }
            val bestItem = soldRows.firstOrNull()
            val totSale = soldRows.sumOf { it.netSaleTaxable }
            val totProf = soldRows.sumOf { it.estProfit }
            val deadCnt = perfRows.count { it.badge == "Dead Stock" }
            val rows = perfRows.mapIndexed { idx, r ->
                listOf(
                    "${idx + 1}",
                    r.itemName,
                    r.badge,
                    "${r.performanceScore}",
                    r2(r.soldQty),
                    r2(r.netSaleTaxable),
                    r2(r.estProfit),
                    "${"%.1f".format(Locale.US, r.marginPct)}%",
                    "${r.uniqueBuyerCount}",
                    "${"%.1f".format(Locale.US, r.returnRatePct)}%",
                    r2(r.currentStock),
                    r.topVariantName.ifBlank { "-" }
                )
            }
            base(
                kpis = listOf(
                    ReportKpi("Best Item", bestItem?.itemName?.take(18) ?: "-", "#15803D"),
                    ReportKpi("Net Sale", rs(totSale), "#1565C0"),
                    ReportKpi("Est. Profit", rs(totProf), if (totProf >= 0) "#15803D" else "#E53935"),
                    ReportKpi("Dead Stock", "$deadCnt", if (deadCnt > 0) "#E53935" else "#64748B")
                ),
                headers = listOf("#", "Item", "Status", "Score", "Qty", "Net Sale", "Est. Profit", "Margin", "Buyers", "Ret %", "Stock", "Top Size"),
                rows = rows,
                totals = listOf("", "Total (${soldRows.size} sold)", "", "", r2(soldRows.sumOf { it.soldQty }), r2(totSale), r2(totProf), if (totSale > 0.01) "${"%.1f".format(Locale.US, totProf / totSale * 100.0)}%" else "0%", "", "", "", ""),
                weights = listOf(0.4f, 1.85f, 0.95f, 0.55f, 0.7f, 0.95f, 0.95f, 0.65f, 0.6f, 0.6f, 0.75f, 0.85f),
                numCols = setOf(0, 3, 4, 5, 6, 8, 10),
                footnote = if (soldRows.any { it.hasMissingCost }) "Note: Kuch items ka Purchase Cost ₹0 hone se Margin % approximate hai." else "Score / 100: Sale 35%, Profit 30%, Demand & Buyers 20%, Low-Return Health 15%."
            )
        }

        "item_wise_pl" -> {
            data class Acc(var qty: Double = 0.0, var sale: Double = 0.0, var cost: Double = 0.0)
            val map = linkedMapOf<String, Acc>()
            rangedTxns.filter { it.type == "Sale" || it.type == "Sale Return" }.forEach { t ->
                val sign = if (t.type == "Sale Return") -1.0 else 1.0
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                safeParseLines(t.itemsJson).forEach { l ->
                    val acc = map.getOrPut(l.name) { Acc() }
                    val qBase = if (l.baseQty > 0) l.baseQty else l.qty
                    val uF = if (l.qty > 0.0) qBase / l.qty else 1.0
                    acc.qty += sign * l.qty
                    acc.sale += sign * (l.taxable * bd.discFactor)
                    acc.cost += sign * (itemById[l.itemId]?.purchRate ?: 0.0) * (qBase + l.freeQty.coerceAtLeast(0.0) * uF)
                }
            }
            val rows = map.entries.sortedByDescending { it.value.sale - it.value.cost }.map { (nm, a) ->
                val p = a.sale - a.cost
                val m = if (a.sale > 0) p / a.sale * 100.0 else 0.0
                listOf(nm, r0(a.qty), r2(a.sale), r2(a.cost), r2(p), "%.1f%%".format(m))
            }
            val totS = map.values.sumOf { it.sale }
            val totC = map.values.sumOf { it.cost }
            base(
                kpis = listOf(ReportKpi("Taxable Sale", rs(totS), "#1565C0"), ReportKpi("Est. Profit", rs(totS - totC), if (totS >= totC) "#15803D" else "#E53935"), ReportKpi("Items Sold", "${rows.size}", "#0F172A")),
                headers = listOf("Item", "Sold Qty", "Taxable Sale", "Est. Cost", "Profit", "Margin"),
                rows = rows,
                totals = listOf("Total", r0(map.values.sumOf { it.qty }), r2(totS), r2(totC), r2(totS - totC), if (totS > 0) "%.1f%%".format((totS - totC) / totS * 100.0) else "0%"),
                weights = listOf(2.0f, 0.8f, 1.0f, 1.0f, 1.0f, 0.8f),
                numCols = setOf(1, 2, 3, 4)
            )
        }

        "low_stock_summary" -> {
            val low = items.filter { it.stock <= 0.0 || (it.minStock > 0.0 && it.stock <= it.minStock) }
            base(
                kpis = listOf(ReportKpi("Low Stock Items", "${low.size}", "#E53935"), ReportKpi("Out of Stock", "${low.count { it.stock <= 0.0 }}", "#E53935"), ReportKpi("Est. Reorder Cost", rs(low.sumOf { (it.minStock - it.stock).coerceAtLeast(0.0) * itemCostRate(it) }), "#EA580C")),
                headers = listOf("Item Name", "Stock", "Min Level", "Shortfall", "Unit", "Est. Cost"),
                rows = low.map { itm ->
                    val short = (itm.minStock - itm.stock).coerceAtLeast(0.0)
                    listOf(itm.name, r2(itm.stock), r2(itm.minStock), r2(short), itm.unit, r2(short * itemCostRate(itm)))
                },
                totals = listOf("Total (${low.size})", "", "", "", "", r2(low.sumOf { (it.minStock - it.stock).coerceAtLeast(0.0) * itemCostRate(it) })),
                weights = listOf(2.2f, 0.85f, 0.85f, 0.85f, 0.7f, 1.05f),
                numCols = setOf(1, 2, 3, 5)
            )
        }

        "item_detail" -> {
            val rows = items.sortedBy { it.name.lowercase() }.map { itm ->
                val sz = parseVariants(itm.variantsJson).joinToString(",") { it.name }.ifBlank { "-" }
                listOf(itm.name, itm.hsn.ifBlank { "-" }, AccountingEngine.formatGstPct(itm.gst), itm.unit, r2(itm.saleRate), r2(itm.wholeRate), r2(itm.purchRate), r2(itm.stock), sz)
            }
            base(
                kpis = listOf(ReportKpi("Total Items", "${items.size}", "#1565C0"), ReportKpi("With Sizes", "${items.count { parseVariants(it.variantsJson).isNotEmpty() }}", "#0F172A"), ReportKpi("Stock Value", rs(items.sumOf { it.stock * itemCostRate(it) }), "#15803D")),
                headers = listOf("Item", "HSN", "GST", "Unit", "Sale", "Whole", "Cost", "Stock", "Sizes"),
                rows = rows,
                weights = listOf(1.9f, 0.8f, 0.55f, 0.6f, 0.75f, 0.75f, 0.75f, 0.75f, 1.1f),
                numCols = setOf(4, 5, 6, 7)
            )
        }

        "stock_detail" -> {
            val map = linkedMapOf<Long, Pair<Double, Double>>() // itemId -> (InQty, OutQty)
            rangedTxns.forEach { t ->
                if (t.type == "Stock Adjust") {
                    AccountingEngine.parseStockAdjLink(t.note)?.let { adj ->
                        val c = map[adj.itemId] ?: (0.0 to 0.0)
                        if (adj.signedDelta >= 0) map[adj.itemId] = (c.first + adj.signedDelta) to c.second
                        else map[adj.itemId] = c.first to (c.second + abs(adj.signedDelta))
                    }
                } else {
                    safeParseLines(t.itemsJson).forEach { l ->
                        if (l.itemId == 0L) return@forEach
                        val c = map[l.itemId] ?: (0.0 to 0.0)
                        val qBase = if (l.baseQty > 0) l.baseQty else l.qty
                        val uF = if (l.qty > 0.0) qBase / l.qty else 1.0
                        val q = qBase + l.freeQty.coerceAtLeast(0.0) * uF
                        when (t.type) {
                            "Purchase", "Sale Return" -> map[l.itemId] = (c.first + q) to c.second
                            "Sale", "Delivery Challan", "Purchase Return" -> map[l.itemId] = c.first to (c.second + q)
                        }
                    }
                }
            }
            rangedProds.forEach { p ->
                val c = map[p.fgId] ?: (0.0 to 0.0)
                map[p.fgId] = (c.first + p.qtyProduced) to c.second
                AccountingEngine.parseProdUsedList(p.note).filter { !it.isFg }.forEach { rm ->
                    val cr = map[rm.itemId] ?: (0.0 to 0.0)
                    map[rm.itemId] = cr.first to (cr.second + rm.qty)
                }
            }
            // Reverse movements strictly AFTER toDate for exact period-end Closing Stock
            val laterTxns = if (filter.toDate.isNotBlank()) txns.filter { it.date > filter.toDate } else emptyList()
            val laterProds = if (filter.toDate.isNotBlank()) productions.filter { it.date > filter.toDate } else emptyList()
            val rows = items.sortedBy { it.name.lowercase() }.map { itm ->
                val laterNetTx = laterTxns.sumOf { AccountingEngine.signedStockMovement(it, itm.id) }
                val laterNetPr = laterProds.sumOf { p ->
                    var d = 0.0
                    if (p.fgId == itm.id) d += p.qtyProduced
                    AccountingEngine.parseProdUsedList(p.note).filter { !it.isFg && it.itemId == itm.id }.forEach { u -> d -= u.qty }
                    d
                }
                val closingAsOn = itm.stock - laterNetTx - laterNetPr
                val (inQ, outQ) = map[itm.id] ?: (0.0 to 0.0)
                val opAsOn = closingAsOn - inQ + outQ
                listOf(itm.name, itm.unit, r2(opAsOn), r2(inQ), r2(outQ), r2(closingAsOn))
            }
            val totIn = map.values.sumOf { it.first }
            val totOut = map.values.sumOf { it.second }
            val totCl = rows.sumOf { AccountingEngine.parseFiniteDoubleOrNull(it[5]) ?: 0.0 }
            val freeRows = mutableListOf<List<String>>()
            var totFreeQty = 0.0
            rangedTxns.filter { it.type in setOf("Sale", "Purchase", "Sale Return", "Purchase Return", "Delivery Challan") }.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    if (l.freeQty > 0.0) {
                        val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                        val uF = if (l.qty > 0.0) qBase / l.qty else 1.0
                        val freeBase = l.freeQty.coerceAtLeast(0.0) * uF
                        val baseUnit = itemById[l.itemId]?.unit?.ifBlank { l.unit } ?: l.unit
                        totFreeQty += freeBase
                        val fVarBase = l.freeVariantName?.trim().orEmpty().ifBlank { "-" }
                        val varDisplay = if (abs(uF - 1.0) > 0.001) {
                            "$fVarBase (${r2(l.freeQty)} ${l.unit})"
                        } else {
                            "$fVarBase ($baseUnit)"
                        }
                        freeRows.add(listOf(t.date, "${t.type} #${t.no.ifBlank { "-" }}", l.name, r2(freeBase), varDisplay))
                    }
                }
            }
            val dsDetail = base(
                kpis = listOf(ReportKpi("Total In", r0(totIn), "#15803D"), ReportKpi("Total Out", r0(totOut), "#E53935"), ReportKpi("Closing Qty", r0(totCl), "#1565C0")),
                headers = listOf("Item Name", "Unit", "Opening", "In Qty", "Out Qty", "Closing Qty"),
                rows = rows,
                totals = listOf("Total", "", "", r2(totIn), r2(totOut), r2(totCl)),
                weights = listOf(2.2f, 0.7f, 0.9f, 0.9f, 0.9f, 1.0f),
                numCols = setOf(2, 3, 4, 5),
                footnote = if (freeRows.isNotEmpty()) "Free Qty (including variant sizes) is included in In/Out Qty." else ""
            )
            if (freeRows.isNotEmpty()) {
                dsDetail.copy(
                    summaryTitle = "Free Goods / Variant Breakdown (${freeRows.size})",
                    summaryHeaders = listOf("Date", "Voucher", "Item", "Free Qty", "Free Size/Variant"),
                    summaryRows = freeRows,
                    summaryTotalsRow = listOf("TOTAL", "${freeRows.size} lines", "", r2(totFreeQty), ""),
                    summaryNumericCols = setOf(3)
                )
            } else dsDetail
        }

        "sale_purch_by_cat" -> {
            val map = linkedMapOf<String, Pair<Double, Double>>() // Cat -> (Sale, Purch)
            rangedTxns.filter { it.type == "Sale" || it.type == "Purchase" }.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    val cat = itemCategoryOf(itemById[l.itemId])
                    val c = map[cat] ?: (0.0 to 0.0)
                    if (t.type == "Sale") map[cat] = (c.first + l.total) to c.second
                    else map[cat] = c.first to (c.second + l.total)
                }
            }
            val rows = map.entries.sortedByDescending { it.value.first }.map { (cat, v) ->
                listOf(cat, r2(v.first), r2(v.second), r2(v.first - v.second))
            }
            base(
                kpis = listOf(ReportKpi("Groups", "${rows.size}", "#1565C0"), ReportKpi("Total Sale", rs(map.values.sumOf { it.first }), "#15803D"), ReportKpi("Total Purch", rs(map.values.sumOf { it.second }), "#EA580C")),
                headers = listOf("Category / HSN Group", "Sale Value", "Purchase Value", "Difference"),
                rows = rows,
                totals = listOf("Total", r2(map.values.sumOf { it.first }), r2(map.values.sumOf { it.second }), r2(map.values.sumOf { it.first - it.second })),
                weights = listOf(2.0f, 1.1f, 1.1f, 1.1f),
                numCols = setOf(1, 2, 3),
                footnote = "Grouped automatically by Service type / 4-digit HSN prefix / unit."
            )
        }

        "stock_by_cat" -> {
            val map = linkedMapOf<String, Triple<Int, Double, Double>>() // Cat -> (count, qty, value)
            items.forEach { itm ->
                val cat = itemCategoryOf(itm)
                val c = map[cat] ?: Triple(0, 0.0, 0.0)
                map[cat] = Triple(c.first + 1, c.second + itm.stock, c.third + itm.stock * itemCostRate(itm))
            }
            base(
                kpis = listOf(ReportKpi("Categories", "${map.size}", "#1565C0"), ReportKpi("Total Qty", r0(map.values.sumOf { it.second }), "#0F172A"), ReportKpi("Stock Value", rs(map.values.sumOf { it.third }), "#15803D")),
                headers = listOf("Category / HSN Group", "Items", "Total Qty", "Stock Value"),
                rows = map.entries.sortedByDescending { it.value.third }.map { (k, v) -> listOf(k, "${v.first}", r2(v.second), r2(v.third)) },
                totals = listOf("Total", "${items.size}", r2(map.values.sumOf { it.second }), r2(map.values.sumOf { it.third })),
                weights = listOf(2.1f, 0.8f, 1.0f, 1.2f),
                numCols = setOf(1, 2, 3),
                footnote = "Grouped automatically by Service type / 4-digit HSN prefix / unit."
            )
        }

        "item_batch" -> {
            val rows = mutableListOf<List<String>>()
            var totQty = 0.0
            rangedTxns.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    if (!l.batchNo.isNullOrBlank() || !l.mfgDate.isNullOrBlank()) {
                        totQty += l.qty
                        rows.add(listOf(t.date, "${t.type} #${t.no}", l.name, l.batchNo.ifBlank { "-" }, l.mfgDate.ifBlank { "-" }, "${r0(l.qty)} ${l.unit}", r2(l.total)))
                    }
                }
            }
            base(
                kpis = listOf(ReportKpi("Batch Entries", "${rows.size}", "#1565C0"), ReportKpi("Total Qty", r0(totQty), "#15803D")),
                headers = listOf("Date", "Voucher", "Item", "Batch No", "Mfg Date", "Qty", "Value"),
                rows = rows,
                totals = listOf("Total", "${rows.size}", "", "", "", r0(totQty), r2(rows.sumOf { AccountingEngine.parseFiniteDoubleOrNull(it[6]) ?: 0.0 })),
                weights = listOf(0.95f, 1.0f, 1.6f, 1.0f, 0.95f, 0.8f, 0.95f),
                numCols = setOf(6),
                footnote = "Shows all billed items that include Batch No. or Mfg. Date details."
            )
        }

        "item_serial" -> {
            val rows = mutableListOf<List<String>>()
            rangedTxns.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    val hit = listOf(l.description, l.batchNo).firstOrNull { s ->
                        s.contains("S/N", true) || s.contains("Serial", true) || s.contains("IMEI", true)
                    }
                    if (hit != null) {
                        rows.add(listOf(t.date, "${t.type} #${t.no}", l.name, hit.take(28), r2(l.total)))
                    }
                }
            }
            base(
                kpis = listOf(ReportKpi("Serial Entries", "${rows.size}", "#1565C0")),
                headers = listOf("Date", "Voucher", "Item", "Serial / IMEI Ref", "Amount"),
                rows = rows,
                weights = listOf(1.0f, 1.1f, 1.7f, 1.8f, 1.0f),
                numCols = setOf(4),
                footnote = "Dedicated serial columns are not stored yet; entries containing 'Serial', 'S/N', or 'IMEI' in Batch/Description appear here."
            )
        }

        "item_wise_discount" -> {
            data class DiscAcc(var qty: Double = 0.0, var gross: Double = 0.0, var disc: Double = 0.0)
            val map = linkedMapOf<String, DiscAcc>()
            rangedTxns.filter { it.type == "Sale" || it.type == "Purchase" }.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    if (l.discountAmt > 0.0 || l.discountPct > 0.0) {
                        val a = map.getOrPut(l.name) { DiscAcc() }
                        a.qty += l.qty; a.gross += l.qty * l.rate; a.disc += l.discountAmt
                    }
                }
            }
            val totD = map.values.sumOf { it.disc }
            base(
                kpis = listOf(ReportKpi("Items", "${map.size}", "#1565C0"), ReportKpi("Gross Value", rs(map.values.sumOf { it.gross }), "#0F172A"), ReportKpi("Total Discount", rs(totD), "#EA580C")),
                headers = listOf("Item", "Qty", "Gross Value", "Discount (₹)", "Avg Disc %"),
                rows = map.entries.sortedByDescending { it.value.disc }.map { (nm, a) ->
                    val pct = if (a.gross > 0) a.disc / a.gross * 100.0 else 0.0
                    listOf(nm, r0(a.qty), r2(a.gross), r2(a.disc), "%.1f%%".format(pct))
                },
                totals = listOf("Total", r0(map.values.sumOf { it.qty }), r2(map.values.sumOf { it.gross }), r2(totD), ""),
                weights = listOf(2.1f, 0.8f, 1.1f, 1.1f, 0.9f),
                numCols = setOf(1, 2, 3)
            )
        }

        "manufacturing_report" -> {
            val totQty = rangedProds.sumOf { it.qtyProduced }
            val totCost = rangedProds.sumOf { it.totalCost }
            val prodGdnMap = linkedMapOf<String, Triple<Int, Double, Double>>()
            val mfgRows = rangedProds.map { p ->
                val pv = AccountingEngine.parseProdVariant(p)
                val fgLabel = if (pv.isNotBlank()) "${p.fgName} ($pv)" else p.fgName
                val pm = AccountingEngine.parseProdPayMode(p)
                val gdn = AccountingEngine.parseProdGodownName(p.note)
                val gKey = gdn.ifBlank { "Untracked" }
                val prev = prodGdnMap[gKey] ?: Triple(0, 0.0, 0.0)
                prodGdnMap[gKey] = Triple(prev.first + 1, prev.second + p.qtyProduced, prev.third + p.totalCost)
                val userTxt = AccountingEngine.stripInternalTags(p.note).trim()
                val noteParts = buildList {
                    if (gdn.isNotBlank()) add("Gdn: $gdn")
                    if (pm != "Cost Only") add("OH: $pm")
                    if (userTxt.isNotBlank()) add(userTxt)
                }
                listOf(p.date, fgLabel, r2(p.qtyProduced), r2(p.unitCost), r2(p.totalCost), noteParts.joinToString(" • ").ifBlank { "-" })
            }
            val showProdGdnSum = prodGdnMap.keys.any { it != "Untracked" }
            val dsMfg = base(
                kpis = listOf(ReportKpi("Batches", "${rangedProds.size}", "#1565C0"), ReportKpi("Produced Qty", r0(totQty), "#15803D"), ReportKpi("Total Mfg Cost", rs(totCost), "#0F172A")),
                headers = listOf("Date", "Finished Good", "Qty Produced", "Unit Cost", "Batch Cost", "Note"),
                rows = mfgRows,
                totals = listOf("Total", "${rangedProds.size} batches", r2(totQty), "", r2(totCost), ""),
                weights = listOf(1.0f, 1.9f, 0.95f, 0.95f, 1.0f, 1.15f),
                numCols = setOf(2, 3, 4)
            )
            if (showProdGdnSum) {
                dsMfg.copy(
                    summaryTitle = "Godown-Wise Production Summary",
                    summaryHeaders = listOf("Godown / Store", "Batches", "Produced Qty", "Total Cost (₹)"),
                    summaryRows = prodGdnMap.entries.map { (g, v) -> listOf(g, "${v.first}", r2(v.second), r2(v.third)) },
                    summaryTotalsRow = listOf("TOTAL", "${rangedProds.size}", r2(totQty), r2(totCost)),
                    summaryNumericCols = setOf(1, 2, 3)
                )
            } else dsMfg
        }

        "consumption_report" -> {
            val bomById = boms.associateBy { it.id }
            data class RmAcc(var qty: Double = 0.0, var cost: Double = 0.0, var unit: String = "")
            val map = linkedMapOf<String, RmAcc>()
            rangedProds.forEach { p ->
                val matsSnap = AccountingEngine.parseProdMatsSnapshot(p)
                if (matsSnap.isNotEmpty()) {
                    matsSnap.forEach { m ->
                        val a = map.getOrPut(m.name) { RmAcc(unit = m.unit) }
                        a.qty += m.qty; a.cost += m.qty * m.rate
                    }
                } else {
                    val bom = bomById[p.bomId] ?: return@forEach
                    val factor = if (bom.outQty > 0) p.qtyProduced / bom.outQty else 1.0
                    parseBomMaterials(bom.materialsJson).forEach { m ->
                        val a = map.getOrPut(m.name) { RmAcc(unit = m.unit) }
                        val used = m.qty * factor
                        a.qty += used; a.cost += used * m.rate
                    }
                }
            }
            val totCost = map.values.sumOf { it.cost }
            base(
                kpis = listOf(ReportKpi("Raw Materials", "${map.size}", "#1565C0"), ReportKpi("Batches", "${rangedProds.size}", "#0F172A"), ReportKpi("Consumed Cost", rs(totCost), "#EA580C")),
                headers = listOf("Raw Material", "Unit", "Qty Consumed", "Avg Rate", "Total Cost"),
                rows = map.entries.sortedByDescending { it.value.cost }.map { (nm, a) ->
                    val rate = if (a.qty > 0) a.cost / a.qty else 0.0
                    listOf(nm, a.unit, r2(a.qty), r2(rate), r2(a.cost))
                },
                totals = listOf("Total", "", "", "", r2(totCost)),
                weights = listOf(2.2f, 0.7f, 1.0f, 1.0f, 1.1f),
                numCols = setOf(2, 3, 4)
            )
        }

        else -> null
    }
}

internal fun ReportBuildContext.buildMiscReports(): ReportDataset? {
    return when (def.id) {
        // ---------- 5. BUSINESS STATUS ----------
        "bank_statement" -> {
            val targetBankName = filter.selectedBankName.ifBlank { banks.firstOrNull()?.name ?: "" }
            val selBank = banks.find { it.name.equals(targetBankName, true) }
            if (selBank == null) {
                base(
                    kpis = listOf(ReportKpi("Total In", "₹ 0", "#15803D"), ReportKpi("Total Out", "₹ 0", "#E53935"), ReportKpi("Closing Bal", "₹ 0", "#1565C0")),
                    headers = listOf("Date", "Type", "Party / Note", "Deposit", "Withdraw", "Balance"),
                    rows = emptyList(),
                    footnote = "Add a bank account first to view statements."
                )
            } else {
                val allBankTxns = txns.sortedWith(compareBy<TxnEntity> { it.date }.thenBy { it.id })
                val afterNet = allBankTxns
                    .filter { filter.fromDate.isBlank() || it.date.isBlank() || it.date >= filter.fromDate }
                    .sumOf { calcBankImpact(it, selBank.name) }
                val liveClosing = calcBankLiveBalance(selBank, txns)
                val opBal = liveClosing - afterNet
                var run = opBal; var totIn = 0.0; var totOut = 0.0
                val rows = mutableListOf<List<String>>()
                rows.add(listOf(filter.fromDate.ifBlank { "-" }, "Opening", "Beginning Balance", if (opBal > 0) r2(opBal) else "-", if (opBal < 0) r2(-opBal) else "-", r2(opBal)))
                rangedTxns.forEach { t ->
                    val imp = calcBankImpact(t, selBank.name)
                    if (imp != 0.0) {
                        if (imp > 0) totIn += imp else totOut += -imp
                        run += imp
                        rows.add(listOf(t.date, t.type, t.partyName.ifBlank { t.type }, if (imp > 0) r2(imp) else "-", if (imp < 0) r2(-imp) else "-", r2(run)))
                    }
                }
                base(
                    title = "Bank Statement — ${selBank.name}",
                    kpis = listOf(ReportKpi("Total Deposit", rs(totIn), "#15803D"), ReportKpi("Total Withdraw", rs(totOut), "#E53935"), ReportKpi("Closing Bal", rs(run), if (run >= 0) "#1565C0" else "#E53935")),
                    headers = listOf("Date", "Type", "Party / Ref", "Deposit", "Withdraw", "Balance"),
                    rows = rows,
                    totals = listOf("Closing", "${rows.size - 1} txns", "", r2(totIn), r2(totOut), r2(run)),
                    weights = listOf(0.95f, 1.0f, 1.8f, 1.0f, 1.0f, 1.1f),
                    numCols = setOf(3, 4, 5),
                    extraFilter = "Bank: ${selBank.name}"
                )
            }
        }

        "discount_report" -> {
            val rows = mutableListOf<List<String>>()
            var totItemDisc = 0.0; var totBillDisc = 0.0
            rangedTxns.filter { it.type in listOf("Sale", "Purchase", "Payment-In", "Payment-Out") }.forEach { t ->
                val m = parseTxnMeta(t.note, "")
                val iDisc = if (t.type == "Sale" || t.type == "Purchase") safeParseLines(t.itemsJson).sumOf { it.discountAmt } else 0.0
                val bDisc = if (t.type == "Sale" || t.type == "Purchase") m.billDiscAmt else m.paymentDiscount
                if (iDisc > 0.0 || bDisc > 0.0) {
                    totItemDisc += iDisc; totBillDisc += bDisc
                    rows.add(listOf(t.date, "${t.type} #${t.no.ifBlank { "-" }}", t.partyName, r2(iDisc), r2(bDisc), r2(iDisc + bDisc)))
                }
            }
            base(
                kpis = listOf(ReportKpi("Item Disc", rs(totItemDisc), "#EA580C"), ReportKpi("Bill Disc", rs(totBillDisc), "#EA580C"), ReportKpi("Total Disc", rs(totItemDisc + totBillDisc), "#E53935")),
                headers = listOf("Date", "Voucher", "Party", "Item Disc", "Bill Disc", "Total Disc"),
                rows = rows,
                totals = listOf("Total", "${rows.size}", "", r2(totItemDisc), r2(totBillDisc), r2(totItemDisc + totBillDisc)),
                weights = listOf(0.95f, 1.0f, 1.8f, 1.0f, 1.0f, 1.05f),
                numCols = setOf(3, 4, 5)
            )
        }

        // ---------- 6. TAXES ----------
        "gst_rate_report" -> {
            data class RateAcc(var outTxbl: Double = 0.0, var outTax: Double = 0.0, var inTxbl: Double = 0.0, var inTax: Double = 0.0)
            val map = sortedMapOf<Double, RateAcc>()
            var extraOutTax = 0.0; var extraInTax = 0.0
            var emptyLineDocs = 0
            rangedTxns.filter { it.type in listOf("Sale", "Purchase", "Sale Return", "Purchase Return") }.forEach { t ->
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val rawLines = safeParseLines(t.itemsJson)
                if (rawLines.isEmpty()) {
                    if (filter.gstSlabFilter == "All" || gstSlabMatches(0.0, filter.gstSlabFilter)) {
                        emptyLineDocs += 1
                        val a = map.getOrPut(0.0) { RateAcc() }
                        when (t.type) {
                            "Sale" -> a.outTxbl += bd.netTaxable
                            "Sale Return" -> a.outTxbl -= bd.netTaxable
                            "Purchase" -> a.inTxbl += bd.netTaxable
                            "Purchase Return" -> a.inTxbl -= bd.netTaxable
                        }
                    }
                    return@forEach
                }
                rawLines.forEach { l ->
                    if (!gstSlabMatches(l.gst, filter.gstSlabFilter)) return@forEach
                    val a = map.getOrPut(l.gst) { RateAcc() }
                    when (t.type) {
                        "Sale" -> { a.outTxbl += l.taxable * bd.discFactor; a.outTax += l.tax * bd.discFactor }
                        "Sale Return" -> { a.outTxbl -= l.taxable * bd.discFactor; a.outTax -= l.tax * bd.discFactor }
                        "Purchase" -> { a.inTxbl += l.taxable * bd.discFactor; a.inTax += l.tax * bd.discFactor }
                        "Purchase Return" -> { a.inTxbl -= l.taxable * bd.discFactor; a.inTax -= l.tax * bd.discFactor }
                    }
                }
                if (filter.gstSlabFilter == "All" && bd.billTaxExtra > 0.005) {
                    when (t.type) {
                        "Sale" -> extraOutTax += bd.billTaxExtra
                        "Sale Return" -> extraOutTax -= bd.billTaxExtra
                        "Purchase" -> extraInTax += bd.billTaxExtra
                        "Purchase Return" -> extraInTax -= bd.billTaxExtra
                    }
                }
            }
            val rows = map.entries.map { (r, a) ->
                listOf(AccountingEngine.formatGstPct(r), r2(a.outTxbl), r2(a.outTax), r2(a.inTxbl), r2(a.inTax), r2(a.outTax - a.inTax))
            }.toMutableList()
            if (abs(extraOutTax) > 0.005 || abs(extraInTax) > 0.005) {
                rows.add(listOf("Bill Tax", "0.00", r2(extraOutTax), "0.00", r2(extraInTax), r2(extraOutTax - extraInTax)))
            }
            val totOutTxbl = map.values.sumOf { it.outTxbl }
            val totInTxbl = map.values.sumOf { it.inTxbl }
            val totOut = map.values.sumOf { it.outTax } + extraOutTax
            val totIn = map.values.sumOf { it.inTax } + extraInTax
            val fn = buildString {
                if (abs(extraOutTax) > 0.005 || abs(extraInTax) > 0.005) append("Bill Tax row reconciles extra bill-level tax with GSTR-3B & GSTR-9. ")
                if (emptyLineDocs > 0) append("Unitemized bills ($emptyLineDocs) included under 0%.")
            }.trim()
            base(
                kpis = listOf(ReportKpi("GST Slabs", "${map.size}", "#1565C0"), ReportKpi("Output Tax", rs(totOut), "#E53935"), ReportKpi("Input ITC", rs(totIn), "#15803D")),
                headers = listOf("GST Slab", "Sale Taxable", "Output Tax", "Purch Taxable", "Input ITC", "Net Tax"),
                rows = rows,
                totals = listOf("Total", r2(totOutTxbl), r2(totOut), r2(totInTxbl), r2(totIn), r2(totOut - totIn)),
                weights = listOf(0.85f, 1.05f, 1.0f, 1.05f, 1.0f, 1.0f),
                numCols = setOf(1, 2, 3, 4, 5),
                footnote = fn
            )
        }

        "form_27eq", "tcs_receivable", "tds_payable", "tds_receivable" -> {
            val isTcs = def.id == "form_27eq" || def.id == "tcs_receivable"
            val kw = if (isTcs) "TCS" else "TDS"
            val rowsData = mutableListOf<Triple<TxnEntity, Double, Double>>()
            rangedTxns.forEach { t ->
                val m = parseTxnMeta(t.note, "")
                val matchesDir = when (def.id) {
                    "tds_payable" -> t.type in listOf("Purchase", "Purchase Return", "Expense", "Payment-Out")
                    "tds_receivable", "form_27eq" -> t.type in listOf("Sale", "Sale Return", "Payment-In")
                    "tcs_receivable" -> t.type in listOf("Sale", "Sale Return", "Purchase", "Purchase Return")
                    else -> true
                }
                if (!matchesDir) return@forEach
                val pct = if (isTcs) m.tcsPct else m.tdsPct
                val amtRaw = if (isTcs) m.tcsAmt else m.tdsAmt
                val sign = if (t.type == "Sale Return" || t.type == "Purchase Return") -1.0 else 1.0
                if (amtRaw > 0.005 || AccountingEngine.stripInternalTags(m.userNote).contains(kw, ignoreCase = true)) {
                    rowsData.add(Triple(t, pct, sign * amtRaw))
                }
            }
            val totBill = rowsData.sumOf { it.first.total }
            val totTaxAmt = rowsData.sumOf { it.third }
            base(
                kpis = listOf(
                    ReportKpi("Matched Docs", "${rowsData.size}", "#1565C0"),
                    ReportKpi("Bill Total", rs(totBill), "#0F172A"),
                    ReportKpi("$kw Amount", rs(totTaxAmt), if (isTcs) "#15803D" else "#EA580C")
                ),
                headers = listOf("Date", "Type / No", "Party", "GSTIN", "Rate %", "$kw Amt", "Bill Value"),
                rows = rowsData.map { (t, pct, amt) ->
                    listOf(
                        t.date,
                        "${t.type} #${t.no.ifBlank { "-" }}",
                        t.partyName,
                        partyGstinOf(t).ifBlank { "-" },
                        if (pct > 0.0) "%.2f%%".format(pct) else "-",
                        r2(amt),
                        r2(t.total)
                    )
                },
                totals = listOf("Total", "${rowsData.size}", "", "", "", r2(totTaxAmt), r2(totBill)),
                weights = listOf(0.9f, 1.05f, 1.45f, 1.15f, 0.7f, 0.9f, 0.95f),
                numCols = setOf(5, 6),
                footnote = "Reflects actual $kw collected/deducted on invoices (plus any bill mentioning '$kw' in Note)."
            )
        }

        // ---------- 7. EXPENSE REPORTS ----------
        "expense_txn" -> {
            val exps = rangedTxns.filter { (it.type == "Expense" && !it.partyName.startsWith("Cash Adjust") && !it.partyName.startsWith("Bank Adjust") && !AccountingEngine.isLegacyLoanEmiExpense(it)) || (it.type == "Loan EMI" && AccountingEngine.parseLoanEmiSplit(it).interest > 0.01) }
            val tot = exps.sumOf { if (it.type == "Loan EMI") AccountingEngine.parseLoanEmiSplit(it).interest else it.total }
            val cashSpent = exps.sumOf { t ->
                val expAmt = if (t.type == "Loan EMI") AccountingEngine.parseLoanEmiSplit(t).interest else t.total
                when (t.payMode) {
                    "Cash" -> expAmt
                    "Split" -> {
                        val spCash = AccountingEngine.parseSplitPayment(t.note)?.cashAmt ?: 0.0
                        if (t.type == "Loan EMI" && t.total > 0.005) spCash * (expAmt / t.total) else spCash
                    }
                    else -> 0.0
                }
            }
            base(
                kpis = listOf(ReportKpi("Expenses", "${exps.size}", "#1565C0"), ReportKpi("Total Spent", rs(tot), "#E53935"), ReportKpi("Cash Spent", rs(cashSpent), "#EA580C")),
                headers = listOf("Date", "Category / Title", "Mode", "Bank", "Note", "Amount"),
                rows = exps.map { t ->
                    val dispBank = if (t.payMode == "Split") {
                        AccountingEngine.parseSplitPayment(t.note)?.bankName.orEmpty().ifBlank { t.bankName.ifBlank { "-" } }
                    } else t.bankName.ifBlank { "-" }
                    listOf(t.date, if (t.type == "Loan EMI") "Loan Interest" else extractExpenseCategory(t), AccountingEngine.formatPayModeDisplay(t, "₹", includeBankName = false), dispBank, AccountingEngine.stripInternalTags(parseTxnMeta(t.note, "").userNote).ifBlank { "-" }, r2(if (t.type == "Loan EMI") AccountingEngine.parseLoanEmiSplit(t).interest else t.total))
                },
                totals = listOf("Total", "${exps.size} entries", "", "", "", r2(tot)),
                weights = listOf(0.95f, 1.6f, 0.85f, 1.0f, 1.3f, 1.0f),
                numCols = setOf(5)
            )
        }

        "expense_category" -> {
            val exps = rangedTxns.filter { (it.type == "Expense" && !it.partyName.startsWith("Cash Adjust") && !it.partyName.startsWith("Bank Adjust") && !AccountingEngine.isLegacyLoanEmiExpense(it)) || (it.type == "Loan EMI" && AccountingEngine.parseLoanEmiSplit(it).interest > 0.01) }
            val map = linkedMapOf<String, Pair<Int, Double>>()
            exps.forEach { t ->
                val cat = extractExpenseCategory(t)
                val c = map[cat] ?: (0 to 0.0)
                map[cat] = (c.first + 1) to (c.second + if (t.type == "Loan EMI") AccountingEngine.parseLoanEmiSplit(t).interest else t.total)
            }
            val tot = map.values.sumOf { it.second }
            base(
                kpis = listOf(ReportKpi("Categories", "${map.size}", "#1565C0"), ReportKpi("Total Spent", rs(tot), "#E53935")),
                headers = listOf("Expense Category", "Entries", "Total Amount", "Share %"),
                rows = map.entries.sortedByDescending { it.value.second }.map { (k, v) ->
                    val share = if (tot > 0) v.second / tot * 100.0 else 0.0
                    listOf(k, "${v.first}", r2(v.second), "%.1f%%".format(share))
                },
                totals = listOf("Total", "${exps.size}", r2(tot), "100%"),
                weights = listOf(2.4f, 0.8f, 1.2f, 0.9f),
                numCols = setOf(1, 2)
            )
        }

        "expense_item" -> {
            val exps = rangedTxns.filter { (it.type == "Expense" && !it.partyName.startsWith("Cash Adjust") && !it.partyName.startsWith("Bank Adjust") && !AccountingEngine.isLegacyLoanEmiExpense(it)) || (it.type == "Loan EMI" && AccountingEngine.parseLoanEmiSplit(it).interest > 0.01) }
            val map = linkedMapOf<String, Pair<Int, Double>>()
            exps.forEach { t ->
                val nm = AccountingEngine.stripInternalTags(parseTxnMeta(t.note, "").userNote).ifBlank { t.partyName.ifBlank { "Misc Expense" } }
                val c = map[nm] ?: (0 to 0.0)
                map[nm] = (c.first + 1) to (c.second + if (t.type == "Loan EMI") AccountingEngine.parseLoanEmiSplit(t).interest else t.total)
            }
            val tot = map.values.sumOf { it.second }
            base(
                kpis = listOf(ReportKpi("Expense Items", "${map.size}", "#1565C0"), ReportKpi("Total Spent", rs(tot), "#E53935")),
                headers = listOf("Expense Item / Detail", "Count", "Amount"),
                rows = map.entries.sortedByDescending { it.value.second }.map { (k, v) -> listOf(k, "${v.first}", r2(v.second)) },
                totals = listOf("Total", "${exps.size}", r2(tot)),
                weights = listOf(2.5f, 0.8f, 1.2f),
                numCols = setOf(1, 2)
            )
        }

        // ---------- 8. SALE / PURCHASE ORDER REPORTS ----------
        "order_txn" -> {
            val orders = rangedTxns.filter { it.type == "Sale Order" || it.type == "Purchase Order" || it.type == "Quotation" || it.type == "Proforma Invoice" }
            val sAmt = orders.filter { it.type == "Sale Order" }.sumOf { it.total }
            val pAmt = orders.filter { it.type == "Purchase Order" }.sumOf { it.total }
            base(
                kpis = listOf(ReportKpi("Orders/Quotes", "${orders.size}", "#1565C0"), ReportKpi("Sale Orders", rs(sAmt), "#15803D"), ReportKpi("Purch Orders", rs(pAmt), "#EA580C")),
                headers = listOf("Date", "Order Type", "No", "Party", "Due Date", "Total"),
                rows = orders.map { t -> listOf(t.date, t.type, t.no.ifBlank { "-" }, t.partyName, t.dueDate.ifBlank { "-" }, r2(t.total)) },
                totals = listOf("Total", "${orders.size}", "", "", "", r2(orders.sumOf { it.total })),
                weights = listOf(0.95f, 1.2f, 0.7f, 1.8f, 0.95f, 1.0f),
                numCols = setOf(5)
            )
        }

        "order_item" -> {
            val orders = rangedTxns.filter { it.type == "Sale Order" || it.type == "Purchase Order" || it.type == "Quotation" || it.type == "Proforma Invoice" }
            val map = linkedMapOf<String, Triple<Double, Double, Double>>() // Item -> (SO Qty, PO Qty, Value)
            orders.forEach { t ->
                safeParseLines(t.itemsJson).forEach { l ->
                    val c = map[l.name] ?: Triple(0.0, 0.0, 0.0)
                    when (t.type) {
                        "Sale Order", "Quotation", "Proforma Invoice" -> map[l.name] = Triple(c.first + l.qty, c.second, c.third + l.total)
                        "Purchase Order" -> map[l.name] = Triple(c.first, c.second + l.qty, c.third + l.total)
                    }
                }
            }
            base(
                kpis = listOf(ReportKpi("Unique Items", "${map.size}", "#1565C0"), ReportKpi("SO/Quote Qty", r0(map.values.sumOf { it.first }), "#15803D"), ReportKpi("PO Qty", r0(map.values.sumOf { it.second }), "#EA580C")),
                headers = listOf("Item Name", "SO/Quote Qty", "PO Qty", "Total Value"),
                rows = map.entries.map { (k, v) -> listOf(k, r0(v.first), r0(v.second), r2(v.third)) },
                totals = listOf("Total", r0(map.values.sumOf { it.first }), r0(map.values.sumOf { it.second }), r2(map.values.sumOf { it.third })),
                weights = listOf(2.2f, 1.0f, 0.9f, 1.1f),
                numCols = setOf(1, 2, 3)
            )
        }

        // ---------- 9. LOAN REPORTS ----------
        "loan_statement" -> {
            val selLoan = filter.selectedLoanId?.let { id -> loans.find { it.id == id } }
            val targetLoans = if (selLoan != null) listOf(selLoan) else loans
            val totPrincipal = targetLoans.sumOf { it.principal }
            val totBal = targetLoans.sumOf { it.balance }
            val loanTxns = rangedTxns.filter { t ->
                val isLoanRow = t.type == "Loan EMI" || t.type == "Loan Receipt" || AccountingEngine.isLegacyLoanEmiExpense(t)
                if (!isLoanRow) false
                else if (selLoan == null) true
                else AccountingEngine.matchesLoanStatementTxn(t, selLoan)
            }
            val emiTxns = loanTxns.filter { AccountingEngine.isLoanEmiTxn(it) }
            val disbursedCount = loanTxns.count { it.type == "Loan Receipt" }
            val totEmi = emiTxns.sumOf { it.total }
            val rows = mutableListOf<List<String>>()
            targetLoans.forEach { l ->
                rows.add(listOf(l.date.ifBlank { "-" }, "Loan A/C", "${l.title} (${l.lender})", "%.1f%%".format(l.rate), r2(l.principal), r2(l.balance)))
            }
            loanTxns.forEach { t ->
                val tag = if (t.type == "Loan Receipt") "Disbursed" else "EMI (P+I)"
                val detail = if (t.type == "Loan EMI") {
                    val sp = AccountingEngine.parseLoanEmiSplit(t)
                    "${t.partyName} [P:${r0(sp.principal)} I:${r0(sp.interest)}]"
                } else t.partyName
                rows.add(listOf(t.date, tag, detail, AccountingEngine.formatPayModeDisplay(t, "₹"), r2(t.total), "-"))
            }
            val countSummary = if (disbursedCount > 0) "${emiTxns.size} EMIs, $disbursedCount disb." else "${emiTxns.size} EMIs"
            base(
                title = if (selLoan != null) "Loan Statement — ${selLoan.title}" else "Loan Statement",
                kpis = listOf(ReportKpi("Principal", rs(totPrincipal), "#1565C0"), ReportKpi("EMI Paid", rs(totEmi), "#15803D"), ReportKpi("Balance Due", rs(totBal), "#E53935")),
                headers = listOf("Date", "Entry", "Loan / Lender", "Rate/Mode", "Amount", "Balance"),
                rows = rows,
                totals = listOf("Summary", "${targetLoans.size} loans", countSummary, "", r2(totEmi), r2(totBal)),
                weights = listOf(0.95f, 0.9f, 1.9f, 0.85f, 1.0f, 1.0f),
                numCols = setOf(4, 5),
                extraFilter = if (selLoan != null) "Loan: ${selLoan.title}" else ""
            )
        }
        else -> null
    }
}

