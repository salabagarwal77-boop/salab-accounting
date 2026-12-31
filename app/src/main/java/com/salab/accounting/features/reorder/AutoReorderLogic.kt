package com.salab.accounting.features.reorder

import java.util.Locale
import kotlin.math.ceil
import kotlin.math.round

data class ReorderItemInput(
    val itemId: Long,
    val name: String,
    val unit: String,
    val hsn: String,
    val gstPct: Double,
    val currentStock: Double,
    val minStock: Double,
    val purchRate: Double,
    val saleRate: Double,
    val type: String
)

data class PurchaseHistoryLine(
    val txnId: Long,
    val date: String,
    val supplierId: Long,
    val supplierName: String,
    val itemId: Long,
    val rate: Double
)

data class ReorderItemRow(
    val itemId: Long,
    val name: String,
    val unit: String,
    val hsn: String,
    val gstPct: Double,
    val currentStock: Double,
    val minStock: Double,
    val suggestedQty: Double,
    val unitCost: Double,
    val isOutOfStock: Boolean,
    val supplierId: Long,
    val supplierName: String
) {
    val estimatedCost: Double get() = round((suggestedQty * unitCost) * 100.0) / 100.0
}

data class SupplierReorderGroup(
    val supplierId: Long,
    val supplierName: String,
    val rows: List<ReorderItemRow>
) {
    val totalEstimatedCost: Double
        get() = round(rows.sumOf { it.estimatedCost } * 100.0) / 100.0
}

object ReorderEngine {

    const val UNASSIGNED_SUPPLIER = "Unassigned Supplier"

    /**
     * Identifies low-stock & out-of-stock goods items, infers last supplier from Purchase history,
     * and groups them supplier-wise for 1-tap Purchase Order creation or WhatsApp order sharing.
     */
    fun buildLowStockGroups(
        items: List<ReorderItemInput>,
        purchaseHistory: List<PurchaseHistoryLine>,
        includeOutWithoutMinStock: Boolean = true
    ): List<SupplierReorderGroup> {
        val lastSupplierByItem = HashMap<Long, PurchaseHistoryLine>()
        purchaseHistory.forEach { ph ->
            if (ph.itemId <= 0L) return@forEach
            val prev = lastSupplierByItem[ph.itemId]
            if (prev == null || ph.date > prev.date || (ph.date == prev.date && ph.txnId > prev.txnId)) {
                lastSupplierByItem[ph.itemId] = ph
            }
        }

        val lowRows = items.mapNotNull { itm ->
            if (itm.type.equals("Service", ignoreCase = true) || itm.type.equals("Services", ignoreCase = true)) {
                return@mapNotNull null
            }
            val isOut = itm.currentStock <= 0.0
            val isBelowMin = itm.minStock > 0.0 && itm.currentStock <= itm.minStock
            val include = isBelowMin || (includeOutWithoutMinStock && isOut)
            if (!include) return@mapNotNull null

            val deficit = if (itm.minStock > 0.0) (itm.minStock - itm.currentStock) else 1.0
            val suggested = if (deficit > 0.0) ceil(deficit).coerceAtLeast(1.0) else 1.0
            val lastSup = lastSupplierByItem[itm.itemId]
            val unitCost = when {
                itm.purchRate > 0.0 -> itm.purchRate
                lastSup != null && lastSup.rate > 0.0 -> lastSup.rate
                itm.saleRate > 0.0 -> itm.saleRate
                else -> 0.0
            }
            val supId = lastSup?.supplierId ?: 0L
            val supName = lastSup?.supplierName?.trim()?.takeIf { it.isNotEmpty() } ?: UNASSIGNED_SUPPLIER

            ReorderItemRow(
                itemId = itm.itemId,
                name = itm.name,
                unit = itm.unit.ifBlank { "Pcs" },
                hsn = itm.hsn,
                gstPct = itm.gstPct,
                currentStock = itm.currentStock,
                minStock = itm.minStock,
                suggestedQty = suggested,
                unitCost = unitCost,
                isOutOfStock = isOut,
                supplierId = supId,
                supplierName = supName
            )
        }

        return lowRows
            .groupBy { it.supplierId to it.supplierName }
            .entries
            .map { (key, rows) ->
                SupplierReorderGroup(
                    supplierId = key.first,
                    supplierName = key.second,
                    rows = rows.sortedWith(compareByDescending<ReorderItemRow> { it.isOutOfStock }.thenBy { it.name.lowercase(Locale.US) })
                )
            }
            .sortedWith(
                compareBy<SupplierReorderGroup> { it.supplierName == UNASSIGNED_SUPPLIER }
                    .thenBy { it.supplierName.lowercase(Locale.US) }
            )
    }

    fun buildSupplierOrderText(
        firmName: String,
        group: SupplierReorderGroup,
        qtyOverrides: Map<Long, Double> = emptyMap()
    ): String = buildString {
        appendLine("*${firmName.trim().ifBlank { "Purchase Order" }}*")
        appendLine("Supplier: ${group.supplierName}")
        appendLine("Order List:")
        group.rows.forEachIndexed { idx, row ->
            val q = qtyOverrides[row.itemId]?.takeIf { it > 0.0 } ?: row.suggestedQty
            val qStr = if (q % 1.0 == 0.0) "%.0f".format(Locale.US, q) else "%.2f".format(Locale.US, q)
            appendLine("${idx + 1}. ${row.name} — $qStr ${row.unit}")
        }
        append("Kripya rate & dispatch time confirm karein. Dhanyavaad!")
    }
}
