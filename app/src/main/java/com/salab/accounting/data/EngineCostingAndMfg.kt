package com.salab.accounting.data

import java.util.Locale
import java.security.SecureRandom
import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.salab.accounting.ui.BillLine
import com.salab.accounting.ui.SizeVariant
import com.salab.accounting.ui.parseVariants
import com.salab.accounting.ui.parseTxnMeta
import com.salab.accounting.ui.variantsToJson
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.round
import com.salab.accounting.data.AccountingEngine.ProdUsedItem
import com.salab.accounting.data.AccountingEngine.LiveRmRate

// ---------- MOVING WEIGHTED AVERAGE COSTING (IND AS 2 / AS 2, TALLY/BUSY STYLE) ----------

private data class StockCostEvent(
    val date: String,
    val priority: Int, // 1 = Purchase inward, 2 = Production FG / Sale Return inward, 3 = Issues/Returns/Adj
    val seqId: Long,
    val kind: String,  // PURCH, PROD_FG, SALE_RET, PURCH_RET, PROD_RM, SALE, STK_ADJ
    val qty: Double,   // magnitude for all except STK_ADJ (signed)
    val totalValue: Double = 0.0,
    val unitRateHint: Double = 0.0
)

internal fun AccountingEngine.computeRawMaterialCostRatesImpl(
    items: List<ItemEntity>,
    txns: List<TxnEntity>,
    productions: List<ProductionEntity>,
    openingRates: Map<Long, Double>,
    boms: List<BomEntity>
): Map<Long, LiveRmRate> {
    if (items.isEmpty()) return emptyMap()
    val itemIdsSet = items.map { it.id }.toHashSet()
    val bomById = if (boms.isNotEmpty()) boms.associateBy { it.id } else emptyMap()
    val eventsByItem = mutableMapOf<Long, MutableList<StockCostEvent>>()
    val netDeltaByItem = mutableMapOf<Long, Double>()
    val latestPurchaseRate = mutableMapOf<Long, Double>()
    val latestPurchaseKey = mutableMapOf<Long, Pair<String, Long>>()
    val cumQtyMap = mutableMapOf<Long, Double>()
    val cumValMap = mutableMapOf<Long, Double>()
    val hasCostHistorySet = mutableSetOf<Long>()

    fun addEv(itemId: Long, ev: StockCostEvent, signedQtyDelta: Double) {
        if (itemId !in itemIdsSet) return
        eventsByItem.getOrPut(itemId) { mutableListOf() }.add(ev)
        netDeltaByItem[itemId] = (netDeltaByItem[itemId] ?: 0.0) + signedQtyDelta
    }

    txns.forEach { t ->
        val dt = t.date.trim().take(10)
        when (t.type) {
            "Purchase" -> {
                val bd = effectiveBillTaxBreakdown(t)
                safeParseBillLines(t.itemsJson).forEach { l ->
                    if (l.itemId !in itemIdsSet) return@forEach
                    val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                    val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
                    val freeBase = l.freeQty.coerceAtLeast(0.0) * unitFactor
                    val inQty = qBase + freeBase
                    if (inQty <= 0.0001) return@forEach
                    val isFullLineDisc = l.discountPct >= 99.99 || (l.qty * l.rate > 0.0 && l.discountAmt >= (l.qty * l.rate) - 0.01)
                    val effTaxable = when {
                        l.taxable > 0.0 -> l.taxable * bd.discFactor
                        isFullLineDisc -> 0.0
                        else -> l.rate * qBase * bd.discFactor
                    }
                    val unitRate = if (inQty > 0.0001) round2(effTaxable / inQty) else 0.0
                    if (unitRate > 0.0) {
                        val prevKey = latestPurchaseKey[l.itemId]
                        if (prevKey == null || dt > prevKey.first || (dt == prevKey.first && t.id >= prevKey.second)) {
                            latestPurchaseKey[l.itemId] = dt to t.id
                            latestPurchaseRate[l.itemId] = unitRate
                        }
                        cumQtyMap[l.itemId] = (cumQtyMap[l.itemId] ?: 0.0) + inQty
                        cumValMap[l.itemId] = (cumValMap[l.itemId] ?: 0.0) + effTaxable
                        hasCostHistorySet.add(l.itemId)
                    }
                    addEv(
                        l.itemId,
                        StockCostEvent(dt, 1, t.id, "PURCH", inQty, effTaxable.coerceAtLeast(0.0), unitRate),
                        inQty
                    )
                }
            }
            "Purchase Return" -> {
                val bd = effectiveBillTaxBreakdown(t)
                safeParseBillLines(t.itemsJson).forEach { l ->
                    if (l.itemId !in itemIdsSet) return@forEach
                    val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                    val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
                    val outQty = qBase + l.freeQty.coerceAtLeast(0.0) * unitFactor
                    if (outQty <= 0.0001) return@forEach
                    val isFullLineDisc = l.discountPct >= 99.99 || (l.qty * l.rate > 0.0 && l.discountAmt >= (l.qty * l.rate) - 0.01)
                    val effTaxable = when {
                        l.taxable > 0.0 -> l.taxable * bd.discFactor
                        isFullLineDisc -> 0.0
                        else -> l.rate * qBase * bd.discFactor
                    }
                    addEv(
                        l.itemId,
                        StockCostEvent(dt, 3, t.id, "PURCH_RET", outQty, effTaxable.coerceAtLeast(0.0)),
                        -outQty
                    )
                }
            }
            "Sale Return" -> {
                safeParseBillLines(t.itemsJson).forEach { l ->
                    if (l.itemId !in itemIdsSet) return@forEach
                    val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                    val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
                    val inQty = qBase + l.freeQty.coerceAtLeast(0.0) * unitFactor
                    if (inQty <= 0.0001) return@forEach
                    addEv(
                        l.itemId,
                        StockCostEvent(dt, 2, t.id, "SALE_RET", inQty),
                        inQty
                    )
                }
            }
            "Sale", "Delivery Challan" -> {
                safeParseBillLines(t.itemsJson).forEach { l ->
                    if (l.itemId !in itemIdsSet) return@forEach
                    val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
                    val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
                    val outQty = qBase + l.freeQty.coerceAtLeast(0.0) * unitFactor
                    if (outQty <= 0.0001) return@forEach
                    addEv(
                        l.itemId,
                        StockCostEvent(dt, 3, t.id, "SALE", outQty),
                        -outQty
                    )
                }
            }
            "Stock Adjust" -> {
                parseStockAdjLink(t.note)?.let { adj ->
                    if (adj.itemId in itemIdsSet && kotlin.math.abs(adj.signedDelta) > 0.0001) {
                        addEv(
                            adj.itemId,
                            StockCostEvent(dt, 3, t.id, "STK_ADJ", adj.signedDelta),
                            adj.signedDelta
                        )
                    }
                }
            }
        }
    }

    productions.forEach { p ->
        val dt = p.date.trim().take(10)
        if (p.fgId in itemIdsSet && p.qtyProduced > 0.0001) {
            if (p.totalCost > 0.0) hasCostHistorySet.add(p.fgId)
            addEv(
                p.fgId,
                StockCostEvent(dt, 2, p.id, "PROD_FG", p.qtyProduced, p.totalCost.coerceAtLeast(0.0)),
                p.qtyProduced
            )
        }
        val usedRms = parseProdUsedList(p.note).filter { !it.isFg && it.itemId in itemIdsSet && it.qty > 0.0001 }
        if (usedRms.isNotEmpty()) {
            usedRms.forEach { rm ->
                addEv(rm.itemId, StockCostEvent(dt, 3, p.id, "PROD_RM", rm.qty), -rm.qty)
            }
        } else {
            val legacyBom = bomById[p.bomId]
            if (legacyBom != null && legacyBom.outQty > 0.0 && p.qtyProduced > 0.0) {
                val factor = p.qtyProduced / legacyBom.outQty
                com.salab.accounting.ui.parseBomMaterials(legacyBom.materialsJson)
                    .filter { it.itemId in itemIdsSet && it.qty > 0.0 }
                    .forEach { m ->
                        val q = m.qty * factor
                        addEv(m.itemId, StockCostEvent(dt, 3, p.id, "PROD_RM", q), -q)
                    }
            }
        }
    }

    val out = mutableMapOf<Long, LiveRmRate>()
    items.forEach { itm ->
        val fallback = itm.purchRate.coerceAtLeast(0.0)
        val evs = eventsByItem[itm.id]?.sortedWith(
            compareBy<StockCostEvent> { it.date }
                .thenBy { it.priority }
                .thenBy { it.seqId }
        ) ?: emptyList()

        val netMove = netDeltaByItem[itm.id] ?: 0.0
        val openingQty = (itm.stock - netMove).takeIf { it > 0.0001 } ?: 0.0
        val opRate = openingRates[itm.id]?.takeIf { it > 0.0 } ?: fallback

        var poolQty = openingQty
        var poolVal = openingQty * opRate
        var lastAvg = if (opRate > 0.0) opRate else fallback

        evs.forEach { ev ->
            when (ev.kind) {
                "PURCH" -> {
                    if (ev.totalValue > 0.0) {
                        poolQty += ev.qty
                        poolVal += ev.totalValue
                        if (poolQty > 0.0001) lastAvg = poolVal / poolQty
                    } else if (ev.qty > 0.0) {
                        poolQty += ev.qty
                        poolVal += ev.qty * lastAvg
                    }
                }
                "PROD_FG" -> {
                    if (ev.totalValue > 0.0) {
                        poolQty += ev.qty
                        poolVal += ev.totalValue
                        if (poolQty > 0.0001) lastAvg = poolVal / poolQty
                    } else {
                        poolQty += ev.qty
                        poolVal += ev.qty * lastAvg
                    }
                }
                "SALE_RET" -> {
                    val r = if (poolQty > 0.0001) poolVal / poolQty else lastAvg
                    poolQty += ev.qty
                    poolVal += ev.qty * r
                    if (poolQty > 0.0001) lastAvg = poolVal / poolQty
                }
                "PURCH_RET" -> {
                    if (poolQty - ev.qty <= 0.0001) {
                        poolQty = 0.0
                        poolVal = 0.0
                    } else if (ev.totalValue > 0.0 && ev.totalValue < poolVal - 0.01) {
                        poolQty -= ev.qty
                        poolVal -= ev.totalValue
                        lastAvg = poolVal / poolQty
                    } else {
                        val r = if (poolQty > 0.0001) poolVal / poolQty else lastAvg
                        poolQty -= ev.qty
                        poolVal = (poolVal - ev.qty * r).coerceAtLeast(0.0)
                        lastAvg = r
                    }
                }
                "SALE", "PROD_RM" -> {
                    if (poolQty - ev.qty <= 0.0001) {
                        poolQty = 0.0
                        poolVal = 0.0
                    } else {
                        val r = poolVal / poolQty
                        poolQty -= ev.qty
                        poolVal = (poolVal - ev.qty * r).coerceAtLeast(0.0)
                        lastAvg = r
                    }
                }
                "STK_ADJ" -> {
                    if (ev.qty > 0.0) {
                        val r = if (poolQty > 0.0001) poolVal / poolQty else lastAvg
                        poolQty += ev.qty
                        poolVal += ev.qty * r
                        if (poolQty > 0.0001) lastAvg = poolVal / poolQty
                    } else {
                        val outQ = -ev.qty
                        if (poolQty - outQ <= 0.0001) {
                            poolQty = 0.0
                            poolVal = 0.0
                        } else {
                            val r = poolVal / poolQty
                            poolQty -= outQ
                            poolVal = (poolVal - outQ * r).coerceAtLeast(0.0)
                            lastAvg = r
                        }
                    }
                }
            }
        }

        val latest = latestPurchaseRate[itm.id] ?: (if (lastAvg > 0.0) round2(lastAvg) else fallback)
        val movingAvg = when {
            poolQty > 0.0001 -> round2(poolVal / poolQty)
            lastAvg > 0.0 -> round2(lastAvg)
            else -> latest
        }
        val cQ = cumQtyMap[itm.id] ?: 0.0
        val cV = cumValMap[itm.id] ?: 0.0
        val cumAvg = if (cQ > 0.0001) round2(cV / cQ) else movingAvg
        out[itm.id] = LiveRmRate(
            latestRate = latest,
            weightedAvgRate = movingAvg,
            cumulativeAvgRate = cumAvg,
            onHandQty = round2(poolQty.coerceAtLeast(0.0)),
            onHandValue = round2(poolVal.coerceAtLeast(0.0)),
            hasCostHistory = itm.id in hasCostHistorySet
        )
    }
    return out
}

