package com.salab.accounting.ui

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.data.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

internal fun ReportBuildContext.buildGstReports(): ReportDataset? {
    fun fmtHsnQty(q: Double): String {
        val clean = AccountingEngine.round2(q)
        return if (clean % 1.0 == 0.0) "%.0f".format(Locale.US, clean)
        else "%.2f".format(Locale.US, clean).trimEnd('0').trimEnd('.')
    }

    return when (def.id) {
        // ---------- 3. GST REPORTS ----------
        "gstr1_b2b" -> {
            val sales = rangedTxns.filter { it.type == "Sale" }
            var totTxbl = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0; var totVal = 0.0
            var invalidGstinCount = 0; var billTaxDocs = 0; var emptyLineDocs = 0
            val rows = mutableListOf<List<String>>()
            sales.forEach { t ->
                val gstin = partyGstinOf(t)
                if (gstin.isNotBlank() && !AccountingEngine.isValidGstin(gstin)) invalidGstinCount += 1
                if (!AccountingEngine.isValidGstin(gstin)) return@forEach
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val txbl: Double
                val igst: Double
                val cgst: Double
                val sgst: Double
                val invVal: Double
                if (filter.gstSlabFilter == "All") {
                    if (rawLines.isEmpty()) emptyLineDocs += 1
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl = bd.netTaxable
                    igst = bd.igst
                    cgst = bd.cgst
                    sgst = bd.sgst
                    invVal = t.total
                } else {
                    if (rawLines.isEmpty()) {
                        if (!gstSlabMatches(0.0, filter.gstSlabFilter)) return@forEach
                        txbl = bd.netTaxable; igst = 0.0; cgst = 0.0; sgst = 0.0; invVal = bd.netTaxable
                    } else {
                        val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                        if (ls.isEmpty()) return@forEach
                        txbl = AccountingEngine.round2(ls.sumOf { it.taxable } * bd.discFactor)
                        val tax = AccountingEngine.round2(ls.sumOf { it.tax } * bd.discFactor)
                        if (t.isInterState) { igst = tax; cgst = 0.0; sgst = 0.0 }
                        else {
                            val (c, s) = AccountingEngine.splitCgstSgst(tax)
                            igst = 0.0; cgst = c; sgst = s
                        }
                        invVal = AccountingEngine.round2(txbl + tax)
                    }
                }
                totTxbl += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst; totVal += invVal
                rows.add(listOf(gstin, t.partyName, t.no.ifBlank { "-" }, t.date, if (t.isInterState) "Inter" else "Intra", r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(invVal)))
            }
            val fn = buildString {
                append("CA-ready GSTR-1 B2B table (strict 15-char valid GSTIN; deleted-party [PGSTIN] snapshots preserved).")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs invoice(s).")
                if (emptyLineDocs > 0) append(" Includes $emptyLineDocs unitemized invoice(s).")
                if (invalidGstinCount > 0) append(" Warning: $invalidGstinCount sale(s) had invalid/incomplete GSTIN and moved to B2C summary.")
            }
            base(
                kpis = listOf(
                    ReportKpi("B2B Invoices", "${rows.size}", "#1565C0"),
                    ReportKpi("B2B Taxable", rs(totTxbl), "#0F172A"),
                    ReportKpi("B2B GST", rs(totIgst + totCgst + totSgst), "#E53935"),
                    ReportKpi("Invoice Value", rs(totVal), "#15803D")
                ),
                headers = listOf("GSTIN", "Receiver Name", "Inv No", "Date", "Type", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("TOTAL", "${rows.size} B2B", "", "", "", r2(totTxbl), r2(totIgst), r2(totCgst), r2(totSgst), r2(totVal)),
                weights = listOf(1.45f, 1.4f, 0.7f, 0.9f, 0.6f, 0.9f, 0.75f, 0.75f, 0.75f, 0.95f),
                numCols = setOf(5, 6, 7, 8, 9),
                footnote = fn
            )
        }

        "gstr1_b2c" -> {
            val sales = rangedTxns.filter { it.type == "Sale" }
            data class B2cAcc(var count: Int = 0, var txbl: Double = 0.0, var igst: Double = 0.0, var cs: Double = 0.0)
            val map = sortedMapOf<String, B2cAcc>()
            var invalidGstinCount = 0; var billTaxDocs = 0; var emptyLineDocs = 0
            sales.forEach { t ->
                val gstin = partyGstinOf(t)
                if (AccountingEngine.isValidGstin(gstin)) return@forEach
                if (gstin.isNotBlank()) invalidGstinCount += 1
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val supplyType = if (t.isInterState) "Inter-State" else "Intra-State"
                if (rawLines.isEmpty()) {
                    if (filter.gstSlabFilter == "All" || gstSlabMatches(0.0, filter.gstSlabFilter)) {
                        emptyLineDocs += 1
                        val acc = map.getOrPut("$supplyType|0% (Unitemized)") { B2cAcc() }
                        acc.count += 1
                        acc.txbl += bd.netTaxable
                    }
                    return@forEach
                }
                val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                if (filter.gstSlabFilter != "All" && ls.isEmpty()) return@forEach
                ls.forEach { l ->
                    val key = "${supplyType}|${AccountingEngine.formatGstPct(l.gst)}"
                    val acc = map.getOrPut(key) { B2cAcc() }
                    acc.count += 1
                    acc.txbl += l.taxable * bd.discFactor
                    val lineTax = l.tax * bd.discFactor
                    if (t.isInterState) acc.igst += lineTax else acc.cs += lineTax
                }
                if (filter.gstSlabFilter == "All" && bd.billTaxExtra > 0.005) {
                    billTaxDocs += 1
                    val acc = map.getOrPut("$supplyType|Extra Bill Tax") { B2cAcc() }
                    acc.count += 1
                    if (t.isInterState) acc.igst += bd.billTaxExtra else acc.cs += bd.billTaxExtra
                }
            }
            var totTxbl = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0
            val rows = map.entries.map { (k, a) ->
                val parts = k.split("|")
                val (cgst, sgst) = AccountingEngine.splitCgstSgst(a.cs)
                val igst = AccountingEngine.round2(a.igst)
                val txbl = AccountingEngine.round2(a.txbl)
                val tot = AccountingEngine.round2(txbl + igst + cgst + sgst)
                totTxbl += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst
                listOf(parts[0], parts.getOrElse(1) { "0%" }, "${a.count}", r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(tot))
            }
            val grandVal = AccountingEngine.round2(totTxbl + totIgst + totCgst + totSgst)
            val fn = buildString {
                append("GSTR-1 B2CS summary (unregistered / invalid-GSTIN sales grouped by Supply Type & GST Slab).")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs sale(s).")
                if (emptyLineDocs > 0) append(" Includes $emptyLineDocs unitemized sale(s).")
                if (invalidGstinCount > 0) append(" Warning: $invalidGstinCount sale(s) had invalid/incomplete GSTIN.")
            }
            base(
                kpis = listOf(
                    ReportKpi("B2C Taxable", rs(totTxbl), "#1565C0"),
                    ReportKpi("B2C GST", rs(totIgst + totCgst + totSgst), "#E53935"),
                    ReportKpi("B2C Total", rs(grandVal), "#15803D")
                ),
                headers = listOf("Supply Type", "GST Rate", "Lines", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("TOTAL", "", "${rows.size} Slabs", r2(totTxbl), r2(totIgst), r2(totCgst), r2(totSgst), r2(grandVal)),
                weights = listOf(1.25f, 0.85f, 0.6f, 0.95f, 0.8f, 0.8f, 0.8f, 1.0f),
                numCols = setOf(2, 3, 4, 5, 6, 7),
                footnote = fn
            )
        }

        "gstr1_cdnr" -> {
            val notes = rangedTxns.filter { it.type == "Sale Return" }
            var totTxbl = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0; var totVal = 0.0
            var invalidGstinCount = 0; var billTaxDocs = 0; var emptyLineDocs = 0
            val rows = mutableListOf<List<String>>()
            notes.forEach { t ->
                val gstin = partyGstinOf(t)
                val validGstin = AccountingEngine.isValidGstin(gstin)
                if (gstin.isNotBlank() && !validGstin) invalidGstinCount += 1
                val seg = if (validGstin) "CDNR" else "CDNUR"
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val txbl: Double; val igst: Double; val cgst: Double; val sgst: Double; val noteVal: Double
                if (filter.gstSlabFilter == "All") {
                    if (rawLines.isEmpty()) emptyLineDocs += 1
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl = bd.netTaxable; igst = bd.igst; cgst = bd.cgst; sgst = bd.sgst; noteVal = t.total
                } else {
                    if (rawLines.isEmpty()) {
                        if (!gstSlabMatches(0.0, filter.gstSlabFilter)) return@forEach
                        txbl = bd.netTaxable; igst = 0.0; cgst = 0.0; sgst = 0.0; noteVal = bd.netTaxable
                    } else {
                        val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                        if (ls.isEmpty()) return@forEach
                        txbl = AccountingEngine.round2(ls.sumOf { it.taxable } * bd.discFactor)
                        val tax = AccountingEngine.round2(ls.sumOf { it.tax } * bd.discFactor)
                        if (t.isInterState) { igst = tax; cgst = 0.0; sgst = 0.0 }
                        else {
                            val (c, s) = AccountingEngine.splitCgstSgst(tax)
                            igst = 0.0; cgst = c; sgst = s
                        }
                        noteVal = AccountingEngine.round2(txbl + tax)
                    }
                }
                totTxbl += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst; totVal += noteVal
                rows.add(listOf(seg, gstin.ifBlank { "URD" }, t.partyName, t.no.ifBlank { "-" }, t.date, r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(noteVal)))
            }
            val fn = buildString {
                append("GSTR-1 Credit Notes (CDNR for valid 15-char GSTIN; CDNUR for unregistered; [PGSTIN] snapshot preserved).")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs note(s).")
                if (emptyLineDocs > 0) append(" Includes $emptyLineDocs unitemized note(s).")
                if (invalidGstinCount > 0) append(" Warning: $invalidGstinCount note(s) had invalid GSTIN (classified as CDNUR).")
            }
            base(
                kpis = listOf(
                    ReportKpi("Credit Notes", "${rows.size}", "#1565C0"),
                    ReportKpi("Taxable Return", rs(totTxbl), "#EA580C"),
                    ReportKpi("GST Reversal", rs(totIgst + totCgst + totSgst), "#E53935")
                ),
                headers = listOf("Type", "GSTIN", "Party", "Note No", "Date", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("TOTAL", "", "${rows.size}", "", "", r2(totTxbl), r2(totIgst), r2(totCgst), r2(totSgst), r2(totVal)),
                weights = listOf(0.7f, 1.35f, 1.4f, 0.7f, 0.9f, 0.9f, 0.75f, 0.75f, 0.75f, 0.95f),
                numCols = setOf(5, 6, 7, 8, 9),
                footnote = fn
            )
        }

        "gstr_1" -> {
            val sales = rangedTxns.filter { it.type == "Sale" || it.type == "Sale Return" }
            var totTaxable = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0; var totVal = 0.0
            var invalidGstinCount = 0; var billTaxDocs = 0; var emptyLineDocs = 0
            val rows = mutableListOf<List<String>>()
            sales.forEach { t ->
                val gstin = partyGstinOf(t)
                val validGstin = AccountingEngine.isValidGstin(gstin)
                if (gstin.isNotBlank() && !validGstin) invalidGstinCount += 1
                val seg = if (validGstin) "B2B" else "B2C"
                val sign = if (t.type == "Sale Return") -1.0 else 1.0
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val txbl: Double; val igst: Double; val cgst: Double; val sgst: Double; val invTotal: Double
                if (filter.gstSlabFilter == "All") {
                    if (rawLines.isEmpty()) emptyLineDocs += 1
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl = sign * bd.netTaxable
                    igst = sign * bd.igst
                    cgst = sign * bd.cgst
                    sgst = sign * bd.sgst
                    invTotal = sign * t.total
                } else {
                    if (rawLines.isEmpty()) {
                        if (!gstSlabMatches(0.0, filter.gstSlabFilter)) return@forEach
                        txbl = sign * bd.netTaxable; igst = 0.0; cgst = 0.0; sgst = 0.0; invTotal = txbl
                    } else {
                        val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                        if (ls.isEmpty()) return@forEach
                        txbl = AccountingEngine.round2(sign * ls.sumOf { it.taxable } * bd.discFactor)
                        val tax = AccountingEngine.round2(sign * ls.sumOf { it.tax } * bd.discFactor)
                        if (t.isInterState) { igst = tax; cgst = 0.0; sgst = 0.0 }
                        else {
                            val (c, s) = AccountingEngine.splitCgstSgst(tax)
                            igst = 0.0; cgst = c; sgst = s
                        }
                        invTotal = AccountingEngine.round2(txbl + tax)
                    }
                }
                totTaxable += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst; totVal += invTotal
                rows.add(listOf(seg, gstin.ifBlank { "URD" }, t.partyName, t.no.ifBlank { "-" }, t.date, r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(invTotal)))
            }
            val totTax = totIgst + totCgst + totSgst
            val fn = buildString {
                append("Reconciles with GSTR-3B & GSTR-9 (valid 15-char GSTIN; deleted-party [PGSTIN] snapshot preserved).")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs doc(s).")
                if (emptyLineDocs > 0) append(" Includes $emptyLineDocs unitemized doc(s).")
                if (invalidGstinCount > 0) append(" Warning: $invalidGstinCount doc(s) had invalid GSTIN (grouped as B2C).")
            }
            base(
                kpis = listOf(ReportKpi("Taxable Out", rs(totTaxable), "#1565C0"), ReportKpi("Output GST", rs(totTax), "#E53935"), ReportKpi("Invoice Value", rs(totVal), "#0F172A")),
                headers = listOf("Cat", "GSTIN", "Party", "Inv No", "Date", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("Tot", "", "${rows.size}", "", "", r2(totTaxable), r2(totIgst), r2(totCgst), r2(totSgst), r2(totVal)),
                weights = listOf(0.55f, 1.35f, 1.4f, 0.7f, 0.9f, 0.9f, 0.75f, 0.75f, 0.75f, 0.95f),
                numCols = setOf(5, 6, 7, 8, 9),
                footnote = fn
            )
        }

        "gstr_2" -> {
            val purch = rangedTxns.filter { it.type == "Purchase" || it.type == "Purchase Return" }
            var totTaxable = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0; var totVal = 0.0
            var invalidGstinCount = 0; var billTaxDocs = 0; var emptyLineDocs = 0
            val rows = mutableListOf<List<String>>()
            purch.forEach { t ->
                val gstin = partyGstinOf(t)
                if (gstin.isNotBlank() && !AccountingEngine.isValidGstin(gstin)) invalidGstinCount += 1
                val sign = if (t.type == "Purchase Return") -1.0 else 1.0
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val txbl: Double; val igst: Double; val cgst: Double; val sgst: Double; val invVal: Double
                if (filter.gstSlabFilter == "All") {
                    if (rawLines.isEmpty()) emptyLineDocs += 1
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl = sign * bd.netTaxable
                    igst = sign * bd.igst
                    cgst = sign * bd.cgst
                    sgst = sign * bd.sgst
                    invVal = sign * t.total
                } else {
                    if (rawLines.isEmpty()) {
                        if (!gstSlabMatches(0.0, filter.gstSlabFilter)) return@forEach
                        txbl = sign * bd.netTaxable; igst = 0.0; cgst = 0.0; sgst = 0.0; invVal = txbl
                    } else {
                        val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                        if (ls.isEmpty()) return@forEach
                        txbl = AccountingEngine.round2(sign * ls.sumOf { it.taxable } * bd.discFactor)
                        val tax = AccountingEngine.round2(sign * ls.sumOf { it.tax } * bd.discFactor)
                        if (t.isInterState) { igst = tax; cgst = 0.0; sgst = 0.0 }
                        else {
                            val (c, s) = AccountingEngine.splitCgstSgst(tax)
                            igst = 0.0; cgst = c; sgst = s
                        }
                        invVal = AccountingEngine.round2(txbl + tax)
                    }
                }
                totTaxable += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst; totVal += invVal
                rows.add(listOf(gstin.ifBlank { "URD" }, t.partyName, t.no.ifBlank { "-" }, t.date, r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(invVal)))
            }
            val totTax = totIgst + totCgst + totSgst
            val fn = buildString {
                append("Reconciles with GSTR-3B ITC & GSTR-9 (deleted-party [PGSTIN] snapshot preserved).")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs doc(s).")
                if (emptyLineDocs > 0) append(" Includes $emptyLineDocs unitemized doc(s).")
                if (invalidGstinCount > 0) append(" Warning: $invalidGstinCount bill(s) had invalid/incomplete supplier GSTIN.")
            }
            base(
                kpis = listOf(ReportKpi("Taxable In", rs(totTaxable), "#1565C0"), ReportKpi("Input ITC", rs(totTax), "#15803D"), ReportKpi("Bill Value", rs(totVal), "#0F172A")),
                headers = listOf("GSTIN", "Supplier", "Bill No", "Date", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("Total", "${rows.size}", "", "", r2(totTaxable), r2(totIgst), r2(totCgst), r2(totSgst), r2(totVal)),
                weights = listOf(1.35f, 1.5f, 0.7f, 0.9f, 0.9f, 0.75f, 0.75f, 0.75f, 0.95f),
                numCols = setOf(4, 5, 6, 7, 8),
                footnote = fn
            )
        }

        "gstr_3b", "gst_report" -> {
            val outTxns = rangedTxns.filter { it.type == "Sale" || it.type == "Sale Return" }
            val inTxns = rangedTxns.filter { it.type == "Purchase" || it.type == "Purchase Return" }
            var billTaxDocs = 0; var emptyLineDocs = 0
            fun sumGst(list: List<TxnEntity>, negType: String): Triple<Double, Double, Double> {
                var txbl = 0.0; var igst = 0.0; var cs = 0.0
                list.forEach { t ->
                    val s = if (t.type == negType) -1.0 else 1.0
                    val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl += s * bd.netTaxable
                    val tax = s * bd.netTax
                    if (t.isInterState) igst += tax else cs += tax
                }
                return Triple(txbl, igst, cs)
            }
            val (outTxbl, outIgst, outCs) = sumGst(outTxns, "Sale Return")
            val (inTxbl, inIgst, inCs) = sumGst(inTxns, "Purchase Return")
            val (outCgst, outSgst) = AccountingEngine.splitCgstSgst(outCs)
            val (inCgst, inSgst) = AccountingEngine.splitCgstSgst(inCs)
            val netIgst = AccountingEngine.round2(outIgst - inIgst)
            val netCgst = AccountingEngine.round2(outCgst - inCgst)
            val netSgst = AccountingEngine.round2(outSgst - inSgst)
            val outTot = AccountingEngine.round2(outIgst + outCgst + outSgst)
            val inTot = AccountingEngine.round2(inIgst + inCgst + inSgst)
            val net = AccountingEngine.round2(outTot - inTot)
            var exemptOut = 0.0
            outTxns.forEach { t ->
                val s = if (t.type == "Sale Return") -1.0 else 1.0
                val rawLines = safeParseLines(t.itemsJson)
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                if (rawLines.isEmpty()) {
                    emptyLineDocs += 1
                    exemptOut += s * bd.netTaxable
                } else {
                    rawLines.filter { it.gst <= 0.001 }.forEach { l ->
                        exemptOut += s * l.taxable * bd.discFactor
                    }
                }
            }
            val taxableOutOnly = outTxbl - exemptOut
            val rows = listOf(
                listOf("3.1(a) Outward Taxable Supplies", r2(taxableOutOnly), r2(outIgst), r2(outCgst), r2(outSgst), r2(outTot)),
                listOf("3.1(c) Nil-Rated / Exempt Outward", r2(exemptOut), "0.00", "0.00", "0.00", "0.00"),
                listOf("4(A) Eligible ITC (Purchases)", r2(inTxbl), r2(inIgst), r2(inCgst), r2(inSgst), r2(inTot)),
                listOf(if (net >= 0) "6.1 Net Tax Payable" else "Net ITC Carried Forward", "-", r2(netIgst), r2(netCgst), r2(netSgst), r2(net))
            )
            val fn = buildString {
                append("CGST/SGST split uses exact paise remainder rounding matching GSTR-1/GSTR-2.")
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs doc(s).")
                if (emptyLineDocs > 0) append(" $emptyLineDocs unitemized sale/return doc(s) placed in 3.1(c) Nil-Rated.")
            }
            base(
                kpis = listOf(ReportKpi("Output GST", rs(outTot), "#E53935"), ReportKpi("Input ITC", rs(inTot), "#15803D"), ReportKpi(if (net >= 0) "Net Payable" else "Net ITC", rs(abs(net)), "#1565C0")),
                headers = listOf("Section / Particulars", "Taxable", "IGST", "CGST", "SGST", "Total Tax"),
                rows = rows,
                totals = listOf("Summary", r2(outTxbl - inTxbl), r2(netIgst), r2(netCgst), r2(netSgst), r2(net)),
                weights = listOf(2.2f, 1.0f, 0.9f, 0.9f, 0.9f, 1.0f),
                numCols = setOf(1, 2, 3, 4, 5),
                footnote = fn
            )
        }

        "gst_txn_report" -> {
            val list = rangedTxns.filter {
                it.type in listOf("Sale", "Purchase", "Sale Return", "Purchase Return") &&
                    (filter.txnTypeFilter == "All" || it.type == filter.txnTypeFilter)
            }
            val rows = mutableListOf<List<String>>()
            var totTxbl = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0
            var billTaxDocs = 0; var emptyLineDocs = 0
            list.forEach { t ->
                val rawLines = safeParseLines(t.itemsJson)
                val sign = if (t.type == "Sale Return" || t.type == "Purchase Return") -1.0 else 1.0
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val txbl: Double; val igst: Double; val cgst: Double; val sgst: Double
                if (filter.gstSlabFilter == "All") {
                    if (rawLines.isEmpty()) emptyLineDocs += 1
                    if (bd.billTaxExtra > 0.005) billTaxDocs += 1
                    txbl = sign * bd.netTaxable
                    igst = sign * bd.igst
                    cgst = sign * bd.cgst
                    sgst = sign * bd.sgst
                } else {
                    if (rawLines.isEmpty()) {
                        if (!gstSlabMatches(0.0, filter.gstSlabFilter)) return@forEach
                        txbl = sign * bd.netTaxable; igst = 0.0; cgst = 0.0; sgst = 0.0
                    } else {
                        val ls = rawLines.filter { gstSlabMatches(it.gst, filter.gstSlabFilter) }
                        if (ls.isEmpty()) return@forEach
                        txbl = AccountingEngine.round2(sign * ls.sumOf { it.taxable } * bd.discFactor)
                        val tax = AccountingEngine.round2(sign * ls.sumOf { it.tax } * bd.discFactor)
                        if (t.isInterState) { igst = tax; cgst = 0.0; sgst = 0.0 }
                        else {
                            val (c, s) = AccountingEngine.splitCgstSgst(tax)
                            igst = 0.0; cgst = c; sgst = s
                        }
                    }
                }
                totTxbl += txbl; totIgst += igst; totCgst += cgst; totSgst += sgst
                rows.add(listOf(t.date, t.type, t.no.ifBlank { "-" }, t.partyName, r2(txbl), r2(igst), r2(cgst), r2(sgst), r2(txbl + igst + cgst + sgst)))
            }
            val totTax = totIgst + totCgst + totSgst
            val fn = buildString {
                if (billTaxDocs > 0) append("Includes extra bill-level tax on $billTaxDocs doc(s). ")
                if (emptyLineDocs > 0) append("Includes $emptyLineDocs unitemized doc(s).")
            }.trim()
            base(
                kpis = listOf(ReportKpi("Vouchers", "${rows.size}", "#1565C0"), ReportKpi("Taxable", rs(totTxbl), "#0F172A"), ReportKpi("Total Tax", rs(totTax), "#EA580C")),
                headers = listOf("Date", "Type", "No", "Party", "Taxable", "IGST", "CGST", "SGST", "Total"),
                rows = rows,
                totals = listOf("Total", "${rows.size}", "", "", r2(totTxbl), r2(totIgst), r2(totCgst), r2(totSgst), r2(totTxbl + totTax)),
                weights = listOf(0.95f, 0.95f, 0.7f, 1.5f, 0.9f, 0.75f, 0.75f, 0.75f, 0.95f),
                numCols = setOf(4, 5, 6, 7, 8),
                footnote = fn
            )
        }

        "gstr_9" -> {
            val sales = rangedTxns.filter { it.type == "Sale" }
            val sRet = rangedTxns.filter { it.type == "Sale Return" }
            val purch = rangedTxns.filter { it.type == "Purchase" }
            val pRet = rangedTxns.filter { it.type == "Purchase Return" }
            val sBd = sales.map { AccountingEngine.effectiveBillTaxBreakdown(it) }
            val srBd = sRet.map { AccountingEngine.effectiveBillTaxBreakdown(it) }
            val pBd = purch.map { AccountingEngine.effectiveBillTaxBreakdown(it) }
            val prBd = pRet.map { AccountingEngine.effectiveBillTaxBreakdown(it) }
            val rows = listOf(
                listOf("Pt. II (4)", "Outward Taxable Sales", "${sales.size}", r2(sBd.sumOf { it.netTaxable }), r2(sBd.sumOf { it.netTax })),
                listOf("Pt. II (4I)", "Less: Credit Notes (Sale Ret)", "${sRet.size}", r2(-srBd.sumOf { it.netTaxable }), r2(-srBd.sumOf { it.netTax })),
                listOf("Pt. III (6)", "Inward Supplies (Purchases)", "${purch.size}", r2(pBd.sumOf { it.netTaxable }), r2(pBd.sumOf { it.netTax })),
                listOf("Pt. III (7)", "Less: Debit Notes (Purch Ret)", "${pRet.size}", r2(-prBd.sumOf { it.netTaxable }), r2(-prBd.sumOf { it.netTax }))
            )
            val netOutTxbl = sBd.sumOf { it.netTaxable } - srBd.sumOf { it.netTaxable }
            val netOut = sBd.sumOf { it.netTax } - srBd.sumOf { it.netTax }
            val netIn = pBd.sumOf { it.netTax } - prBd.sumOf { it.netTax }
            val outIgst = sBd.sumOf { it.igst } - srBd.sumOf { it.igst }
            val outCs = (sBd.sumOf { it.cgst + it.sgst } - srBd.sumOf { it.cgst + it.sgst })
            val inIgst = pBd.sumOf { it.igst } - prBd.sumOf { it.igst }
            val inCs = (pBd.sumOf { it.cgst + it.sgst } - prBd.sumOf { it.cgst + it.sgst })
            val (nCgst, nSgst) = AccountingEngine.splitCgstSgst(outCs - inCs)
            val billTaxDocs = (sBd + srBd + pBd + prBd).count { it.billTaxExtra > 0.005 }
            val emptyDocs = (sales + sRet + purch + pRet).count { safeParseLines(it.itemsJson).isEmpty() }
            val totalDocs = sales.size + sRet.size + purch.size + pRet.size
            val fn = buildString {
                append("Select 'This FY' or 'Last FY' for full annual summary. ")
                append("Net IGST: ₹%.2f | CGST: ₹%.2f | SGST: ₹%.2f.".format(Locale.US, outIgst - inIgst, nCgst, nSgst))
                if (billTaxDocs > 0) append(" Includes extra bill-level tax on $billTaxDocs doc(s).")
                if (emptyDocs > 0) append(" Includes $emptyDocs unitemized doc(s).")
            }
            base(
                kpis = listOf(ReportKpi("Net Out GST", rs(netOut), "#E53935"), ReportKpi("Net ITC", rs(netIn), "#15803D"), ReportKpi("Net Liability", rs(netOut - netIn), "#1565C0")),
                headers = listOf("Table", "Particulars", "Docs", "Taxable Value", "Total Tax"),
                rows = rows,
                totals = listOf("Summary", "Annual Net GST", "$totalDocs", r2(netOutTxbl), r2(netOut - netIn)),
                weights = listOf(0.9f, 2.3f, 0.7f, 1.2f, 1.1f),
                numCols = setOf(2, 3, 4),
                footnote = fn
            )
        }

        "sale_summary_hsn", "sac_report" -> {
            val isSac = def.id == "sac_report"
            data class HsnKey(val code: String, val gst: Double, val unit: String)
            data class HsnAcc(var qty: Double = 0.0, var freeQty: Double = 0.0, var txbl: Double = 0.0, var igst: Double = 0.0, var cs: Double = 0.0)
            val map = linkedMapOf<HsnKey, HsnAcc>()
            var extraBillTaxDocs = 0
            var emptyLineDocs = 0
            rangedTxns.filter { it.type == "Sale" || it.type == "Sale Return" }.forEach { t ->
                val sign = if (t.type == "Sale Return") -1.0 else 1.0
                val bd = AccountingEngine.effectiveBillTaxBreakdown(t)
                val rawLines = safeParseLines(t.itemsJson)
                if (rawLines.isEmpty()) {
                    if (!isSac && (filter.gstSlabFilter == "All" || gstSlabMatches(0.0, filter.gstSlabFilter))) {
                        emptyLineDocs += 1
                        val acc = map.getOrPut(HsnKey("UNITEMIZED", 0.0, "-")) { HsnAcc() }
                        acc.txbl += sign * bd.netTaxable
                    }
                    return@forEach
                }
                rawLines.forEach { l ->
                    if (!gstSlabMatches(l.gst, filter.gstSlabFilter)) return@forEach
                    val itm = itemById[l.itemId]
                    val hsnVal = l.hsn.ifBlank { itm?.hsn ?: "" }.trim()
                    val isService = (itm?.type?.equals("Service", true) == true) || hsnVal.startsWith("99")
                    if (isSac && !isService) return@forEach
                    val unitClean = l.unit.trim().ifBlank { itm?.unit?.trim().orEmpty() }.ifBlank { "Pcs" }
                    val key = HsnKey(hsnVal.ifBlank { if (isSac) "99" else "NA" }, l.gst, unitClean)
                    val acc = map.getOrPut(key) { HsnAcc() }
                    val fq = l.freeQty.coerceAtLeast(0.0)
                    acc.qty += sign * (l.qty + fq)
                    acc.freeQty += sign * fq
                    acc.txbl += sign * l.taxable * bd.discFactor
                    if (t.isInterState) acc.igst += sign * l.tax * bd.discFactor else acc.cs += sign * l.tax * bd.discFactor
                }
                if (!isSac && filter.gstSlabFilter == "All" && bd.billTaxExtra > 0.005) {
                    extraBillTaxDocs += 1
                    val acc = map.getOrPut(HsnKey("BILL-TAX", 0.0, "-")) { HsnAcc() }
                    if (t.isInterState) acc.igst += sign * bd.billTaxExtra else acc.cs += sign * bd.billTaxExtra
                }
            }
            var totTxbl = 0.0; var totIgst = 0.0; var totCgst = 0.0; var totSgst = 0.0; var totFree = 0.0
            val rows = map.entries
                .sortedWith(compareBy<Map.Entry<HsnKey, HsnAcc>> { it.key.code }.thenBy { it.key.gst }.thenBy { it.key.unit.lowercase(Locale.US) })
                .map { (k, a) ->
                    val (c, s) = AccountingEngine.splitCgstSgst(a.cs)
                    val ig = AccountingEngine.round2(a.igst)
                    val tx = AccountingEngine.round2(a.txbl)
                    totTxbl += tx; totIgst += ig; totCgst += c; totSgst += s; totFree += a.freeQty
                    val qtyDisp = if (k.unit == "-") "-" else "${fmtHsnQty(a.qty)} ${k.unit}"
                    listOf(k.code, AccountingEngine.formatGstPct(k.gst), qtyDisp, r2(tx), r2(ig), r2(c), r2(s), r2(ig + c + s))
                }
            val totTax = totIgst + totCgst + totSgst
            val fn = buildString {
                if (isSac) append("Lists items marked as Service or having SAC codes starting with 99. ")
                append("Grouped by (${if (isSac) "SAC" else "HSN"}, GST%, Unit) with exact CGST/SGST rounding.")
                if (abs(totFree) > 0.001) append(" Qty includes net free goods (${fmtHsnQty(totFree)} billing units).")
                if (extraBillTaxDocs > 0) append(" BILL-TAX row reconciles extra bill-level tax from $extraBillTaxDocs doc(s).")
                if (emptyLineDocs > 0) append(" UNITEMIZED row includes $emptyLineDocs bill(s) without line items.")
            }
            base(
                kpis = listOf(ReportKpi(if (isSac) "SAC Codes" else "HSN Groups", "${rows.size}", "#1565C0"), ReportKpi("Taxable", rs(totTxbl), "#0F172A"), ReportKpi("Total Tax", rs(totTax), "#EA580C")),
                headers = listOf(if (isSac) "SAC" else "HSN", "GST%", "Qty", "Taxable", "IGST", "CGST", "SGST", "Total Tax"),
                rows = rows,
                totals = listOf("Total", "", "", r2(totTxbl), r2(totIgst), r2(totCgst), r2(totSgst), r2(totTax)),
                weights = listOf(1.1f, 0.7f, 0.95f, 1.0f, 0.85f, 0.85f, 0.85f, 0.95f),
                numCols = setOf(3, 4, 5, 6, 7),
                footnote = fn
            )
        }

        else -> null
    }
}


fun buildGstr1ExcelSheets(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    godowns: List<GodownEntity>,
    filter: ReportFilterState
): List<Pair<String, ReportDataset>> {
    val specs = listOf(
        "B2B" to "gstr1_b2b",
        "B2C" to "gstr1_b2c",
        "CDNR" to "gstr1_cdnr",
        "HSN" to "sale_summary_hsn"
    )
    return specs.mapNotNull { (tabName, repId) ->
        val def = ALL_REPORT_DEFS.find { it.id == repId } ?: return@mapNotNull null
        tabName to buildReportDataset(
            def = def,
            firm = firm,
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
            filter = filter
        )
    }
}

fun buildGstr2ExcelSheets(
    firm: FirmEntity,
    parties: List<PartyEntity>,
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    boms: List<BomEntity>,
    banks: List<BankEntity>,
    productions: List<ProductionEntity>,
    cheques: List<ChequeEntity>,
    loans: List<LoanEntity>,
    assets: List<AssetEntity>,
    godowns: List<GodownEntity>,
    filter: ReportFilterState
): List<Pair<String, ReportDataset>> {
    val specs = listOf(
        "GSTR-2" to "gstr_2",
        "GSTR-3B" to "gstr_3b",
        "GST-Rates" to "gst_rate_report"
    )
    return specs.mapNotNull { (tabName, repId) ->
        val def = ALL_REPORT_DEFS.find { it.id == repId } ?: return@mapNotNull null
        tabName to buildReportDataset(
            def = def,
            firm = firm,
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
            filter = filter
        )
    }
}
