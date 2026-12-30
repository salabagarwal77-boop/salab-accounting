package com.salab.accounting.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import com.salab.accounting.ui.AppPrefs
import com.salab.accounting.ui.ItemExtraMeta
import com.salab.accounting.ui.PartyExtraMeta
import com.salab.accounting.ui.PartySettings
import com.salab.accounting.ui.BillLine
import com.salab.accounting.ui.BomExtraCost
import com.salab.accounting.ui.BomMaterial
import com.salab.accounting.ui.parseBomExtras
import com.salab.accounting.ui.parseBomMaterials
import com.salab.accounting.ui.parseTransportDetails
import com.salab.accounting.ui.parseTxnMeta
import com.salab.accounting.ui.parseVariants
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import com.salab.accounting.data.NativeExportUtils.RateCardVariantRow
import com.salab.accounting.data.NativeExportUtils.RateCardItemBlock
import com.salab.accounting.data.NativeExportUtils.RateCardRangeSection

private fun fmtRateCardNum(v: Double): String =
    if (v % 1.0 == 0.0) "%.0f".format(Locale.US, v) else "%.2f".format(Locale.US, v)

private fun apparelSizeRank(s: String): Int? = when (s.trim().uppercase(Locale.US)) {
    "XXS", "2XS" -> 1
    "XS" -> 2
    "S", "SMALL" -> 3
    "M", "MEDIUM" -> 4
    "L", "LARGE" -> 5
    "XL" -> 6
    "XXL", "2XL" -> 7
    "XXXL", "3XL" -> 8
    "4XL" -> 9
    "5XL" -> 10
    "FREE", "FREE SIZE", "FS" -> 99
    else -> null
}

internal fun NativeExportUtils.compareSizeNamesImpl(a: String, b: String): Int {
    val na = Regex("^(\\d+(?:\\.\\d+)?)").find(a.trim())?.value?.let { AccountingEngine.parseFiniteDoubleOrNull(it) }
    val nb = Regex("^(\\d+(?:\\.\\d+)?)").find(b.trim())?.value?.let { AccountingEngine.parseFiniteDoubleOrNull(it) }
    if (na != null && nb != null) {
        val c = na.compareTo(nb)
        return if (c != 0) c else a.compareTo(b, ignoreCase = true)
    }
    if (na != null) return -1
    if (nb != null) return 1
    val ra = apparelSizeRank(a)
    val rb = apparelSizeRank(b)
    if (ra != null && rb != null) return ra.compareTo(rb)
    if (ra != null) return -1
    if (rb != null) return 1
    return a.compareTo(b, ignoreCase = true)
}

internal fun NativeExportUtils.derivePackingLabelsImpl(item: ItemEntity, meta: ItemExtraMeta): Pair<String, String> {
    val custom = meta.packingLabel?.trim().orEmpty()
    if (custom.isNotEmpty()) {
        return custom to custom
    }
    if (item.secUnit.isNotBlank() && item.conv > 0.0) {
        val convStr = fmtRateCardNum(item.conv)
        val u = item.unit.trim().replaceFirstChar { it.uppercase() }
        val su = item.secUnit.trim().replaceFirstChar { it.uppercase() }
        return if (item.name.contains("LOOSE", ignoreCase = true)) {
            "$convStr $su Poly Packing" to "$convStr $su Poly Pack"
        } else {
            "$convStr $su $u Packing" to "$convStr $su / $u"
        }
    }
    val fallback = item.unit.trim().ifBlank { "Unit" }
    return fallback to fallback
}