internal fun AccountingEngine.resolveLiveRmRateImpl(itemId: Long, fallbackRate: Double, mode: String, rateMap: Map<Long, LiveRmRate>): Double {
    val r = rateMap[itemId] ?: return fallbackRate
    val picked = if (mode.equals("WEIGHTED_AVG", true)) r.weightedAvgRate else r.latestRate
    return if (picked > 0.0) picked else fallbackRate
}

internal fun AccountingEngine.computeItemBomMfgCostImpl(
    item: ItemEntity,
    boms: List<BomEntity>,
    variantName: String,
    liveRmRates: Map<Long, LiveRmRate>
): Double {
    val itemBoms = boms.filter { it.fgId == item.id }
    val chosen = if (variantName.isNotBlank()) {
        itemBoms.find { it.variantName.equals(variantName, true) }
            ?: itemBoms.find { it.variantName.isBlank() }
    } else {
        itemBoms.find { it.variantName.isBlank() } ?: itemBoms.firstOrNull()
    }
    if (chosen != null && chosen.outQty > 0.0) {
        val rmSum = com.salab.accounting.ui.parseBomMaterials(chosen.materialsJson).sumOf { m ->
            val rate = if (liveRmRates.isNotEmpty()) {
                resolveLiveRmRate(m.itemId, m.rate, "WEIGHTED_AVG", liveRmRates)
            } else m.rate
            m.qty * rate
        }
        val exSum = com.salab.accounting.ui.parseBomExtras(chosen.extraListJson).sumOf { it.amount }
        return (rmSum + exSum) / chosen.outQty
    }
    return item.purchRate
}

internal fun AccountingEngine.itemCostRateImpl(itm: ItemEntity?): Double {
    if (itm == null) return 0.0
    return if (itm.purchRate > 0.0) itm.purchRate else itm.saleRate
}

