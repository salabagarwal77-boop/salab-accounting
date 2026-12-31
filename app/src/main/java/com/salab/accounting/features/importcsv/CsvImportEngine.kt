package com.salab.accounting.features.importcsv

import java.util.Locale
import kotlin.math.abs

enum class CsvImportDuplicateMode(val id: String, val label: String) {
    SKIP("skip", "Skip Duplicates"),
    UPDATE("update", "Update Existing")
}

data class ParsedPartyImportRow(
    val rowNumber: Int,
    val name: String,
    val phone: String = "",
    val gstin: String = "",
    val addr: String = "",
    val shipAddr: String = "",
    val state: String = "09-Uttar Pradesh",
    val groupName: String = "General",
    val openingBalance: Double = 0.0, // Positive = Receivable (To Get / Dr), Negative = Payable (To Give / Cr)
    val creditLimit: Double = 0.0
)

data class ParsedItemImportRow(
    val rowNumber: Int,
    val name: String,
    val type: String = "Goods",
    val code: String = "",
    val hsn: String = "",
    val gstPct: Double = 0.0,
    val unit: String = "Pcs",
    val secUnit: String = "",
    val conv: Double = 0.0,
    val saleRate: Double = 0.0,
    val wholeRate: Double = 0.0,
    val purchRate: Double = 0.0,
    val openingStock: Double = 0.0,
    val minStock: Double = 0.0
)

data class CsvImportPreview<T>(
    val detectedDelimiter: Char,
    val detectedHeaders: List<String>,
    val rowsToAdd: List<T>,
    val rowsToUpdate: List<T>,
    val skippedCount: Int,
    val errors: List<String>
)

/**
 * Pure-JVM RFC-4180 CSV/TSV parser & Indian accounting column mapper (Tally / BUSY / Vyapar / Excel CSV UTF-8).
 * Zero external libraries & zero Android dependencies.
 */
object CsvImportEngine {

    private fun stripBom(raw: String): String =
        if (raw.startsWith('\uFEFF')) raw.substring(1) else raw

