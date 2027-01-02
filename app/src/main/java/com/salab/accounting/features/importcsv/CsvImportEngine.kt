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
    val creditLimit: Double = 0.0,
    val balanceProvided: Boolean = false,
    val creditLimitProvided: Boolean = false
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
    val minStock: Double = 0.0,
    val gstProvided: Boolean = false,
    val unitProvided: Boolean = false,
    val typeProvided: Boolean = false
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

    private val GST_STATES = listOf(
        "01-Jammu & Kashmir", "02-Himachal Pradesh", "03-Punjab", "04-Chandigarh",
        "05-Uttarakhand", "06-Haryana", "07-Delhi", "08-Rajasthan",
        "09-Uttar Pradesh", "10-Bihar", "11-Sikkim", "12-Arunachal Pradesh",
        "13-Nagaland", "14-Manipur", "15-Mizoram", "16-Tripura",
        "17-Meghalaya", "18-Assam", "19-West Bengal", "20-Jharkhand",
        "21-Odisha", "22-Chhattisgarh", "23-Madhya Pradesh", "24-Gujarat",
        "26-Dadra & Nagar Haveli", "27-Maharashtra", "29-Karnataka", "30-Goa",
        "31-Lakshadweep", "32-Kerala", "33-Tamil Nadu", "34-Puducherry",
        "35-Andaman & Nicobar", "36-Telangana", "37-Andhra Pradesh", "38-Ladakh",
        "96-Foreign Country", "97-Other Territory"
    )

    fun normalizeGstState(rawState: String, fallback: String = "09-Uttar Pradesh"): String {
        val clean = rawState.trim()
        val fb = fallback.trim().ifBlank { "09-Uttar Pradesh" }
        val normalizedFb = GST_STATES.firstOrNull {
            it.equals(fb, true) || it.substringAfter("-", it).equals(fb, true)
        } ?: GST_STATES.firstOrNull {
            fb.length >= 2 && fb.take(2).all { c -> c.isDigit() } && it.startsWith("${fb.take(2)}-")
        } ?: fb
        if (clean.isBlank()) return normalizedFb
        GST_STATES.firstOrNull { it.equals(clean, true) }?.let { return it }
        GST_STATES.firstOrNull { it.substringAfter("-", it).equals(clean, true) }?.let { return it }
        if (clean.length >= 2 && clean.take(2).all { it.isDigit() }) {
            GST_STATES.firstOrNull { it.startsWith("${clean.take(2)}-") }?.let { return it }
        }
        return clean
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
            val limProvided = cLimit >= 0 && rawLim.isNotBlank()
            val limParsed = parseCleanDouble(rawLim)
            if (limProvided && (limParsed.isNaN() || limParsed < 0.0)) {
                errors.add("Row $lineNo ($name): Invalid Credit Limit '$rawLim'.")
                continue
            }
            val lim = if (limProvided) limParsed else 0.0
            val gstinNorm = cell(row, cGstin).uppercase(Locale.US).filter { it.isLetterOrDigit() }
            val stateRaw = cell(row, cState).ifBlank {
                if (gstinNorm.length >= 2 && gstinNorm.take(2).all { it.isDigit() }) gstinNorm.take(2) else ""
            }
            val balProvided = cBal >= 0 && rawBal.isNotBlank()

            val parsed = ParsedPartyImportRow(
                rowNumber = lineNo,
                name = name,
                phone = cell(row, cPhone),
                gstin = gstinNorm,
                addr = cell(row, cAddr),
                shipAddr = cell(row, cShip),
                state = normalizeGstState(stateRaw, defaultState),
                groupName = cell(row, cGroup).ifBlank { "General" },
                openingBalance = bal,
                creditLimit = lim,
                balanceProvided = balProvided,
                creditLimitProvided = limProvided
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
        val seenCodes = HashSet<String>()

        for (rIdx in 1 until grid.size) {
            val row = grid[rIdx]
            val lineNo = rIdx + 1
            val name = cell(row, cName)
            if (name.isBlank()) {
                errors.add("Row $lineNo: Item Name khali hai (skipped).")
                continue
            }
            val codeVal = cell(row, cCode)
            val key = name.lowercase(Locale.US)
            val codeKey = codeVal.lowercase(Locale.US)
            if (key in seenNames) {
                skipped++
                continue
            }
            if (codeKey.isNotEmpty() && codeKey in seenCodes) {
                errors.add("Row $lineNo ($name): Duplicate barcode/code '$codeVal' within CSV (skipped).")
                continue
            }

            val rawSale = cell(row, cSale)
            val saleRate = parseCleanDouble(rawSale)
            if (saleRate.isNaN() || saleRate < 0.0) {
                errors.add("Row $lineNo ($name): Invalid Sale Rate '$rawSale'.")
                continue
            }
            val rawGst = cell(row, cGst)
            val gstProvided = cGst >= 0 && rawGst.isNotBlank()
            val gstParsed = parseCleanDouble(rawGst)
            if (gstProvided && (gstParsed.isNaN() || gstParsed !in 0.0..100.0)) {
                errors.add("Row $lineNo ($name): Invalid GST% '$rawGst' (0-100).")
                continue
            }
            val rawWhole = cell(row, cWhole)
            val wholeParsed = parseCleanDouble(rawWhole)
            if (cWhole >= 0 && rawWhole.isNotBlank() && (wholeParsed.isNaN() || wholeParsed < 0.0)) {
                errors.add("Row $lineNo ($name): Invalid Wholesale Rate '$rawWhole'.")
                continue
            }
            val rawPurch = cell(row, cPurch)
            val purchParsed = parseCleanDouble(rawPurch)
            if (cPurch >= 0 && rawPurch.isNotBlank() && (purchParsed.isNaN() || purchParsed < 0.0)) {
                errors.add("Row $lineNo ($name): Invalid Purchase Rate '$rawPurch'.")
                continue
            }
            val rawStock = cell(row, cStock)
            val stockParsed = parseCleanDouble(rawStock)
            if (cStock >= 0 && rawStock.isNotBlank() && stockParsed.isNaN()) {
                errors.add("Row $lineNo ($name): Invalid Opening Stock '$rawStock'.")
                continue
            }
            val rawMin = cell(row, cMin)
            val minParsed = parseCleanDouble(rawMin)
            if (cMin >= 0 && rawMin.isNotBlank() && (minParsed.isNaN() || minParsed < 0.0)) {
                errors.add("Row $lineNo ($name): Invalid Min Stock '$rawMin'.")
                continue
            }
            val rawConv = cell(row, cConv)
            val convParsed = parseCleanDouble(rawConv)
            if (cConv >= 0 && rawConv.isNotBlank() && (convParsed.isNaN() || convParsed < 0.0)) {
                errors.add("Row $lineNo ($name): Invalid Conversion '$rawConv'.")
                continue
            }

            seenNames.add(key)
            if (codeKey.isNotEmpty()) seenCodes.add(codeKey)

            val rawType = cell(row, cType)
            val typeProvided = cType >= 0 && rawType.isNotBlank()
            val itemType = if (rawType.equals("Service", true) || rawType.equals("Services", true)) "Service" else "Goods"
            val rawUnit = cell(row, cUnit)
            val unitProvided = cUnit >= 0 && rawUnit.isNotBlank()
            val gstPct = if (gstProvided) gstParsed else 0.0
            val wholeRate = if (wholeParsed.isNaN()) 0.0 else wholeParsed
            val purchRate = if (purchParsed.isNaN()) 0.0 else purchParsed
            val openStock = if (stockParsed.isNaN()) 0.0 else stockParsed
            val minStock = if (minParsed.isNaN()) 0.0 else minParsed
            val conv = if (convParsed.isNaN()) 0.0 else convParsed

            val parsed = ParsedItemImportRow(
                rowNumber = lineNo,
                name = name,
                type = itemType,
                code = codeVal,
                hsn = cell(row, cHsn),
                gstPct = gstPct,
                unit = rawUnit.ifBlank { "Pcs" },
                secUnit = cell(row, cSecUnit),
                conv = conv,
                saleRate = saleRate,
                wholeRate = wholeRate,
                purchRate = purchRate,
                openingStock = if (itemType == "Service") 0.0 else openStock,
                minStock = if (itemType == "Service") 0.0 else minStock,
                gstProvided = gstProvided,
                unitProvided = unitProvided,
                typeProvided = typeProvided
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