internal fun AccountingEngine.signedStockMovementImpl(t: TxnEntity, itemId: Long, excludeDeliveryChallans: Boolean): Double {
    if (t.type == "Stock Adjust") {
        val adj = parseStockAdjLink(t.note)
        return if (adj != null && adj.itemId == itemId) adj.signedDelta else 0.0
    }
    val dir = when (t.type) {
        "Purchase", "Sale Return" -> 1.0
        "Sale", "Purchase Return" -> -1.0
        "Delivery Challan" -> if (excludeDeliveryChallans) 0.0 else -1.0
        else -> 0.0
    }
    if (dir == 0.0) return 0.0
    return safeParseBillLines(t.itemsJson).filter { it.itemId == itemId }.sumOf { l ->
        val qBase = if (l.baseQty > 0.0) l.baseQty else l.qty
        val unitFactor = if (l.qty > 0.0) qBase / l.qty else 1.0
        dir * (qBase + l.freeQty.coerceAtLeast(0.0) * unitFactor)
    }
}

/**
 * Computes true Trading Stock value as of any date by reversing later movements from current stock.
 */
internal fun AccountingEngine.computeStockValuationAsOnImpl(
    asOnDate: String,
    inclusive: Boolean,
    items: List<ItemEntity>,
    allTxns: List<TxnEntity>,
    allProds: List<ProductionEntity>,
    openingRates: Map<Long, Double>,
    excludeDeliveryChallans: Boolean,
    useHistoricalCost: Boolean
): Double {
    if (items.isEmpty()) return 0.0
    // Note: ItemEntity.stock already reflects Delivery Challans; add back unbilled DCs when P&L excludes DC dispatch from COGS.
    fun dcAddBackQty(itemId: Long, txnsPool: List<TxnEntity>): Double {
        if (!excludeDeliveryChallans) return 0.0
        return txnsPool.filter { it.type == "Delivery Challan" }.sumOf { t ->
            -signedStockMovement(t, itemId, excludeDeliveryChallans = false)
        }
    }
    if (asOnDate.isBlank()) {
        return if (inclusive) {
            items.sumOf { itm ->
                val qty = itm.stock + dcAddBackQty(itm.id, allTxns)
                qty * itemCostRate(itm)
            }
        } else {
            // Opening before all recorded txns/prods (prefer explicit openingRates when provided)
            items.sumOf { itm ->
                val netTx = allTxns.sumOf { signedStockMovement(it, itm.id, excludeDeliveryChallans = false) }
                val netPr = allProds.sumOf { p ->
                    var d = 0.0
                    if (p.fgId == itm.id) d += p.qtyProduced
                    parseProdUsedList(p.note).filter { !it.isFg && it.itemId == itm.id }.forEach { u -> d -= u.qty }
                    d
                }
                val rate = openingRates[itm.id]?.takeIf { it > 0.0 } ?: itemCostRate(itm)
                (itm.stock - netTx - netPr) * rate
            }
        }
    }
    val upToTxns = allTxns.filter { t ->
        if (inclusive) t.date <= asOnDate else t.date < asOnDate
    }
    val upToProds = allProds.filter { p ->
        if (inclusive) p.date <= asOnDate else p.date < asOnDate
    }
    val laterTxns = allTxns.filter { t ->
        if (inclusive) t.date > asOnDate else t.date >= asOnDate
    }
    val laterProds = allProds.filter { p ->
        if (inclusive) p.date > asOnDate else p.date >= asOnDate
    }
    val rawQtyMap = HashMap<Long, Double>(items.size)
    val itemsAsOn = items.map { itm ->
        val netTx = laterTxns.sumOf { signedStockMovement(it, itm.id, excludeDeliveryChallans = false) }
        val netPr = laterProds.sumOf { p ->
            var d = 0.0
            if (p.fgId == itm.id) d += p.qtyProduced
            parseProdUsedList(p.note).filter { !it.isFg && it.itemId == itm.id }.forEach { u -> d -= u.qty }
            d
        }
        val rawQty = itm.stock - netTx - netPr
        rawQtyMap[itm.id] = rawQty
        itm.copy(stock = rawQty)
    }
    val histRates = if (useHistoricalCost && (upToTxns.isNotEmpty() || upToProds.isNotEmpty() || openingRates.isNotEmpty())) {
        computeRawMaterialCostRates(itemsAsOn, upToTxns, upToProds, openingRates)
    } else emptyMap()

    return items.sumOf { itm ->
        val rawQty = rawQtyMap[itm.id] ?: itm.stock
        val qtyOnDate = rawQty + dcAddBackQty(itm.id, upToTxns)
        val lr = histRates[itm.id]
        val rateOnDate = when {
            !useHistoricalCost -> itemCostRate(itm)
            lr != null && lr.hasCostHistory && lr.weightedAvgRate > 0.0 -> lr.weightedAvgRate
            openingRates[itm.id]?.let { it > 0.0 } == true -> openingRates[itm.id] ?: itemCostRate(itm)
            else -> itemCostRate(itm)
        }
        qtyOnDate * rateOnDate
    }
}

// ---------- ATOMIC DB MUTATIONS (EVERY ENTRY / EDIT / DELETE ADJUSTS ALL TABLES!) ----------

/**
 * Pure helper preserving the invariant: whenever an item has variants,
 * item.stock always equals variants.sumOf { it.stock }.
 * Returns Pair(updatedItem, appliedVariantName).
 */
internal fun AccountingEngine.applyVariantStockDeltaHelperImpl(fresh: ItemEntity, variantName: String, delta: Double): Pair<ItemEntity, String> {
    if (delta == 0.0) return fresh to variantName.trim()
    val cleanV = variantName.trim()
    val vars = parseVariants(fresh.variantsJson)
    if (vars.isEmpty()) {
        return fresh.copy(stock = fresh.stock + delta) to ""
    }
    if (cleanV.isNotBlank()) {
        val matchedIdx = vars.indexOfFirst { it.name.trim().equals(cleanV, true) }
        val updatedVars = if (matchedIdx >= 0) {
            vars.mapIndexed { idx, v -> if (idx == matchedIdx) v.copy(stock = v.stock + delta) else v }
        } else {
            vars + SizeVariant(name = cleanV, stock = delta, rate = fresh.saleRate)
        }
        val exactName = if (matchedIdx >= 0) vars[matchedIdx].name else cleanV
        return fresh.copy(stock = updatedVars.sumOf { it.stock }, variantsJson = variantsToJson(updatedVars)) to exactName
    }
    // Blank variantName on a variant-enabled item:
    // 1) If only 1 variant exists, update it directly.
    if (vars.size == 1) {
        val only = vars[0].copy(stock = vars[0].stock + delta)
        return fresh.copy(stock = only.stock, variantsJson = variantsToJson(listOf(only))) to only.name
    }
    // 2) If multiple variants exist, route to Common / Standard / Default / Unassigned bucket
    //    so real garment sizes are never silently altered AND sum == stock stays intact.
    val bucketIdx = vars.indexOfFirst {
        it.name.trim().lowercase(Locale.US) in setOf("common", "standard", "default", "unassigned")
    }
    val updatedVars = if (bucketIdx >= 0) {
        vars.mapIndexed { idx, v -> if (idx == bucketIdx) v.copy(stock = v.stock + delta) else v }
    } else {
        vars + SizeVariant(name = "Unassigned", stock = delta, rate = fresh.saleRate)
    }
    val appliedName = if (bucketIdx >= 0) vars[bucketIdx].name else "Unassigned"
    return fresh.copy(stock = updatedVars.sumOf { it.stock }, variantsJson = variantsToJson(updatedVars)) to appliedName
}