    fun detectDelimiter(rawText: String): Char {
        val clean = stripBom(rawText)
        val firstLine = clean.lineSequence().firstOrNull { it.isNotBlank() } ?: return ','
        var commas = 0
        var semis = 0
        var tabs = 0
        var inQuotes = false
        for (ch in firstLine) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                !inQuotes && ch == ',' -> commas++
                !inQuotes && ch == ';' -> semis++
                !inQuotes && ch == '\t' -> tabs++
            }
        }
        return when {
            tabs >= commas && tabs >= semis && tabs > 0 -> '\t'
            semis > commas && semis > 0 -> ';'
            else -> ','
        }
    }

    /**
     * Full RFC-4180 CSV/TSV parser supporting quoted fields, escaped quotes (""), and embedded newlines.
     */
    fun parseCsvGrid(rawText: String, delimiter: Char = detectDelimiter(rawText)): List<List<String>> {
        val text = stripBom(rawText)
        if (text.isBlank()) return emptyList()
        val rows = mutableListOf<List<String>>()
        var curRow = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        val n = text.length

        while (i < n) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < n && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    delimiter -> {
                        curRow.add(field.toString().trim())
                        field.clear()
                    }
                    '\r' -> {
                        curRow.add(field.toString().trim())
                        field.clear()
                        if (curRow.any { it.isNotEmpty() }) rows.add(curRow)
                        curRow = mutableListOf()
                        if (i + 1 < n && text[i + 1] == '\n') i++
                    }
                    '\n' -> {
                        curRow.add(field.toString().trim())
                        field.clear()
                        if (curRow.any { it.isNotEmpty() }) rows.add(curRow)
                        curRow = mutableListOf()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        curRow.add(field.toString().trim())
        if (curRow.any { it.isNotEmpty() }) rows.add(curRow)
        return rows
    }

    private fun normHeader(h: String): String =
        h.trim().lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "")

    private fun findCol(headers: List<String>, aliases: Set<String>): Int {
        val normed = headers.map { normHeader(it) }
        for (a in aliases) {
            val idx = normed.indexOf(a)
            if (idx >= 0) return idx
        }
        // Fallback: substring match for unambiguous labels
        for (a in aliases) {
            if (a.length < 4) continue
            val idx = normed.indexOfFirst { it.contains(a) }
            if (idx >= 0) return idx
        }
        return -1
    }

    private fun parseCleanDouble(raw: String): Double {
        val cleaned = raw.trim()
            .replace("₹", "")
            .replace("Rs.", "", ignoreCase = true)
            .replace("Rs", "", ignoreCase = true)
            .replace("%", "")
            .replace(",", "")
            .trim()
        if (cleaned.isEmpty()) return 0.0
        val v = cleaned.toDoubleOrNull() ?: return Double.NaN
        return if (v.isFinite()) v else Double.NaN
    }

    fun parsePartiesCsv(
        rawText: String,
        existingPartyNamesLower: Set<String>,
        duplicateMode: CsvImportDuplicateMode = CsvImportDuplicateMode.SKIP,
        defaultState: String = "09-Uttar Pradesh"
    ): CsvImportPreview<ParsedPartyImportRow> {
        val delim = detectDelimiter(rawText)
        val grid = parseCsvGrid(rawText, delim)
        if (grid.isEmpty()) {
            return CsvImportPreview(delim, emptyList(), emptyList(), emptyList(), 0, listOf("File ya text khali hai."))
        }
        val headers = grid.first()
        val cName = findCol(headers, setOf("name", "partyname", "customername", "suppliername", "ledgername", "party"))
        if (cName < 0) {
            return CsvImportPreview(delim, headers, emptyList(), emptyList(), 0, listOf("Name / Party Name column nahi mila."))
        }
        val cPhone = findCol(headers, setOf("phone", "mobile", "mobileno", "phoneno", "contact", "whatsapp"))
        val cGstin = findCol(headers, setOf("gstin", "gstno", "gstnumber", "gst"))
        val cAddr = findCol(headers, setOf("address", "billingaddress", "addr"))
        val cShip = findCol(headers, setOf("shippingaddress", "shipaddr", "deliveryaddress"))
        val cState = findCol(headers, setOf("state", "placeofsupply", "pos"))
        val cGroup = findCol(headers, setOf("group", "groupname", "partygroup", "area", "route"))
        val cBal = findCol(headers, setOf("openingbalance", "balance", "bal", "openingbal", "closingbalance"))
        val cBalType = findCol(headers, setOf("balancetype", "drcr", "type", "openingtype"))
        val cLimit = findCol(headers, setOf("creditlimit", "limit"))

        fun cell(row: List<String>, idx: Int): String =
            if (idx in row.indices) row[idx].trim() else ""

        val toAdd = mutableListOf<ParsedPartyImportRow>()
        val toUpdate = mutableListOf<ParsedPartyImportRow>()
        val errors = mutableListOf<String>()
        var skipped = 0
        val seenInBatch = HashSet<String>()

        for (rIdx in 1 until grid.size) {
            val row = grid[rIdx]
            val lineNo = rIdx + 1
            val name = cell(row, cName)
            if (name.isBlank()) {
                errors.add("Row $lineNo: Party Name khali hai (skipped).")
                continue
            }
            val key = name.lowercase(Locale.US)
            if (key in seenInBatch) {
                skipped++
                continue
            }
            seenInBatch.add(key)

            val rawBal = cell(row, cBal)
            var bal = parseCleanDouble(rawBal)
            if (bal.isNaN()) {
                errors.add("Row $lineNo ($name): Invalid Opening Balance '$rawBal'.")
                continue
            }
            val balTypeRaw = cell(row, cBalType).lowercase(Locale.US)
            if (balTypeRaw.contains("cr") || balTypeRaw.contains("pay") || balTypeRaw.contains("give") || balTypeRaw.contains("dena")) {
                bal = -abs(bal)
            } else if (balTypeRaw.contains("dr") || balTypeRaw.contains("rec") || balTypeRaw.contains("get") || balTypeRaw.contains("lena")) {
                bal = abs(bal)
            }
            val rawLim = cell(row, cLimit)
            val lim = parseCleanDouble(rawLim).let { if (it.isNaN()) 0.0 else it.coerceAtLeast(0.0) }

            val parsed = ParsedPartyImportRow(
                rowNumber = lineNo,
                name = name,
                phone = cell(row, cPhone),
                gstin = cell(row, cGstin).uppercase(Locale.US),
                addr = cell(row, cAddr),
                shipAddr = cell(row, cShip),
                state = cell(row, cState).ifBlank { defaultState },
                groupName = cell(row, cGroup).ifBlank { "General" },
                openingBalance = bal,
                creditLimit = lim
            )
            if (key in existingPartyNamesLower) {
                if (duplicateMode == CsvImportDuplicateMode.UPDATE) toUpdate.add(parsed) else skipped++
            } else {
                toAdd.add(parsed)
            }
        }
        return CsvImportPreview(delim, headers, toAdd, toUpdate, skipped, errors)
    }

    fun parseItemsCsv(
        rawText: String,
        existingItemNamesLower: Set<String>,
        existingItemCodesLower: Set<String> = emptySet(),
        duplicateMode: CsvImportDuplicateMode = CsvImportDuplicateMode.SKIP
    ): CsvImportPreview<ParsedItemImportRow> {
        val delim = detectDelimiter(rawText)
        val grid = parseCsvGrid(rawText, delim)
        if (grid.isEmpty()) {
            return CsvImportPreview(delim, emptyList(), emptyList(), emptyList(), 0, listOf("File ya text khali hai."))
        }
        val headers = grid.first()
        val cName = findCol(headers, setOf("name", "itemname", "productname", "product", "item"))
        if (cName < 0) {
            return CsvImportPreview(delim, headers, emptyList(), emptyList(), 0, listOf("Item Name column nahi mila."))
        }
        val cType = findCol(headers, setOf("type", "itemtype", "categorytype"))
        val cCode = findCol(headers, setOf("code", "itemcode", "barcode", "sku"))
        val cHsn = findCol(headers, setOf("hsn", "sac", "hsnsac", "hsncode", "saccode"))
        val cGst = findCol(headers, setOf("gst", "gstpercent", "gstpct", "tax", "taxrate", "taxslab"))
        val cUnit = findCol(headers, setOf("unit", "uom", "primaryunit", "baseunit"))
        val cSecUnit = findCol(headers, setOf("secunit", "secondaryunit", "altunit"))
        val cConv = findCol(headers, setOf("conv", "conversion", "conversionrate", "packsize"))
        val cSale = findCol(headers, setOf("salerate", "saleprice", "mrp", "price", "retailrate", "sellingprice"))
        val cWhole = findCol(headers, setOf("wholesalerate", "wholerate", "wholesaleprice", "wsrate", "dealerprice"))
        val cPurch = findCol(headers, setOf("purchaserate", "purchrate", "purchaseprice", "cost", "costrate"))
        val cStock = findCol(headers, setOf("openingstock", "stock", "qty", "quantity", "openingqty"))
        val cMin = findCol(headers, setOf("minstock", "minimumstock", "reorderlevel", "reorder"))

        fun cell(row: List<String>, idx: Int): String =
            if (idx in row.indices) row[idx].trim() else ""

        val toAdd = mutableListOf<ParsedItemImportRow>()
        val toUpdate = mutableListOf<ParsedItemImportRow>()
        val errors = mutableListOf<String>()
        var skipped = 0
        val seenNames = HashSet<String>()

        for (rIdx in 1 until grid.size) {
            val row = grid[rIdx]
            val lineNo = rIdx + 1
            val name = cell(row, cName)
            if (name.isBlank()) {
                errors.add("Row $lineNo: Item Name khali hai (skipped).")
                continue
            }
            val key = name.lowercase(Locale.US)
            if (key in seenNames) {
                skipped++
                continue
            }
            seenNames.add(key)

            val rawSale = cell(row, cSale)
            val saleRate = parseCleanDouble(rawSale)
            if (saleRate.isNaN()) {
                errors.add("Row $lineNo ($name): Invalid Sale Rate '$rawSale'.")
                continue
            }
            val gstPct = parseCleanDouble(cell(row, cGst)).let { if (it.isNaN()) 0.0 else it.coerceIn(0.0, 100.0) }
            val wholeRate = parseCleanDouble(cell(row, cWhole)).let { if (it.isNaN()) 0.0 else it.coerceAtLeast(0.0) }
            val purchRate = parseCleanDouble(cell(row, cPurch)).let { if (it.isNaN()) 0.0 else it.coerceAtLeast(0.0) }
            val openStock = parseCleanDouble(cell(row, cStock)).let { if (it.isNaN()) 0.0 else it }
            val minStock = parseCleanDouble(cell(row, cMin)).let { if (it.isNaN()) 0.0 else it.coerceAtLeast(0.0) }
            val conv = parseCleanDouble(cell(row, cConv)).let { if (it.isNaN()) 0.0 else it.coerceAtLeast(0.0) }
            val rawType = cell(row, cType)
            val itemType = if (rawType.equals("Service", true) || rawType.equals("Services", true)) "Service" else "Goods"
            val codeVal = cell(row, cCode)

            val parsed = ParsedItemImportRow(
                rowNumber = lineNo,
                name = name,
                type = itemType,
                code = codeVal,
                hsn = cell(row, cHsn),
                gstPct = gstPct,
                unit = cell(row, cUnit).ifBlank { "Pcs" },
                secUnit = cell(row, cSecUnit),
                conv = conv,
                saleRate = saleRate.coerceAtLeast(0.0),
                wholeRate = wholeRate,
                purchRate = purchRate,
                openingStock = if (itemType == "Service") 0.0 else openStock,
                minStock = if (itemType == "Service") 0.0 else minStock
            )
            val isDup = key in existingItemNamesLower ||
                (codeVal.isNotBlank() && codeVal.lowercase(Locale.US) in existingItemCodesLower)
            if (isDup) {
                if (duplicateMode == CsvImportDuplicateMode.UPDATE) toUpdate.add(parsed) else skipped++
            } else {
                toAdd.add(parsed)
            }
        }
        return CsvImportPreview(delim, headers, toAdd, toUpdate, skipped, errors)
    }

    fun buildPartiesTemplateCsv(): String =
        "\uFEFF" + listOf(
            "Party Name,Phone,GSTIN,Address,Shipping Address,State,Group,Opening Balance,Balance Type,Credit Limit",
            "\"Rama Hosiery, Agra\",9876543210,09ABCDE1234F1Z5,Balkeshwar Road,,09-Uttar Pradesh,Wholesale,25000,Dr,100000",
            "Shree Cotton Mills,9811122233,07FGHIJ5678K1Z2,Chandni Chowk,,07-Delhi,Suppliers,18000,Cr,0"
        ).joinToString("\n") + "\n"

    fun buildItemsTemplateCsv(): String =
        "\uFEFF" + listOf(
            "Item Name,Type,Barcode,HSN,GST%,Unit,Sec Unit,Conv,Sale Rate,Wholesale Rate,Purchase Rate,Opening Stock,Min Stock",
            "Cotton Vest 85,Goods,2000000001014,6109,5,Box,Pcs,10,550,480,390,40,10",
            "Courier Charges,Service,,9968,18,Nos,,,150,0,0,0,0"
        ).joinToString("\n") + "\n"
}