internal fun NativeExportUtils.buildRateCardSectionsImpl(
    context: Context,
    items: List<ItemEntity>,
    isWholesale: Boolean
): List<RateCardRangeSection> {
    if (items.isEmpty()) return emptyList()

    // First pass: count leading-word prefixes so smart auto-grouping works without bogus 1-item ranges
    val prefixCounts = mutableMapOf<String, Int>()
    val itemMetas = items.associate { it.id to AppPrefs.getItemMeta(context, it.id) }
    items.forEach { itm ->
        val meta = itemMetas[itm.id] ?: ItemExtraMeta()
        if (meta.rateRangeGroup.isNullOrBlank()) {
            val pfx = Regex("^[A-Za-z0-9]+").find(itm.name.trim())?.value?.uppercase(Locale.US).orEmpty()
            if (pfx.length >= 2) {
                prefixCounts[pfx] = (prefixCounts[pfx] ?: 0) + 1
            }
        }
    }
    val hasAnyMultiPrefix = prefixCounts.values.any { it >= 2 }

    val groupedBlocks = linkedMapOf<String, MutableList<RateCardItemBlock>>()

    items.forEach { itm ->
        val meta = itemMetas[itm.id] ?: ItemExtraMeta()
        val (packHdr, packCell) = derivePackingLabels(itm, meta)
        val defaultRemark = meta.rateRemark?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (isWholesale || meta.saleTaxIncl) "GST Included" else if (itm.gst > 0.0) "GST ${fmtRateCardNum(itm.gst)}% Extra" else "Net Rate"

        val explicitRange = meta.rateRangeGroup?.trim()?.takeIf { it.isNotEmpty() }?.uppercase(Locale.US)
        val rangeKey = if (explicitRange != null) {
            explicitRange
        } else {
            val pfx = Regex("^[A-Za-z0-9]+").find(itm.name.trim())?.value?.uppercase(Locale.US).orEmpty()
            when {
                pfx.isNotEmpty() && (prefixCounts[pfx] ?: 0) >= 2 -> "$pfx RANGE"
                hasAnyMultiPrefix -> "OTHER ITEMS"
                else -> "RATE LIST"
            }
        }

        val rawVariants = parseVariants(itm.variantsJson)
            .filterNot { it.name.trim().equals("Unassigned", ignoreCase = true) }
            .sortedWith { a, b -> compareSizeNames(a.name, b.name) }

        val rows: List<RateCardVariantRow> = if (rawVariants.isEmpty()) {
            val baseR = if (isWholesale && itm.wholeRate > 0.0) itm.wholeRate else itm.saleRate
            listOf(
                RateCardVariantRow(
                    sizesLabel = "Standard",
                    rate = baseR,
                    packing = packCell,
                    remark = defaultRemark,
                    sizeNames = emptyList()
                )
            )
        } else {
            // Group sizes having identical effective rate (rounded to paise) & remark
            val bucket = linkedMapOf<Pair<Long, String>, MutableList<String>>()
            val rateByKey = mutableMapOf<Pair<Long, String>, Double>()
            rawVariants.forEach { v ->
                val effRate = if (isWholesale) {
                    when {
                        v.wholeRate > 0.0 -> v.wholeRate
                        v.rate > 0.0 -> v.rate
                        itm.wholeRate > 0.0 -> itm.wholeRate
                        else -> itm.saleRate
                    }
                } else {
                    if (v.rate > 0.0) v.rate else itm.saleRate
                }
                val effRemark = v.remark?.trim()?.takeIf { it.isNotEmpty() } ?: defaultRemark
                val key = (effRate * 100.0).roundToLong() to effRemark
                bucket.getOrPut(key) { mutableListOf() }.add(v.name.trim())
                rateByKey.putIfAbsent(key, effRate)
            }
            bucket.entries
                .sortedWith(
                    compareBy<Map.Entry<Pair<Long, String>, MutableList<String>>> { it.key.first }
                        .thenComparator { e1, e2 ->
                            compareSizeNames(e1.value.firstOrNull().orEmpty(), e2.value.firstOrNull().orEmpty())
                        }
                )
                .map { (key, sNames) ->
                    RateCardVariantRow(
                        sizesLabel = sNames.joinToString(", "),
                        rate = rateByKey[key] ?: (key.first / 100.0),
                        packing = packCell,
                        remark = key.second,
                        sizeNames = sNames.toList()
                    )
                }
        }

        val block = RateCardItemBlock(
            item = itm,
            heading = itm.name.trim().uppercase(Locale.US),
            packingHeader = packHdr,
            packingCell = packCell,
            rows = rows,
            rangeKey = rangeKey
        )
        groupedBlocks.getOrPut(rangeKey) { mutableListOf() }.add(block)
    }

    // Put "OTHER ITEMS" last for clean presentation
    val orderedEntries = groupedBlocks.entries.sortedBy { if (it.key == "OTHER ITEMS") 1 else 0 }
    return orderedEntries.mapIndexed { idx, entry ->
        RateCardRangeSection(
            index = idx + 1,
            title = entry.key,
            items = entry.value
        )
    }
}