internal fun AccountingEngine.parseGodownMapImpl(json: String): LinkedHashMap<String, Double> {
    if (json.isBlank() || json.trim() == "{}") return linkedMapOf()
    return try {
        val raw: Map<String, Double>? = gson.fromJson(json, godownMapType)
        val out = linkedMapOf<String, Double>()
        raw?.forEach { (k, v) ->
            if (k.isNotBlank() && v.isFinite()) out[k.trim()] = round2(v)
        }
        out
    } catch (_: Exception) {
        linkedMapOf()
    }
}

internal fun AccountingEngine.resolveGodownKeyImpl(map: Map<String, Double>, target: String): String {
    val clean = target.trim()
    if (clean.isEmpty()) return ""
    return map.keys.firstOrNull { it.trim().equals(clean, ignoreCase = true) } ?: clean
}

internal fun AccountingEngine.encodeGodownTagImpl(note: String, godownName: String): String {
    val clean = godownName.trim()
    val stripped = note.replace(Regex("\\[GDN:[^\\]]*]"), "").replace(Regex("\\s{2,}"), " ").trim()
    if (clean.isEmpty()) return stripped
    return "$stripped [GDN:${b64Enc(clean)}]".trim()
}

internal fun AccountingEngine.parseGodownNameImpl(note: String): String =
    readTag(note, "GDN")?.takeIf { it.isNotBlank() }?.let { b64Dec(it).trim() }.orEmpty()

internal fun AccountingEngine.parseProdGodownNameImpl(note: String): String = parseGodownName(note)

internal fun AccountingEngine.applyGodownStockDeltaJsonImpl(
    currentJson: String,
    preDeltaStock: Double,
    targetGodown: String,
    delta: Double,
    defaultGodown: String
): String {
    val cleanTarget = targetGodown.trim()
    if (cleanTarget.isEmpty() || abs(delta) < 1e-9) return currentJson
    val gMap = parseGodownMap(currentJson)
    if (gMap.isEmpty() && abs(preDeltaStock) > 0.0001) {
        val cleanDef = defaultGodown.trim().ifBlank { cleanTarget }
        gMap[cleanDef] = round2(preDeltaStock)
    }
    val key = resolveGodownKey(gMap, cleanTarget)
    gMap[key] = round2((gMap[key] ?: 0.0) + delta)
    return gson.toJson(gMap)
}

/**
 * Computes available stock inside a specific godown, matching `applyGodownStockDeltaJson` seeding rules:
 * when `godownStocksJson` is empty, stock is treated as living in `defaultGodown`.
 */
internal fun AccountingEngine.computeAvailableGodownStockImpl(godownStocksJson: String, totalStock: Double, targetGodown: String, defaultGodown: String): Double {
    val cleanTarget = targetGodown.trim()
    if (cleanTarget.isEmpty()) return totalStock
    val gMap = parseGodownMap(godownStocksJson)
    if (gMap.isEmpty()) {
        val cleanDef = defaultGodown.trim().ifBlank { cleanTarget }
        return if (cleanTarget.equals(cleanDef, ignoreCase = true)) totalStock else 0.0
    }
    return gMap.entries.firstOrNull { it.key.trim().equals(cleanTarget, ignoreCase = true) }?.value ?: 0.0
}

internal fun AccountingEngine.findGodownActiveStockItemsImpl(items: List<ItemEntity>, godownName: String): List<Pair<ItemEntity, Double>> {
    val clean = godownName.trim()
    if (clean.isEmpty()) return emptyList()
    return items.mapNotNull { itm ->
        val gMap = parseGodownMap(itm.godownStocksJson)
        val qty = gMap.entries.firstOrNull { it.key.trim().equals(clean, ignoreCase = true) }?.value ?: 0.0
        if (abs(qty) > 0.0001) itm to round2(qty) else null
    }
}

internal fun AccountingEngine.resolveFreeQtyVariantImpl(freeVariantName: String?, activeVariantKeys: Collection<String>): String {
    val explicit = freeVariantName?.trim().orEmpty()
    if (explicit.isNotEmpty()) return explicit
    if (activeVariantKeys.size == 1) return activeVariantKeys.first().trim()
    return ""
}

private suspend fun AccountingEngine.syncBomMaterialRates(
    dao: AppDao,
    allBoms: List<BomEntity>,
    ratesMap: Map<Long, LiveRmRate>,
    onlyItemIds: Set<Long>? = null
): Int {
    if (allBoms.isEmpty() || ratesMap.isEmpty()) return 0
    var updatedCount = 0
    allBoms.forEach { bom ->
        val mats = com.salab.accounting.ui.parseBomMaterials(bom.materialsJson)
        if (mats.isEmpty()) return@forEach
        var changed = false
        val updatedMats = mats.map { m ->
            if (onlyItemIds != null && m.itemId !in onlyItemIds) return@map m
            val r = ratesMap[m.itemId] ?: return@map m
            if (r.hasCostHistory && r.weightedAvgRate > 0.0 && kotlin.math.abs(m.rate - r.weightedAvgRate) > 0.005) {
                changed = true
                m.copy(rate = r.weightedAvgRate)
            } else m
        }
        if (changed) {
            dao.insertBom(bom.copy(materialsJson = gson.toJson(updatedMats)))
            updatedCount++
        }
    }
    return updatedCount
}

internal suspend fun AccountingEngine.syncItemsMovingAvgCost(
    dao: AppDao,
    firmId: Long,
    affectedItemIds: Set<Long>,
    openingRates: Map<Long, Double> = emptyMap()
) {
    if (affectedItemIds.isEmpty()) return
    val allItems = dao.getItemsForFirm(firmId)
    val targets = allItems.filter { it.id in affectedItemIds }
    if (targets.isEmpty()) return
    val allTxns = dao.getTxnsForFirm(firmId)
    val allProds = dao.getProductionsForFirm(firmId)
    val allBoms = dao.getBomsForFirm(firmId)
    val ratesMap = computeRawMaterialCostRates(targets, allTxns, allProds, openingRates, allBoms)
    targets.forEach { fresh ->
        val r = ratesMap[fresh.id] ?: return@forEach
        if (r.hasCostHistory && r.weightedAvgRate > 0.0 && kotlin.math.abs(fresh.purchRate - r.weightedAvgRate) > 0.005) {
            dao.insertItem(fresh.copy(purchRate = r.weightedAvgRate))
        }
    }
    syncBomMaterialRates(dao, allBoms, ratesMap, affectedItemIds)
}

internal suspend fun AccountingEngine.syncAllItemsAndBomsMovingAvgImpl(db: AppDatabase, firmId: Long, openingRates: Map<Long, Double>): Int {
    val dao = db.dao()
    var changes = 0
    db.withTransaction {
        val allItems = dao.getItemsForFirm(firmId)
        if (allItems.isEmpty()) return@withTransaction
        val allTxns = dao.getTxnsForFirm(firmId)
        val allProds = dao.getProductionsForFirm(firmId)
        if (allTxns.isEmpty() && allProds.isEmpty()) return@withTransaction
        val allBoms = dao.getBomsForFirm(firmId)
        val ratesMap = computeRawMaterialCostRates(allItems, allTxns, allProds, openingRates, allBoms)
        allItems.forEach { fresh ->
            val r = ratesMap[fresh.id] ?: return@forEach
            if (r.hasCostHistory && r.weightedAvgRate > 0.0 && kotlin.math.abs(fresh.purchRate - r.weightedAvgRate) > 0.005) {
                dao.insertItem(fresh.copy(purchRate = r.weightedAvgRate))
                changes++
            }
        }
        changes += syncBomMaterialRates(dao, allBoms, ratesMap, null)
    }
    return changes
}

internal suspend fun AccountingEngine.saveSizeMatrixWithAuditImpl(
    db: AppDatabase,
    firmId: Long,
    originalItem: ItemEntity,
    newVariants: List<SizeVariant>,
    date: String,
    godownName: String
) {
    val dao = db.dao()
    val oldVars = parseVariants(originalItem.variantsJson)
    db.withTransaction {
        val defaultGdn = dao.getGodownsForFirm(firmId).firstOrNull()?.name.orEmpty()
        val effGdn = godownName.trim().ifBlank { defaultGdn }
        var runningStock = originalItem.stock
        var runningGdnJson = originalItem.godownStocksJson
        newVariants.forEach { nv ->
            val ov = oldVars.find { it.name.equals(nv.name, true) }
            val baseOldStock = when {
                ov != null -> ov.stock
                oldVars.isEmpty() && nv.name.equals("Standard", true) -> originalItem.stock
                else -> 0.0
            }
            val delta = nv.stock - baseOldStock
            if (abs(delta) > 0.0001) {
                val baseNote = "Size Matrix Update " + encodeStockAdjTag(originalItem.id, nv.name, delta)
                val finalNote = if (effGdn.isNotBlank()) encodeGodownTag(baseNote, effGdn) else baseNote
                val adjTxn = TxnEntity(
                    id = nextId(),
                    firmId = firmId,
                    type = "Stock Adjust",
                    no = "SZ",
                    date = date,
                    partyName = "${originalItem.name} (${nv.name}) (${if (delta > 0) "+" else ""}$delta)",
                    total = abs(delta) * itemCostRate(originalItem),
                    payMode = "Stock",
                    note = finalNote
                )
                dao.insertTxn(adjTxn)
                if (effGdn.isNotBlank()) {
                    runningGdnJson = applyGodownStockDeltaJson(runningGdnJson, runningStock, effGdn, delta, defaultGdn)
                }
                runningStock += delta
            }
        }
        oldVars.forEach { ov ->
            val stillPresent = newVariants.any { it.name.equals(ov.name, true) }
            if (!stillPresent && abs(ov.stock) > 0.0001) {
                val remDelta = -ov.stock
                val remLabel = if (remDelta >= 0.0) "+$remDelta" else "$remDelta"
                val baseNote = "Size Matrix Removed " + encodeStockAdjTag(originalItem.id, ov.name, remDelta)
                val finalNote = if (effGdn.isNotBlank()) encodeGodownTag(baseNote, effGdn) else baseNote
                val adjTxn = TxnEntity(
                    id = nextId(),
                    firmId = firmId,
                    type = "Stock Adjust",
                    no = "SZ",
                    date = date,
                    partyName = "${originalItem.name} (${ov.name}) ($remLabel)",
                    total = abs(remDelta) * itemCostRate(originalItem),
                    payMode = "Stock",
                    note = finalNote
                )
                dao.insertTxn(adjTxn)
                if (effGdn.isNotBlank()) {
                    runningGdnJson = applyGodownStockDeltaJson(runningGdnJson, runningStock, effGdn, remDelta, defaultGdn)
                }
                runningStock += remDelta
            }
        }
        val updatedTotal = newVariants.sumOf { it.stock }
        val json = if (oldVars.isNotEmpty() || newVariants.size > 1 || newVariants.firstOrNull()?.name != "Standard")
            variantsToJson(newVariants) else originalItem.variantsJson
        dao.insertItem(originalItem.copy(stock = updatedTotal, variantsJson = json, godownStocksJson = runningGdnJson))
    }
}

// ---------- GODOWN TRANSFER (ATOMIC + REVERSIBLE) ----------

internal suspend fun AccountingEngine.createGodownTransferImpl(
    db: AppDatabase,
    firmId: Long,
    item: ItemEntity,
    fromGodown: String,
    toGodown: String,
    qty: Double,
    date: String
) {
    val dao = db.dao()
    val txn = TxnEntity(
        id = nextId(),
        firmId = firmId,
        type = "Godown Transfer",
        no = "GT",
        date = date,
        partyName = "$fromGodown → $toGodown",
        total = qty,
        paidAmt = 0.0,
        balDue = 0.0,
        payMode = "Stock",
        note = "${item.name}: $qty ${item.unit} " + encodeGodownXferTag(item.id, fromGodown, toGodown, qty)
    )
    db.withTransaction {
        dao.insertTxn(txn)
        applyEffects(dao, txn, reverse = false)
    }
}

// ---------- BOM PRODUCTION (FIXES DUPLICATE RM / SELF-REF BUG + FULL ROLLBACK!) ----------

internal fun AccountingEngine.findDuplicateBomsImpl(boms: List<BomEntity>): List<BomEntity> {
    if (boms.size <= 1) return emptyList()
    val duplicates = mutableListOf<BomEntity>()
    boms.groupBy { Triple(it.firmId, it.fgId, it.variantName.trim().lowercase(Locale.US)) }
        .values
        .forEach { grp ->
            if (grp.size > 1) {
                val keep = grp.maxByOrNull { it.id } ?: return@forEach
                grp.filter { it.id != keep.id }.forEach { duplicates.add(it) }
            }
        }
    return duplicates
}

internal suspend fun AccountingEngine.saveBomUniqueImpl(db: AppDatabase, rawBom: BomEntity): Pair<BomEntity, Int> {
    val dao = db.dao()
    val cleanVar = rawBom.variantName.trim()
    var saved = rawBom.copy(variantName = cleanVar)
    var removedCount = 0
    db.withTransaction {
        val existingForFirm = dao.getBomsForFirm(rawBom.firmId)
        val sameSlot = existingForFirm.filter {
            it.fgId == rawBom.fgId && it.variantName.trim().equals(cleanVar, ignoreCase = true)
        }
        val maxSlotId = sameSlot.maxByOrNull { it.id }?.id
        val canonicalId = when {
            rawBom.id != 0L && sameSlot.any { it.id == rawBom.id } -> rawBom.id
            maxSlotId != null -> maxSlotId
            rawBom.id != 0L -> rawBom.id
            else -> nextId()
        }
        sameSlot.filter { it.id != canonicalId }.forEach { dup ->
            dao.deleteBom(dup)
            removedCount++
        }
        saved = rawBom.copy(id = canonicalId, variantName = cleanVar)
        dao.insertBom(saved)
    }
    return saved to removedCount
}