internal fun NativeExportUtils.generateRateCardPdfImpl(context: Context, firm: FirmEntity, items: List<ItemEntity>, isWholesale: Boolean) {
    var logoBmp: Bitmap? = null
    var pdfDocRef: PdfDocument? = null
    try {
        val hiddenIds = com.salab.accounting.ui.AppPrefs.getRateCardHiddenItemIds(context, firm.id)
        val printableItems = items.filterNot { it.id in hiddenIds }
        val sections = buildRateCardSections(context, printableItems, isWholesale)
        val pageW = 595f
        val pageH = 842f
        val leftX = 30f
        val rightX = 565f
        val contentW = rightX - leftX // 535f
        val topMargin = 32f
        val footerY = pageH - 24f
        val maxBodyY = footerY - 18f

        // Exact column positions matching reference rate list (535pt content width)
        val colSizeX = leftX + 8f
        val colSizeMaxW = 148f
        val colRateRight = leftX + 224f
        val colPackX = leftX + 238f
        val colPackMaxW = 102f
        val colRemX = leftX + 348f
        val colRemMaxW = contentW - 356f

        val navyColor = Color.parseColor("#0F2942")
        val crimsonColor = Color.parseColor("#9F1239")
        val subBgColor = Color.parseColor("#F1F5F9")
        val calloutBgColor = Color.parseColor("#F8FAFC")
        val zebraBgColor = Color.parseColor("#FAFCFF")
        val borderColor = Color.parseColor("#CBD5E1")

        val navyFill = Paint().apply { color = navyColor; isAntiAlias = true }
        val crimsonFill = Paint().apply { color = crimsonColor; isAntiAlias = true }
        val subBgFill = Paint().apply { color = subBgColor }
        val calloutFill = Paint().apply { color = calloutBgColor; isAntiAlias = true }
        val zebraFill = Paint().apply { color = zebraBgColor }
        val borderStroke = Paint().apply { color = borderColor; strokeWidth = 0.65f; style = Paint.Style.STROKE }
        val hairline = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 0.6f }
        val navyRule = Paint().apply { color = navyColor; strokeWidth = 1.4f }

        val firmPaint = Paint().apply { color = navyColor; textSize = 18f; typeface = pdfBoldTf; isAntiAlias = true }
        val subtitlePaint = Paint().apply { color = crimsonColor; textSize = 9.0f; typeface = pdfBoldTf; isAntiAlias = true }
        val topRightBold = Paint().apply { color = navyColor; textSize = 8.2f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val topRightText = Paint().apply { color = Color.parseColor("#334155"); textSize = 8.0f; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val calloutBold = Paint().apply { color = navyColor; textSize = 8.0f; typeface = pdfBoldTf; isAntiAlias = true }
        val calloutText = Paint().apply { color = Color.parseColor("#334155"); textSize = 8.0f; isAntiAlias = true }
        val sectionPaint = Paint().apply { color = navyColor; textSize = 11.2f; typeface = pdfBoldTf; isAntiAlias = true }
        val tblHdrPaint = Paint().apply { color = Color.WHITE; textSize = 8.6f; typeface = pdfBoldTf; isAntiAlias = true }
        val tblHdrRight = Paint().apply { color = Color.WHITE; textSize = 8.6f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val itemNamePaint = Paint().apply { color = navyColor; textSize = 8.8f; typeface = pdfBoldTf; isAntiAlias = true }
        val itemPackPaint = Paint().apply { color = crimsonColor; textSize = 8.2f; isAntiAlias = true }
        val cellSizePaint = Paint().apply { color = Color.parseColor("#1E293B"); textSize = 8.6f; isAntiAlias = true }
        val cellRatePaint = Paint().apply { color = navyColor; textSize = 8.8f; typeface = pdfBoldTf; textAlign = Paint.Align.RIGHT; isAntiAlias = true }
        val cellPackPaint = Paint().apply { color = Color.parseColor("#334155"); textSize = 8.4f; isAntiAlias = true }
        val cellRemPaint = Paint().apply { color = Color.parseColor("#64748B"); textSize = 8.2f; isAntiAlias = true }
        val footLeft = Paint().apply { color = Color.parseColor("#64748B"); textSize = 7.6f; isAntiAlias = true }
        val footRight = Paint().apply { color = Color.parseColor("#64748B"); textSize = 7.6f; textAlign = Paint.Align.RIGHT; isAntiAlias = true }

        val dateStr = SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date())
        val taxStatusLine = if (isWholesale) "Tax Status: All Rates GST Included" else "Tax Status: Retail Price List"

        val distinctPacks = sections.flatMap { it.items }
            .map { it.packingHeader }
            .filter { it.isNotBlank() }
            .distinct()
            .take(3)

        // Flatten into renderable elements for exact 2-pass pagination & keep-together breaks
        data class RcItem(
            val kind: String, // "section", "tbl_hdr", "item_hdr", "row", "gap"
            val height: Float,
            val sectionTitle: String = "",
            val itemHeading: String = "",
            val itemPackHdr: String = "",
            val row: RateCardVariantRow? = null,
            val sizeLines: List<String> = emptyList(),
            val packLines: List<String> = emptyList(),
            val remLines: List<String> = emptyList(),
            val rowIndexInItem: Int = 0
        )

        val tblHdrH = 21f
        val secHdrH = 19f
        val itemHdrH = 20f
        val lineH = 10.6f
        val rowPadV = 4.6f

        fun buildRowRc(r: RateCardVariantRow, rIdx: Int): RcItem {
            val sL = wrapTextToWidth(r.sizesLabel, cellSizePaint, colSizeMaxW, maxLines = 3)
            val pL = wrapTextToWidth(r.packing, cellPackPaint, colPackMaxW, maxLines = 2)
            val mL = wrapTextToWidth(r.remark, cellRemPaint, colRemMaxW, maxLines = 2)
            val maxL = maxOf(sL.size, pL.size, mL.size, 1)
            return RcItem(
                kind = "row",
                height = maxL * lineH + rowPadV * 2f,
                row = r,
                sizeLines = sL,
                packLines = pL,
                remLines = mL,
                rowIndexInItem = rIdx
            )
        }

        // First page header height calculation
        logoBmp = FirmMediaStore.loadBitmap(context, firm.id, "logo")
        val termsBody = buildString {
            if (isWholesale) append("All listed wholesale rates are inclusive of GST. ")
            else append("Retail selling prices as of $dateStr. ")
            if (distinctPacks.isNotEmpty()) {
                append("Packing: ${distinctPacks.joinToString(" | ")}. ")
            }
            append("Same-rate sizes are grouped together; size-wise rate differences are shown in the remarks column.")
        }
        val calloutLines = wrapTextToWidth("Packing & Pricing Terms: $termsBody", calloutText, contentW - 34f, maxLines = 3)
        val calloutH = calloutLines.size * 10.8f + 12f
        val topHeaderH = maxOf(44f, 16f + (1 + distinctPacks.size.coerceAtMost(2)) * 11f)
        val firstPageStartY = topMargin + topHeaderH + 10f + calloutH + 14f
        val contPageStartY = topMargin + 22f

        // Two-pass pagination with keep-together rules
        val pages = mutableListOf<MutableList<RcItem>>()
        var curPage = mutableListOf<RcItem>()
        var curY = firstPageStartY

        fun startNewPage() {
            if (curPage.isNotEmpty()) pages.add(curPage)
            curPage = mutableListOf()
            curY = contPageStartY
        }

        if (sections.isEmpty()) {
            pages.add(curPage)
        } else {
            sections.forEach { sec ->
                val firstItem = sec.items.firstOrNull()
                val firstItemRows = firstItem?.rows?.mapIndexed { rIdx, r -> buildRowRc(r, rIdx) } ?: emptyList()
                val minSecNeed = secHdrH + tblHdrH + (if (firstItem != null) itemHdrH + (firstItemRows.firstOrNull()?.height ?: 18f) else 0f)
                if (curPage.isNotEmpty() && curY + minSecNeed > maxBodyY) {
                    startNewPage()
                }
                curPage.add(RcItem("section", secHdrH, sectionTitle = "${sec.index}. ${sec.title}"))
                curY += secHdrH
                curPage.add(RcItem("tbl_hdr", tblHdrH))
                curY += tblHdrH

                sec.items.forEach { blk ->
                    val rowItems = blk.rows.mapIndexed { rIdx, r -> buildRowRc(r, rIdx) }
                    val keepCount = if (rowItems.size <= 4) rowItems.size else 2
                    val needForItem = itemHdrH + rowItems.take(keepCount).sumOf { it.height.toDouble() }.toFloat()
                    if (curY + needForItem > maxBodyY && curPage.any { it.kind == "row" }) {
                        startNewPage()
                        curPage.add(RcItem("section", secHdrH, sectionTitle = "${sec.index}. ${sec.title} (Cont.)"))
                        curY += secHdrH
                        curPage.add(RcItem("tbl_hdr", tblHdrH))
                        curY += tblHdrH
                    }
                    curPage.add(RcItem("item_hdr", itemHdrH, itemHeading = blk.heading, itemPackHdr = blk.packingHeader))
                    curY += itemHdrH

                    rowItems.forEach { rItem ->
                        if (curY + rItem.height > maxBodyY) {
                            startNewPage()
                            curPage.add(RcItem("section", secHdrH, sectionTitle = "${sec.index}. ${sec.title} (Cont.)"))
                            curY += secHdrH
                            curPage.add(RcItem("tbl_hdr", tblHdrH))
                            curY += tblHdrH
                            curPage.add(RcItem("item_hdr", itemHdrH, itemHeading = "${blk.heading} (Cont.)", itemPackHdr = blk.packingHeader))
                            curY += itemHdrH
                        }
                        curPage.add(rItem)
                        curY += rItem.height
                    }
                }

                // Breathing gap after each range section
                if (curY + 12f <= maxBodyY) {
                    curPage.add(RcItem("gap", 12f))
                    curY += 12f
                }
            }
            if (curPage.isNotEmpty() || pages.isEmpty()) pages.add(curPage)
        }

        val totalPages = pages.size
        val pdf = PdfDocument()
        pdfDocRef = pdf

        pages.forEachIndexed { pIdx, pItems ->
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW.toInt(), pageH.toInt(), pIdx + 1).create())
            val canvas = page.canvas
            var y = topMargin

            if (pIdx == 0) {
                // Branded Header matching screenshot 1000179891.jpg
                val titleLeftX = if (logoBmp != null) {
                    drawBitmapFit(canvas, logoBmp, leftX, y, 36f, 36f, centerH = true, centerV = true)
                    leftX + 44f
                } else leftX
                val firmTitle = wrapTextToWidth(firm.name.uppercase(Locale.US), firmPaint, 300f, maxLines = 1).firstOrNull() ?: firm.name.uppercase(Locale.US)
                canvas.drawText(firmTitle, titleLeftX, y + 17f, firmPaint)
                val subTitle = if (isWholesale) "WHOLESALE RATE LIST  •  DATE: $dateStr" else "RETAIL RATE LIST  •  DATE: $dateStr"
                canvas.drawText(subTitle, titleLeftX, y + 31f, subtitlePaint)

                // Right-side Tax Status + Packing lines
                var ry = y + 11f
                canvas.drawText(taxStatusLine, rightX, ry, topRightBold)
                distinctPacks.take(2).forEach { pl ->
                    ry += 11f
                    canvas.drawText(pl.take(36), rightX, ry, topRightText)
                }
                y += topHeaderH
                canvas.drawLine(leftX, y, rightX, y, navyRule)
                y += 10f

                // Soft Callout Box with crimson left stripe
                canvas.drawRect(leftX, y, rightX, y + calloutH, calloutFill)
                canvas.drawRect(leftX, y, leftX + 3.2f, y + calloutH, crimsonFill)
                canvas.drawRect(leftX, y, rightX, y + calloutH, hairline)
                calloutLines.forEachIndexed { idx, ln ->
                    val lx = leftX + 10f
                    val ly = y + 12.5f + idx * 10.8f
                    if (idx == 0 && ln.startsWith("Packing & Pricing Terms:")) {
                        val prefix = "Packing & Pricing Terms: "
                        canvas.drawText(prefix, lx, ly, calloutBold)
                        val pw = calloutBold.measureText(prefix)
                        canvas.drawText(ln.removePrefix("Packing & Pricing Terms:").trimStart(), lx + pw, ly, calloutText)
                    } else {
                        canvas.drawText(ln, lx, ly, calloutText)
                    }
                }
                y += calloutH + 14f
            } else {
                // Minimal Continuation Header
                canvas.drawText("${firm.name.uppercase(Locale.US)} — ${if (isWholesale) "Wholesale Rate List" else "Retail Rate List"}", leftX, y + 10f, calloutBold)
                canvas.drawText("Date: $dateStr", rightX, y + 10f, topRightText)
                canvas.drawLine(leftX, y + 15f, rightX, y + 15f, navyRule)
                y += 22f
            }

            if (pItems.isEmpty()) {
                canvas.drawText("No items available to display in the rate card.", leftX + 8f, y + 20f, cellSizePaint)
            } else {
                pItems.forEach { el ->
                    when (el.kind) {
                        "section" -> {
                            canvas.drawText(el.sectionTitle, leftX, y + 13f, sectionPaint)
                            y += el.height
                        }
                        "tbl_hdr" -> {
                            canvas.drawRect(leftX, y, rightX, y + el.height, navyFill)
                            val base = y + 13.5f
                            canvas.drawText("Size", colSizeX, base, tblHdrPaint)
                            canvas.drawText("Rate (₹)", colRateRight, base, tblHdrRight)
                            canvas.drawText("Packing", colPackX, base, tblHdrPaint)
                            canvas.drawText("Size-wise Rate Difference / Remarks", colRemX, base, tblHdrPaint)
                            y += el.height
                        }
                        "item_hdr" -> {
                            canvas.drawRect(leftX, y, rightX, y + el.height, subBgFill)
                            canvas.drawRect(leftX, y, rightX, y + el.height, hairline)
                            val base = y + 13.2f
                            val nameTxt = wrapTextToWidth(el.itemHeading, itemNamePaint, contentW - 140f, maxLines = 1).firstOrNull() ?: el.itemHeading
                            canvas.drawText(nameTxt, colSizeX, base, itemNamePaint)
                            if (el.itemPackHdr.isNotBlank()) {
                                val nw = itemNamePaint.measureText(nameTxt)
                                val sep = " — ${el.itemPackHdr}"
                                val avail = (rightX - 8f) - (colSizeX + nw)
                                if (avail > 50f) {
                                    canvas.drawText(wrapTextToWidth(sep, itemPackPaint, avail, maxLines = 1).firstOrNull().orEmpty(), colSizeX + nw, base, itemPackPaint)
                                }
                            }
                            y += el.height
                        }
                        "row" -> {
                            if (el.rowIndexInItem % 2 == 1) {
                                canvas.drawRect(leftX, y, rightX, y + el.height, zebraFill)
                            }
                            canvas.drawRect(leftX, y, rightX, y + el.height, hairline)
                            // Subtle vertical column separators matching clean table grid
                            canvas.drawLine(colPackX - 6f, y, colPackX - 6f, y + el.height, hairline)
                            canvas.drawLine(colRemX - 6f, y, colRemX - 6f, y + el.height, hairline)
                            val rObj = el.row ?: return@forEach
                            val rateStr = "₹${fmtRateCardNum(rObj.rate)}"
                            el.sizeLines.forEachIndexed { i, t ->
                                canvas.drawText(t, colSizeX, y + rowPadV + (i + 1) * lineH - 2.4f, cellSizePaint)
                            }
                            canvas.drawText(rateStr, colRateRight, y + rowPadV + lineH - 2.4f, cellRatePaint)
                            el.packLines.forEachIndexed { i, t ->
                                canvas.drawText(t, colPackX, y + rowPadV + (i + 1) * lineH - 2.4f, cellPackPaint)
                            }
                            el.remLines.forEachIndexed { i, t ->
                                canvas.drawText(t, colRemX, y + rowPadV + (i + 1) * lineH - 2.4f, cellRemPaint)
                            }
                            y += el.height
                        }
                        "gap" -> {
                            y += el.height
                        }
                    }
                }
            }

            // Footer matching screenshot 1000179891.jpg
            canvas.drawLine(leftX, footerY - 11f, rightX, footerY - 11f, borderStroke)
            val fTag = if (isWholesale) "Wholesale Rate List (All Rates GST Included)" else "Retail Rate List"
            canvas.drawText("${firm.name.uppercase(Locale.US)} • $fTag", leftX, footerY, footLeft)
            canvas.drawText("Page ${pIdx + 1} of $totalPages", rightX, footerY, footRight)

            pdf.finishPage(page)
        }

        val slug = firm.name.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(24).ifBlank { "Firm" }
        val modeTag = if (isWholesale) "Wholesale" else "Retail"
        val file = File(context.cacheDir, "${slug}_${modeTag}_Rate_Card.pdf")
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
        shareFile(context, file, "application/pdf", "Save / Share $modeTag Rate Card PDF")
    } catch (e: Exception) {
        showToastSafe(context, "Rate Card PDF error: ${e.message}", Toast.LENGTH_LONG)
    } finally {
        logoBmp?.takeIf { !it.isRecycled }?.recycle()
        try { pdfDocRef?.close() } catch (_: Exception) {}
    }
}