internal suspend fun AccountingEngine.deduplicateBomsForFirmImpl(db: AppDatabase, firmId: Long): Int {
    val dao = db.dao()
    var removed = 0
    db.withTransaction {
        val dups = findDuplicateBoms(dao.getBomsForFirm(firmId))
        dups.forEach { dup ->
            dao.deleteBom(dup)
            removed++
        }
    }
    return removed
}

internal suspend fun AccountingEngine.applyBomProductionImpl(
    db: AppDatabase,
    firmId: Long,
    bom: BomEntity,
    qtyToProduce: Double,
    mats: List<com.salab.accounting.ui.BomMaterial>,
    extraOverheadBatch: Double,
    date: String,
    variantNameOverride: String?,
    extraCosts: List<com.salab.accounting.ui.BomExtraCost>,
    alreadyScaledForBatch: Boolean,
    payMode: String,
    bankName: String,
    productionIdOverride: Long?,
    userNote: String,
    openingRates: Map<Long, Double>,
    godownName: String
) {
    val dao = db.dao()
    db.withTransaction {
        applyBomProductionInternal(
            dao, firmId, bom, qtyToProduce, mats, extraOverheadBatch, date,
            variantNameOverride, extraCosts, alreadyScaledForBatch, payMode, bankName,
            productionIdOverride, userNote, openingRates, godownName, allowDefaultGodown = true
        )
    }
}

private suspend fun AccountingEngine.applyBomProductionInternal(
    dao: AppDao,
    firmId: Long,
    bom: BomEntity,
    qtyToProduce: Double,
    mats: List<com.salab.accounting.ui.BomMaterial>,
    extraOverheadBatch: Double,
    date: String,
    variantNameOverride: String? = null,
    extraCosts: List<com.salab.accounting.ui.BomExtraCost> = emptyList(),
    alreadyScaledForBatch: Boolean = false,
    payMode: String = "Cost Only",
    bankName: String = "",
    productionIdOverride: Long? = null,
    userNote: String = "",
    openingRates: Map<Long, Double> = emptyMap(),
    godownName: String = "",
    allowDefaultGodown: Boolean = true
) {
    val chosenVariant = (variantNameOverride ?: bom.variantName).trim()
    val factor = if (alreadyScaledForBatch) 1.0 else if (bom.outQty > 0.0) qtyToProduce / bom.outQty else 1.0
    val batchMats = mats.map { m -> m.copy(qty = m.qty * factor) }
    val cleanPay = when (payMode.trim()) {
        "Cash" -> "Cash"
        "Bank / UPI" -> "Bank / UPI"
        else -> "Cost Only"
    }
    val cleanBank = if (cleanPay == "Bank / UPI") bankName.trim() else ""
    val rawBatchExtras = if (extraCosts.isNotEmpty()) {
        extraCosts.map { ex -> ex.copy(amount = ex.amount * factor) }
    } else if (extraOverheadBatch > 0.0) {
        listOf(
            com.salab.accounting.ui.BomExtraCost(
                name = "Overhead",
                amount = extraOverheadBatch * factor,
                payMode = cleanPay,
                bankName = cleanBank.takeIf { it.isNotBlank() }
            )
        )
    } else emptyList()
    val batchExtras = rawBatchExtras.map { ex ->
        val em = resolveExtraPayMode(ex, cleanPay)
        val eb = if (em == "Bank / UPI") resolveExtraBankName(ex, cleanBank, cleanPay).takeIf { it.isNotBlank() } else null
        ex.copy(payMode = em, bankName = eb)
    }
    val (summaryPay, summaryBank) = summarizeExtraPayMode(batchExtras, cleanPay, cleanBank)

    val rmCost = batchMats.sumOf { it.qty * it.rate }
    val exCost = if (extraCosts.isNotEmpty()) batchExtras.sumOf { it.amount } else extraOverheadBatch * factor
    val totalCost = rmCost + exCost
    val unitCost = if (qtyToProduce > 0.0) totalCost / qtyToProduce else 0.0
    val prodId = productionIdOverride ?: nextId()

    run {
        val defaultGdn = dao.getGodownsForFirm(firmId).firstOrNull()?.name.orEmpty()
        val effGdn = godownName.trim().ifBlank { if (allowDefaultGodown) defaultGdn else "" }
        val usedSnapshot = mutableListOf<ProdUsedItem>()
        batchMats.forEach { m ->
            if (m.qty > 0.0 && m.itemId != 0L) {
                val appliedRmVar = applyStockDelta(dao, m.itemId, m.variantName.orEmpty(), -m.qty, effGdn, defaultGdn)
                usedSnapshot.add(
                    ProdUsedItem(
                        itemId = m.itemId,
                        qty = m.qty,
                        isFg = false,
                        variantName = appliedRmVar,
                        appliedRate = m.rate,
                        godownName = effGdn.takeIf { it.isNotBlank() }
                    )
                )
            }
        }
        val fgFresh = dao.getItemById(bom.fgId)
        val prevRate = fgFresh?.purchRate ?: 0.0
        if (fgFresh != null) {
            val preFgStock = fgFresh.stock
            val (updFg, appliedFgVar) = applyVariantStockDeltaHelper(fgFresh, chosenVariant, qtyToProduce)
            val finalFgGdnJson = if (effGdn.isNotBlank()) {
                applyGodownStockDeltaJson(updFg.godownStocksJson, preFgStock, effGdn, qtyToProduce, defaultGdn)
            } else updFg.godownStocksJson
            dao.insertItem(updFg.copy(purchRate = unitCost, godownStocksJson = finalFgGdnJson))
            usedSnapshot.add(
                ProdUsedItem(
                    itemId = bom.fgId,
                    qty = qtyToProduce,
                    isFg = true,
                    variantName = appliedFgVar,
                    prevPurchRate = prevRate,
                    godownName = effGdn.takeIf { it.isNotBlank() }
                )
            )
        }
        val rawProdNote = encodeProdFullNote(
            baseNote = userNote,
            used = usedSnapshot,
            extraOverhead = exCost,
            variantName = chosenVariant,
            payMode = summaryPay,
            bankName = summaryBank,
            matsUsedForBatch = batchMats,
            extrasForBatch = batchExtras
        )
        val prodNote = if (effGdn.isNotBlank()) encodeGodownTag(rawProdNote, effGdn) else rawProdNote
        dao.insertProduction(
            ProductionEntity(
                id = prodId,
                firmId = firmId,
                bomId = bom.id,
                fgId = bom.fgId,
                fgName = bom.fgName,
                qtyProduced = qtyToProduce,
                totalCost = totalCost,
                unitCost = unitCost,
                date = date,
                note = prodNote
            )
        )
        // Link Cash/Bank payment entries per (payMode, bankName) group (never double-counted in P&L OpExp!)
        val ohPostings = buildMfgOverheadPostings(batchExtras, cleanPay, cleanBank)
        if (ohPostings.isNotEmpty()) {
            val label = if (chosenVariant.isNotBlank()) "${bom.fgName} ($chosenVariant)" else bom.fgName
            ohPostings.forEachIndexed { idx, post ->
                val headLabel = if (post.items.size == 1) post.items.first().name else "${post.items.size} items"
                val itemDetail = post.items.joinToString(", ") {
                    "${it.name} ₹${"%.2f".format(Locale.US, round2(it.amount))}"
                }
                dao.insertTxn(
                    normalizeTxn(
                        TxnEntity(
                            id = nextId(),
                            firmId = firmId,
                            type = "Mfg Overhead",
                            no = if (ohPostings.size > 1) "MFG-${idx + 1}" else "MFG",
                            date = date,
                            partyName = "Mfg Cost: $label ($headLabel)",
                            total = post.amount,
                            paidAmt = post.amount,
                            balDue = 0.0,
                            payMode = post.payMode,
                            bankName = post.bankName,
                            note = "Production Cost: $itemDetail [PROD_ID:$prodId]"
                        )
                    )
                )
            }
        }
        // Recompute exact Ind AS 2 Moving Weighted Average cost for FG and all consumed RMs
        val affectedIds = buildSet {
            if (bom.fgId > 0L) add(bom.fgId)
            batchMats.forEach { if (it.itemId > 0L) add(it.itemId) }
        }
        syncItemsMovingAvgCost(dao, firmId, affectedIds, openingRates)
    }
}

internal suspend fun AccountingEngine.rollbackAndDeleteProductionImpl(db: AppDatabase, prod: ProductionEntity, openingRates: Map<Long, Double>) {
    val dao = db.dao()
    db.withTransaction {
        val affected = rollbackProductionInternal(dao, prod)
        syncItemsMovingAvgCost(dao, prod.firmId, affected, openingRates)
    }
}

private suspend fun AccountingEngine.rollbackProductionInternal(dao: AppDao, prod: ProductionEntity): Set<Long> {
    val latest = dao.getProductionById(prod.id) ?: prod
    val defaultGdn = dao.getGodownsForFirm(latest.firmId).firstOrNull()?.name.orEmpty()
    val prodFallbackGdn = parseProdGodownName(latest.note)
    val used = parseProdUsedList(latest.note)
    if (used.isNotEmpty()) {
        used.filter { it.isFg }.forEach { fg ->
            val fgGdn = fg.godownName.orEmpty().ifBlank { prodFallbackGdn }
            applyStockDelta(dao, fg.itemId, fg.variantName, -fg.qty, fgGdn, defaultGdn)
            if (fg.prevPurchRate > 0.0) {
                dao.getItemById(fg.itemId)?.let { itm ->
                    dao.insertItem(itm.copy(purchRate = fg.prevPurchRate))
                }
            }
        }
        used.filter { !it.isFg }.forEach { rm ->
            val rmGdn = rm.godownName.orEmpty().ifBlank { prodFallbackGdn }
            applyStockDelta(dao, rm.itemId, rm.variantName, rm.qty, rmGdn, defaultGdn)
        }
    } else {
        val bom = dao.getBomById(latest.bomId)
        val vName = parseProdVariant(latest).ifBlank { bom?.variantName ?: "" }
        applyStockDelta(dao, latest.fgId, vName, -latest.qtyProduced, prodFallbackGdn, defaultGdn)
        if (bom != null && bom.outQty > 0.0) {
            val factor = latest.qtyProduced / bom.outQty
            com.salab.accounting.ui.parseBomMaterials(bom.materialsJson).forEach { m ->
                applyStockDelta(dao, m.itemId, m.variantName.orEmpty(), m.qty * factor, prodFallbackGdn, defaultGdn)
            }
        }
    }
    val affectedIds = buildSet {
        if (latest.fgId > 0L) add(latest.fgId)
        used.forEach { if (it.itemId > 0L) add(it.itemId) }
    }
    // Delete linked Mfg Overhead Cash/Bank txn if present
    dao.getTxnsForFirm(latest.firmId).filter { parseProdId(it.note) == latest.id }.forEach { t ->
        dao.deleteTxn(t)
    }
    dao.deleteProduction(latest)
    return affectedIds
}

internal suspend fun AccountingEngine.restoreProductionBatchImpl(
    db: AppDatabase,
    prod: ProductionEntity,
    linkedOverheadTxns: List<TxnEntity>,
    openingRates: Map<Long, Double>
): Boolean {
    val dao = db.dao()
    var restored = false
    db.withTransaction {
        if (prod.id != 0L && dao.getProductionById(prod.id) != null) {
            return@withTransaction
        }
        val defaultGdn = dao.getGodownsForFirm(prod.firmId).firstOrNull()?.name.orEmpty()
        val prodFallbackGdn = parseProdGodownName(prod.note)
        val used = parseProdUsedList(prod.note)
        val legacyMatIds = mutableSetOf<Long>()
        if (used.isNotEmpty()) {
            used.filter { it.isFg }.forEach { fg ->
                val fgGdn = fg.godownName.orEmpty().ifBlank { prodFallbackGdn }
                applyStockDelta(dao, fg.itemId, fg.variantName, fg.qty, fgGdn, defaultGdn)
            }
            used.filter { !it.isFg }.forEach { rm ->
                val rmGdn = rm.godownName.orEmpty().ifBlank { prodFallbackGdn }
                applyStockDelta(dao, rm.itemId, rm.variantName, -rm.qty, rmGdn, defaultGdn)
            }
        } else {
            val bom = dao.getBomById(prod.bomId)
            val vName = parseProdVariant(prod).ifBlank { bom?.variantName ?: "" }
            applyStockDelta(dao, prod.fgId, vName, prod.qtyProduced, prodFallbackGdn, defaultGdn)
            if (bom != null && bom.outQty > 0.0) {
                val factor = prod.qtyProduced / bom.outQty
                com.salab.accounting.ui.parseBomMaterials(bom.materialsJson).forEach { m ->
                    if (m.itemId > 0L) legacyMatIds.add(m.itemId)
                    applyStockDelta(dao, m.itemId, m.variantName.orEmpty(), -m.qty * factor, prodFallbackGdn, defaultGdn)
                }
            }
        }
        dao.insertProduction(prod)
        linkedOverheadTxns.forEach { rawOh ->
            val normOh = normalizeTxn(rawOh.copy(firmId = prod.firmId))
            if (normOh.id == 0L || dao.getTxnById(normOh.id) == null) {
                dao.insertTxn(normOh)
            }
        }
        val affectedIds = buildSet {
            if (prod.fgId > 0L) add(prod.fgId)
            used.forEach { if (it.itemId > 0L) add(it.itemId) }
            addAll(legacyMatIds)
        }
        syncItemsMovingAvgCost(dao, prod.firmId, affectedIds, openingRates)
        restored = true
    }
    return restored
}

internal suspend fun AccountingEngine.replaceProductionBatchImpl(
    db: AppDatabase,
    oldProd: ProductionEntity,
    firmId: Long,
    bom: BomEntity,
    qtyToProduce: Double,
    matsBatch: List<com.salab.accounting.ui.BomMaterial>,
    extrasBatch: List<com.salab.accounting.ui.BomExtraCost>,
    date: String,
    variantName: String,
    payMode: String,
    bankName: String,
    userNote: String,
    openingRates: Map<Long, Double>,
    godownName: String
) {
    val dao = db.dao()
    db.withTransaction {
        val latestOld = dao.getProductionById(oldProd.id) ?: oldProd
        val oldGdn = parseProdGodownName(latestOld.note)
        val effNewGdn = godownName.trim().ifBlank { oldGdn }
        val oldAffected = rollbackProductionInternal(dao, latestOld)
        applyBomProductionInternal(
            dao = dao,
            firmId = firmId,
            bom = bom,
            qtyToProduce = qtyToProduce,
            mats = matsBatch,
            extraOverheadBatch = extrasBatch.sumOf { it.amount },
            date = date,
            variantNameOverride = variantName,
            extraCosts = extrasBatch,
            alreadyScaledForBatch = true,
            payMode = payMode,
            bankName = bankName,
            productionIdOverride = latestOld.id,
            userNote = userNote,
            openingRates = openingRates,
            godownName = effNewGdn,
            allowDefaultGodown = false
        )
        val newAffected = buildSet {
            if (bom.fgId > 0L) add(bom.fgId)
            matsBatch.forEach { if (it.itemId > 0L) add(it.itemId) }
        }
        val removedOnly = oldAffected - newAffected
        if (removedOnly.isNotEmpty()) {
            syncItemsMovingAvgCost(dao, firmId, removedOnly, openingRates)
        }
    }
}

internal suspend fun AccountingEngine.saveItemWithVariantAuditImpl(
    db: AppDatabase,
    firmId: Long,
    originalItem: ItemEntity?,
    updatedItem: ItemEntity,
    date: String,
    renamedVariantMap: Map<String, String>,
    godownName: String
) {
    val dao = db.dao()
    db.withTransaction {
        val newVars = parseVariants(updatedItem.variantsJson)
        val syncedItem = if (newVars.isNotEmpty()) {
            updatedItem.copy(stock = newVars.sumOf { it.stock })
        } else updatedItem

        dao.insertItem(syncedItem)

        if (originalItem != null) {
            // Rename sync for Item name
            if (originalItem.name != syncedItem.name) {
                dao.getBomsForFirm(firmId).forEach { b ->
                    if (b.fgId == syncedItem.id && b.fgName != syncedItem.name) {
                        dao.insertBom(b.copy(fgName = syncedItem.name))
                    }
                }
                dao.getProductionsForFirm(firmId).forEach { pr ->
                    if (pr.fgId == syncedItem.id && pr.fgName != syncedItem.name) {
                        dao.insertProduction(pr.copy(fgName = syncedItem.name))
                    }
                }
            }
            // Rename sync for renamed Variants inside BOMs
            if (renamedVariantMap.isNotEmpty()) {
                dao.getBomsForFirm(firmId).forEach { b ->
                    if (b.fgId == syncedItem.id && b.variantName.isNotBlank()) {
                        val hit = renamedVariantMap.entries.find { it.key.equals(b.variantName, true) }
                        if (hit != null && hit.value != b.variantName) {
                            dao.insertBom(b.copy(variantName = hit.value))
                        }
                    }
                }
            }
            // Record Stock Adjust audit entries (+ Godown Sync) for changed stock
            val defaultGdn = dao.getGodownsForFirm(firmId).firstOrNull()?.name.orEmpty()
            val effGdn = godownName.trim().ifBlank { defaultGdn }
            var runningStock = originalItem.stock
            var runningGdnJson = syncedItem.godownStocksJson
            val oldVars = parseVariants(originalItem.variantsJson)
            if (newVars.isNotEmpty() || oldVars.isNotEmpty()) {
                val revMap = renamedVariantMap.entries.associate { it.value.lowercase() to it.key }
                newVars.forEach { nv ->
                    val matchOldKey = revMap[nv.name.lowercase()] ?: nv.name
                    val ov = oldVars.find { it.name.equals(matchOldKey, true) }
                    val prevStk = ov?.stock ?: 0.0
                    val delta = nv.stock - prevStk
                    if (abs(delta) > 0.0001) {
                        val baseNote = "Variant Edit " + encodeStockAdjTag(syncedItem.id, nv.name, delta)
                        val finalNote = if (effGdn.isNotBlank()) encodeGodownTag(baseNote, effGdn) else baseNote
                        dao.insertTxn(
                            TxnEntity(
                                id = nextId(),
                                firmId = firmId,
                                type = "Stock Adjust",
                                no = "EDIT",
                                date = date,
                                partyName = "${syncedItem.name} (${nv.name}) (${if (delta > 0) "+" else ""}$delta)",
                                total = abs(delta) * itemCostRate(syncedItem),
                                payMode = "Stock",
                                note = finalNote
                            )
                        )
                        if (effGdn.isNotBlank()) {
                            runningGdnJson = applyGodownStockDeltaJson(runningGdnJson, runningStock, effGdn, delta, defaultGdn)
                        }
                        runningStock += delta
                    }
                }
                // Any removed variant with stock > 0 -> audit out
                oldVars.forEach { ov ->
                    val renamedTo = renamedVariantMap.entries.find { it.key.equals(ov.name, true) }?.value
                    val stillPresent = newVars.any { it.name.equals(renamedTo ?: ov.name, true) }
                    if (!stillPresent && abs(ov.stock) > 0.0001) {
                        val remDelta = -ov.stock
                        val remLabel = if (remDelta >= 0.0) "+$remDelta" else "$remDelta"
                        val baseNote = "Variant Removed " + encodeStockAdjTag(syncedItem.id, ov.name, remDelta)
                        val finalNote = if (effGdn.isNotBlank()) encodeGodownTag(baseNote, effGdn) else baseNote
                        dao.insertTxn(
                            TxnEntity(
                                id = nextId(),
                                firmId = firmId,
                                type = "Stock Adjust",
                                no = "DEL",
                                date = date,
                                partyName = "${syncedItem.name} (${ov.name}) ($remLabel)",
                                total = abs(ov.stock) * itemCostRate(syncedItem),
                                payMode = "Stock",
                                note = finalNote
                            )
                        )
                        if (effGdn.isNotBlank()) {
                            runningGdnJson = applyGodownStockDeltaJson(runningGdnJson, runningStock, effGdn, remDelta, defaultGdn)
                        }
                        runningStock += remDelta
                    }
                }
            } else {
                val delta = syncedItem.stock - originalItem.stock
                if (abs(delta) > 0.0001) {
                    val baseNote = "Item Edit " + encodeStockAdjTag(syncedItem.id, "", delta)
                    val finalNote = if (effGdn.isNotBlank()) encodeGodownTag(baseNote, effGdn) else baseNote
                    dao.insertTxn(
                        TxnEntity(
                            id = nextId(),
                            firmId = firmId,
                            type = "Stock Adjust",
                            no = "EDIT",
                            date = date,
                            partyName = "${syncedItem.name} (${if (delta > 0) "+" else ""}$delta)",
                            total = abs(delta) * itemCostRate(syncedItem),
                            payMode = "Stock",
                            note = finalNote
                        )
                    )
                    if (effGdn.isNotBlank()) {
                        runningGdnJson = applyGodownStockDeltaJson(runningGdnJson, runningStock, effGdn, delta, defaultGdn)
                    }
                }
            }
            if (runningGdnJson != syncedItem.godownStocksJson) {
                dao.insertItem(syncedItem.copy(godownStocksJson = runningGdnJson))
            }
        }
    }
}
